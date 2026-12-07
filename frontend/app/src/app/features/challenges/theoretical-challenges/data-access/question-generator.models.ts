/**
 * Models of the theory question generator of llm-service (Servicio de LLM / Inteligencia Artificial), as the
 * professor uses it from the bank (HU85 to HU87).
 *
 * The wire is snake_case: the global case converter turns these camelCase
 * fields into snake_case on the way out and back into camelCase on the way in.
 * Each field notes its wire name so it can be found from the contract.
 */

/** Question types the generator writes. */
export type GeneratedQuestionType =
  | 'MULTIPLE_CHOICE'
  | 'TRUE_FALSE'
  | 'SHORT_ANSWER'
  | 'OPEN_ANSWER'
  | 'MATCHING'
  | 'ORDERING'
  | 'MISSING_WORD'
  | 'NUMERIC'
  | 'CLOZE';

/** Difficulty of a generated question. */
export type GeneratedQuestionDifficulty = 'EASY' | 'MEDIUM' | 'HARD';

/** Lifecycle of a generation request. */
export type GenerationRequestStatus = 'PENDING' | 'GENERATING' | 'READY' | 'FAILED';

/** Why a generation request ended in `FAILED`. Unknown codes are shown generically. */
export type GenerationFailureCode =
  | 'GENERATION_FAILED'
  | 'INSUFFICIENT_MATERIAL'
  | 'INVALID_REQUEST'
  | 'ATTEMPTS_EXHAUSTED'
  | 'AI_DISABLED';

/** Every generated question type, in the order the form shows them. */
export const GENERATED_QUESTION_TYPES: readonly GeneratedQuestionType[] = [
  'MULTIPLE_CHOICE',
  'TRUE_FALSE',
  'SHORT_ANSWER',
  'OPEN_ANSWER',
  'MATCHING',
  'ORDERING',
  'MISSING_WORD',
  'NUMERIC',
  'CLOZE',
];

/** Every difficulty, from easiest to hardest. */
export const GENERATED_QUESTION_DIFFICULTIES: readonly GeneratedQuestionDifficulty[] = [
  'EASY',
  'MEDIUM',
  'HARD',
];

/** Translation key of each generated question type. */
export const GENERATED_QUESTION_TYPE_LABELS: Record<GeneratedQuestionType, string> = {
  MULTIPLE_CHOICE: 'theoretical.generator.types.MULTIPLE_CHOICE',
  TRUE_FALSE: 'theoretical.generator.types.TRUE_FALSE',
  SHORT_ANSWER: 'theoretical.generator.types.SHORT_ANSWER',
  OPEN_ANSWER: 'theoretical.generator.types.OPEN_ANSWER',
  MATCHING: 'theoretical.generator.types.MATCHING',
  ORDERING: 'theoretical.generator.types.ORDERING',
  MISSING_WORD: 'theoretical.generator.types.MISSING_WORD',
  NUMERIC: 'theoretical.generator.types.NUMERIC',
  CLOZE: 'theoretical.generator.types.CLOZE',
};

/** Translation key of each difficulty. */
export const GENERATED_QUESTION_DIFFICULTY_LABELS: Record<GeneratedQuestionDifficulty, string> = {
  EASY: 'theoretical.generator.difficulty.EASY',
  MEDIUM: 'theoretical.generator.difficulty.MEDIUM',
  HARD: 'theoretical.generator.difficulty.HARD',
};

/**
 * Share of questions per type, in whole percentages that add up to 100.
 * Wire: `type_percent` with `multiple_choice`, `true_false`, `short_answer`, `open_answer`,
 * `matching`, `ordering`, `missing_word`, `numeric` and `cloze`. The last five travel only when
 * they are asked for, so a request made before they existed does not carry them.
 */
export interface TypePercent {
  multipleChoice: number;
  trueFalse: number;
  shortAnswer: number;
  openAnswer: number;
  matching?: number;
  ordering?: number;
  /** Wire: `missing_word`. */
  missingWord?: number;
  numeric?: number;
  cloze?: number;
}

/** A split with every type, as the form edits it. */
export type FullTypePercent = Required<TypePercent>;

