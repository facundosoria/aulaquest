import { computed, inject, type Signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { catchError, distinctUntilChanged, map, of, startWith, switchMap } from 'rxjs';

import { cohortDisplayName } from '../../courses/data-access/cohort-settings.models';
import { CoursesService } from '../../courses/data-access/courses.service';

/**
 * Name of a course as Courses shows it. The roadmap backend keeps no course name (its roadmap only
 * carries the course id), so screens that title a course read it from Courses. `undefined` while
 * it loads, so the screen can show a placeholder; empty without a course, and `null` when Courses
 * does not answer, so the caller shows its own fallback and says the name is unavailable, never the
 * raw id. Must run in an injection context.
 * @param courseId course-cohort whose name to read; re-read when it changes
 */
export function injectCourseName(
  courseId: () => string | null | undefined,
): Signal<string | null | undefined> {
  const courses = inject(CoursesService);
  return toSignal(
    toObservable(computed(courseId)).pipe(
      distinctUntilChanged(),
      switchMap(id =>
        id
          ? courses.getCohortById(id, { quiet: true }).pipe(
              map(cohort => cohortDisplayName(cohort)),
              catchError(() => of(null)),
              startWith(undefined),
            )
          : of(''),
      ),
    ),
    { initialValue: undefined },
  );
}
