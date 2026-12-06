import { CohortParticipant } from '../../../../courses/data-access/cohort-participant.models';
import { cohortParticipantName } from '../../../../courses/data-access/cohort-groups.models';

import { RetestBatch, RetestCandidate, phaseOf, progressOf } from './challenge-retest.models';

/** Name and legajo of a student, as the "Alumno" column shows them. */
export interface RetestStudent {
  readonly name: string;
  readonly studentNumber: string | null;
}

/** Which attempt of its student a row is and when it was submitted. */
export interface RetestAttempt {
  readonly ordinal: number | null;
  readonly total: number | null;
  readonly submittedAt: string | null;
  /** Whether the attempt counts for the grade; the backend decides it and may not send it. */
  readonly countsForGrade: boolean | null;
}

/** Trimmed text, or null when it is missing or blank. */
const nonBlank = (value: string | null | undefined): string | null => {
  const trimmed = value?.trim() ?? '';
  return trimmed.length > 0 ? trimmed : null;
};

/**
 * Names and legajos of the attempts of a challenge, resolved with the roster of their cohort.
 *
 * The retest answers student ids and the roster of the course is the existing read that knows their names, so
 * a student the roster does not include stays out of the map and the screen shows a neutral label instead of a
 * raw id.
 * @param candidates the submitted attempts of the challenge
 * @param participants every student of the cohorts of those attempts
 * @returns the label of each attempt, by attempt id
 */
export function studentDirectory(
  candidates: readonly RetestCandidate[],
  participants: readonly CohortParticipant[],
): ReadonlyMap<string, RetestStudent> {
  const byUserId = new Map(participants.map(participant => [participant.userId, participant]));
  const directory = new Map<string, RetestStudent>();
  for (const candidate of candidates) {
    const userId = nonBlank(candidate.studentId);
    if (userId === null) {
      continue;
    }
    const participant = byUserId.get(userId);
    if (participant === undefined) {
      continue;
    }
    directory.set(candidate.attemptId, {
      name: cohortParticipantName(participant),
      studentNumber: nonBlank(participant.studentNumber),
    });
  }
  return directory;
}

/**
 * Which attempt of its student each candidate is, with the total of submissions of that student.
 *
 * `attempt_ordinal` is optional in the contract: when the backend does not send it the ordinal stays null and
 * the screen degrades to showing only the submission date, if it has it.
 * @param candidates the submitted attempts of the challenge
 * @returns the attempt label of each candidate, by attempt id
 */
export function attemptDirectory(
  candidates: readonly RetestCandidate[],
): ReadonlyMap<string, RetestAttempt> {
  const totals = new Map<string, number>();
  for (const candidate of candidates) {
    const studentId = nonBlank(candidate.studentId);
    if (studentId !== null) {
      totals.set(studentId, (totals.get(studentId) ?? 0) + 1);
    }
  }
  const directory = new Map<string, RetestAttempt>();
  for (const candidate of candidates) {
    const studentId = nonBlank(candidate.studentId);
    const ordinal = candidate.attemptOrdinal ?? null;
    const counted = studentId === null ? null : (totals.get(studentId) ?? null);
    directory.set(candidate.attemptId, {
      ordinal,
      // The counted list is only a hint: never name more attempts than the ones the screen can see.
      total: ordinal !== null && counted !== null && counted >= ordinal ? counted : null,
      submittedAt: nonBlank(candidate.submittedAt),
      countsForGrade:
        candidate.countsForGrade === true
          ? true
          : candidate.countsForGrade === false
            ? false
            : null,
    });
  }
  return directory;
}

/**
 * The attempt of a batch item: the directory built from the candidates, or the optional fields the item carries
 * when the candidates are not loaded.
 * @param directory the attempt labels of the candidates, by attempt id
 * @param item the batch item
 * @returns the attempt label, with nulls where the backend sent nothing
 */
export function attemptOf(
  directory: ReadonlyMap<string, RetestAttempt>,
  item: {
    readonly attemptId: string;
    readonly attemptOrdinal?: number | null;
    readonly submittedAt?: string | null;
    readonly countsForGrade?: boolean | null;
  },
): RetestAttempt {
  return (
    directory.get(item.attemptId) ?? {
      ordinal: item.attemptOrdinal ?? null,
      total: null,
      submittedAt: nonBlank(item.submittedAt),
      countsForGrade:
        item.countsForGrade === true ? true : item.countsForGrade === false ? false : null,
    }
  );
}

/** What a notice outside the retest page says about an open batch, and how loud. */
export interface RetestBatchNotice {
  readonly batchId: string;
  readonly key: string;
  readonly params: Readonly<Record<string, number>>;
  readonly tone: 'info' | 'warning' | 'success';
}

/**
 * Turns an open batch into what a notice outside the retest page tells the professor: that it runs (and how far),
 * that the AI waits for an authorization or is scoring, or that the grades are ready to confirm.
 * @param batch the open batch, read with its summary
 * @returns the notice, or null when the batch is already confirmed
 */
export const batchNotice = (batch: RetestBatch): RetestBatchNotice | null => {
  const phase = phaseOf(batch);
  if (phase === 'CONFIRMED') {
    return null;
  }
  const { done, total } = progressOf(batch);
  const tone = phase === 'AWAITING_AI' ? 'warning' : phase === 'READY' ? 'success' : 'info';
  return {
    batchId: batch.batchId,
    key: 'challengeRetest.notice.batch.' + phase,
    params: { done, total },
    tone,
  };
};
