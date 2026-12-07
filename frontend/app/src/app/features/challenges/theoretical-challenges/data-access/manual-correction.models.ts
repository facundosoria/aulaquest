import { GradeScale } from './grade-scale';

/**
 * Where the Servicio de LLM / Inteligencia Artificial suggestion of an answer stands (HU91): asked and not
 * answered yet, answered, failed, or not possible because the question does
 * not come from the generator.
 */
export type SuggestionStatus = 'REQUESTED' | 'SUGGESTED' | 'UNAVAILABLE' | 'NO_ORIGIN';

/** D19: what happened with the AI grading by the rubric. */
export type AiOutcome = 'APPLIED' | 'NOT_APPLIED' | 'UNAVAILABLE';

/** Why Servicio de LLM / Inteligencia Artificial suggests what it suggests (HU91, D19). `REVIEW` means "review it". */
export type ReviewReason =
  | 'FULL_COVERAGE'
  | 'PARTIAL_COVERAGE'
  | 'NO_COVERAGE'
  | 'NO_SUPPORT'
  | 'SEMANTIC_MATCH'
  | 'SEMANTIC_MISMATCH'
  | 'JUDGED_CONFIDENT'
  | 'JUDGED_LOW_CONFIDENCE'
  | 'SEMANTIC_UNCERTAIN'
  | 'RUBRIC_MET'
  | 'RUBRIC_NOT_MET'
  | 'REVIEW';

/**
 * D24 (T-R3): how the AI graded one weighted criterion of the rubric. Only for the
 * professor: it never reaches the student's feedback.
 */
export interface CriterionScore {
  readonly key: string;
  readonly name: string;
  /** The weight of the criterion, on 100. */
  readonly weight: number;
  /** How much of the criterion the answer meets, from 0 to 1. */
  readonly score: number;
  readonly justification: string;
}

/**
 * The Servicio de LLM / Inteligencia Artificial suggestion for an open answer (HU91), only for the professor:
 * the student never sees the terms, the score nor the justification. Every
 * code may bring a value this front does not know yet, which reads as
 * "review it" (HU123).
 */
export interface CorrectionSuggestion {
  readonly status: SuggestionStatus | (string & {});
  readonly correct: boolean | null;
  /** The suggested points, on 100: the AI score of the question's points, or all or nothing. */
  readonly suggestedPoints: number | null;
  readonly reviewReason: ReviewReason | (string & {}) | null;
  /** Who suggested it, e.g. `LLM_SERVICE`. */
  readonly source: string | null;
  /** The answer seems to carry instructions for a model: it does not change the suggestion. */
  readonly suspectAnswer: boolean | null;
  /** Share of the key terms in the answer, from 0 to 1. */
  readonly coverage: number | null;
  readonly matchedTerms: readonly string[] | null;
  readonly missingTerms: readonly string[] | null;
  /** Always true since Servicio de LLM / Inteligencia Artificial 4.14.0: the professor confirms every grade. */
  readonly needsReview: boolean | null;
  /** `NO_AI` (term coverage) or `AI` (the professor's rubric). */
  readonly correctionPath: string | null;
  readonly aiOutcome: AiOutcome | (string & {}) | null;
  /** D19: the AI score from 0 to 1, only with `APPLIED`. Not a grade. */
  readonly score: number | null;
  /** D19: why the AI graded it so, only with `APPLIED`. Shown as text. */
  readonly justification: string | null;
  /**
   * D24 (T-R3): the breakdown by criterion, whole and only with `APPLIED`; `null` otherwise.
   * It does not change the grade: `suggestedPoints` already is the weighted total. Absent in
   * answers queued before the service sent it.
   */
  readonly criteriaScores?: readonly CriterionScore[] | null;
  /**
   * With penalties: what the rubric gave before they took their part off, from 0 to 1 and in
   * points on 100. `null` without penalties or without `APPLIED`; absent from older answers.
   */
  readonly rubricScore?: number | null;
  readonly rubricPoints?: number | null;
  /**
   * The penalties the AI checked, in the question's order; `null` without them or without
   * `APPLIED`. `suggestedPoints` is already what is left after them, never below 0.
   */
  readonly penaltyScores?: readonly PenaltyScore[] | null;
  /**
   * Why the AI could not grade the answer. Sent with `status: UNAVAILABLE` and with the fallback by
   * key terms (`SUGGESTED` + `aiOutcome: UNAVAILABLE`); `null` otherwise, and absent from a service
   * that does not send it yet. A value this front does not know reads as `TECHNICAL`.
   */
  readonly unavailableReason?: AiUnavailableReason | (string & {}) | null;
}

/**
 * Why the AI could not grade an answer, as Teóricos tells it. It is never the model's own
 * reason: only what the professor can understand or act on.
 */
export type AiUnavailableReason =
  | 'BLANK_ANSWER'
  | 'AI_DISABLED'
  | 'FUNCTION_OFF'
  | 'TEACHER_KEY_REQUIRED'
  | 'TEACHER_KEY_SUSPENDED'
  | 'TEACHER_KEY_NO_BALANCE'
  | 'USAGE_CAP'
  | 'TECHNICAL';

/**
 * How the AI checked one penalty of the question. Only for the professor: it never reaches the
 * student's feedback.
 */
export interface PenaltyScore {
  readonly key: string;
  readonly name: string;
  /** The most it can take off, on 100 of the question. */
  readonly weight: number;
  /** How much the answer breaks the rule, from 0 (keeps it) to 1 (breaks it whole). */
  readonly breach: number;
  /** What it takes off, as a share of the question, from 0 to 1. */
  readonly deduction: number;
  /** What it takes off, in points on 100, rounded by the back. */
  readonly deductionPoints: number;
  readonly justification: string;
}

