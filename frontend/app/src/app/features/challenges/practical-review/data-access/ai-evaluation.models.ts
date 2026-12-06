/**
 * State of the AI-use evaluation of an attempt; a value this screen does not know reads as pending.
 * `UNDER_REVIEW` is a grade the evaluator doubted: it is held, without score or criteria, until the
 * teacher answers it or its deadline passes.
 */
export type AiEvaluationStatus =
  'DONE' | 'NOT_EVALUATED' | 'PENDING' | 'UNDER_REVIEW' | (string & {});

/** Learner-safe view of LLM's published AI-use evaluation, proxied by Practical. */
export interface AiEvaluation {
  attemptId: string;
  courseCohortId: string;
  /**
   * Whether the evaluation exists (wire `status`): `DONE`, `NOT_EVALUATED` or `PENDING`. Absent while the
   * backend does not send it, which is read as `DONE` because it used to answer 404 for the rest.
   */
  status?: AiEvaluationStatus | null;
  /**
   * Whether the grade is held for a teacher's review (wire `review_state`, camelCased by the
   * interceptor): `UNDER_REVIEW` while it is, without `score` or `dimensions`. Absent otherwise.
   */
  reviewState?: string | null;
  /** Why an attempt was not evaluated (wire `not_evaluated_reason`), for example `NO_CHAT`. */
  notEvaluatedReason?: string | null;
  /** Original evaluation, on a 0–100 scale; independent of the technical quality. Null unless `DONE`. */
  score: number | null;
  /** Optional teacher-corrected total; the dimensions still describe the original evaluation. */
  currentScore: number | null;
  rubricVersionId: string;
  /**
   * Which rubric scored the evaluation (wire `rubric_kind`, camelCased by the interceptor).
   * Absent while the backend does not send it, which is read as the institutional rubric.
   */
  rubricKind?: string | null;
  evaluatedAt: string | null;
  dimensions: readonly AiEvaluationDimension[];
}

export interface AiEvaluationDimension {
  key: string;
  label: string;
  weight: number | null;
  score: number;
  justification: string | null;
}
