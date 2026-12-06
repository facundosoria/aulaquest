import { TrackingAttempt } from '../../data-access/submission-tracking.models';

import { PendingCorrection } from './manual-correction.models';

/**
 * Where the correction of a delivered attempt stands for the professor: the automatic grading (AI
 * or term coverage) is still running, or every open answer is ready to be graded by hand.
 */
export type CorrectionProgress = 'inProgress' | 'ready';

/** Engine statuses of a delivered attempt that still waits for its grade. */
const AWAITING_GRADE = new Set(['SUBMITTED', 'EVALUATING', 'PENDING_MANUAL']);

/**
 * Engine statuses of an attempt whose open answers may still be on their way to the correction
 * queue: until they land there, the attempt is being corrected.
 */
const DISPATCHING = new Set(['SUBMITTED', 'EVALUATING']);

/**
 * The open answers still waiting for a grade in one challenge, grouped by the student who wrote
 * them. Graded answers and answers of other challenges are left out.
 * @param queue the course queue, with or without the graded answers
 * @param challengeId the tracked challenge
 * @returns the waiting answers of each student
 */
export function waitingAnswersByStudent(
  queue: readonly PendingCorrection[],
  challengeId: string,
): ReadonlyMap<string, readonly PendingCorrection[]> {
  const byStudent = new Map<string, PendingCorrection[]>();
  for (const answer of queue) {
    if (answer.challengeId !== challengeId || !answer.studentId || answer.currentScore != null) {
      continue;
    }
    const answers = byStudent.get(answer.studentId) ?? [];
    answers.push(answer);
    byStudent.set(answer.studentId, answers);
  }
  return byStudent;
}

/**
 * The correction progress of one attempt.
 *
 * In progress while some open answer still waits for its suggestion (`REQUESTED`), or while the
 * engine reports it delivered and none of its answers reached the queue yet. Ready once every
 * waiting answer has its suggestion, or will be graded by hand without one. Null when the attempt
 * does not wait for a grade, or when the queue says nothing about it: the screen then keeps the
 * engine's own state.
 * @param attempt the attempt shown for the student, if any
 * @param answers the student's answers still waiting for a grade in this challenge
 * @returns the progress, or null
 */
export function correctionProgress(
  attempt: Pick<TrackingAttempt, 'status'> | null,
  answers: readonly PendingCorrection[],
): CorrectionProgress | null {
  if (!attempt || !AWAITING_GRADE.has(attempt.status)) return null;
  if (answers.some(answer => answer.suggestion?.status === 'REQUESTED')) return 'inProgress';
  if (answers.length) return 'ready';
  return DISPATCHING.has(attempt.status) ? 'inProgress' : null;
}