/**
 * Where the last new AI analysis the professor asked for stands. `NOT_APPLIED`: Servicio de LLM / Inteligencia Artificial did not
 * apply the AI to it (a course without AI, the AI path off, a suspect answer); not a failure, and
 * it gives its place in the limit back.
 */
export type ReanalysisStatus = 'REQUESTED' | 'COMPLETED' | 'FAILED' | 'NOT_APPLIED';

/** Why a new AI analysis cannot be asked for now; only `LIMIT_REACHED` is shown as text. */
export type ReanalysisUnavailableReason =
  | 'GRADED'
  | 'DEADLINE_PASSED'
  | 'HANDED_TO_AI'
  | 'NO_SUGGESTION'
  | 'NO_AI_CORRECTION'
  | 'NO_AI_RESULT'
  | 'IN_PROGRESS'
  | 'LIMIT_REACHED';

/**
 * The new AI analyses of one answer's suggestion. While one runs the previous suggestion stays;
 * only a successful one replaces it.
 */
export interface Reanalysis {
  /** Null when none was ever asked for. */
  readonly status: ReanalysisStatus | null;
  /** How many count against the limit. It can go down: one the AI did not apply gives its place back. */
  readonly count: number;
  readonly max: number;
  /** Whether one can be asked for now: the only thing that shows the action. */
  readonly available: boolean;
  readonly unavailableReason: ReanalysisUnavailableReason | (string & {}) | null;
}

/** The body of `POST /corrections/{id}/reanalyze`. Without a context the AI gets none. */
export interface ReanalyzeRequest {
  /** What the AI should keep in mind, up to 1,000 characters. Never reaches the student. */
  readonly teacherContext?: string;
}

/** Datos de una respuesta anónima, compartidos por corrección y rectificación. */
export interface CorrectionAnswer {
  readonly correctionId: string;
  readonly contentId: string;
  /** HU123: the engine challenge of the content, to name it; absent before the service sends it. */
  readonly challengeId?: string | null;
  readonly statement: string;
  readonly instructions: string | null;
  readonly rubric: string | null;
  /** The question's maximum score, always out of 100. */
  readonly points: number;
  readonly answer: string | null;
  /** HU71: the scale the professor reads and enters grades in, 10 or 100. */
  readonly gradeScale: GradeScale;
  /**
   * HU34 / HU123: the settled score out of 100, for an answer already graded.
   * The queue brings graded answers only with `include_graded` (HU123).
   */
  readonly currentScore?: number | null;
}

export interface PendingCorrection extends CorrectionAnswer {
  /** Who wrote the answer: the queue is not anonymous anymore. Named by account, never shown as an id. */
  readonly studentId?: string | null;
  /** HU123 / HU121: what the professor wrote for the student of a graded answer, if anything. */
  readonly teacherFeedback?: string | null;
  /**
   * HU82: whether its correction deadline is close (12 h by default). The
   * instant itself is not sent: it would tell answers of the same submission
   * apart (HU56). What already expired is not in the queue.
   */
  readonly dueSoon: boolean;
  /** HU115: count of OPEN or CONTACTED integrity alerts for this answer. */
  readonly integrityFlags?: number;
  /** HU91: the Servicio de LLM / Inteligencia Artificial suggestion; null for an answer queued before HU91. */
  readonly suggestion?: CorrectionSuggestion | null;
  /**
   * HU96: if nobody grades it before the content closes, the system settles
   * its suggestion. The instant itself is not sent (HU56).
   */
  readonly handedToAi?: boolean;
  /**
   * HU96: once handed to the AI, whether its own suggestion meets the rule the
   * system settles with. Not a promise: closing settles a whole submission or
   * none of it, and the service does not say which answers share one (HU56).
   */
  readonly suggestionSettleable?: boolean;
  /** The new AI analyses of its suggestion; absent from a service that does not offer them. */
  readonly reanalysis?: Reanalysis | null;
}

/** How many answers wait for a grade in one content (HU36 extra). */
export interface PendingByContent {
  readonly contentId: string;
  /** HU123: the engine challenge of the content; absent before the service sends it. */
  readonly challengeId?: string | null;
  readonly pending: number;
  /** HU82: when the closest correction of this content expires (ISO-8601 UTC), or null. */
  readonly nextDueAt: string | null;
  /** HU96: the closest professor's deadline (ISO-8601 UTC); after it, answers go to the AI. */
  readonly nextTeacherDueAt?: string | null;
  /** HU96: the closest last moment to set or change a grade (ISO-8601 UTC): the real cutoff. */
  readonly nextEditableUntil?: string | null;
}

/** The grade sent to `POST /corrections/{id}`, always out of 100. */
export interface SettleCorrectionRequest {
  readonly points: number;
  /** HU34: Mandatory reason when modifying an already settled grade. */
  readonly reason?: string | null;
  /** HU121: what the student reads, up to 2,000 characters. Left out, a re-grade keeps the previous one. */
  readonly teacherFeedback?: string;
}

/** The body of `POST /corrections/{id}/accept-suggestion` (HU121). Empty, the student sees no text. */
export interface AcceptSuggestionRequest {
  readonly teacherFeedback?: string;
}

/** The settled grade, and whether it was the last open answer of the challenge. */
export interface SettledCorrection {
  readonly correctionId: string;
  readonly pointsObtained: number;
  readonly challengeGraded: boolean;
}

/** An entry in the immutable audit trail of a manual correction (HU34). */
export interface CorrectionHistoryEntry {
  readonly historyId?: string | number;
  readonly correctionId: string;
  readonly previousScore: number | null;
  readonly newScore: number;
  readonly reason: string | null;
  readonly professorId?: string | null;
  readonly professorName?: string | null;
  readonly registeredAt?: string | null;
  readonly createdAt?: string | null;
}
