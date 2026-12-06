import { Injectable, inject } from '@angular/core';
import { EMPTY, Observable, expand, map, reduce } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { AttemptReviewFeedback } from './attempt-review.models';
import { MyAttemptsWirePage } from '../../data-access/my-attempts.models';
import { CourseProgressWirePage } from '../../practical-review/data-access/attempt-feedback.models';
import { toNumber } from '../../practical-review/data-access/attempt-feedback.rules';

import { pollEngineClosure } from './engine-closure';

import {
  AttemptResult,
  DraftSaved,
  SaveDraftRequest,
  StudentAnswer,
  StudentContent,
} from './student-attempt.models';

/** API path of the attempts the engine opens for the student (HU65). */
export const ATTEMPTS_PATH = '/theoretical-challenge/attempts';

/**
 * Builds the endpoint of one attempt resource.
 * @param attemptId the attempt the engine opened
 * @param resource  `student-view`, `draft`, `submit`, `result` or `review`
 * @returns the endpoint
 */
export const attemptEndpoint = (attemptId: string, resource: string): string =>
  `${ATTEMPTS_PATH}/${attemptId}/${resource}`;

/**
 * The student's side of an attempt (HU61, HU62): reading the questions,
 * autosaving the draft, submitting and reading the grade. Every call is
 * authorized by the attempt itself, which the engine opened for this student.
 */
