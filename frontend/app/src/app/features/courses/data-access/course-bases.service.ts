import { Injectable, inject } from '@angular/core';
import { Observable, forkJoin, map, of, switchMap } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { skipErrorToast } from '../../../core/interceptors/auth.interceptor';

import {
  CourseBaseCourse,
  CourseBasePageResponse,
  CourseBaseResponse,
  UpdateCourseBaseRequest,
} from './course-base.models';

const COURSE_BASE_PATH = '/course/course-base';
const PAGE_SIZE_ALL = 100;
/** Maximum number of pages traversed concurrently to prevent unbounded memory usage. */
const MAX_PAGES = 50;

function totalPagesOf(response: unknown): number {
  if (!response || typeof response !== 'object' || Array.isArray(response)) {
    return 1;
  }
  const page = response as { totalPages?: number; total_pages?: number };
  const total = page.totalPages ?? page.total_pages;
  return typeof total === 'number' && Number.isFinite(total) ? total : 1;
}

/**
 * Subject (Course Base) management: the full catalogue of an institution, its edition and its
 * deactivation. Every call skips the global error toast because the subjects screen explains each
 * failure next to the action that caused it. Creation stays in `CoursesService`, shared with the
 * course creation form.
 */
@Injectable({ providedIn: 'root' })
export class CourseBasesService {
  private readonly http = inject(HttpGenericService);

  /**
   * Every subject of the institution, inactive ones included —
   * GET /course-base/institution/{id}?include_inactive=true.
   * Traverses all available pages concurrently (up to a safety cap of 50 pages / 5,000 subjects).
   * @param institutionId institution that owns the subjects
   */
  listAll(institutionId: string): Observable<CourseBaseResponse[]> {
    const fetchPage = (page: number): Observable<CourseBasePageResponse> =>
      this.http.get<CourseBasePageResponse>(
        `${COURSE_BASE_PATH}/institution/${encodeURIComponent(institutionId)}`,
        {
          params: { include_inactive: true, page, size: PAGE_SIZE_ALL },
          context: skipErrorToast(),
        },
      );

    return fetchPage(0).pipe(
      switchMap((first: CourseBasePageResponse): Observable<CourseBaseResponse[]> => {
        const total = totalPagesOf(first);
        if (total <= 1) {
          return of(first.content ?? []);
        }
        const pagesToFetch = Math.min(total, MAX_PAGES);
        const rest = Array.from({ length: pagesToFetch - 1 }, (_, index) => fetchPage(index + 1));
        return forkJoin(rest).pipe(
          map((others: CourseBasePageResponse[]): CourseBaseResponse[] =>
            [first, ...others].flatMap(p => p.content ?? []),
          ),
        );
      }),
    );
  }

  /**
   * Paginated subjects of the institution —
   * GET /course-base/institution/{id}.
   * @param institutionId institution that owns the subjects
   * @param query pagination and filter options
   */
  listPage(
    institutionId: string,
    query: { page?: number; size?: number; includeInactive?: boolean } = {},
  ): Observable<CourseBasePageResponse> {
    return this.http.get<CourseBasePageResponse>(
      `${COURSE_BASE_PATH}/institution/${encodeURIComponent(institutionId)}`,
      {
        params: {
          include_inactive: query.includeInactive ?? true,
          page: query.page ?? 0,
          size: query.size ?? 20,
        },
        context: skipErrorToast(),
      },
    );
  }

  /**
   * The courses of a subject in any status, removed ones left out —
   * GET /course-base/{id}/course-cohorts.
   * @param id subject whose courses are listed
   */
  listCourses(id: string): Observable<CourseBaseCourse[]> {
    return this.http.get<CourseBaseCourse[]>(
      `${COURSE_BASE_PATH}/${encodeURIComponent(id)}/course-cohorts`,
      { context: skipErrorToast() },
    );
  }

  /**
   * Edits the name, short name and descriptions of an active subject — PUT /course-base/{id}.
   * @param id subject to edit
   * @param payload every editable field; an empty optional text clears it
   */
  update(id: string, payload: UpdateCourseBaseRequest): Observable<CourseBaseResponse> {
    return this.http.put<CourseBaseResponse, UpdateCourseBaseRequest>(
      `${COURSE_BASE_PATH}/${encodeURIComponent(id)}`,
      payload,
      { context: skipErrorToast() },
    );
  }

  /**
   * Deactivates a subject — PATCH /course-base/{id}/deactivate. The backend refuses it (409
   * `COURSE_BASE_HAS_COHORTS`) while it has any course, archived ones included.
   * @param id subject to deactivate
   */
  deactivate(id: string): Observable<void> {
    return this.http.patch<void, null>(
      `${COURSE_BASE_PATH}/${encodeURIComponent(id)}/deactivate`,
      null,
      {
        context: skipErrorToast(),
      },
    );
  }

  /**
   * Reactivates a subject — PATCH /course-base/{id}/activate. It fails with a name conflict when
   * another active subject took its name or short name meanwhile.
   * @param id subject to reactivate
   */
  activate(id: string): Observable<void> {
    return this.http.patch<void, null>(
      `${COURSE_BASE_PATH}/${encodeURIComponent(id)}/activate`,
      null,
      {
        context: skipErrorToast(),
      },
    );
  }
}
