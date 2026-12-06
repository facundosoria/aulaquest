import { inject } from '@angular/core';
import { CanActivateFn, Router, UrlTree } from '@angular/router';
import { Observable, catchError, map, of } from 'rxjs';

import { primaryRole } from '../../../core/layout/navigation/navigation';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { CohortMembershipService } from './cohort-membership.service';
import { lastAccessedCourseId } from './course-access.util';
import { CoursesService } from './courses.service';

/**
 * The course a shortcut of the menu lands in: the one the person opened last in this browser, as
 * long as it is still theirs, or else the first of their active courses. `null` when they have
 * none: the shortcut then shows the courses instead.
 */
function shortcutCourse(): Observable<string | null> {
  const courses = inject(CoursesService);
  const firstActive = (): Observable<string | null> =>
    // error-toast-exempt: a failed read only sends to the courses, which tell their own load error.
    courses.getMyCohorts('ACTIVE', 1, { quiet: true }).pipe(
      map(cohorts => cohorts[0]?.id ?? null),
      catchError(() => of(null)),
    );
  const last = lastAccessedCourseId();
  if (!last) return firstActive();
  // The record is per browser, not per account, so it can name a course this person is not in.
  return inject(CohortMembershipService)
    .getMembership(last)
    .pipe(
      map(() => last),
      catchError(() => firstActive()),
    );
}

/** The section of the course, with the query and the fragment of the link; the courses without one. */
function toSection(section: readonly string[]): CanActivateFn {
  return route => {
    const router = inject(Router);
    const courses = router.createUrlTree(['/courses']);
    return shortcutCourse().pipe(
      map((course): UrlTree =>
        course
          ? router.createUrlTree(['/courses', course, ...section], {
              queryParams: route.queryParams,
              fragment: route.fragment ?? undefined,
            })
          : courses,
      ),
    );
  };
}

/**
 * NAV-15: a student has no global ranking, market or inventory, only the ones of each course. A
 * global page sends them to that section of the course they opened last (or of their first active
 * course), or to their courses when they have none. Other roles keep the global page.
 * @param section path of the section inside `/courses/:cohortId`
 */
export function toLastCourse(...section: string[]): CanActivateFn {
  return (route, state) => {
    if (primaryRole(inject(TokenStoreService).roles()) !== 'STUDENT') return true;
    return toSection(section)(route, state);
  };
}

/**
 * A section of a course, for the shell menu items that stand for it (Mi progreso, Comunidad,
 * Tienda, Calificaciones, IA). Whoever the person is, the section only exists inside a course:
 * they land in the course they opened last, or in their first active course, or on their courses.
 * @param section path of the section inside `/courses/:cohortId`
 */
export function toLastCourseSection(...section: string[]): CanActivateFn {
  return toSection(section);
}
