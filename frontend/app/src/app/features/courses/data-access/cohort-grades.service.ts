import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable, ResourceRef } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import {
  EMPTY,
  Observable,
  catchError,
  expand,
  forkJoin,
  map,
  of,
  reduce,
  switchMap,
  throwError,
} from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ApiResponse } from '../../../core/models';
import { httpStatusOf } from '../../../core/models/problem-details.model';
import {
  COHORT_PARTICIPANTS_ENDPOINT,
  CohortParticipant,
  CohortParticipantPageResponse,
} from './cohort-participant.models';
import {
  AttemptHistoryQuery,
  AttemptHistoryResponse,
  CourseGradeBreakdown,
  CourseGradeMatrix,
  GRADEBOOK_BREAKDOWN_ENDPOINT,
  GRADEBOOK_MATRIX_ENDPOINT,
  GRADEBOOK_ROADMAP_ENDPOINT,
  GradeBreakdownContext,
  GradebookColumn,
  GradebookContext,
  GradebookPage,
  GradebookPagePagination,
  GradebookPageQuery,
  GradebookRoadmapDto,
  GradebookRow,
  GradebookSnapshot,
  GradebookStudent,
  OWN_ATTEMPT_HISTORY_ENDPOINT,
} from './cohort-grades.models';
import {
  gradebookColumns,
  gradebookRows,
  gradebookScope,
  gradebookStudents,
  gradedColumns,
  toGradebookStudents,
} from './cohort-grades.view';

/** Page size used to walk the whole cohort roster. */
const ROSTER_PAGE_SIZE = 100;

/** Motor's default (and maximum) roster page of the grades matrix without `student_ids`. */
const MATRIX_ROSTER_PAGE_SIZE = 200;

/** Scope of a grade read in the body of Motor's POST form (at most 200 ids per list). */
interface GradebookScopeBody {
  studentIds?: string[];
  challengeIds: string[];
  mandatoryChallengeIds?: string[];
}

interface CachedRoadmap {
  columns: GradebookColumn[];
  expiresAt: number;
}

const MAX_PAGE_CACHE_ENTRIES = 6;
const ROADMAP_TTL_MS = 60_000;

/**
 * Reads of the cohort gradebook. Motor computes the grades; this service only tells it which
 * challenges the cohort has (Roadmap) and joins the result with the roster (Courses).
 * Every read skips the global error toast: the gradebook page explains failures in place.
 */
