/**
 * Wire types of the AI-grade review of llm-service (`/api/llm/courses/{id}/...`): a grade the
 * evaluator doubted is held ("under review") until the teacher confirms or corrects it, or the
 * deadline passes. They keep the backend's casing because the case converter would rewrite the
 * dimension keys that name the maps (`key_with_underscore`); every request skips it.
 */

/** Where a doubt stands; a state this screen does not know reads as not held. */
export type AiDoubtState =
  'UNDER_REVIEW' | 'CONFIRMED' | 'CORRECTED' | 'AUTO_RELEASED' | 'NOT_HELD' | (string & {});

/** One run of the evaluator over the attempt: the score of each dimension and the final one. */
export interface AiDoubtRepetition {
  readonly score: number | null;
  readonly dimensions: Readonly<Record<string, number>>;
}

/** What one member of the evaluator team chose for a dimension, and the turn that justifies it. */
export interface AiTeamMemberVerdict {
  readonly level: string | null;
  readonly score: number | null;
  /** The turn of the student the member quotes; there is no level without it. */
  readonly quote: string | null;
}

/** How the arbiter settled a dimension where A and B differed: by a rule of the rubric, or by doubting. */
export interface AiTeamArbiterVerdict {
  /** `A`, `B` or `DOUBT` today; a decision this screen does not know is shown as it came. */
  readonly decision: string | null;
  /** The rule of the rubric the arbiter cites; absent when it doubted. */
  readonly rule: string | null;
  readonly reason: string | null;
}

/** The evaluator team on one dimension. The arbiter only speaks where A and B differ. */
export interface AiTeamDimensionVerdict {
  readonly a: AiTeamMemberVerdict | null;
  readonly b: AiTeamMemberVerdict | null;
  readonly arbiter?: AiTeamArbiterVerdict | null;
}

/** The doubt of the evaluator about one attempt (`ai_doubt`); absent when it did not doubt. */
export interface AiDoubt {
  readonly state: AiDoubtState;
  readonly repetitions: readonly AiDoubtRepetition[];
  readonly disagreeing_dimensions: readonly string[];
  /** When the held grade is released with the AI's own score if nobody reviewed it. */
  readonly review_due_at: string | null;
  /** The team's verdict per dimension key, when the evaluation was made by the team. */
  readonly team?: Readonly<Record<string, AiTeamDimensionVerdict>> | null;
}

/** An evaluation of the list of a course (`TeacherEvaluationSummaryResponse`), the part this review reads. */
export interface AiEvaluationSummary {
  readonly attempt_id: string;
  readonly learner_id: string;
  readonly state: string;
  readonly score?: number | null;
  readonly ai_doubt?: AiDoubt | null;
  /** Only present, and `true`, when the grade has no course calibration behind it. */
  readonly uncalibrated?: boolean | null;
}

/** A page of the evaluations of a course. */
export interface AiEvaluationSummaryPage {
  readonly items: readonly AiEvaluationSummary[];
  readonly total: number;
  readonly page: number;
  readonly size: number;
}

/** One dimension of the evaluation of an attempt. */
export interface AiEvaluationDimensionDetail {
  readonly key: string;
  readonly label: string;
  readonly weight: number;
  readonly score: number;
  readonly justification?: string | null;
}

/** The evaluation of one attempt for its teacher (`TeacherAttemptEvaluationResponse`), the part this review reads. */
export interface AiAttemptEvaluation {
  readonly attempt_id: string;
  readonly course_cohort_id: string;
  readonly state: string;
  readonly score?: number | null;
  readonly dimensions: readonly AiEvaluationDimensionDetail[];
  readonly ai_doubt?: AiDoubt | null;
  /** Only present, and `true`, when the grade has no course calibration behind it. */
  readonly uncalibrated?: boolean | null;
}

/** The two answers of a teacher to a held grade. */
export type AiCorrectionOutcome = 'UPHELD' | 'CORRECTED';

/**
 * The body of the answer (`CorrectionRequest`): `UPHELD` carries neither a score nor dimensions;
 * `CORRECTED` carries both, with exactly the keys of the evaluation.
 */
export interface AiCorrectionRequest {
  readonly origin: 'LOW_CONFIDENCE';
  readonly outcome: AiCorrectionOutcome;
  readonly score?: number;
  readonly dimensions?: Readonly<Record<string, number>>;
  readonly reason: string;
}

/** The correction the backend registered (`CorrectionResponse`), the part this review reads. */
export interface AiCorrectionResult {
  readonly correction_id: string;
  readonly outcome: AiCorrectionOutcome;
  readonly previous_score: number;
  readonly new_score: number;
}

/** @param doubt the doubt of an evaluation, if any @returns whether its grade is still held */
export function isUnderReview(doubt: AiDoubt | null | undefined): boolean {
  return doubt?.state === 'UNDER_REVIEW';
}