/** The types that may be missing from a split: they travel only when they are asked for. */
export const OPTIONAL_TYPE_PERCENT_FIELDS: readonly (keyof TypePercent)[] = [
  'matching',
  'ordering',
  'missingWord',
  'numeric',
  'cloze',
];

/**
 * Share of questions per difficulty, in whole percentages that add up to 100.
 * Wire: `difficulty_percent` with `easy`, `medium`, `hard`.
 */
export interface DifficultyPercent {
  easy: number;
  medium: number;
  hard: number;
}

/** Field of {@link TypePercent} that holds each question type. */
export const TYPE_PERCENT_FIELD: Record<GeneratedQuestionType, keyof TypePercent> = {
  MULTIPLE_CHOICE: 'multipleChoice',
  TRUE_FALSE: 'trueFalse',
  SHORT_ANSWER: 'shortAnswer',
  OPEN_ANSWER: 'openAnswer',
  MATCHING: 'matching',
  ORDERING: 'ordering',
  MISSING_WORD: 'missingWord',
  NUMERIC: 'numeric',
  CLOZE: 'cloze',
};

/** Field of {@link DifficultyPercent} that holds each difficulty. */
export const DIFFICULTY_PERCENT_FIELD: Record<
  GeneratedQuestionDifficulty,
  keyof DifficultyPercent
> = {
  EASY: 'easy',
  MEDIUM: 'medium',
  HARD: 'hard',
};

/** One document of the request, with an optional page range. */
export interface GenerationDocumentReference {
  /** Wire: `document_id`. The `id` of a document listed by the material endpoint. */
  documentId: string;
  /** Wire: `page_from`. First page to use, from 1. */
  pageFrom?: number;
  /** Wire: `page_to`. Last page to use, up to the document's page count. */
  pageTo?: number;
}

/** The shape asked for one multiple choice question. */
export interface ChoiceConfig {
  /** 2 to 6 options. */
  options: number;
  /** How many of them are right: at least one, and fewer than the options. */
  correct: number;
}

/** The exact questions of one type, by difficulty. */
export interface GenerationTypeDistribution {
  type: GeneratedQuestionType;
  easy: number;
  medium: number;
  hard: number;
  /** `MULTIPLE_CHOICE` only: one shape per question, in order of difficulty. */
  choices?: ChoiceConfig[];
}

/** The last version of the draft of a request, without its questions. Only in the list (E2). */
export interface GenerationDraftSummary {
  version: number;
  status: DraftStatus;
  counts: DraftCounts;
}

/** Body of `POST …/generation-requests` (E1). */
export interface GenerationRequestPayload {
  /** Desafíos teóricos always asks for theory questions. */
  kind: 'THEORY';
  /** Wire: `total_questions`. 1 to 30. */
  totalQuestions: number;
  /** Wire: `type_percent`. */
  typePercent: TypePercent;
  /** Wire: `difficulty_percent`. */
  difficultyPercent: DifficultyPercent;
  /** The exact questions by type and difficulty; the service prefers it to the percents. */
  distribution?: GenerationTypeDistribution[];
  /** 1 to 5 documents, without repeats. */
  documents: GenerationDocumentReference[];
  /** Wire: `focus_topic`. Optional, up to 200 characters. */
  focusTopic?: string;
  /** Optional, up to 1000 characters. */
  instructions?: string;
}

/**
 * What the professor asked for, as the service echoes it in `parameters`: the
 * body of E1 without `kind` and `total_questions`, which the request carries
 * itself. Optional fields that were not asked for are absent, never null.
 * Only the professor who made the request receives it.
 */
export type GenerationRequestParameters = Omit<GenerationRequestPayload, 'kind' | 'totalQuestions'>;

