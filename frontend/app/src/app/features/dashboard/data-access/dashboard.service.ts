import { Injectable, inject } from '@angular/core';
import { HttpResourceRef } from '@angular/common/http';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { CourseCohortPageResponse } from '../../courses/data-access/course-cohort.models';

/** Cards the home carousel shows at most. */
export const RECENT_COURSES_SIZE = 10;

/**
 * Courses the professor home asks for. It reads the detail of every one of them, so "Todos" sums
 * them all and the shortcuts know the course of each task: newest first, 10 left running courses
 * out. Still one request; the cost of the home is in the detail of each course.
 */
export const PROFESSOR_COURSES_SIZE = 20;

/**
 * Data access of the home (dashboard).
 *
 * There is no dashboard contract yet: the home reads what other services
 * already expose. The course carousel comes from Cursos (Tema 02).
 */
@Injectable({ providedIn: 'root' })
export class DashboardService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Active cohorts of the authenticated user: GET /course/course-cohorts/me,
   * which answers every role (see `MyCohortSummary`). Sends no request while
   * `enabled()` is false, so roles that do not show the carousel skip it. Quiet on failure:
   * the homes that read it show their own error state.
   */
  activeCohorts(
    enabled: () => boolean,
    size: () => number = () => RECENT_COURSES_SIZE,
  ): HttpResourceRef<CourseCohortPageResponse | undefined> {
    return this.httpService.resource<CourseCohortPageResponse>(() =>
      enabled()
        ? {
            url: `/course/course-cohorts/me?page=0&size=${size()}&status=ACTIVE`,
            context: skipErrorToast(),
          }
        : undefined,
    );
  }
}
