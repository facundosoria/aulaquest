import { HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable, map, of, switchMap } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { skipErrorToast } from '../../../core/interceptors/auth.interceptor';
import { MiniProfileService } from '../../../core/services/mini-profile.service';
import { CourseAttemptItem } from '../../challenges/data-access/submission-tracking.models';
import { CohortGradesService } from './cohort-grades.service';
import { toGradebookStudents } from './cohort-grades.view';

/** Attempt statuses that wait for a professor: delivered and not yet graded. */
const AWAITING_CORRECTION = ['SUBMITTED', 'EVALUATING', 'PENDING_MANUAL'] as const;

/** Header with the total of a Motor course attempt list. */
const TOTAL_COUNT_HEADER = 'X-Total-Count';

/** Most students a search may match before the professor is asked to refine it. */
export const STUDENT_SEARCH_LIMIT = 100;

/** Shortest text that is looked up among the students: fewer characters match too many people. */
export const MIN_STUDENT_SEARCH_LENGTH = 3;

/** Motor's queue of a cohort: every attempt of every challenge, filtered by status on the server. */
const courseQueueEndpoint = (cohortId: string): string =>
  `/engine-challenge/courses/${encodeURIComponent(cohortId)}/attempts`;

/** A challenge of the course whose attempts may be waiting. */
export interface PendingChallengeRef {
  challengeId: string;
  title: string;
  contentType: string | null;
}

/** What is needed to name the attempts of the queue: the course's challenges and the names known. */
export interface PendingScope {
  cohortId: string;
  challenges: readonly PendingChallengeRef[];
  /** Student id to the name shown, for the students already known; the rest are looked up by id. */
  students: ReadonlyMap<string, string>;
}

/** One delivered attempt waiting for its correction. */
export interface PendingCorrection {
  attemptId: string;
  challengeId: string;
  challengeTitle: string;
  contentType: string | null;
  studentId: string;
  studentName: string;
  attemptNumber: number | null;
  submittedAt: string | null;
}

/** Delivery order of the queue: the oldest first, or the newest first. */
export type PendingQueueSort = 'submitted_at_asc' | 'submitted_at_desc';

/** One page of the queue as the server filters and sorts it. */
export interface PendingQueueQuery {
  cohortId: string;
  /** Zero-based page. */
  page: number;
  size: number;
  sort: PendingQueueSort;
  challengeIds: readonly string[];
  studentIds: readonly string[];
  /** Keeps the attempts that match the students OR the challenges, instead of both. */
  matchAny: boolean;
}

export interface PendingQueuePage {
  items: PendingCorrection[];
  /** Attempts waiting in the whole queue under the same filters. */
  total: number;
}

/** The students a search text matched, or that it matched too many to list. */
export interface StudentSearchResult {
  students: ReadonlyMap<string, string>;
  tooBroad: boolean;
}

/** Router commands of the screen where this attempt is corrected. */
export function pendingReviewCommands(item: PendingCorrection): string[] {
  return item.contentType === 'THEORETICAL'
    ? ['/challenges/theoretical/teacher/attempts', item.attemptId]
    : ['/challenges/practical/attempts', item.attemptId, 'review'];
}

/**
 * The attempts of the course that wait for a correction, across challenges, from Motor's cohort
 * queue: the server filters, sorts and pages the list, so only the page on screen is read.
 * The reads are quiet: the page and the bar tell a failure themselves.
 */
@Injectable({ providedIn: 'root' })
export class PendingCorrectionsService {
  private readonly http = inject(HttpGenericService);
  private readonly names = inject(MiniProfileService);
  private readonly grades = inject(CohortGradesService);

  /**
   * One page of the queue. Challenge titles come from the scope; a student without a known name
   * is named through the accounts directory.
   *
   * @param query the page, its sort and its filters
   * @param scope the challenges and the names known
   * @returns the attempts of the page and the total of the queue
   */
  page(query: PendingQueueQuery, scope: PendingScope): Observable<PendingQueuePage> {
    if (!scope.challenges.length) {
      return of({ items: [], total: 0 });
    }
    const challenges = new Map(scope.challenges.map(ref => [ref.challengeId, ref]));
    return this.read(query).pipe(
      switchMap(({ attempts, total }) => {
        const missing = attempts
          .map(attempt => attempt.studentId)
          .filter(id => !scope.students.has(id));
        const named: Observable<ReadonlyMap<string, string>> = missing.length
          ? this.names.names(missing)
          : of(new Map<string, string>());
        return named.pipe(
          map(found => ({
            total,
            items: attempts.map(attempt =>
              this.toCorrection(
                attempt,
                challenges.get(attempt.challengeId ?? ''),
                scope.students.get(attempt.studentId) ?? found.get(attempt.studentId) ?? '',
              ),
            ),
          })),
        );
      }),
    );
  }

  /** How many attempts wait for a correction in the course: the total of a page of one row. */
  count(cohortId: string): Observable<number> {
    return this.read({
      cohortId,
      page: 0,
      size: 1,
      sort: 'submitted_at_asc',
      challengeIds: [],
      studentIds: [],
      matchAny: false,
    }).pipe(map(({ total }) => total));
  }

  /**
   * The students of the course whose name matches the text, at most {@link STUDENT_SEARCH_LIMIT}.
   * When more match, `tooBroad` is set and the caller asks the professor to refine the search.
   */
  searchStudents(cohortId: string, term: string): Observable<StudentSearchResult> {
    return this.grades
      .rosterPage({ cohortId, page: 0, size: STUDENT_SEARCH_LIMIT, search: term })
      .pipe(
        map(roster => ({
          tooBroad: roster.totalElements > STUDENT_SEARCH_LIMIT,
          students: new Map(toGradebookStudents(roster.content).map(s => [s.userId, s.fullName])),
        })),
      );
  }

  private read(
    query: PendingQueueQuery,
  ): Observable<{ attempts: readonly CourseAttemptItem[]; total: number }> {
    const params: Record<string, string | number> = {
      status: AWAITING_CORRECTION.join(','),
      page: query.page,
      size: query.size,
      sort: query.sort,
    };
    if (query.challengeIds.length) params['challenge_ids'] = query.challengeIds.join(',');
    if (query.studentIds.length) params['student_ids'] = query.studentIds.join(',');
    if (query.matchAny) params['match'] = 'any';
    return this.http
      .getResponse<CourseAttemptItem[]>(courseQueueEndpoint(query.cohortId), {
        params,
        context: skipErrorToast(),
      })
      .pipe(
        map(response => {
          const attempts = response.body ?? [];
          return { attempts, total: totalOf(response.headers, attempts.length) };
        }),
      );
  }

  private toCorrection(
    attempt: CourseAttemptItem,
    challenge: PendingChallengeRef | undefined,
    studentName: string,
  ): PendingCorrection {
    return {
      attemptId: attempt.attemptId,
      challengeId: attempt.challengeId ?? challenge?.challengeId ?? '',
      challengeTitle: challenge?.title ?? '',
      contentType: challenge?.contentType ?? null,
      studentId: attempt.studentId,
      studentName,
      attemptNumber: attempt.attemptNumber ?? null,
      submittedAt: attempt.submittedAt ?? null,
    };
  }
}

/** The total of the list; without a usable header the page read is all there is to trust. */
function totalOf(headers: HttpHeaders, fallback: number): number {
  const raw = headers.get(TOTAL_COUNT_HEADER);
  const total = raw === null ? Number.NaN : Number(raw);
  return Number.isInteger(total) && total >= 0 ? total : fallback;
}
