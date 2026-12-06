/**
 * Wire types of `/courses/{courseId}/rubric-authoring/*` (llm-service, PR #367). They keep the
 * snake_case of the contract (`llm-service.openapi.yaml`, schemas `Rubric*`); the client sends
 * them without case conversion, like the rest of the calibration endpoints.
 */

/** Who wrote the first draft of the levels and the test cases. */
export type AuthoringOrigin = 'AI_ASSISTED' | 'EXTERNAL_AI' | 'MANUAL';

/** A level of a criterion, in the order the bundle and the screens use. */
export const BUNDLE_LEVELS = ['low', 'medium', 'high'] as const;
export type BundleLevel = (typeof BUNDLE_LEVELS)[number];

/** `level_hint` of a case: the contract writes it in capitals. */
export type LevelHint = 'LOW' | 'MEDIUM' | 'HIGH';

/** Limits the backend checks (422 otherwise); the screens check them first. */
export const AUTHORING_LIMITS = {
  minCriteria: 1,
  maxCriteria: 10,
  rubricNameMax: 30,
  criterionNameMax: 120,
  descriptionMax: 1000,
  descriptionMin: 15,
  minCases: 3,
  maxCases: 12,
  defaultCases: 6,
  userPromptMax: 4000,
  levelTextMax: 1000,
  minMessages: 2,
  maxMessages: 12,
  messageMax: 300,
  justificationMax: 2000,
  pastedMax: 100_000,
  lockAttempts: 3,
} as const;

/** `RubricAuthoringDimensionInput`: a criterion as the teacher wrote it. */
export interface AuthoringDimensionInput {
  key: string;
  name: string;
  weight: number;
  description: string;
}

/** `RubricBundleLevel`. */
export interface RubricBundleLevel {
  behavior: string;
  example: string;
  reference_score: number;
}

/** `RubricBundleDimension`. */
export interface RubricBundleDimension extends AuthoringDimensionInput {
  levels: Record<BundleLevel, RubricBundleLevel>;
}

export type TranscriptRole = 'STUDENT' | 'TUTOR';

/** `RubricBundleCase`. */
export interface RubricBundleCase {
  level_hint?: LevelHint;
  transcript: { role: TranscriptRole; content: string }[];
  reference_scores: Record<string, number>;
  score_justifications: Record<string, string>;
}

/** `RubricBundle`: no internal ids, revisions, states nor checksums. */
export interface RubricBundle {
  schema_version: 1;
  dimensions: RubricBundleDimension[];
  golden_cases: RubricBundleCase[];
  provenance?: { origin?: AuthoringOrigin; generator_version?: string; model?: string };
}

/** `RubricBundleError.code`. */
export type RubricBundleErrorCode =
  | 'REQUIRED'
  | 'INVALID_TYPE'
  | 'TOO_LONG'
  | 'OUT_OF_RANGE'
  | 'UNKNOWN_FIELD'
  | 'INVALID_VALUE'
  | 'KEYS_MISMATCH'
  | 'ROLES_MISSING'
  | 'LEVELS_NOT_ORDERED'
  | 'NOT_JSON'
  | 'DIMENSIONS_INVALID'
  | 'WEIGHTS_INVALID';

/** `RubricBundleError`: one problem of a bundle, with the path where it is. */
export interface RubricBundleError {
  path: string;
  /** A `RubricBundleErrorCode`; a newer server may send others, read as "not valid". */
  code: string;
  message: string;
  params?: { criterion?: string; missing?: Partial<Record<'LOW' | 'MEDIUM' | 'HIGH', number>> };
}

/** `RubricPromptPreview`. */
export interface RubricPromptPreview {
  user_prompt: string;
  template_version: string;
  case_count: number;
}

/** `RubricExternalTemplate`. */
export interface RubricExternalTemplate {
  schema_version: 1;
  instructions_text: string;
  json_template: RubricBundle;
}

/** `RubricExternalValidation`: always answered with 200. */
export interface RubricExternalValidation {
  valid: boolean;
  errors: RubricBundleError[];
  bundle?: RubricBundle;
}

export type AssistJobStatus = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED';
export type AssistFailureCode =
  'AI_DISABLED' | 'BUDGET_EXHAUSTED' | 'INVALID_MODEL_OUTPUT' | 'AUTHORING_FAILED';

/** `RubricAssistJob`: `result` only once it is COMPLETED. */
export interface RubricAssistJob<R = unknown> {
  id: string;
  status: AssistJobStatus;
  attempts: number;
  failure_code?: AssistFailureCode;
  result?: R;
}

/** `result` of a finished preflight. */
export interface PreflightResult {
  sufficient: boolean;
  missing?: { dimension_key: string; reason: string }[];
}

