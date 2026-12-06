/** English review-mark codes shared with the backend contract. */
export const REVIEW_MOTIVES = [
  'EXTERNAL_COPY',
  'UNDECLARED_AI_USE',
  'IMPERSONATION',
  'INCOMPLETE_EVIDENCE',
  'OTHER',
] as const;

export type ReviewMotive = (typeof REVIEW_MOTIVES)[number];

/** How much a mark weighs. Above an observation it needs corroboration. */
export const REVIEW_SEVERITIES = ['OBSERVATION', 'SUSPICION', 'SERIOUS'] as const;

export type ReviewSeverity = (typeof REVIEW_SEVERITIES)[number];

/** Where the review stands. Only an affirmed mark reaches the student. */
export const REVIEW_STATES = ['OPEN', 'CONFIRMED', 'DISMISSED', 'APPEALED'] as const;

export type ReviewState = (typeof REVIEW_STATES)[number];

/** One mark, as the teacher side reads it. */
export interface ReviewMark {
  readonly markId: string;
  readonly motive: ReviewMotive | (string & {});
  readonly severity: ReviewSeverity | (string & {});
  readonly state: ReviewState | (string & {});
  readonly rationale: string;
  readonly evidenceEventIds: readonly string[];
  readonly createdBy: string;
  readonly createdAt: string;
  readonly confirmedAt: string | null;
}

/**
 * The mark a student reads. It is a different projection: it carries no identifier, no
 * author and no cited facts, so the network response cannot reveal what the review used.
 */
export interface MyReviewMark {
  readonly motive: ReviewMotive | (string & {});
  readonly severity: ReviewSeverity | (string & {});
  readonly state: ReviewState | (string & {});
  readonly rationale: string;
  readonly confirmedAt: string | null;
}

/** The mark a professor submits. */
export interface CreateReviewMark {
  readonly motive: ReviewMotive;
  readonly severity: ReviewSeverity;
  readonly rationale: string;
  readonly evidenceEventIds: readonly string[];
  readonly confirm: boolean;
}
