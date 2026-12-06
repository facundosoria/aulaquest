import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  GuardResult,
  Router,
  RouterStateSnapshot,
  UrlTree,
} from '@angular/router';
import { firstValueFrom, isObservable, Observable, of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { CohortContextFacade } from './cohort-context.facade';
import { CourseCohortDetail } from './cohort-detail.models';
import { ACCESS_DENIED_PATH } from './cohort-membership.guard';
import { CohortMembership } from './cohort-membership.model';
import { CohortMembershipService } from './cohort-membership.service';
import { cohortProfessorGuard } from './cohort-professor.guard';
import { CoursesService } from './courses.service';

class CohortMembershipServiceStub {
  membershipResponse: Observable<CohortMembership> = of({
    courseCohortId: 'cohort-123',
    role: 'PROFESSOR',
    canRead: true,
    canWrite: true,
  });
  getMembershipCallCount = 0;

  getMembership(_cohortId: string): Observable<CohortMembership> {
    this.getMembershipCallCount++;
    return this.membershipResponse;
  }
}

class CoursesServiceStub {
  getCohortByIdProgressively(_id: string): Observable<CourseCohortDetail> {
    return of({} as CourseCohortDetail);
  }
}

class RouterStub {
  lastParsedUrl = '';
  readonly mockRedirectTree = { redirected: true } as unknown as UrlTree;

  parseUrl(url: string): UrlTree {
    this.lastParsedUrl = url;
    return this.mockRedirectTree;
  }
}

describe('cohortProfessorGuard', () => {
  let membershipService: CohortMembershipServiceStub;
  let router: RouterStub;
  let facade: CohortContextFacade;

  beforeEach(() => {
    membershipService = new CohortMembershipServiceStub();
    router = new RouterStub();

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        CohortContextFacade,
        { provide: CohortMembershipService, useValue: membershipService },
        { provide: CoursesService, useValue: new CoursesServiceStub() },
        { provide: Router, useValue: router },
      ],
    });

    facade = TestBed.inject(CohortContextFacade);
  });

  function createRouteSnapshot(cohortId: string | null): ActivatedRouteSnapshot {
    return {
      paramMap: { get: (param: string) => (param === 'cohortId' ? cohortId : null) },
    } as unknown as ActivatedRouteSnapshot;
  }

  async function resolveGuard(route: ActivatedRouteSnapshot): Promise<GuardResult> {
    const result = TestBed.runInInjectionContext(() =>
      cohortProfessorGuard(route, {} as RouterStateSnapshot),
    );
    if (isObservable(result)) {
      return firstValueFrom(result);
    }
    return result;
  }

  function membershipAs(role: CohortMembership['role'], canWrite: boolean): CohortMembership {
    return { courseCohortId: 'cohort-123', role, canRead: true, canWrite };
  }

  it('redirects to Access Denied if cohort ID is missing in route params', async () => {
    const result = await resolveGuard(createRouteSnapshot(null));

    expect(result).toBe(router.mockRedirectTree);
    expect(router.lastParsedUrl).toBe(ACCESS_DENIED_PATH);
  });

  it('allows access for a PROFESSOR and hydrates the layout context', async () => {
    const membership = membershipAs('PROFESSOR', true);
    membershipService.membershipResponse = of(membership);

    const result = await resolveGuard(createRouteSnapshot('cohort-123'));

    expect(result).toBe(true);
    expect(facade.membership()).toEqual(membership);
  });

  it('allows access for GESTOR role with write access', async () => {
    membershipService.membershipResponse = of(membershipAs('GESTOR', true));

    const result = await resolveGuard(createRouteSnapshot('cohort-123'));

    expect(result).toBe(true);
    expect(facade.canWrite()).toBe(true);
  });

  it('allows access for PROFESSOR_READ_ONLY without write access', async () => {
    membershipService.membershipResponse = of(membershipAs('PROFESSOR_READ_ONLY', false));

    const result = await resolveGuard(createRouteSnapshot('cohort-123'));

    expect(result).toBe(true);
    expect(facade.canWrite()).toBe(false);
  });

  it('redirects a STUDENT member to /courses/:cohortId/general, since this layout is for teaching staff', async () => {
    membershipService.membershipResponse = of(membershipAs('STUDENT', false));

    const result = await resolveGuard(createRouteSnapshot('cohort-123'));

    expect(result).toBe(router.mockRedirectTree);
    expect(router.lastParsedUrl).toBe('/courses/cohort-123/general');
  });

  it('redirects to Access Denied when the membership read is refused', async () => {
    membershipService.membershipResponse = throwError(() => new HttpErrorResponse({ status: 403 }));

    const result = await resolveGuard(createRouteSnapshot('cohort-123'));

    expect(result).toBe(router.mockRedirectTree);
    expect(router.lastParsedUrl).toBe(ACCESS_DENIED_PATH);
  });

  it('sends a failed membership read to the general tab, which explains it and retries', async () => {
    membershipService.membershipResponse = throwError(() => new HttpErrorResponse({ status: 0 }));

    const result = await resolveGuard(createRouteSnapshot('cohort-123'));

    expect(result).toBe(router.mockRedirectTree);
    expect(router.lastParsedUrl).toBe('/courses/cohort-123/general');
  });

  it('reuses the membership cached in the facade for the same cohort without calling the membership service', async () => {
    facade.setMembership(membershipAs('PROFESSOR', true));

    const result = await resolveGuard(createRouteSnapshot('cohort-123'));

    expect(membershipService.getMembershipCallCount).toBe(0);
    expect(result).toBe(true);
  });

  it('fetches fresh membership when the facade has a membership for a different cohort', async () => {
    facade.setMembership({
      courseCohortId: 'different-cohort',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    membershipService.membershipResponse = of(membershipAs('PROFESSOR', true));

    const result = await resolveGuard(createRouteSnapshot('cohort-123'));

    expect(membershipService.getMembershipCallCount).toBe(1);
    expect(result).toBe(true);
  });
});
