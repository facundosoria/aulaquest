/**
 * Attempt figures of one cohort for the practical challenges
 * (`GET /practical-challenge/courses/{courseId}/attempts/summary`, tpi-practical-challenge#293), as
 * the screen reads them once the case interceptor turned the snake_case body into camelCase. The
 * service answers the DTO itself, without an envelope, and only with counts and statistics: no
 * student identity, code or tutor content. A `null` is a number it could not give, never a zero.
 */

/** `NO_DATA` means the course has no attempts yet, not an error. */
export type CohortPracticalSummaryStatus = 'AVAILABLE' | 'NO_DATA';

export interface CohortPracticalAttempts {
  total: number | null;
  submitted: number | null;
  inProgress: number | null;
  /** Submitted after the deadline Motor recorded on the attempt. */
  late: number | null;
  /** Submitted and still waiting for a grade. */
  pendingReview: number | null;
}

/** Minutes between opening and submitting an attempt; `null` without submissions. */
export interface CohortPracticalTimeToSubmit {
  average: number | null;
  median: number | null;
}

/** Tutor usage counted by interaction, never by content. */
export interface CohortPracticalTutor {
  studentsUsing: number | null;
  interactionsTotal: number | null;
  averagePerAttempt: number | null;
}

export interface CohortPracticalChallenge {
  challengeId: string;
  /** Prácticos does not store the title (Motor owns it), so it comes `null`. */
  title: string | null;
  submitted: number | null;
  late: number | null;
  /** From 0 to 100; `null` when no attempt of the challenge is graded. */
  averageScore: number | null;
  /** Submissions with an AI criterion still pending; absent on a backend before the AI retries. */
  aiPending?: number | null;
  /** AI criteria that wait for the teacher's review. */
  aiReviewRequired?: number | null;
  /** Gradings in the last 30 days where the teacher's key failed and the organization's graded. */
  teacherKeyFallbacks?: number | null;
}

export interface CohortPracticalSummary {
  courseId: string;
  generatedAt: string | null;
  status: CohortPracticalSummaryStatus;
  attempts: CohortPracticalAttempts;
  timeToSubmitMinutes: CohortPracticalTimeToSubmit;
  tutor: CohortPracticalTutor;
  challenges: CohortPracticalChallenge[];
}

const STATUSES: readonly CohortPracticalSummaryStatus[] = ['AVAILABLE', 'NO_DATA'];

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** A figure as Prácticos sent it; anything that is not a finite number is a missing value. */
const numberOf = (value: unknown): number | null =>
  typeof value === 'number' && Number.isFinite(value) ? value : null;

const groupOf = (value: unknown): Record<string, unknown> => (isRecord(value) ? value : {});

/**
 * Reads the body of the attempt summary.
 *
 * @param raw the body, already in camelCase
 * @returns the figures of the cohort
 * @throws Error when the body does not name a course and a known status, so the block shows a
 *   failed read instead of numbers it cannot trust
 */
export function parseCohortPracticalSummary(raw: unknown): CohortPracticalSummary {
  if (!isRecord(raw)) {
    throw new Error('Practical summary: the body is not an object');
  }
  const { courseId, status, generatedAt } = raw;
  if (typeof courseId !== 'string' || !STATUSES.includes(status as CohortPracticalSummaryStatus)) {
    throw new Error('Practical summary: missing course or status');
  }
  const attempts = groupOf(raw['attempts']);
  const time = groupOf(raw['timeToSubmitMinutes']);
  const tutor = groupOf(raw['tutor']);
  return {
    courseId,
    generatedAt: typeof generatedAt === 'string' ? generatedAt : null,
    status: status as CohortPracticalSummaryStatus,
    attempts: {
      total: numberOf(attempts['total']),
      submitted: numberOf(attempts['submitted']),
      inProgress: numberOf(attempts['inProgress']),
      late: numberOf(attempts['late']),
      pendingReview: numberOf(attempts['pendingReview']),
    },
    timeToSubmitMinutes: { average: numberOf(time['average']), median: numberOf(time['median']) },
    tutor: {
      studentsUsing: numberOf(tutor['studentsUsing']),
      interactionsTotal: numberOf(tutor['interactionsTotal']),
      averagePerAttempt: numberOf(tutor['averagePerAttempt']),
    },
    challenges: (Array.isArray(raw['challenges']) ? raw['challenges'] : [])
      .filter(isRecord)
      .flatMap(challenge =>
        typeof challenge['challengeId'] === 'string'
          ? [
              {
                challengeId: challenge['challengeId'],
                title:
                  typeof challenge['title'] === 'string' && challenge['title'].trim() !== ''
                    ? challenge['title'].trim()
                    : null,
                submitted: numberOf(challenge['submitted']),
                late: numberOf(challenge['late']),
                averageScore: numberOf(challenge['averageScore']),
                aiPending: numberOf(challenge['aiPending']),
                aiReviewRequired: numberOf(challenge['aiReviewRequired']),
                teacherKeyFallbacks: numberOf(challenge['teacherKeyFallbacks']),
              },
            ]
          : [],
      ),
  };
}
