import { HttpContext, type HttpResourceRef } from '@angular/common/http';
import { Injectable, type ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import {
  type Observable,
  catchError,
  from,
  map,
  mergeMap,
  of,
  scan,
  startWith,
  switchMap,
} from 'rxjs';

import type { CohortParticipant, CohortParticipantPageResponse } from './cohort-participant.models';
import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import type {
  CourseAiDomains,
  CourseAiQuery,
  CourseAiRoster,
  CourseAiSummary,
} from './course-ai-consumption.models';

/** Limit fan-out after the first Courses page establishes the roster size. */
const ROSTER_CONCURRENCY = 4;
const ROSTER_PAGE_SIZE = 100;

interface RosterProgress {
  pages: ReadonlyMap<number, CohortParticipantPageResponse>;
  pendingPages: number;
  failedPages: readonly number[];
}

/** Cohort endpoints only: no global ADMIN routes or client-fabricated identity headers. */
@Injectable({ providedIn: 'root' })
export class CourseAiConsumptionService {
  private readonly http = inject(HttpGenericService);

  /** Reactive summary, paused while the cohort is unavailable. */
  summaryResource(
    query: () => CourseAiQuery | undefined,
  ): HttpResourceRef<CourseAiSummary | undefined> {
    return this.usageResource<CourseAiSummary>(query, '');
  }

  /** Domain aggregates share exactly the same filters as the summary. */
  domainsResource(
    query: () => CourseAiQuery | undefined,
  ): HttpResourceRef<CourseAiDomains | undefined> {
    return this.usageResource<CourseAiDomains>(query, '/domains');
  }

  /**
   * Courses and LLM do not expose a joined, paginated budget roster. Use rxResource for this
   * multi-request fallback: cancellation unsubscribes active reads and queued pages never start.
   * Emit valid pages progressively; an incomplete snapshot is consultable but cannot be written.
   */
  studentsRosterResource(
    cohortId: () => string | undefined,
  ): ResourceRef<CourseAiRoster | undefined> {
    return rxResource({
      params: cohortId,
      stream: ({ params: cohort }) =>
        this.rosterPage(cohort, 0).pipe(
          switchMap(first => {
            validateRosterPage(first, 0);
            const initial: RosterProgress = {
              pages: new Map([[0, first]]),
              pendingPages: Math.max(0, first.totalPages - 1),
              failedPages: [],
            };
            const remaining = Array.from({ length: initial.pendingPages }, (_, index) => index + 1);
            return from(remaining).pipe(
              mergeMap(
                page =>
                  this.rosterPage(cohort, page).pipe(
                    map(response => {
                      validateRosterPage(response, page, first);
                      return { page, response };
                    }),
                    catchError(() => of({ page, response: null })),
                  ),
                ROSTER_CONCURRENCY,
              ),
              scan(
                (progress, result): RosterProgress => ({
                  pages: result.response
                    ? new Map(progress.pages).set(result.page, result.response)
                    : progress.pages,
                  pendingPages: progress.pendingPages - 1,
                  failedPages: result.response
                    ? progress.failedPages
                    : [...progress.failedPages, result.page],
                }),
                initial,
              ),
              map(progress => rosterSnapshot(first, progress)),
              startWith(rosterSnapshot(first, initial)),
            );
          }),
        ),
    });
  }

  private rosterPage(cohort: string, page: number): Observable<CohortParticipantPageResponse> {
    return this.http.get<CohortParticipantPageResponse>(
      `/course/course-cohorts/${encodeURIComponent(cohort)}/participants`,
      { params: { page, size: ROSTER_PAGE_SIZE, role: 'STUDENT' }, context: quiet() },
    );
  }

  private usageResource<T>(
    query: () => CourseAiQuery | undefined,
    suffix: string,
  ): HttpResourceRef<T | undefined> {
    return this.http.resource<T>(() => {
      const current = query();
      if (!current?.cohortId) return undefined;
      const params: Record<string, string | boolean> = {
        from: current.from,
        to: current.to,
        include_non_ai: current.includeNonAi,
      };
      return {
        url: `${this.base(current.cohortId)}/ai-consumption${suffix}`,
        params,
        context: quiet(),
      };
    });
  }

  private base(cohortId: string): string {
    return `/llm/courses/${encodeURIComponent(cohortId)}`;
  }
}

function quiet(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}

/**
 * A pending invitation is a valid roster record without an account: Courses sends it with
 * `userId` null. Any other non-text `userId` is malformed.
 */
function isRosterRecord(student: CohortParticipant): boolean {
  const userId: unknown = student.userId;
  return userId === null || userId === undefined || typeof userId === 'string';
}

/** Only records with an account are students who can use AI or receive a budget. */
function hasAccount(student: CohortParticipant): boolean {
  const userId: unknown = student.userId;
  return typeof userId === 'string' && userId.trim() !== '';
}

/** Reject malformed pagination rather than issuing an unbounded or incorrectly scoped scan. */
function validateRosterPage(
  page: CohortParticipantPageResponse,
  index: number,
  first?: CohortParticipantPageResponse,
): void {
  if (
    !Array.isArray(page.content) ||
    page.content.some(student => !isRosterRecord(student)) ||
    page.page !== index ||
    !Number.isSafeInteger(page.totalPages) ||
    page.totalPages < 0 ||
    !Number.isSafeInteger(page.totalElements) ||
    page.totalElements < 0 ||
    page.totalPages > page.totalElements + 1 ||
    (page.totalPages === 0 && page.totalElements !== 0) ||
    (first && (page.totalPages !== first.totalPages || page.totalElements !== first.totalElements))
  ) {
    throw new Error('Invalid or changed cohort roster pagination');
  }
}

/** Preserve backend page order even when concurrent requests complete out of order. */
function rosterSnapshot(
  first: CohortParticipantPageResponse,
  progress: RosterProgress,
): CourseAiRoster {
  const collected = [...progress.pages.entries()]
    .sort(([left], [right]) => left - right)
    .flatMap(([, page]) => page.content);
  // Completeness counts every record received; pending invitations are not listed as students.
  const accounts = collected.filter(hasAccount);
  const students = [...new Map(accounts.map(student => [student.userId, student])).values()];
  return {
    students,
    expectedCount: first.totalElements,
    pendingPages: progress.pendingPages,
    failedPages: [...progress.failedPages].sort((left, right) => left - right),
    complete:
      progress.pendingPages === 0 &&
      progress.failedPages.length === 0 &&
      students.length === accounts.length &&
      collected.length === first.totalElements,
  };
}