/** Body of `POST preflights` and `POST proposals` (`RubricAssistInput`). */
export interface RubricAssistInput {
  user_prompt: string;
  dimensions: AuthoringDimensionInput[];
  case_count: number;
  preflight_id?: string;
}

/**
 * `DetailedPrompt` (`GET /courses/{id}/rubrics/{versionId}/detailed-prompt`): the prompt saved
 * with a rubric version, exactly as the teacher sent it. Only courses can read it.
 */
export interface DetailedPrompt {
  rubric_version_id: string;
  detailed_prompt: string;
  origin: 'GENERATED' | 'EDITED';
  generator_version?: string | null;
  approved_by_user_id?: string | null;
  approved_at?: string | null;
}

/**
 * `RubricTemplateDetailedPrompt` (`GET /admin/rubric-templates/{id}/detailed-prompt`, OpenAPI
 * 4.59.0): the prompt of an institutional template. `APPROVED` is the one the admin approved at
 * confirmation; `USER_PROMPT` is the text of a template saved before approval existed, with no
 * origin nor date. It is not the course's `DetailedPrompt`: no `generator_version`, and
 * `origin` and `approved_at` are optional.
 */
export interface RubricTemplateDetailedPrompt {
  rubric_version_id: string;
  detailed_prompt: string;
  source: 'APPROVED' | 'USER_PROMPT';
  origin?: 'GENERATED' | 'EDITED';
  approved_by_user_id?: string;
  approved_at?: string;
}

/** `RubricAuthoringLock`. */
export interface RubricAuthoringLock {
  blocked: boolean;
  blocked_until?: string;
  attempts_used: number;
}

/** `RubricBundleConfirmationInput`. */
export interface RubricBundleConfirmationInput {
  origin: AuthoringOrigin;
  /** Required for a new rubric; with `base_rubric_version_id` it is left out (if sent, it must be the family's name). */
  rubric_name?: string;
  /** Required except with `MANUAL`. */
  user_prompt?: string;
  bundle: RubricBundle;
  /** A published rubric of the course: the confirmation saves its next version. */
  base_rubric_version_id?: string;
  /** The model the calibration runs with (a course candidate); the server's default without it. */
  deployment_id?: string;
}

/** `RubricBundleConfirmation`. */
export interface RubricBundleConfirmation {
  rubric_version_id: string;
  golden_set_version_id: string;
  calibration_run_id: string;
  state: string;
  links?: { calibration_run?: string };
}

/** Stable `code` values of the authoring problems the screens decide on. */
export const AUTHORING_ERROR_CODES = [
  'EVALUATION_AUTHORING_BLOCKED',
  'AUTHORING_JOB_ACTIVE',
  'AUTHORING_PREFLIGHT_REQUIRED',
  'AUTHORING_CALIBRATION_UNAVAILABLE',
  'LLM_IDEMPOTENCY_KEY_REUSED',
  'RUBRIC_BUNDLE_INVALID',
  'RUBRIC_BUNDLE_SCHEMA_UNSUPPORTED',
  'LLM_RUBRIC_NAME_TAKEN',
  'LLM_RUBRIC_DUPLICATE_CONTENT',
  'LLM_RUBRIC_VERSION_UNCHANGED',
  'LLM_GOLDEN_SET_NAME_TAKEN',
  // Per-function policy (ADR-032): the platform AI of the authoring is off or needs the teacher key.
  'LLM_FUNCTION_OFF',
  'LLM_FUNCTION_REQUIRES_TEACHER_KEY',
  'LLM_TEACHER_KEY_UNAVAILABLE',
  'LLM_FALLBACK_CAP_REACHED',
  'LLM_FUNCTION_DEPENDENCY_UNAVAILABLE',
] as const;
export type AuthoringErrorCode = (typeof AUTHORING_ERROR_CODES)[number];

/** What to tell the teacher, and what to do, for each policy code of the authoring. */
export const AUTHORING_POLICY_MESSAGE_KEYS: Readonly<Partial<Record<AuthoringErrorCode, string>>> =
  {
    LLM_FUNCTION_OFF: 'courses.aiPolicy.teacher.authoring.off',
    LLM_FUNCTION_REQUIRES_TEACHER_KEY: 'courses.aiPolicy.teacher.authoring.requiresTeacherKey',
    LLM_TEACHER_KEY_UNAVAILABLE: 'courses.aiPolicy.teacher.authoring.teacherKeyUnavailable',
    LLM_FALLBACK_CAP_REACHED: 'courses.aiPolicy.teacher.authoring.fallbackCapReached',
    LLM_FUNCTION_DEPENDENCY_UNAVAILABLE: 'courses.aiPolicy.teacher.authoring.dependencyUnavailable',
  };
