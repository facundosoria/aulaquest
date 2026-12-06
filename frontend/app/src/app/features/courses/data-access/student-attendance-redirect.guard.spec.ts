import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree } from '@angular/router';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { CohortContextFacade } from './cohort-context.facade';
import { CohortMembershipRole } from './cohort-detail.models';
import { studentAttendanceRedirectGuard } from './student-attendance-redirect.guard';

class RouterStub {
  lastParsedUrl = '';

  parseUrl(url: string): UrlTree {
    this.lastParsedUrl = url;
    return { redirected: true } as unknown as UrlTree;
  }
}

describe('studentAttendanceRedirectGuard', () => {
  let router: RouterStub;
  let facade: CohortContextFacade;

  function route(cohortId?: string, childPath?: string): ActivatedRouteSnapshot {
    return {
      paramMap: { get: () => cohortId ?? null },
      parent: null,
      firstChild: childPath === undefined ? null : { routeConfig: { path: childPath } },
    } as unknown as ActivatedRouteSnapshot;
  }

  function run(cohortId?: string, childPath?: string): boolean | UrlTree {
    return TestBed.runInInjectionContext(() =>
      studentAttendanceRedirectGuard(route(cohortId, childPath), {} as RouterStateSnapshot),
    ) as boolean | UrlTree;
  }

  function memberAs(role: CohortMembershipRole, courseCohortId = 'cohort-1'): void {
    facade.setMembership({ courseCohortId, role, canRead: true, canWrite: role !== 'STUDENT' });
  }

  beforeEach(() => {
    router = new RouterStub();
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: Router, useValue: router }],
    });
    facade = TestBed.inject(CohortContextFacade);
  });

  it('sends a student from the staff attendance to their own attendance', () => {
    memberAs('STUDENT');

    expect(run('cohort-1', '')).not.toBe(true);
    expect(router.lastParsedUrl).toBe('/courses/cohort-1/progress/attendance');
  });

  it('sends a student from the staff ranking to the student ranking', () => {
    memberAs('STUDENT');

    expect(run('cohort-1', 'ranking')).not.toBe(true);
    expect(router.lastParsedUrl).toBe('/courses/cohort-1/progress/attendance/ranking');
  });

  it('sends a student from a staff-only screen to their own attendance', () => {
    memberAs('STUDENT');

    expect(run('cohort-1', 'settings')).not.toBe(true);
    expect(router.lastParsedUrl).toBe('/courses/cohort-1/progress/attendance');
  });

  it('lets a professor go on to the professor guard', () => {
    memberAs('PROFESSOR');

    expect(run('cohort-1', 'ranking')).toBe(true);
    expect(router.lastParsedUrl).toBe('');
  });

  it('does not redirect when the loaded membership belongs to another cohort', () => {
    memberAs('STUDENT', 'cohort-2');

    expect(run('cohort-1', '')).toBe(true);
  });

  it('does not redirect without a cohort id or a membership', () => {
    expect(run()).toBe(true);
    expect(run('cohort-1', '')).toBe(true);
  });
});
