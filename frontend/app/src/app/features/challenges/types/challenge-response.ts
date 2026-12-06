import { ChallengeSettings } from './challenge-settings';

export type ChallengeStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED';
export type ChallengeType = 'THEORETICAL' | 'PRACTICAL';
export type ChallengeDifficulty = 'BASIC' | 'MEDIUM' | 'ADVANCED';

/**
 * Attempt type the Motor accepts. The server decides it from the Roadmap gate, so this only
 * types the payload and the values read back.
 */
export type AttemptType = 'NORMAL' | 'LIVES' | 'LLM' | 'EXAM';

/**
 * Motor's derived phase of an async practical attempt (contract revision 1.1). It is nullable:
 * normal academic closures and old Motors do not send it.
 */
export type ProvisioningPhase =
  | 'PREPARING_WORKSPACE'
  | 'WAITING_FOR_DESKTOP'
  | 'ACTIVATING'
  | 'ACTIVE'
  | 'COMPENSATION_NOT_REQUIRED'
  | 'COMPENSATION_PENDING'
  | 'COMPENSATION_CONFIRMED'
  | 'COMPENSATION_REJECTED';

export interface StartAttemptRequest {
  courseId: string;
  nodeId: string;
  attemptType: AttemptType;
  /**
   * `false` when the student chose to enter without items: the Motor stores the choice and asks
   * Accounting to reserve none (attempt-opening 2.6.0, engine #407). Absent keeps the default,
   * which reserves the equipped items the challenge allows.
   */
  useItems?: boolean;
}

export interface StartAttemptResponse {
  attemptId: string;
  challengeId: string;
  status: string;
  /** Null while the attempt is pending; one of the `ProvisioningPhase` values on this revision. */
  provisioningPhase?: ProvisioningPhase | null;
  /** Null while pending; the authoritative pair only after activation. */
  startedAt?: string | null;
  /** Null while pending and for an unlimited active attempt. */
  expiresAt?: string | null;
  /**
   * Items Accounting reserved for the attempt, new or resumed (Motor #407); empty when it
   * reserved none, absent on a Motor that does not send them yet. Preparation reserves nothing.
   */
  reservedItems?: { itemInstanceId: string; itemEffect: string | null }[];
}

/**
 * Motor's read of the attempt lifecycle (`GET .../intentos/{attemptId}`). It proves the identity
 * while Practical has no row yet and is the only truth for the technical compensation of an
 * aborted attempt. Preparation phase detail still comes from Practical's student session-status,
 * which proves the live desktop once it answers.
 */
export interface AttemptLifecycleResponse {
  attemptId: string;
  status: string;
  provisioningPhase?: ProvisioningPhase | null;
  startedAt?: string | null;
  expiresAt?: string | null;
  /**
   * Stable code of why Practical refused to prepare the repository, when it did (for example
   * `PRACTICAL_BUG_FIX_BASELINE_NOT_READY`). Absent when there is none: successful attempts, and
   * older Motors that do not send it.
   */
  workspacePreparationError?: string | null;
  /** HTTP status of that refusal; absent together with `workspacePreparationError`. */
  workspacePreparationHttpStatus?: number | null;
}

/**
 * Individual representation of a Challenge entity.
 */
export interface Challenge {
  id: string; // UUID
  authorId: string; // authoring professor UUID
  type: ChallengeType;
  status: ChallengeStatus;
  incomplete: boolean; // true while the current version has no material yet
  currentVersion: number;
  title: string;
  description: string | null;
  difficulty: ChallengeDifficulty;
  mandatory: boolean;
  retries: number;
  approvalThreshold: number; // within the score scale of the version (settings.maxScore)
  dueDate?: string | null; // submission deadline (LocalDateTime, no time zone)
  opensAt?: string | null; // opening date (LocalDateTime); null opens as soon as it is published
  contentReference?: string | null; // material reference (null while the challenge is incomplete)
  createdAt: string; // ISO-8601 (LocalDateTime)
  settings?: ChallengeSettings;
  /**
   * Origen del desafío cuando el motor lo informa: `RECOVERY` para los generados por la
   * recuperación de vida. La biblioteca genérica no los muestra.
   */
  origin?: string | null;
}

/**
 * What the roadmap needs to know about a challenge it just linked to a node: who it is, what
 * kind, where it stands and how it is called. Read from the list or, when the challenge is not on
 * its newest page, from its identity and its versions.
 */
export type ChallengeLookup = Pick<Challenge, 'id' | 'type' | 'status' | 'title' | 'difficulty'>;

/**
 * Identity and lifecycle view returned by GET /challenges/{id}.
 * The engine deliberately leaves title, instructions and material out of it.
 */
export interface ChallengeCatalog {
  id: string; // UUID
  status: ChallengeStatus;
  currentVersion: number | null;
  type: ChallengeType;
}

/**
 * Paginated response structure returned by the challenges backend endpoint.
 */
