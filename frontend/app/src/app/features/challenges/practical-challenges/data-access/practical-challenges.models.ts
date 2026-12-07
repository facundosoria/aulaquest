import { LANGUAGE_REGISTRY } from './language-registry';
/**
 * Domain models for the practical-challenge attempt workspace (el equipo del módulo).
 *
 * These types mirror the raw camelCase DTOs returned by the
 * `tpi-practical-challenge` microservice. They are intentionally NOT wrapped
 * in the standard `ApiResponse`/`PaginatedResponse` envelopes because the
 * microservice returns bare objects and arrays.
 */

/**
 * Programming languages supported to solve a practical challenge.
 */
export enum ProgrammingLanguage {
  Java = 'JAVA',
  JavaScript = 'JAVASCRIPT',
  CSharp = 'CSHARP',
  /** Language of the SQL query challenges, and of nothing else. */
  Sql = 'SQL',
}

/**
 * Difficulty level of a practical challenge, reported by the Engine.
 */
export enum Difficulty {
  Basic = 'BASIC',
  Medium = 'MEDIUM',
  Advanced = 'ADVANCED',
}

/**
 * Type (modality) of practical challenge supported by the domain. It mirrors
 * the `ChallengeType` enum of the microservice, so every modality the API can
 * return is representable on the client.
 */
export enum ChallengeType {
  AlgorithmsWithAutomaticTests = 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
  Refactoring = 'REFACTORING',
  TimedHackathon = 'TIMED_HACKATHON',
  ArchitectureAndMicroservicesModeling = 'ARCHITECTURE_AND_MICROSERVICES_MODELING',
  CodeCompletion = 'CODE_COMPLETION',
  BugHunting = 'BUG_HUNTING',
  BugFixing = 'BUG_FIXING',
  VirtualPeerCodeReview = 'VIRTUAL_PEER_CODE_REVIEW',
  SokobanCodeGates = 'SOKOBAN_CODE_GATES',
  SqlQuery = 'SQL_QUERY',
}

/**
 * Status of a student's attempt.
 */
export enum AttemptStatus {
  Started = 'STARTED',
  Submitted = 'SUBMITTED',
}

/**
 * How an attempt is solved, decided by the backend per attempt and mirroring
 * its `ResolutionMode` enum: in the desktop app, or in the browser.
 */
export enum ResolutionMode {
  Workspace = 'WORKSPACE',
  Inline = 'INLINE',
}

/**
 * Full detail of an attempt, matching `AttemptDetailResponse`.
 *
 * Only student-visible fields are modelled: correction-reserved content is not
 * part of this contract and MUST NOT be requested or rendered.
 */
export interface AttemptDetail {
  readonly id: string;
  readonly practicalChallengeId: string;
  readonly challengeTitle: string;
  readonly statement: string;
  readonly challengeRepositoryUrl: string | null;
  readonly challengeVersionCommitSha: string | null;
  readonly status: AttemptStatus;
  /**
   * How this attempt is solved, so the screen opens the right one. Absent while practical does
   * not send it: the screen then asks the inline endpoint.
   */
  readonly resolutionMode?: ResolutionMode;
  readonly creationDatetime: string;
  /**
   * True when `statement` is the text the student was given when the attempt started. False for an
   * attempt that predates the snapshot: `statement` is then the current text and may differ. Absent
   * while the backend does not send it, which is read as "not recorded".
   */
  readonly statementFrozen?: boolean;
  /** Commit of the challenge when the attempt started; null when it was not recorded. */
  readonly statementChallengeSha?: string | null;
  /**
   * The mandatory condition the attempt is graded under, whatever its score. Present only for bug fixing
   * and refactoring. Absent for every other type, and for a backend that does not send it yet.
   */
  readonly mandatoryCondition?: AttemptMandatoryCondition;
}

/**
 * Which mandatory condition an attempt follows and the version of its rule pinned when it started. A bug-fixing
 * attempt without a version follows the historical rule (only the originally failing tests must pass).
 */
export interface AttemptMandatoryCondition {
  readonly kind: 'BUG_FIXING' | 'REFACTORING';
  readonly ruleVersion?: number;
}

/**
 * Full detail of a practical challenge, matching `PracticalChallengeResponse`.
 */
export interface PracticalChallengeDetail {
  /** Stored authoring destination, absent on legacy challenges. */
  readonly courseCohortId?: string | null;
  readonly id: string;
  readonly title: string;
  readonly statement: string;
  readonly difficulty: Difficulty;
  readonly type: ChallengeType;
  readonly language: ProgrammingLanguage | string;
  readonly repositoryUrl: string;
  readonly versionCommitSha: string;
  /** Frontend enum next to Java (`NONE`, `ANGULAR`, ...); absent means `NONE`. */
  readonly frontendKind?: string;
  /** Composition version the challenge was published with; absent for a legacy challenge. */
  readonly compositionVersion?: number | null;
  /** Function of a standalone JavaScript challenge (`BACKEND` or `FRONTEND`); absent otherwise. */
  readonly executionFunction?: string | null;
  /** Application persistence of a Java challenge (`H2`); absent for none. */
  readonly persistenceKind?: string | null;
  /** Web stack the challenge was created with; absent when it names none. */
  readonly stackId?: string | null;
  /** Whether the provisioned project lives under its backend component root. */
  readonly componentsLayout?: boolean | null;
}