/** A generation request as E1, E2 and E3 return it. */
export interface GenerationRequest {
  id: string;
  kind: 'THEORY';
  status: GenerationRequestStatus;
  /** Wire: `total_questions`. */
  totalQuestions: number;
  /** Wire: `created_at`. */
  createdAt: string;
  /** Wire: `started_at`. */
  startedAt?: string;
  /** Wire: `finished_at`. */
  finishedAt?: string;
  attempts?: number;
  /** Wire: `failure_code`. Only meaningful once the status is `FAILED`. */
  failureCode?: string;
  /** Wire: `failure_detail`. Informative only; never shown as the cause. */
  failureDetail?: string;
  /**
   * What was asked for, so the request can be sent again. Absent while llm-service
   * does not return it yet; then the request cannot be repeated from the front.
   */
  parameters?: GenerationRequestParameters;
  /** Only in the list, and only once the request has a draft. */
  draft?: GenerationDraftSummary;
}

/** Body of `GET …/generation-requests` (E2): the professor's own requests, newest first. */
export interface GenerationRequestList {
  items: GenerationRequest[];
}

/** One document of the course material the professor can pick (E10). */
export interface GenerationMaterialDocument {
  id: string;
  name: string;
  /** Wire: `page_count`. */
  pageCount: number;
}

/** Body of `GET …/generation-material/documents` (E10). */
export interface GenerationMaterialList {
  items: GenerationMaterialDocument[];
}

/** A cohort the professor can generate questions for. */
export interface GeneratorCohort {
  id: string;
  /** Wire: `course_base_name`. */
  courseBaseName: string;
  /** Wire: `start_date`. */
  startDate: string;
}

/**
 * Error body of llm-service (`application/problem+json`), after the case
 * converter. The app decides by `status` and `error`, never by `detail`.
 */
export interface GeneratorProblem {
  status?: number;
  title?: string;
  detail?: string;
  error?: string;
  /** Wire: `request_id`. */
  requestId?: string;
  /** Messages of a `400 validation_error`. */
  violations?: string[];
  /** Wire: `retry_after`. Seconds to wait after `429 quota_exceeded`. */
  retryAfter?: number;
  /** Regeneration limit of `409 regeneration_limit_reached`. */
  limit?: number;
  /** Wire: `pending_question_ids`. */
  pendingQuestionIds?: string[];
  /** Wire: `affected_question_ids`. */
  affectedQuestionIds?: string[];
}

/** Status of a request after which polling stops. */
export const isFinishedGeneration = (status: GenerationRequestStatus): boolean =>
  status === 'READY' || status === 'FAILED';

/** Review state of a generated question. */
export type DraftQuestionReviewStatus = 'PENDING' | 'APPROVED' | 'DISCARDED';

/** State of a draft version: editable while in review, frozen once approved. */
export type DraftStatus = 'IN_REVIEW' | 'APPROVED';

/** `MATCHING`: one pair of the key, for example a concept and its definition. */
export interface DraftQuestionPair {
  left: string;
  right: string;
}

/** `MISSING_WORD`: the options of one gap, in the order the student sees them. */
export interface DraftQuestionGap {
  options: string[];
  /** Wire: `correct_index`. Index from 0. */
  correctIndex: number;
}

/** The types a blank of a `CLOZE` question can have. */
export type DraftQuestionBlankType = 'MULTIPLE_CHOICE' | 'SHORT_ANSWER' | 'NUMERIC';

/** Every type a blank of a `CLOZE` question can have, in the order the editor offers them. */
export const DRAFT_QUESTION_BLANK_TYPES: readonly DraftQuestionBlankType[] = [
  'MULTIPLE_CHOICE',
  'SHORT_ANSWER',
  'NUMERIC',
];

/**
 * `CLOZE`: one blank, with its points and the fields of its type under the names of the
 * question: `options` and `correctOptionIndex`, `expectedAnswer`, or `expectedValue` and
 * `tolerance`.
 */
export interface DraftQuestionBlank {
  type: DraftQuestionBlankType;
  /** Greater than 0. The total of the question is the sum; it does not travel. */
  points: number;
  options?: string[];
  /** Wire: `correct_option_index`. */
  correctOptionIndex?: number;
  /** Wire: `expected_answer`. One word. */
  expectedAnswer?: string;
  /** Wire: `expected_value`. */
  expectedValue?: number;
  tolerance?: number;
}

/** Fragment of the course material a question was written from. */
export interface DraftQuestionSource {
  /** Wire: `document_id`. */
  documentId: string;
  /** Wire: `document_name`. */
  documentName: string;
  /** Wire: `page_number`. */
  pageNumber: number;
  text: string;
  /** Wire: `instruction_suspect`. The fragment seems to carry embedded instructions. */
  instructionSuspect?: boolean;
}

