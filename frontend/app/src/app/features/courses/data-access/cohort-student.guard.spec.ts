import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree } from '@angular/router';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { CohortContextFacade } from './cohort-context.facade';
import { ACCESS_DENIED_PATH } from './cohort-membership.guard';
import { cohortStudentGuard } from './cohort-student.guard';

class RouterStub {
  lastParsedUrl = '';

  parseUrl(url: string): UrlTree {
    this.lastParsedUrl = url;
    return { redirected: true } as unknown as UrlTree;
  }
}

describe('cohortStudentGuard', () => {
  let router: RouterStub;
  let facade: CohortContextFacade;

  function route(cohortId?: string): ActivatedRouteSnapshot {
    return {
      paramMap: { get: () => cohortId ?? null },
      parent: null,
    } as unknown as ActivatedRouteSnapshot;
  }

  function run(cohortId?: string): boolean | UrlTree {
    return TestBed.runInInjectionContext(() =>
      cohortStudentGuard(route(cohortId), {} as RouterStateSnapshot),
    ) as boolean | UrlTree;
  }

  beforeEach(() => {
    router = new RouterStub();
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: Router, useValue: router }],
    });
    facade = TestBed.inject(CohortContextFacade);
  });

  it('lets a student of the cohort in', () => {
    facade.setMembership({
      courseCohortId: 'cohort-1',
      role: 'STUDENT',
      canRead: true,
      canWrite: false,
    });

    expect(run('cohort-1')).toBe(true);
  });

  it('sends a professor back to the course content', () => {
    facade.setMembership({
      courseCohortId: 'cohort-1',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });

    expect(run('cohort-1')).not.toBe(true);
    expect(router.lastParsedUrl).toBe('/courses/cohort-1/general');
  });

  it('denies access without a cohort id', () => {
    expect(run()).not.toBe(true);
    expect(router.lastParsedUrl).toBe(ACCESS_DENIED_PATH);
  });
});