/**
 * The three identifiers carried by a valid opening notice for a practical
 * attempt. They correspond to `desafioId` (challenge), `alumnoId` (student) and
 * `intentoId` (attempt).
 */
export interface AttemptOpenContext {
  readonly intentoId: string;
  readonly desafioId: string;
  readonly alumnoId: string;
}

/**
 * A file exposed by the Git workspace of an attempt, matching
 * `WorkspaceFileResponse`. It is projected to the editor root and never
 * carries the repository url or identifier.
 */
export interface WorkspaceFileDto {
  readonly path: string;
  readonly content: string;
}

/**
 * Body of a manual save or a submit, matching `WorkspaceSyncRequest`.
 */
export interface WorkspaceSyncRequest {
  readonly files: readonly WorkspaceFileDto[];
}

/**
 * Result of a manual save, matching `WorkspaceSyncResponse`.
 */
export interface WorkspaceSyncResult {
  readonly commitSha: string;
  readonly branch: string;
  readonly timestamp: string;
}

/**
 * Metadata for a saved workspace version. The API intentionally omits file
 * contents so history can be inspected without exposing reserved resources.
 */
export interface WorkspaceVersion {
  readonly commitSha: string;
  readonly message: string | null;
  readonly author: string | null;
  readonly committedAt: string | null;
}

/**
 * Lifecycle status of the evaluation of a submitted attempt. It mirrors the
 * evaluation status reported by the `tpi-practical-challenge` microservice:
 * `PARTIAL_PENDING` while the runner has not answered yet, and a final status
 * once the correction is stored.
 */
export enum EvaluationStatus {
  PartialPending = 'PARTIAL_PENDING',
  Completed = 'COMPLETED',
  NoCompile = 'NO_COMPILE',
  Error = 'ERROR',
}

/**
 * Outcome of a completed evaluation.
 */
export enum EvaluationVerdict {
  Passed = 'PASSED',
  NotPassed = 'NOT_PASSED',
}

/**
 * Why a correction ended in a status that is not a plain success. It mirrors
 * the `CorrectionReason` enum of the microservice, reported next to the
 * feedback so the cause can be told apart from the outcome.
 */
export enum CorrectionReason {
  StudentNoCompile = 'STUDENT_NO_COMPILE',
  EnvironmentCompileError = 'ENVIRONMENT_COMPILE_ERROR',
  StudentJvmExit = 'STUDENT_JVM_EXIT',
  EnvironmentUnexpectedExit = 'ENVIRONMENT_UNEXPECTED_EXIT',
  RetryExhausted = 'RETRY_EXHAUSTED',
}

/**
 * Evaluation result of a submitted attempt, matching `CorrectionResponse` of
 * the microservice. The quality is null while the evaluation is still pending;
 * the feedback is only revealed once the correction is final.
 */
export interface EvaluationResult {
  readonly attemptId: string;
  /** Base challenge of the attempt, and the variant it was drawn on (equal when there is no pool). */
  readonly challengeId?: string | null;
  readonly variantId?: string | null;
  readonly status: EvaluationStatus;
  readonly verdict: EvaluationVerdict | null;
  readonly quality: number | null;
  readonly reason: CorrectionReason | null;
  readonly feedback: readonly string[] | null;
  readonly evaluatedAt: string | null;
}

/**
 * Body used to send a student's question to the tutor associated with the
 * selected attempt.
 */
export interface TutorMessageRequest {
  readonly content: string;
  readonly currentCode?: string;
  /**
   * Material the student chose for this message (1 to 100 ids). It is not
   * stored by the backend, so it travels in every message; omitted when the
   * student chose nothing and the tutor uses all the allowed material.
   */
  readonly documentIds?: readonly string[];
}

/**
 * Maximum number of material ids the tutor accepts in one message.
 */
export const TUTOR_MAX_DOCUMENT_IDS = 100;

/**
 * One piece of course material the student can restrict the tutor to.
 */
export interface TutorMaterial {
  readonly id: string;
  readonly name: string;
}

/**
 * Material the tutor can use for an attempt: the unit of the challenge and
 * the previous ones, already filtered by the backend.
 */
export interface TutorMaterialsResponse {
  readonly items: readonly TutorMaterial[];
}

/**
 * Outcome returned by the tutor interaction contract.
 */
export type TutorState = 'completed' | 'blocked' | 'unavailable';

/**
 * Roles exposed by the tutor message contract.
 */
export enum TutorRole {
  Student = 'STUDENT',
  Tutor = 'TUTOR',
}

