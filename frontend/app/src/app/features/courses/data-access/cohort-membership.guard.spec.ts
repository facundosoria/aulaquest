import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { Observable, firstValueFrom, isObservable, of, throwError } from 'rxjs';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { PermissionsService } from '../../../core/services/permissions.service';
import { CohortMembership } from './cohort-membership.model';
import { CohortMembershipService } from './cohort-membership.service';
import { ACCESS_DENIED_PATH, cohortMembershipGuard } from './cohort-membership.guard';
import { CohortContextFacade } from './cohort-context.facade';

class CohortMembershipServiceStub {
  nextResponse: Observable<CohortMembership> = of({
    courseCohortId: 'cohort-1',
    role: 'STUDENT',
    canRead: true,
    canWrite: false,
  });

  getMembership(_cohortId: string): Observable<CohortMembership> {
    return this.nextResponse;
  }
}

function routeSnapshotWith(
  params: Record<string, string>,
  childPath?: string,
): ActivatedRouteSnapshot {
  return {
    routeConfig: childPath ? { path: childPath } : null,
    firstChild: childPath ? { routeConfig: { path: childPath } } : null,
    paramMap: {
      get: (key: string) => params[key] ?? null,
    },
  } as unknown as ActivatedRouteSnapshot;
}

describe('cohortMembershipGuard', () => {
  let membershipService: CohortMembershipServiceStub;
  let canEditRoadmap: boolean;
  let sessionRoles: string[];
  let hasMembershipErrorFor: ReturnType<typeof vi.fn>;
  let setMembershipFailure: ReturnType<typeof vi.fn>;
  let setMembership: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    canEditRoadmap = false;
    sessionRoles = ['PROFESSOR'];
    membershipService = new CohortMembershipServiceStub();
    hasMembershipErrorFor = vi.fn(() => false);
    setMembershipFailure = vi.fn();
    setMembership = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CohortMembershipService, useValue: membershipService },
        {
          provide: CohortContextFacade,
          useValue: {
            hasMembershipErrorFor,
            setMembershipFailure,
            setMembership,
            loadCohort: vi.fn(),
          },
        },
        { provide: PermissionsService, useValue: { can: (): boolean => canEditRoadmap } },
        { provide: TokenStoreService, useValue: { roles: (): string[] => sessionRoles } },
      ],
    });
  });

  /** Runs the guard and always resolves to a single result, whatever shape the guard returned. */
  function runGuard(params: Record<string, string>, childPath?: string): Promise<unknown> {
    const result = TestBed.runInInjectionContext(() =>
      cohortMembershipGuard(routeSnapshotWith(params, childPath), {} as RouterStateSnapshot),
    );
    const result$ = isObservable(result) ? result : of(result);
    return firstValueFrom(result$);
  }

  it('allows activation when the user belongs to the cohort', async () => {
    const result = await runGuard({ cohortId: 'cohort-1' });

    expect(result).toBe(true);
  });

  it('redirects to access-denied when the route has no cohort id param', async () => {
    const result = await runGuard({});

    expect((result as UrlTree).toString()).toBe(ACCESS_DENIED_PATH);
  });

  it('redirects to access-denied on a 403 response', async () => {
    membershipService.nextResponse = throwError(() => new HttpErrorResponse({ status: 403 }));

    const result = await runGuard({ cohortId: 'cohort-1' });

    expect((result as UrlTree).toString()).toBe(ACCESS_DENIED_PATH);
  });

  it('lets a server failure through so the cohort explains it, instead of denying access', async () => {
    membershipService.nextResponse = throwError(() => new HttpErrorResponse({ status: 500 }));

    const result = await runGuard({ cohortId: 'cohort-1' });

    expect(result).toBe(true);
    expect(setMembershipFailure).toHaveBeenCalledWith('cohort-1');
  });

  it('redirects the survey to general when the membership read fails', async () => {
    membershipService.nextResponse = throwError(() => new HttpErrorResponse({ status: 500 }));

    const result = await runGuard({ cohortId: 'cohort-1' }, ':cohortId/survey');

    expect(result).toBeInstanceOf(UrlTree);
    expect((result as UrlTree).toString()).toBe('/courses/cohort-1/general');
    expect(setMembershipFailure).toHaveBeenCalledWith('cohort-1');
  });

  it('redirects the survey when its membership error is already visible', async () => {
    hasMembershipErrorFor.mockReturnValue(true);

    const result = await runGuard({ cohortId: 'cohort-1' }, ':cohortId/survey');

    expect(result).toBeInstanceOf(UrlTree);
    expect((result as UrlTree).toString()).toBe('/courses/cohort-1/general');
  });

  it('redirects to access-denied when the cohort does not exist', async () => {
    membershipService.nextResponse = throwError(() => new HttpErrorResponse({ status: 404 }));

    const result = await runGuard({ cohortId: 'cohort-1' });

    expect((result as UrlTree).toString()).toBe(ACCESS_DENIED_PATH);
  });

  describe('roadmap authoring without cohort membership', () => {
    const authoringPaths = [
      'general/content/new',
      'general/sections/:sectionId/challenge/new',
      'general/sections/:sectionId/subsection/new',
      'general/content/:nodeId/edit',
      'general/sections/:sectionId/content/:nodeId/edit',
      'general/challenge/:nodeId/edit',
      'general/sections/:sectionId/challenge/:nodeId/edit',
    ];

    beforeEach(() => {
      membershipService.nextResponse = throwError(() => new HttpErrorResponse({ status: 403 }));
    });

    for (const path of authoringPaths) {
      it(`lets editRoadmap open ${path}`, async () => {
        canEditRoadmap = true;

        expect(await runGuard({ cohortId: 'cohort-1' }, path)).toBe(true);
      });
    }

    for (const path of authoringPaths) {
      it(`still denies ${path} without editRoadmap`, async () => {
        const result = await runGuard({ cohortId: 'cohort-1' }, path);

        expect(result).toBeInstanceOf(UrlTree);
        expect((result as UrlTree).toString()).toBe(ACCESS_DENIED_PATH);
      });
    }

    it('resolves the teaching assignment of a GESTOR on an authoring page (F-09)', async () => {
      canEditRoadmap = true;
      sessionRoles = ['GESTOR'];
      membershipService.nextResponse = of({
        courseCohortId: 'cohort-1',
        role: 'GESTOR',
        canRead: true,
        canWrite: true,
      });

      expect(
        await runGuard({ cohortId: 'cohort-1' }, 'general/sections/:sectionId/challenge/new'),
      ).toBe(true);
    });

    it('opens the authoring page to a GESTOR without a teaching assignment so it can say so', async () => {
      canEditRoadmap = true;
      sessionRoles = ['GESTOR'];
      membershipService.nextResponse = throwError(() => new HttpErrorResponse({ status: 403 }));

      const result = await runGuard(
        { cohortId: 'cohort-1' },
        'general/sections/:sectionId/challenge/new',
      );

      expect(result).toBe(true);
      expect(setMembership).toHaveBeenCalledWith({
        courseCohortId: 'cohort-1',
        role: 'GESTOR',
        canRead: true,
        canWrite: false,
      });
    });

    it('still sends a GESTOR without a membership to access-denied outside authoring pages', async () => {
      canEditRoadmap = true;
      sessionRoles = ['GESTOR'];
      membershipService.nextResponse = throwError(() => new HttpErrorResponse({ status: 403 }));

      const result = await runGuard({ cohortId: 'cohort-1' }, 'general/roadmap');

      expect((result as UrlTree).toString()).toBe(ACCESS_DENIED_PATH);
    });

    it('does not bypass membership on other cohort routes', async () => {
      canEditRoadmap = true;

      const result = await runGuard(
        { cohortId: 'cohort-1' },
        'general/sections/:sectionId/settings',
      );

      expect(result).toBeInstanceOf(UrlTree);
    });
  });
});