@Injectable({ providedIn: 'root' })
export class CohortGradesService {
  private readonly http = inject(HttpGenericService);
  private readonly quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);
  private readonly roadmapCache = new Map<string, CachedRoadmap>();
  private readonly pageCache = new Map<string, GradebookPage>();

  /** Reads a cached page and marks it as the most recently used one. */
  private touchPageCache(key: string): GradebookPage | undefined {
    const page = this.pageCache.get(key);
    if (page) {
      this.pageCache.delete(key);
      this.pageCache.set(key, page);
    }
    return page;
  }

  private setPageCache(key: string, page: GradebookPage): void {
    if (this.pageCache.has(key)) {
      this.pageCache.delete(key);
    } else if (this.pageCache.size >= MAX_PAGE_CACHE_ENTRIES) {
      const oldestKey = this.pageCache.keys().next().value;
      if (oldestKey !== undefined) {
        this.pageCache.delete(oldestKey);
      }
    }
    this.pageCache.set(key, page);
  }

  /** Gradebook of the cohort; reloads when the context changes. */
  gradebook(
    context: () => GradebookContext | undefined,
  ): ResourceRef<GradebookSnapshot | undefined> {
    return rxResource({
      params: () => ({ context: context() }),
      stream: ({ params }) => (params.context ? this.loadGradebook(params.context) : of(undefined)),
    });
  }

  /** Gradebook page of the cohort; reloads when the query changes. */
  gradebookPage(
    query: () => GradebookPageQuery | undefined,
  ): ResourceRef<GradebookPage | undefined> {
    return rxResource({
      params: () => ({ query: query() }),
      stream: ({ params }) => (params.query ? this.loadGradebookPage(params.query) : of(undefined)),
    });
  }

  /**
   * One page of the cohort roster, filtered and sorted by Courses. Query parameters travel
   * in exact snake_case because the interceptor only rewrites request bodies; empty and null
   * filters are omitted. Fails quietly: the gradebook explains errors in place.
   */
  rosterPage(query: GradebookPageQuery): Observable<CohortParticipantPageResponse> {
    if (!query.cohortId) {
      return throwError(() => new Error('cohortId is required for rosterPage'));
    }
    const endpoint = COHORT_PARTICIPANTS_ENDPOINT.replace(
      '{cohortId}',
      encodeURIComponent(query.cohortId),
    );
    const params: Record<string, string | number> = {
      page: query.page,
      size: query.size,
      role: 'STUDENT',
      status: 'VALIDATED',
    };
    const search = query.search?.trim();
    if (search) {
      params['search'] = search;
    }
    const groupId = query.groupId?.trim();
    if (groupId) {
      params['group_id'] = groupId;
    }
    const focusUserId = query.focusUserId?.trim();
    if (focusUserId) {
      params['focus_user_id'] = focusUserId;
    }

    return this.http
      .get<CohortParticipantPageResponse>(endpoint, {
        params,
        context: this.quiet(),
      })
      .pipe(
        map(result => {
          const isFocus = Boolean(focusUserId);
          if (
            (!isFocus && result.page !== query.page) ||
            !Number.isInteger(result.totalPages) ||
            result.totalPages < 0 ||
            !Array.isArray(result.content) ||
            (result.content.length === 0 && result.page + 1 < result.totalPages)
          ) {
            throw new Error('Invalid pagination from ' + endpoint);
          }
          return result;
        }),
      );
  }

  /**
   * Loads one page of the gradebook: roadmap columns (cached per cohort) and roster in parallel,
   * then Motor's grades matrix for the students on that page. Empty page skips Motor.
   */
  loadGradebookPage(query: GradebookPageQuery): Observable<GradebookPage> {
    if (!query.cohortId) {
      return of({
        columns: [],
        students: [],
        matrix: null,
        pagination: { page: 0, size: query.size, totalElements: 0, totalPages: 0 },
      });
    }

    const key = this.gradebookCacheKey(query);
    const cachedPage = query.focusUserId ? undefined : this.touchPageCache(key);
    if (cachedPage) {
      return of(cachedPage);
    }

    return forkJoin({
      columns: this.pagedRoadmapColumns(query.cohortId),
      roster: this.rosterPage(query),
    }).pipe(
      switchMap(({ columns, roster }) => {
        const students = toGradebookStudents(roster.content);
        const pagination: GradebookPagePagination = {
          page: roster.page,
          size: roster.size,
          totalElements: roster.totalElements,
          totalPages: roster.totalPages,
        };
        const focus = roster.focus;

        if (students.length === 0) {
          const pageResult: GradebookPage = {
            columns,
            students: [],
            matrix: null,
            pagination,
            ...(focus ? { focus } : {}),
          };
          if (!query.focusUserId) {
            this.setPageCache(key, pageResult);
          } else {
            const plainKey = this.gradebookCacheKey({
              ...query,
              page: roster.page,
              focusUserId: undefined,
            });
            this.setPageCache(plainKey, pageResult);
          }
          return of(pageResult);
        }

        return this.matrix(
          query.cohortId!,
          columns,
          students.map(s => s.userId),
        ).pipe(
          map(matrix => {
            const pageResult: GradebookPage = {
              columns: gradedColumns(columns, matrix),
              students,
              matrix,
              pagination,
              ...(focus ? { focus } : {}),
            };
            if (!query.focusUserId) {
              this.setPageCache(key, pageResult);
            } else {
              const plainKey = this.gradebookCacheKey({
                ...query,
                page: roster.page,
                focusUserId: undefined,
              });
              this.setPageCache(plainKey, pageResult);
            }
            return pageResult;
          }),
        );
      }),
    );
  }

  /**
   * Prefetches the next page in the background and stores it in cache.
   * Silent on failure.
   */
  prefetchGradebookPage(query: GradebookPageQuery): Observable<GradebookPage | null> {
    const cachedPage = this.touchPageCache(this.gradebookCacheKey(query));
    if (cachedPage) {
      return of(cachedPage);
    }
    return this.loadGradebookPage(query).pipe(
      catchError(() => of(null)), // error-toast-exempt: prefetch failures are silent and non-blocking
    );
  }

  /** Forgets the pages read so far: a filter, an annulment or a retry needs fresh grades. */
  clearGradebookCache(): void {
    this.pageCache.clear();
  }

  /**
   * Forgets the pages and the roadmap columns. Entering or leaving the screen starts from fresh
   * reads, while a search or a group change keeps the roadmap, which does not depend on them.
   */
  resetGradebookCaches(): void {
    this.pageCache.clear();
    this.roadmapCache.clear();
  }

  /**
   * Reads one batch of the cohort gradebook for the CSV export: roster page + matrix for it,
   * returning rows so the caller can loop it.
   */
  loadGradebookBatch(
    query: GradebookPageQuery,
    columns: GradebookColumn[],
  ): Observable<{
    rows: GradebookRow[];
    page: number;
    size: number;
    totalPages: number;
    totalElements: number;
  }> {
    return this.rosterPage(query).pipe(
      switchMap(roster => {
        const students = toGradebookStudents(roster.content);
        if (students.length === 0) {
          return of({
            rows: [],
            page: roster.page,
            size: roster.size,
            totalPages: roster.totalPages,
            totalElements: roster.totalElements,
          });
        }
        return this.matrix(
          query.cohortId!,
          columns,
          students.map(s => s.userId),
        ).pipe(
          map(matrix => ({
            rows: gradebookRows(students, columns, matrix),
            page: roster.page,
            size: roster.size,
            totalPages: roster.totalPages,
            totalElements: roster.totalElements,
          })),
        );
      }),
    );
  }

  private gradebookCacheKey(query: GradebookPageQuery): string {
    return [
      query.cohortId ?? '',
      query.page,
      query.size,
      query.search?.trim() ?? '',
      query.groupId ?? '',
      query.focusUserId ?? '',
    ].join('|');
  }

  /** Grade breakdown of one student; reloads when the context changes. */
  breakdown(
    context: () => GradeBreakdownContext | undefined,
  ): ResourceRef<CourseGradeBreakdown | undefined> {
    return rxResource({
      params: () => ({ context: context() }),
      stream: ({ params }) => (params.context ? this.loadBreakdown(params.context) : of(undefined)),
    });
  }

  /**
   * Grade breakdown of one student for the staff view. Motor needs the challenges of the course, so
   * Roadmap is asked first; a cohort without a roadmap has nothing to grade and Motor is not asked,
   * the same rule as the gradebook matrix.
   *
   * @param ref cohort and student; `undefined` keeps the resource idle.
   */
  studentBreakdown(
    ref: () => { cohortId: string; studentId: string } | undefined,
  ): ResourceRef<CourseGradeBreakdown | undefined> {
    return rxResource({
      params: () => ({ ref: ref() }),
      stream: ({ params }) => {
        const target = params.ref;
        if (!target) {
          return of(undefined);
        }
        return this.roadmapColumns(target.cohortId).pipe(
          switchMap(columns =>
            columns.length ? this.loadBreakdown({ ...target, columns }) : of(undefined),
          ),
        );
      },
    });
  }

  /** Own course history; Motor resolves the student from the authenticated session. */
  ownBreakdown(
    cohortId: () => string | undefined,
  ): HttpResourceRef<CourseGradeBreakdown | undefined> {
    return this.http.resource<CourseGradeBreakdown>(() => {
      const id = cohortId();
      return id
        ? {
            url: `/engine-challenge/courses/${encodeURIComponent(id)}/students/me/grade/breakdown`,
            context: this.quiet(),
          }
        : undefined;
    });
  }

  /**
   * One page of the own attempt history ("Mis intentos"), filtered and sorted by Motor. Refetches
   * whenever a signal read by `query` changes. Query keys travel in snake_case because the case
   * converter only rewrites bodies; empty search and undefined filters are not sent. The page shows
   * `error()` itself, so the request is quiet.
   */
  ownAttemptHistory(
    query: () => AttemptHistoryQuery | undefined,
  ): HttpResourceRef<AttemptHistoryResponse | undefined> {
    return this.http.resource<AttemptHistoryResponse>(() => {
      const current = query();
      if (!current?.courseId) {
        return undefined;
      }
      const params: Record<string, string | number> = {
        page: current.page,
        page_size: current.pageSize,
      };
      const search = current.search?.trim();
      if (search) {
        params['search'] = search;
      }
      if (current.state) {
        params['state'] = current.state;
      }
      if (current.type) {
        params['type'] = current.type;
      }
      if (current.challengeId) {
        params['challenge_id'] = current.challengeId;
      }
      return {
        url: OWN_ATTEMPT_HISTORY_ENDPOINT.replace(
          '{cohortId}',
          encodeURIComponent(current.courseId),
        ),
        params,
        context: this.quiet(),
      };
    });
  }

  /**
   * Roadmap and roster in parallel, then the whole cohort matrix, page by page. The matrix is
   * never narrowed to a group: obligatoriness is course-wide and the group filter is local.
   */
  loadGradebook(context: GradebookContext): Observable<GradebookSnapshot> {
    return forkJoin({
      columns: this.roadmapColumns(context.cohortId),
      students: this.students(context.cohortId),
    }).pipe(
      switchMap(({ columns, students }) =>
        this.wholeCohortMatrix(context.cohortId, columns).pipe(
          map(matrix => ({
            columns: gradedColumns(columns, matrix),
            students,
            matrix,
          })),
        ),
      ),
    );
  }

  loadBreakdown(context: GradeBreakdownContext): Observable<CourseGradeBreakdown> {
    const endpoint = GRADEBOOK_BREAKDOWN_ENDPOINT.replace(
      '{cohortId}',
      encodeURIComponent(context.cohortId),
    ).replace('{studentId}', encodeURIComponent(context.studentId));
    return this.http.post<CourseGradeBreakdown>(endpoint, this.scopeBody(context.columns), {
      context: this.quiet(),
    });
  }

  /**
   * The theoretical challenges of a course, in roadmap order: the list to switch between them.
   * A failure reaches the caller, so the page can say the list did not load.
   */
  theoreticalChallenges(cohortId: string): Observable<GradebookColumn[]> {
    return this.roadmapColumns(cohortId).pipe(
      map(columns => columns.filter(column => column.contentType === 'THEORETICAL')),
    );
  }

  /** A cohort without a roadmap answers 404: it simply has no challenge columns yet. Uncached for legacy callers. */
  private roadmapColumns(cohortId: string): Observable<GradebookColumn[]> {
    const endpoint = GRADEBOOK_ROADMAP_ENDPOINT.replace('{cohortId}', encodeURIComponent(cohortId));
    return this.http
      .get<ApiResponse<GradebookRoadmapDto>>(endpoint, { context: this.quiet() })
      .pipe(
        map(response => gradebookColumns(response.data)),
        catchError((error: unknown) =>
          httpStatusOf(error) === 404 ? of([]) : throwError(() => error),
        ),
      );
  }

  /**
   * Cached roadmap columns for the paged gradebook only (TTL 60 s, 404 is never cached).
   * Cleared by resetGradebookCaches().
   */
  pagedRoadmapColumns(cohortId: string): Observable<GradebookColumn[]> {
    const cached = this.roadmapCache.get(cohortId);
    if (cached && cached.expiresAt > Date.now()) {
      return of(cached.columns);
    }
    const endpoint = GRADEBOOK_ROADMAP_ENDPOINT.replace('{cohortId}', encodeURIComponent(cohortId));
    return this.http
      .get<ApiResponse<GradebookRoadmapDto>>(endpoint, { context: this.quiet() })
      .pipe(
        map(response => {
          const columns = gradebookColumns(response.data);
          this.roadmapCache.set(cohortId, {
            columns,
            expiresAt: Date.now() + ROADMAP_TTL_MS,
          });
          return columns;
        }),
        catchError((error: unknown) =>
          httpStatusOf(error) === 404 ? of([]) : throwError(() => error),
        ),
      );
  }

  /**
   * Without `student_ids` Motor answers one roster page of `MATRIX_ROSTER_PAGE_SIZE` students and
   * reports the whole roster in `totalElements`; the next pages are asked until it is covered.
   * A Motor that answers the whole roster at once sends no `totalElements`: one request.
   */
  private wholeCohortMatrix(
    cohortId: string,
    columns: GradebookColumn[],
  ): Observable<CourseGradeMatrix | null> {
    const read = (page: number): Observable<{ page: number; matrix: CourseGradeMatrix | null }> =>
      this.matrix(cohortId, columns, undefined, page).pipe(map(matrix => ({ page, matrix })));
    return read(0).pipe(
      expand(({ page, matrix }) =>
        matrix?.totalElements != null &&
        matrix.rows.length > 0 &&
        (page + 1) * MATRIX_ROSTER_PAGE_SIZE < matrix.totalElements
          ? read(page + 1)
          : EMPTY,
      ),
      reduce<{ page: number; matrix: CourseGradeMatrix | null }, CourseGradeMatrix | null>(
        (all, { matrix }) =>
          all && matrix ? { ...all, rows: [...all.rows, ...matrix.rows] } : (all ?? matrix),
        null,
      ),
    );
  }

  /** Without challenges there is nothing to grade, so Motor is not asked. */
  private matrix(
    cohortId: string,
    columns: GradebookColumn[],
    studentIds?: string[],
    page = 0,
  ): Observable<CourseGradeMatrix | null> {
    if (!columns.length) {
      return of(null);
    }
    if (studentIds?.length === 0) {
      return of(null);
    }
    const endpoint = GRADEBOOK_MATRIX_ENDPOINT.replace('{cohortId}', encodeURIComponent(cohortId));
    return this.http.post<CourseGradeMatrix>(endpoint, this.scopeBody(columns, studentIds), {
      // The first page keeps Motor's defaults, so the request is the same as before paging.
      ...(page > 0 ? { params: { page } } : {}),
      context: this.quiet(),
    });
  }

  /**
   * The scope travels in the body of Motor's read-only POST form. In the query string every challenge
   * adds an id (twice when it is mandatory), so a course with a few dozen challenges built a URL the
   * Gateway rejects with 414. The case converter turns the keys into snake_case.
   */
  private scopeBody(columns: GradebookColumn[], studentIds?: string[]): GradebookScopeBody {
    const scope = gradebookScope(columns);
    const body: GradebookScopeBody = {
      challengeIds: scope.challengeIds,
    };
    if (studentIds?.length) {
      body.studentIds = studentIds;
    }
    if (scope.mandatoryChallengeIds.length > 0) {
      body.mandatoryChallengeIds = scope.mandatoryChallengeIds;
    }
    return body;
  }

  private students(cohortId: string): Observable<GradebookStudent[]> {
    const endpoint = COHORT_PARTICIPANTS_ENDPOINT.replace(
      '{cohortId}',
      encodeURIComponent(cohortId),
    );
    const page = (index: number): Observable<CohortParticipantPageResponse> =>
      this.http
        .get<CohortParticipantPageResponse>(endpoint, {
          params: { role: 'STUDENT', page: index, size: ROSTER_PAGE_SIZE },
          context: this.quiet(),
        })
        .pipe(
          map(result => {
            if (
              result.page !== index ||
              !Number.isInteger(result.totalPages) ||
              result.totalPages < 0 ||
              !Array.isArray(result.content) ||
              (result.content.length === 0 && index + 1 < result.totalPages)
            ) {
              throw new Error('Invalid pagination from ' + endpoint);
            }
            return result;
          }),
        );
    return page(0).pipe(
      expand(result => (result.page + 1 < result.totalPages ? page(result.page + 1) : EMPTY), 1),
      reduce((all: CohortParticipant[], result) => all.concat(result.content), []),
      map(gradebookStudents),
    );
  }
}