export interface ChallengeResponse {
  content: Challenge[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/**
 * Query parameter filters supported by the GET /api/engine-challenge/challenges endpoint.
 */
export interface ChallengeQueryFilters {
  page?: number;
  size?: number;
  status?: string;
  type?: string;
  difficulty?: string;
  includeArchived?: boolean;
  /** Text matched, ignoring case, against the current title and description. */
  search?: string;
  /** Only mandatory challenges. */
  mandatoryOnly?: boolean;
  /** `true` lists challenges with confirmed content, `false` those without. */
  hasContent?: boolean;
}

/**
 * Payload required to create a new challenge in the engine-challenge microservice.
 * It carries no due date or opening date: Motor's create body (`ChallengeCreateRequest`) has
 * neither and drops them. Both are set afterwards with {@link UpdateChallengeRequest}.
 */
export interface CreateChallengeRequest {
  title: string;
  description: string;
  type: ChallengeType;
  difficulty: ChallengeDifficulty;
  retries: number;
  approvalThreshold: number;
  settings?: ChallengeSettings;
  /**
   * `false` keeps the challenge as a draft after creation (the Motor publishes it otherwise). Used by
   * the course import, which never publishes what the teacher has not reviewed.
   */
  autoPublish?: boolean;
  /**
   * Marks the challenge as the IDE tutorial (`ide_tutorial` on the wire): it never grants experience,
   * coins or lives, and its IDE starts in the guided mode. Only a practical workspace challenge may
   * carry it, only at creation, and it must reach Practical in the same creation (see
   * `PracticalAuthoringService.ensureFromMotor`): a mark on one side only leaves the challenge broken.
   */
  ideTutorial?: boolean;
  /**
   * Course cohort that owns a theoretical challenge. Motor stores it at creation, and the theoretical
   * service binds the first quiz to it instead of trusting the composing professor.
   */
  courseCohortId?: string;
}

/**
 * Payload required to update the status of a challenge in the engine-challenge microservice.
 */
export interface UpdateChallengeStatusRequest {
  status: ChallengeStatus;
  /** Only when publishing a challenge with a future opening date: open it now or keep the date. */
  opening?: ChallengeOpeningMode;
}

/** What publishing does with a future opening date. */
export type ChallengeOpeningMode = 'NOW' | 'SCHEDULED';

/** Opening date of a challenge, as the author reads it (`GET /challenges/{id}/opening`). */
export interface ChallengeOpening {
  opensAt: string | null;
}

/** Every field the engine reports in `changedFields`; each one has a `challengeHistory.fields` label. */
export const CHALLENGE_FIELD_CHANGES = [
  'TITLE',
  'DESCRIPTION',
  'DIFFICULTY',
  'MANDATORY',
  'RETRIES',
  'APPROVAL_THRESHOLD',
  'DUE_DATE',
  'CONTENT_REFERENCE',
  'OPENS_AT',
  'CLOSES_AT',
  'LATE_POLICY',
  'LATE_PENALTY_PERCENT',
  'TIME_LIMIT_MINUTES',
  'ON_TIME_LIMIT',
  'COOLDOWN_MINUTES',
  'GRADING_MODE',
  'MAX_SCORE',
  'THRESHOLD_INCLUSIVE',
  'SCORE_ROUNDING',
  'COUNTED_ATTEMPT',
  'RETRY_PENALTY_PERCENT',
  'COINS',
  'XP_MULTIPLIER',
  'QUALITY_VARIATION_ENABLED',
  'AI_ADJUSTMENT_ENABLED',
  'ITEMS_ALLOWED',
  'ALLOWED_ITEM_EFFECTS',
  'MAX_ITEMS_PER_ATTEMPT',
  'LIFE_AT_STAKE_POLICY',
  'RECOVERY_ALLOWED',
  'LLM_ALLOWED',
  'LLM_COMPLEXITY',
  'VISIBLE_BEFORE_OPEN',
  'RESULTS_VISIBILITY',
  'CORRECTION_RELEASE',
] as const;

export type ChallengeFieldChange = (typeof CHALLENGE_FIELD_CHANGES)[number];

/**
 * Historical version entry of a challenge returned by GET /challenges/{id}/versiones.
 */
export interface ChallengeVersion {
  id: string; // UUID
  versionNumber: number;
  title: string;
  description: string | null;
  difficulty: ChallengeDifficulty;
  mandatory: boolean;
  retries: number;
  approvalThreshold: number;
  dueDate?: string | null;
  contentReference?: string | null;
  changedFields: ChallengeFieldChange[];
  createdBy: string;
  createdAt: string;
  settings?: ChallengeSettings;
}

/**
 * Payload required to update a challenge definition (PUT /api/engine-challenge/challenges/{id}).
 */
export interface UpdateChallengeRequest {
  title: string;
  description: string;
  difficulty: ChallengeDifficulty;
  retries: number;
  approvalThreshold: number;
  dueDate?: string | null;
  /** The edit replaces the opening date: null clears it, so it must always carry the loaded one. */
  opensAt?: string | null;
  settings?: ChallengeSettings;
  baseVersion: number;
}

/**
 * Backoffice parameters the engine applies to what a professor configures
 * (GET /api/engine-challenge/challenges/authoring-parameters).
 */
export interface AuthoringParameters {
  /** PAR-13: highest retries a challenge may allow. */
  maxRetries: number;
  /** PAR-01: base experience by difficulty (easy, medium, hard). */
  xpByDifficulty: Record<string, number>;
  /** PAR-02: experience of a personalized challenge by complexity (low, medium, high). */
  xpByComplexity: Record<string, number>;
  /** PAR-04: quality and resolution-time variation, in percent. */
  qualityVariationPercent: number;
  /** PAR-05: bonus or penalty for the use of AI, in percent. */
  aiAdjustmentPercent: number;
  /** Revision of every parameter, keyed by its PAR code. */
  versions: Record<string, number>;
}
