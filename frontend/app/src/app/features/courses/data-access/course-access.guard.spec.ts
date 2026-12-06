import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  provideRouter,
  RouterStateSnapshot,
  UrlTree,
} from '@angular/router';
import { firstValueFrom, isObservable, Observable, of, throwError } from 'rxjs';

import { afterEach, describe, expect, it } from 'vitest';

import { Role } from '../../../core/models/auth.model';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { CohortMembershipService } from './cohort-membership.service';
import { toLastCourse, toLastCourseSection } from './course-access.guard';
import { COURSE_LAST_ACCESS_KEY, recordCourseAccess } from './course-access.util';
import { MyCohortSummary } from './course-cohort.models';
import { CoursesService } from './courses.service';

/** The active courses the person has, as the fallback of a shortcut reads them. */
const activeCourses = (...ids: string[]): Observable<MyCohortSummary[]> =>
  of(ids.map(id => ({ id }) as MyCohortSummary));

describe('toLastCourse', () => {
  afterEach(() => localStorage.removeItem(COURSE_LAST_ACCESS_KEY));

  const run = async (
    role: Role,
    route: Partial<ActivatedRouteSnapshot> = {},
    membership: Observable<unknown> = of({}),
    cohorts: Observable<MyCohortSummary[]> = activeCourses(),
  ) => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: TokenStoreService, useValue: { roles: () => [role] } },
        { provide: CohortMembershipService, useValue: { getMembership: () => membership } },
        { provide: CoursesService, useValue: { getMyCohorts: () => cohorts } },
      ],
    });
    const guarded = TestBed.runInInjectionContext(() =>
      toLastCourse('progress', 'attempts')(
        { queryParams: {}, fragment: null, ...route } as ActivatedRouteSnapshot,
        {} as RouterStateSnapshot,
      ),
    ) as Observable<UrlTree> | UrlTree | boolean;
    const result = isObservable(guarded) ? await firstValueFrom(guarded) : guarded;
    return result === true ? true : String(result);
  };

  it('keeps the query and the fragment of the link on the way to the course', async () => {
    recordCourseAccess('c-1');

    expect(await run('STUDENT', { queryParams: { challengeId: 'ch-1' }, fragment: 'top' })).toBe(
      '/courses/c-1/progress/attempts?challengeId=ch-1#top',
    );
  });

  it('sends a student who opened no course to their courses', async () => {
    expect(await run('STUDENT', { queryParams: { challengeId: 'ch-1' } })).toBe('/courses');
  });

  it('sends a student to their courses when the last one is not theirs', async () => {
    recordCourseAccess('c-1');

    expect(
      await run(
        'STUDENT',
        {},
        throwError(() => new Error('403')),
      ),
    ).toBe('/courses');
  });

  it('leaves other roles on the global page', async () => {
    recordCourseAccess('c-1');

    expect(await run('PROFESSOR')).toBe(true);
  });

  it('sends a student who opened no course to their first active course', async () => {
    expect(await run('STUDENT', {}, of({}), activeCourses('c-7', 'c-8'))).toBe(
      '/courses/c-7/progress/attempts',
    );
  });
});

describe('toLastCourseSection', () => {
  afterEach(() => localStorage.removeItem(COURSE_LAST_ACCESS_KEY));

  const run = async (
    role: Role,
    membership: Observable<unknown> = of({}),
    route: Partial<ActivatedRouteSnapshot> = {},
    cohorts: Observable<MyCohortSummary[]> = activeCourses(),
  ): Promise<string | true> => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: TokenStoreService, useValue: { roles: (): Role[] => [role] } },
        {
          provide: CohortMembershipService,
          useValue: { getMembership: (): Observable<unknown> => membership },
        },
        {
          provide: CoursesService,
          useValue: { getMyCohorts: (): Observable<MyCohortSummary[]> => cohorts },
        },
      ],
    });
    const guarded = TestBed.runInInjectionContext(() =>
      toLastCourseSection('grades')(
        { queryParams: {}, fragment: null, ...route } as ActivatedRouteSnapshot,
        {} as RouterStateSnapshot,
      ),
    ) as Observable<UrlTree> | UrlTree | boolean;
    const result = isObservable(guarded) ? await firstValueFrom(guarded) : guarded;
    return result === true ? true : String(result);
  };

  it('sends a professor to the section of the course they opened last, link intact', async () => {
    recordCourseAccess('c-1');

    expect(
      await run('PROFESSOR', of({}), { queryParams: { tab: 'appeals' }, fragment: 'top' }),
    ).toBe('/courses/c-1/grades?tab=appeals#top');
  });

  it('lands in the first active course of whoever opened none yet', async () => {
    expect(await run('PROFESSOR', of({}), {}, activeCourses('c-7', 'c-8'))).toBe(
      '/courses/c-7/grades',
    );
  });

  it('sends whoever has no active course to the courses', async () => {
    expect(await run('STUDENT')).toBe('/courses');
  });

  it('falls back to the first active course when the last one is no longer theirs', async () => {
    recordCourseAccess('c-1');

    expect(
      await run(
        'STUDENT',
        throwError(() => new Error('403')),
        {},
        activeCourses('c-2'),
      ),
    ).toBe('/courses/c-2/grades');
  });

  it('sends to the courses when the active courses cannot be read either', async () => {
    recordCourseAccess('c-1');

    expect(
      await run(
        'STUDENT',
        throwError(() => new Error('403')),
        {},
        throwError(() => new Error('500')),
      ),
    ).toBe('/courses');
  });
});