/** One generated question of the draft (E4), also the answer of E5, E6 and E7. */
export interface DraftQuestion {
  id: string;
  /** Position in the draft, from 1; it does not change between versions. */
  position: number;
  type: GeneratedQuestionType;
  difficulty: GeneratedQuestionDifficulty;
  statement: string;
  /** `MULTIPLE_CHOICE`: the options, four unless the request asked for another shape. */
  options?: string[];
  /** Wire: `correct_option_index`. `MULTIPLE_CHOICE` with one right option: index from 0. */
  correctOptionIndex?: number;
  /** Wire: `correct_option_indexes`. `MULTIPLE_CHOICE` with several right options. */
  correctOptionIndexes?: number[];
  /** Wire: `correct_answer`. `TRUE_FALSE`. */
  correctAnswer?: boolean;
  /** Wire: `expected_answer`. `SHORT_ANSWER` (one word) and `OPEN_ANSWER` (guide answer). */
  expectedAnswer?: string;
  /** `MATCHING`: the right pairs. */
  pairs?: DraftQuestionPair[];
  /** Wire: `ordered_items`. `ORDERING`: the items in the right order. */
  orderedItems?: string[];
  /** `MISSING_WORD` and `CLOZE`: the text, with one `___` per gap or blank. */
  text?: string;
  /** `MISSING_WORD`: the gaps, in the order of the `___`. */
  gaps?: DraftQuestionGap[];
  /** Wire: `expected_value`. `NUMERIC`. */
  expectedValue?: number;
  /** `NUMERIC`: the margin around the value, 0 when it is exact. */
  tolerance?: number;
  /** `CLOZE`: the blanks, in the order of the `___`. */
  blanks?: DraftQuestionBlank[];
  /** Wire: `review_status`. */
  reviewStatus: DraftQuestionReviewStatus;
  edited?: boolean;
  /** Wire: `regenerations_used`. */
  regenerationsUsed: number;
  /** Wire: `regenerations_left`. */
  regenerationsLeft: number;
  /** Wire: `generation_failed`. The question could not be written: regenerate or discard it. */
  generationFailed?: boolean;
  /** Wire: `failure_reasons`. */
  failureReasons?: string[];
  source?: DraftQuestionSource;
}

/** How many questions are in each review state. */
export interface DraftCounts {
  pending: number;
  approved: number;
  discarded: number;
}

/** A version of the draft of a generation request (E4, E8, E9). */
export interface DraftView {
  /** Wire: `generation_request_id`. */
  generationRequestId: string;
  version: number;
  status: DraftStatus;
  counts: DraftCounts;
  /** Wire: `created_at`. */
  createdAt?: string;
  /** Wire: `approved_by`. */
  approvedBy?: string;
  /** Wire: `approved_at`. */
  approvedAt?: string;
  questions: DraftQuestion[];
}

/** Body of `PATCH …/draft/questions/{id}` (E5): the statement and the answer fields of its type. */
export interface DraftQuestionEdit {
  statement: string;
  options?: string[];
  /** Wire: `correct_option_index`. */
  correctOptionIndex?: number;
  /** Wire: `correct_option_indexes`. */
  correctOptionIndexes?: number[];
  /** Wire: `correct_answer`. */
  correctAnswer?: boolean;
  /** Wire: `expected_answer`. */
  expectedAnswer?: string;
  pairs?: DraftQuestionPair[];
  /** Wire: `ordered_items`. */
  orderedItems?: string[];
  text?: string;
  gaps?: DraftQuestionGap[];
  /** Wire: `expected_value`. */
  expectedValue?: number;
  tolerance?: number;
  /** Complete, with the `type` and `points` of every blank. */
  blanks?: DraftQuestionBlank[];
}

/** Body of `POST …/draft/approval` (E8). */
export interface DraftApproval {
  /** Wire: `acknowledge_retired_sources`. The professor accepts questions from retired material. */
  acknowledgeRetiredSources?: boolean;
}
