import type { AttemptCategory, GradeAttemptStatus } from './cohort-grades.models';

/**
 * Attempt statuses that can still be resumed, so the student continues the attempt instead of
 * starting a new one. `SUBMITTED` and `EVALUATING` are not resumable: they wait for a correction.
 */
const RUNNING_ATTEMPT_STATUSES: ReadonlySet<GradeAttemptStatus> = new Set([
  'PROVISIONING',
  'STARTED',
]);

/** Attempt statuses waiting for a correction: a new attempt must not be offered. */
const AWAITING_CORRECTION_STATUSES: ReadonlySet<GradeAttemptStatus> = new Set([
  'SUBMITTED',
  'EVALUATING',
  'PENDING_MANUAL',
]);

/** The part of an attempt the budget rules read. */
export interface AttemptHistoryEntry {
  readonly status: GradeAttemptStatus;
  /** Origin of the attempt: only NORMAL attempts spend the retry budget. */
  readonly category: AttemptCategory | null;
  /** Position in the NORMAL series; null for RECOVERY and LLM attempts, which are never numbered. */
  readonly attemptNumber: number | null;
}

/**
 * The part of a challenge gradebook cell the budget and correction rules read. Keeping it
 * structural lets any screen pass its own row without importing the whole gradebook contract.
 */
export interface AttemptBudgetInput {
  readonly attemptsUsed: number | null;
  readonly pendingCorrection: boolean | null;
  readonly attempts: readonly AttemptHistoryEntry[];
}

/**
 * Normal attempts the challenge series already spent. The explicit count from the Motor wins; a
 * legacy payload without it falls back to the attempt list, where RECOVERY and LLM attempts are
 * left out by their category (the same rule the gradebook uses to identify extras).
 * @param challenge gradebook cell, or null when the student never attempted the challenge
 * @returns normal attempts consumed
 */
export function attemptsUsedOf(challenge: AttemptBudgetInput | null): number {
  if (!challenge) return 0;
  if (challenge.attemptsUsed != null) return challenge.attemptsUsed;
  const extraAttempts = challenge.attempts.filter(
    attempt => attempt.category === 'RECOVERY' || attempt.category === 'LLM',
  ).length;
  return challenge.attempts.length - extraAttempts;
}

/**
 * Attempts still inside the Motor's `1 + retries` budget. Mirrors `ProgressRules.attemptsLeft`
 * on the Motor: the field it reports (`attempts_left`) is not read here, so a Motor that clamps,
 * renames or stops sending it cannot move the warning.
 * @param retries retries configured for the series, or null when it is unlimited
 * @param attemptsUsed normal attempts already consumed
 * @returns attempts left, or null when the series is unlimited
 */
export function attemptsLeftOf(retries: number | null, attemptsUsed: number): number | null {
  if (retries === null) return null;
  return Math.max(0, retries + 1 - attemptsUsed);
}

/**
 * Whether the hard `1 + retries` budget is spent. Only an exam keeps this limit once issue #449
 * is deployed: a normal attempt past the budget is admitted because it stakes a life.
 * @param retries retries configured for the series, or null when it is unlimited
 * @param attemptsUsed normal attempts already consumed
 * @returns true when no attempt is left inside the budget
 */
export function budgetSpentOf(retries: number | null, attemptsUsed: number): boolean {
  return retries !== null && attemptsUsed >= retries + 1;
}

/**
 * Whether the student has a delivery waiting for a correction. The gradebook flag wins, but the
 * attempt list is also read: a payload that says `false` while an attempt is `SUBMITTED` must
 * still block the next attempt.
 * @param challenge gradebook cell, or null when the student never attempted the challenge
 * @returns true when a correction is pending
 */
export function awaitingCorrectionOf(challenge: AttemptBudgetInput | null): boolean {
  if (challenge?.pendingCorrection === true) return true;
  return (
    challenge?.attempts.some(attempt => AWAITING_CORRECTION_STATUSES.has(attempt.status)) ?? false
  );
}

/**
 * Whether an attempt of the challenge is still running. A running attempt is resumed, never
 * counted as a correction that blocks the student.
 * @param challenge gradebook cell, or null when the student never attempted the challenge
 * @returns true when there is a resumable attempt
 */
export function runningAttemptOf(challenge: AttemptBudgetInput | null): boolean {
  return challenge?.attempts.some(attempt => RUNNING_ATTEMPT_STATUSES.has(attempt.status)) ?? false;
}

/**
 * Whether the pending correction blocks opening a new attempt. A resumable attempt wins: the
 * student continues it instead of waiting for a correction that belongs to an older delivery.
 * @param challenge gradebook cell, or null when the student never attempted the challenge
 * @returns true when the next attempt must wait
 */
export function correctionBlocksNewAttempt(challenge: AttemptBudgetInput | null): boolean {
  return awaitingCorrectionOf(challenge) && !runningAttemptOf(challenge);
}
