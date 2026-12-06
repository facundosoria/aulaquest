/**
 * The per-challenge counts each backend publishes for the "Entregas" page of a course. The
 * case-converter interceptor turns the snake_case wire into these camelCase fields. Neither carries the
 * pending corrections: the page takes them from the gradebook, the same source as its pending list.
 */

/** Path of the theoretical summary (`GET /courses/{cohortId}/submissions-summary`). */
export const theorySubmissionsSummaryPath = (cohortId: string): string =>
  `/theoretical-challenge/courses/${encodeURIComponent(cohortId)}/submissions-summary`;

/** Path of the practical integrity summary (`GET /courses/{courseId}/attempts/integrity/summary`). */
export const practicalIntegritySummaryPath = (cohortId: string): string =>
  `/practical-challenge/courses/${encodeURIComponent(cohortId)}/attempts/integrity/summary`;

/** Counts of one theoretical challenge; `challengeId` is null for the quizzes linked to none. */
export interface TheoryChallengeCounts {
  challengeId: string | null;
  openAppeals: number;
  /** Null when the caller cannot read integrity. */
  openAlerts: number | null;
}

export interface TheorySubmissionsSummary {
  courseCohortId: string;
  generatedAt: string;
  totals: { openAppeals: number; openAlerts: number | null };
  /** Only the challenges with something to count, as a page. */
  challenges: {
    content: TheoryChallengeCounts[];
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
  };
}

/** Similarity alerts of one practical challenge. */
export interface PracticalChallengeAlerts {
  challengeId: string;
  attemptsWithSimilarityAlert: number;
}

export interface PracticalIntegritySummary {
  courseId: string;
  generatedAt: string;
  totals: { attemptsWithSimilarityAlert: number };
  /** Where the next page of challenges starts; null on the last one. */
  nextCursor: string | null;
  challenges: PracticalChallengeAlerts[];
}
