import { HttpErrorResponse } from '@angular/common/http';

import { ApiError } from '../../../../core/models/problem-details.model';
import { PresentationMode } from './content-catalog.models';
import { GradeScale } from './grade-scale';

/**
 * One question of the student's attempt, without its correction key
 * (`StudentContentResponse.Question`). `type` stays a plain string: the
 * backend may know types this front cannot answer yet (e.g. `CLOZE`).
 */
export interface StudentQuestion {
  itemVersionId: number;
  statement: string;
  type: string;
  points: number;
  payload: unknown;
}

/** One saved answer: the question version and the student's free JSON response. */
export interface StudentAnswer {
  itemVersionId: number;
  response: unknown;
}

/** The last saved draft of the attempt. */
export interface StudentDraft {
  answers: StudentAnswer[];
  savedAt: string;
}

/**
 * What `GET /attempts/{attemptId}/student-view` returns (`StudentContentResponse`):
 * the questions in this student's own order, plus the draft if there is one.
 */
export interface StudentContent {
  contentId: string;
  /** The challenge the attempt belongs to, to ask roadmap for its world. Missing from an older backend. */
  challengeId?: string | null;
  questions: StudentQuestion[];
  draft: StudentDraft | null;
  /** HU74: how to show the attempt. Missing from an older backend, which means `CLASSIC`. */
  presentationMode?: PresentationMode;
  /** HU74: `FORWARD_ONLY` means each answer is fixed once passed; absent means `FREE`. */
  navigation?: 'FREE' | 'FORWARD_ONLY';
  /** HU74: the shape of the arcade level; absent means `WALKWAY`. */
  levelKind?: 'WALKWAY' | 'TOWER';
  /** HU71: the scale points and grades show in; absent means 100 (`gradeScaleOf`). */
  gradeScale?: GradeScale;
  /**
   * When the attempt closes (ISO-8601 UTC), the deadline the engine sent on opening (HU102).
   * Absent or null means no limit.
   */
  closesAt?: string | null;
  /** The backend's clock when it built this view, so the countdown does not trust the computer's. */
  serverTime?: string;
  /** HU102: what the engine does when the time is up; absent or null when it did not say. */
  onTimeLimit?: 'SUBMIT' | 'MARK_LATE' | 'CLOSE' | null;
}

/**
 * The `code` of the backend's 409 when the attempt's deadline already passed (HU102). Past it the
 * draft is not written any more, and what was saved before it is what counts.
 */
export const DEADLINE_PASSED_CODE = 'THEORY_ATTEMPT_DEADLINE_PASSED';

/**
 * Whether a failed call was rejected because the attempt's deadline passed. In the app the
 * `authInterceptor` turns the backend's problem+json into an `ApiError`, so the 409 arrives that
 * way; a raw `HttpErrorResponse` is still read for a call that skips the interceptor.
 * @param error the failed call
 * @returns true for the backend's deadline 409
 */
export function isDeadlinePassed(error: unknown): boolean {
  if (error instanceof ApiError) {
    return error.problem.status === 409 && error.problem.code === DEADLINE_PASSED_CODE;
  }
  if (!(error instanceof HttpErrorResponse) || error.status !== 409) return false;
  const body: unknown = error.error;
  return (
    typeof body === 'object' &&
    body !== null &&
    (body as { code?: unknown }).code === DEADLINE_PASSED_CODE
  );
}

/** Body of `PUT /attempts/{attemptId}/draft` (`SaveDraftRequest`). */
export interface SaveDraftRequest {
  answers: StudentAnswer[];
}

/** What a draft save returns (`DraftSavedResponse`). */
export interface DraftSaved {
  savedAt: string;
}

/**
 * Where the attempt stands for the student (`AttemptResultStatus`, HU62),
 * resolved by the backend:
 * - `OPEN`: the student can still answer.
 * - `DEADLINE_PASSED`: the deadline passed but the attempt was not submitted;
 *   it can still be submitted, freezing what was saved before the deadline.
 * - `UNDER_REVIEW`: submitted, with questions a professor grades by hand.
 * - `GRADED`: graded, with the grade and the detail per question.
 * - `NO_ANSWERS`: submitted without any answer, so there is nothing to grade.
 * - `CORRECTION_EXPIRED` (HU82): the professor did not grade it in time and the
 *   engine closed the attempt without a grade.
 * - `CLOSED_BY_ENGINE` (HU102): the time ran out with `onTimeLimit` CLOSE and the engine
 *   closed the attempt without a submission. There is no grade and no submission.
 * - `LATE_REJECTED` (HU102): the student submitted late and the engine rejected it.
 */
export type AttemptResultStatus =
  | 'OPEN'
  | 'DEADLINE_PASSED'
  | 'UNDER_REVIEW'
  | 'GRADED'
  | 'NO_ANSWERS'
  | 'CORRECTION_EXPIRED'
  | 'CLOSED_BY_ENGINE'
  | 'LATE_REJECTED';

/**
 * HU102: whether the engine itself closes the attempt when the time is up, so the page must not
 * submit at zero (the backend would reject it): SUBMIT hands in what was saved, CLOSE closes it
 * without a submission. MARK_LATE, or no action at all, leaves the submission to the student.
 * @param onTimeLimit what the engine does when the time is up
 * @returns true for SUBMIT and CLOSE
 */
export function engineClosesAtTimeUp(onTimeLimit: StudentContent['onTimeLimit']): boolean {
  return onTimeLimit === 'SUBMIT' || onTimeLimit === 'CLOSE';
}

/**
 * What the student got in one graded question (`AttemptResultItem`). It
 * matches the student view by `itemVersionId`. `pointsObtained` goes from
 * `-pointsPossible` (penalized) to `pointsPossible`.
 */
export interface AttemptResultItem {
  itemVersionId: number;
  pointsObtained: number | null;
  pointsPossible: number;
}

/**
 * The state of the student's attempt (`AttemptResultResponse`), from
 * `POST /submit` or `GET /result`. There is no pass/fail: the engine owns the
 * threshold, this service only grades. `UNDER_REVIEW` includes partial item
 * scores, with null points for questions awaiting a teacher and no final grade.
 */
export interface AttemptResult {
  attemptId: string;
  status: AttemptResultStatus;
  submitted: boolean;
  correction: 'IMMEDIATE' | 'DEFERRED' | null;
  grade: number | null;
  submittedAt: string | null;
  items: AttemptResultItem[];
  /** HU71: the scale points and grades show in; absent means 100 (`gradeScaleOf`). */
  gradeScale?: GradeScale;
  /** True when a professor set the grade by hand (`manually_adjusted`); the breakdown stays as it was. */
  manuallyAdjusted: boolean;
}