@Injectable({ providedIn: 'root' })
export class StudentAttemptService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * The questions of the attempt, without correction keys.
   * @param attemptId the attempt
   * @returns the student view
   */
  view(attemptId: string): Observable<StudentContent> {
    return this.httpService.get<StudentContent>(attemptEndpoint(attemptId, 'student-view'), {
      context: skipErrorToast(),
    });
  }

  /**
   * The review of a submitted attempt (HU74). The review screen reads only the feedback of the
   * professor from it (HU121), and it still opens without it, so a failure here raises no toast.
   * @param attemptId the attempt
   * @returns the review as the back sends it
   */
  review(attemptId: string): Observable<AttemptReviewFeedback> {
    return this.httpService.get<AttemptReviewFeedback>(attemptEndpoint(attemptId, 'review'), {
      context: skipErrorToast(),
    });
  }

  /**
   * Replaces the whole draft with the current answers. The attempt page shows its own save error,
   * so the global toast stays quiet (it would also repeat on every autosave).
   * @param attemptId the attempt
   * @param answers   every answered question
   * @returns when it was saved
   */
  saveDraft(attemptId: string, answers: readonly StudentAnswer[]): Observable<DraftSaved> {
    return this.httpService.put<DraftSaved, SaveDraftRequest>(
      attemptEndpoint(attemptId, 'draft'),
      { answers: [...answers] },
      { context: skipErrorToast() },
    );
  }

  /**
   * Sends a bounded batch of facts observed while answering an attempt. A lost batch must not
   * interrupt the student, so its errors never raise the global toast.
   */
  sendTelemetry(attemptId: string, events: readonly unknown[]): Observable<{ accepted: number }> {
    return this.httpService.post<{ accepted: number }, { events: readonly unknown[] }>(
      attemptEndpoint(attemptId, 'telemetry'),
      { events },
      { context: skipErrorToast() },
    );
  }

  /**
   * Submits the attempt; submitting twice returns the same result. The attempt page shows its own
   * submit error, so the global toast stays quiet.
   * @param attemptId the attempt
   * @returns the submitted attempt, with its grade when it grades itself
   */
  submit(attemptId: string): Observable<AttemptResult> {
    return this.httpService.post<AttemptResult, Record<string, never>>(
      attemptEndpoint(attemptId, 'submit'),
      {},
      { context: skipErrorToast() },
    );
  }

  /**
   * Whether the attempt was already submitted, and its grade.
   * @param attemptId the attempt
   * @returns the attempt state
   */
  result(attemptId: string): Observable<AttemptResult> {
    return this.httpService.get<AttemptResult>(attemptEndpoint(attemptId, 'result'), {
      context: skipErrorToast(),
    });
  }

  /**
   * HU102: the results of the attempt while the engine closes it at time up, until it is closed
   * (see {@link pollEngineClosure}).
   * @param attemptId the attempt
   * @returns the results, the closing one last
   */
  awaitEngineClosure(attemptId: string): Observable<AttemptResult> {
    return pollEngineClosure(() => this.result(attemptId));
  }

  /**
   * The challenge an attempt belongs to, read from the engine's list of the student's own
   * theoretical attempts (newest first, so the attempt being answered is on the first page): its
   * title, the course it was taken in and the attempts of that challenge in that course, in order.
   * Neither our view nor the attempt carries them. Every page is read (up to
   * `MAX_OWN_ATTEMPT_PAGES`), so the older attempts of the challenge still get their arrows.
   * @param attemptId the attempt
   * @returns the challenge's attempts, or null when the engine does not list the attempt
   */
  challengeAttempts(attemptId: string): Observable<ChallengeAttempts | null> {
    const page = (index: number): Observable<MyAttemptsWirePage> =>
      this.httpService.get<MyAttemptsWirePage>(
        `/engine-challenge/attempts/me?page=${index}&size=${OWN_ATTEMPTS_PAGE}&type=THEORETICAL`,
        // Only the heading and the arrows of the result: a failure leaves them out, with no toast.
        { context: skipErrorToast() },
      );
    return page(0).pipe(
      expand(current =>
        current.page + 1 < current.totalPages && current.page + 1 < MAX_OWN_ATTEMPT_PAGES
          ? page(current.page + 1)
          : EMPTY,
      ),
      reduce((all: MyAttemptsWirePage['content'], current) => [...all, ...current.content], []),
      map(content => {
        const own = content.find(attempt => attempt.detail.attemptId === attemptId);
        if (!own) return null;
        const attempts = content
          .filter(
            attempt => attempt.challengeId === own.challengeId && attempt.courseId === own.courseId,
          )
          .map(attempt => ({
            attemptId: attempt.detail.attemptId,
            attemptNumber: attempt.detail.attemptNumber,
          }))
          .sort(
            (a, b) =>
              (a.attemptNumber ?? Number.MAX_SAFE_INTEGER) -
              (b.attemptNumber ?? Number.MAX_SAFE_INTEGER),
          );
        return {
          title: own.title,
          challengeId: own.challengeId,
          courseId: own.courseId,
          attempts,
        };
      }),
    );
  }

  /**
   * How many attempts the student used on a challenge of a course and how many are left, from the
   * engine's progress of the course.
   * @param courseId    the course
   * @param challengeId the challenge
   * @returns the counts, or null when the course's progress has no row for the challenge
   */
  challengeProgress(courseId: string, challengeId: string): Observable<ChallengeProgress | null> {
    const page = (index: number): Observable<CourseProgressWirePage> =>
      this.httpService.get<CourseProgressWirePage>(
        `/engine-challenge/courses/${encodeURIComponent(courseId)}/progress?page=${index}&size=${OWN_ATTEMPTS_PAGE}`,
        { context: skipErrorToast() },
      );
    return page(0).pipe(
      expand(current =>
        current.page + 1 < current.totalPages && current.page + 1 < MAX_PROGRESS_PAGES
          ? page(current.page + 1)
          : EMPTY,
      ),
      reduce((all: CourseProgressWirePage['content'], current) => [...all, ...current.content], []),
      map(rows => {
        const row = rows.find(item => item.challengeId === challengeId);
        return row
          ? { attemptsUsed: toNumber(row.attemptsUsed), attemptsLeft: toNumber(row.attemptsLeft) }
          : null;
      }),
    );
  }
}

/** The largest page of the engine's own attempts (`MAX_OWN_ATTEMPTS_PAGE_SIZE`). */
const OWN_ATTEMPTS_PAGE = 48;

/** Upper bound of the pages of the own theoretical attempts read for one challenge's arrows. */
const MAX_OWN_ATTEMPT_PAGES = 20;

/** Upper bound of the pages of the course's progress read while looking for one challenge. */
const MAX_PROGRESS_PAGES = 20;

/** One attempt of a challenge, enough to link to it and to number it. */
export interface ChallengeAttemptRef {
  attemptId: string;
  /** Position among the student's attempts; null when the engine does not number it. */
  attemptNumber: number | null;
}

/** The challenge an attempt belongs to and the attempts of the student in it. */
export interface ChallengeAttempts {
  /** The challenge's title; null when the engine lists none. */
  title: string | null;
  challengeId: string;
  courseId: string;
  /** The attempts of that challenge in that course, in attempt order. */
  attempts: readonly ChallengeAttemptRef[];
}

/** The attempts a student used on a challenge and the ones left; null when the engine does not say. */
export interface ChallengeProgress {
  attemptsUsed: number | null;
  attemptsLeft: number | null;
}
