/**
 * Learner-safe view of how the student used the AI in a closed attempt, computed by Practical
 * without an LLM. It is formative: it never changes the grade. The wire is snake_case and the shared
 * case converter makes it camelCase here. It carries no patterns, turn ids, thresholds, integrity
 * signals or similarity: the student never gets them.
 */

/** STRENGTH and IMPROVE are formative; NOTE is neutral. */
export type AiUsageFeedbackKind = 'STRENGTH' | 'IMPROVE' | 'NOTE';

/** Feedback codes with a student-facing text in the dictionaries. */
export const AI_USAGE_FEEDBACK_CODES = [
  'TRIED_BEFORE_ASKING',
  'ASKED_FOR_EXPLANATIONS',
  'GAVE_CONTEXT',
  'REVIEWED_AGENT_CHANGES',
  'VERIFIED_AI_CHANGES',
  'ITERATED_WITH_OWN_WORK',
  'PLANNED_FIRST',
  'OWN_CODE_MAJORITY',
  'ASKED_FOR_FULL_SOLUTION',
  'NO_ATTEMPT_BEFORE_ASKING',
  'ACCEPTED_WITHOUT_VERIFYING',
  'PROMPTS_WITHOUT_CONTEXT',
  'REPEATED_SAME_QUESTION',
  'PASTED_AI_CODE_UNCHANGED',
  'ANSWERS_NOT_USED',
  'HIT_LIMITS',
  'NO_AI_USED',
] as const;

export interface AiUsageFeedbackItem {
  readonly code: string;
  readonly kind: AiUsageFeedbackKind | (string & {});
  readonly params?: Readonly<Record<string, number | string>> | null;
}

export interface AiUsageFeedbackSummary {
  readonly promptsTotal?: number | null;
  readonly turnsTotal?: number | null;
  /** Share of the final code written by hand, 0 to 1. */
  readonly ownCodeRatio?: number | null;
  /** Share of the AI changes followed by the student's own run, 0 to 1. */
  readonly verifiedChangesRatio?: number | null;
}

/** `GET /attempts/{attemptId}/ai-usage-feedback`. */
export interface AiUsageFeedback {
  readonly attemptId?: string;
  readonly available?: boolean | null;
  readonly profileVersion?: string | null;
  readonly summary?: AiUsageFeedbackSummary | null;
  readonly feedback?: readonly AiUsageFeedbackItem[] | null;
}