/**
 * Tutor message returned after a question is accepted by the backend.
 */
export interface TutorMessageResponse {
  readonly message?: string;
  readonly state?: TutorState;
  readonly conversationId?: string;
  readonly messageId?: string;
  readonly sessionId?: string;
  readonly role?: TutorRole;
  readonly content?: string;
  readonly createdAt?: string;
}

/**
 * Tutor conversation session associated with an attempt.
 */
export interface TutorSessionResponse {
  readonly attemptId: string;
  readonly sessionId: string;
}

/**
 * Result of a submission, matching `SubmitResponse`. Unlike a manual save, the
 * submit response also carries the evaluation status the backend triggered and
 * names the frozen instant `submissionDatetime`, leaving `timestamp` only to
 * the save response.
 */
export interface SubmitResult {
  readonly attemptId: string;
  readonly status: EvaluationStatus;
  readonly commitSha: string;
  readonly branch: string;
  readonly submissionDatetime: string;
}

/**
 * Modalities the attempt workspace can currently host. Every other modality of
 * the domain is modelled and labelled, but the resolution space does not
 * support its workflow yet, so the workspace must reject it explicitly instead
 * of rendering a partial one.
 */
export const SUPPORTED_PRACTICAL_MODALITIES: readonly ChallengeType[] = [
  ChallengeType.AlgorithmsWithAutomaticTests,
  ChallengeType.BugFixing,
  ChallengeType.ArchitectureAndMicroservicesModeling,
];

/**
 * Workspace modalities a professor can create from the challenge form: all of them are authored as
 * a Maven project with hidden tests. Bug fixing ships the code with the bug, and the backend runs
 * its tests against that code to know which ones the student has to make pass. Refactoring ships a
 * working starter whose hidden tests already pass, and the backend freezes its metrics as the
 * baseline the student has to improve.
 *
 * It is deliberately not the same list as {@link SUPPORTED_PRACTICAL_MODALITIES}: the deprecated
 * browser workspace does not host refactoring, which is solved in Desktop like the other workspace
 * modalities.
 */
export const CREATABLE_WORKSPACE_TYPES: readonly ChallengeType[] = [
  ChallengeType.AlgorithmsWithAutomaticTests,
  ChallengeType.BugFixing,
  ChallengeType.Refactoring,
  ChallengeType.ArchitectureAndMicroservicesModeling,
];

/**
 * Every type the challenge form can create: the workspace ones plus the SQL query, which is
 * solved in the browser and authored with an answer key instead of a project.
 */
export const CREATABLE_PRACTICAL_TYPES: readonly ChallengeType[] = [
  ...CREATABLE_WORKSPACE_TYPES,
  ChallengeType.SqlQuery,
  ChallengeType.VirtualPeerCodeReview,
];

/**
 * Every practical type the challenge form has a flow for, in the order it offers them. Which of them
 * a language accepts is what the technology catalog publishes for it (`challenge_types`), never a
 * rule kept here.
 */
export const FORM_PRACTICAL_TYPES: readonly ChallengeType[] = [
  ...CREATABLE_PRACTICAL_TYPES,
  ChallengeType.BugHunting,
  ChallengeType.CodeCompletion,
];

/**
 * Language a type is written in when it admits a single one.
 * @param type challenge type
 * @returns `SQL` for the SQL query, undefined for the types that follow the chosen language
 */
export const fixedLanguageOf = (
  type: string | null | undefined,
): ProgrammingLanguage | undefined =>
  type === ChallengeType.SqlQuery ? ProgrammingLanguage.Sql : undefined;

/**
 * Indicates whether a type is one the challenge form can create.
 * @param value challenge type chosen in the form
 * @returns whether the type is a creatable workspace type
 */
export const isCreatableWorkspaceType = (
  value: string | null | undefined,
): value is ChallengeType =>
  typeof value === 'string' && (CREATABLE_PRACTICAL_TYPES as readonly string[]).includes(value);

/**
 * Indicates whether a challenge type is one the attempt workspace can host.
 * @param value challenge type received from the API
 * @returns whether the modality is supported by the workspace
 */
export const isSupportedModality = (value: string | null | undefined): value is ChallengeType =>
  typeof value === 'string' &&
  (SUPPORTED_PRACTICAL_MODALITIES as readonly string[]).includes(value);

/**
 * End-user labels for every supported programming language.
 */
export const PROGRAMMING_LANGUAGE_LABELS: Readonly<Record<string, string>> = Object.fromEntries(
  Object.values(LANGUAGE_REGISTRY).map(language => [language.code, language.label]),
);

/**
 * Monaco language identifiers used to configure the embedded IDE for every
 * supported practical programming language.
 */
export const PROGRAMMING_LANGUAGE_MONACO_IDS: Readonly<Record<string, string>> = Object.fromEntries(
  Object.values(LANGUAGE_REGISTRY).map(language => [language.code, language.monacoId]),
);
