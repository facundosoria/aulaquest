import { HttpErrorResponse } from '@angular/common/http';
import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  GuardResult,
  Router,
  RouterStateSnapshot,
  UrlTree,
} from '@angular/router';
import { firstValueFrom, isObservable, Observable, of, throwError } from 'rxjs';

import { vi } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { cohortDashboardGuard } from './cohort-dashboard-access.guard';
import { CohortContextFacade } from './cohort-context.facade';
import { CohortMembershipResponse } from './cohort-detail.models';
import { ACCESS_DENIED_PATH } from './cohort-membership.guard';
import { CohortMembershipService } from './cohort-membership.service';

class MembershipServiceStub {
  response: Observable<CohortMembershipResponse> = of(membershipAs('PROFESSOR', true));
  calls = 0;

  getMembership(_cohortId: string): Observable<CohortMembershipResponse> {
    this.calls++;
    return this.response;
  }
}

class RouterStub {
  lastParsedUrl = '';
  readonly redirect = { redirected: true } as unknown as UrlTree;

  parseUrl(url: string): UrlTree {
    this.lastParsedUrl = url;
    return this.redirect;
  }
}

function membershipAs(
  role: CohortMembershipResponse['role'],
  canWrite: boolean,
): CohortMembershipResponse {
  return { courseCohortId: 'cohort-123', role, canRead: true, canWrite };
}

describe('cohortDashboardGuard', () => {
  let membershipService: MembershipServiceStub;
  let router: RouterStub;
  let cachedMembership: WritableSignal<CohortMembershipResponse | null>;
  let platformRole: WritableSignal<{ role: string } | null>;
  let hasMembershipErrorFor: ReturnType<typeof vi.fn>;
  let setMembershipFailure: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    membershipService = new MembershipServiceStub();
    router = new RouterStub();
    cachedMembership = signal<CohortMembershipResponse | null>(null);
    platformRole = signal<{ role: string } | null>({ role: 'PROFESSOR' });
    hasMembershipErrorFor = vi.fn(() => false);
    setMembershipFailure = vi.fn();

    TestBed.configureTestingModule({
      providers: [
        { provide: CohortMembershipService, useValue: membershipService },
        {
          provide: CohortContextFacade,
          useValue: {
            membership: cachedMembership,
            hasMembershipErrorFor,
            setMembershipFailure,
          },
        },
        { provide: AuthService, useValue: { currentUser: platformRole } },
        { provide: Router, useValue: router },
      ],
    });
  });

  function routeOf(cohortId: string | null): ActivatedRouteSnapshot {
    return {
      paramMap: { get: (param: string) => (param === 'cohortId' ? cohortId : null) },
    } as unknown as ActivatedRouteSnapshot;
  }

  async function resolve(route: ActivatedRouteSnapshot): Promise<GuardResult> {
    const result = TestBed.runInInjectionContext(() =>
      cohortDashboardGuard(route, {} as RouterStateSnapshot),
    );
    return isObservable(result) ? firstValueFrom(result) : result;
  }

  it('cohortDashboardGuard_noCohortInTheRoute_goesToAccessDenied', async () => {
    // GIVEN / WHEN
    const result = await resolve(routeOf(null));

    // THEN
    expect(result).toBe(router.redirect);
    expect(router.lastParsedUrl).toBe(ACCESS_DENIED_PATH);
  });

  it('cohortDashboardGuard_professorWithWrite_letsIn', async () => {
    // GIVEN
    membershipService.response = of(membershipAs('PROFESSOR', true));

    // WHEN / THEN
    expect(await resolve(routeOf('cohort-123'))).toBe(true);
  });

  it('cohortDashboardGuard_cohortManager_letsIn', async () => {
    // GIVEN
    membershipService.response = of(membershipAs('GESTOR', true));

    // WHEN / THEN
    expect(await resolve(routeOf('cohort-123'))).toBe(true);
  });

  it('cohortDashboardGuard_readOnlyProfessor_goesBackToGeneral', async () => {
    // GIVEN: cohortProfessorGuard lets this role in, the dashboard backends do not
    membershipService.response = of(membershipAs('PROFESSOR_READ_ONLY', false));

    // WHEN
    const result = await resolve(routeOf('cohort-123'));

    // THEN
    expect(result).toBe(router.redirect);
    expect(router.lastParsedUrl).toBe('/courses/cohort-123/general');
  });

  it('cohortDashboardGuard_student_goesBackToGeneral', async () => {
    // GIVEN
    membershipService.response = of(membershipAs('STUDENT', false));

    // WHEN
    const result = await resolve(routeOf('cohort-123'));

    // THEN
    expect(result).toBe(router.redirect);
    expect(router.lastParsedUrl).toBe('/courses/cohort-123/general');
  });

  it('cohortDashboardGuard_admin_letsInWhateverTheMembershipSays', async () => {
    // GIVEN
    platformRole.set({ role: 'ADMIN' });
    membershipService.response = of(membershipAs('PROFESSOR_READ_ONLY', false));

    // WHEN / THEN
    expect(await resolve(routeOf('cohort-123'))).toBe(true);
  });

  it('cohortDashboardGuard_membershipRefused_goesToAccessDenied', async () => {
    // GIVEN
    membershipService.response = throwError(() => new HttpErrorResponse({ status: 403 }));

    // WHEN
    const result = await resolve(routeOf('cohort-123'));

    // THEN
    expect(result).toBe(router.redirect);
    expect(router.lastParsedUrl).toBe(ACCESS_DENIED_PATH);
  });

  it('cohortDashboardGuard_membershipReadFails_goesToTheGeneralTab', async () => {
    // GIVEN
    membershipService.response = throwError(() => new HttpErrorResponse({ status: 503 }));

    // WHEN
    const result = await resolve(routeOf('cohort-123'));

    // THEN
    expect(result).toBe(router.redirect);
    expect(router.lastParsedUrl).toBe('/courses/cohort-123/general');
    expect(setMembershipFailure).toHaveBeenCalledWith('cohort-123');
  });

  it('cohortDashboardGuard_membershipErrorAlreadyVisible_goesToTheGeneralTab', async () => {
    // GIVEN
    hasMembershipErrorFor.mockReturnValue(true);

    // WHEN
    const result = await resolve(routeOf('cohort-123'));

    // THEN
    expect(result).toBe(router.redirect);
    expect(router.lastParsedUrl).toBe('/courses/cohort-123/general');
    expect(membershipService.calls).toBe(0);
  });

  it('cohortDashboardGuard_membershipAlreadyCachedForTheCohort_addsNoRequest', async () => {
    // GIVEN
    cachedMembership.set(membershipAs('PROFESSOR', true));

    // WHEN
    const result = await resolve(routeOf('cohort-123'));

    // THEN
    expect(result).toBe(true);
    expect(membershipService.calls).toBe(0);
  });

  it('cohortDashboardGuard_cachedMembershipOfAnotherCohort_resolvesTheRightOne', async () => {
    // GIVEN: the facade still holds the cohort left behind
    cachedMembership.set({ ...membershipAs('GESTOR', true), courseCohortId: 'cohort-previous' });
    membershipService.response = of(membershipAs('PROFESSOR_READ_ONLY', false));

    // WHEN
    const result = await resolve(routeOf('cohort-123'));

    // THEN
    expect(membershipService.calls).toBe(1);
    expect(result).toBe(router.redirect);
  });
});
