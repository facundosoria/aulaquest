import type { RetentionClass } from '../../../core/models/llm-retention.model';
import type { StudentKeyPracticeMode } from '../../courses/data-access/student-key-policy.models';

/**
 * Provider an organization admits for a student's own key. The id is dynamic (any provider the
 * admin enabled), so nothing here lists providers: the list comes from the backend.
 */
export interface AssistantKeyProvider {
  readonly provider: string;
  readonly label: string;
  readonly providerLabel?: string;
  /** The least favorable retention of the provider's models; a missing value is read as UNKNOWN. */
  readonly retentionClass?: RetentionClass;
  /** Present only when the key format is validated for the provider (for example `sk-`). */
  readonly keyPrefix?: string;
}

/** Why the last use of a stored key failed; `null` while the key works. */
export type AssistantKeyFailureReason =
  'STUDENT_KEY_INVALID' | 'STUDENT_KEY_QUOTA' | 'STUDENT_KEY_FAILED';

export type AssistantKeyStatus = 'ACTIVE' | 'FAILING' | 'SUSPENDED';

/** 1 is the primary key, 2 the backup. */
export type AssistantKeyPriority = 1 | 2;

/** A stored key as llm-service returns it: only the mask, never the key. */
export interface AssistantKeyItem {
  readonly provider: string;
  /** Name to show; absent in the answer of a PUT, where the admitted list names it. */
  readonly providerLabel?: string;
  /** `false` when the provider is no longer offered: the key is kept and deletable, never used. */
  readonly offered?: boolean;
  readonly maskedKey: string;
  readonly status: AssistantKeyStatus;
  readonly priority: AssistantKeyPriority;
  readonly lastFailureReason: AssistantKeyFailureReason | null;
  readonly lastFailureAt: string | null;
  readonly consentVersion: string | null;
  readonly createdAt: string | null;
  readonly rotatedAt: string | null;
  readonly lastUsedAt: string | null;
}

/** `GET /llm/me/assistant-key`. */
export interface AssistantKeyOverview {
  readonly admittedProviders: readonly AssistantKeyProvider[];
  readonly consentVersion: string;
  readonly keys: readonly AssistantKeyItem[];
  /** Whether the organization still offers student keys; a missing value is read as `true`. */
  readonly studentKeysEnabled?: boolean;
  /**
   * Client side, set only when the courses were read in several chunks: the course ids of the
   * chunk that admits each provider, which is the scope its save and test must send.
   */
  readonly courseScopes?: Readonly<Record<string, readonly string[]>>;
}

/** `POST .../connection-test` answer when the provider accepts the key. */
export interface AssistantKeyConnectionTest {
  readonly ok: boolean;
  readonly latencyMs: number | null;
}

/**
 * Reasons this screen words itself (`profile.assistantKey.feedback.errors.*`). The other
 * `STUDENT_KEY_REASONS` of core use the shared `errors.byReason.*` message.
 */
export const ASSISTANT_KEY_ERROR_REASONS = [
  'STUDENT_KEY_CONSENT_REQUIRED',
  'STUDENT_KEY_INVALID',
  'STUDENT_KEY_QUOTA',
  'STUDENT_KEY_FAILED',
] as const;

export const ASSISTANT_KEY_ERROR_CODES = [
  'LLM_STUDENT_KEY',
  'LLM_STUDENT_KEY_RATE_LIMITED',
  'VALIDATION_ERROR',
] as const;

export type AssistantKeyErrorCode = (typeof ASSISTANT_KEY_ERROR_CODES)[number];

/** `errors[].code` of a 422 VALIDATION_ERROR on the key field. */
export const ASSISTANT_KEY_FIELD_CODES = ['STUDENT_KEY_FORMAT', 'STUDENT_KEY_LENGTH'] as const;

export type AssistantKeyErrorReason = (typeof ASSISTANT_KEY_ERROR_REASONS)[number];

export type AssistantKeySource = 'STUDENT_PRIMARY' | 'STUDENT_BACKUP' | 'SYSTEM' | 'NONE';

export type SkippedKeyReason =
  | 'provider_not_admitted'
  | 'no_model_for_function'
  | 'suspended'
  | 'failing'
  | 'quota_cooldown'
  | 'retention_not_allowed';

export interface SkippedKey {
  readonly provider: string;
  readonly reason: SkippedKeyReason;
}

export type AssistanceLevel = 'SOCRATIC_TUTOR' | 'ASSISTED' | 'AGENT';

/** Why a function does not answer at a level. */
export type EffectiveReason =
  'FUNCTION_DISABLED' | 'FUNCTION_TEACHER_KEY_ONLY' | 'MODERATOR_UNAVAILABLE' | 'NO_MODEL_ASSIGNED';

/** `GET /llm/me/assistant-key/courses?course_ids=…`. */
export interface AssistantKeyCourseView {
  readonly offeredProviders: readonly string[];
  readonly courses: readonly AssistantKeyCourse[];
}

export interface AssistantKeyCourse {
  readonly courseId: string;
  /** The mode in force today: `SYSTEM_ONLY` when no level can use a student's key. */
  readonly practiceMode: StudentKeyPracticeMode;
  /** The mode the teacher set; differs from `practiceMode` when BYOK is useless in the course. */
  readonly configuredPracticeMode?: StudentKeyPracticeMode;
  /** `false`: no key of the student can be used in this course, so none is offered for it. */
  readonly byokAvailable?: boolean;
  readonly admittedProviders: readonly string[];
  readonly levels: readonly AssistantKeyCourseLevel[];
}

export interface AssistantKeyCourseLevel {
  readonly assistance: AssistanceLevel;
  readonly source: AssistantKeySource;
  readonly provider: string | null;
  readonly skippedKeys: readonly SkippedKey[];
  readonly unavailableReason: EffectiveReason | null;
  /** `false`: this level never uses the student's key (function off, no moderator, teacher key). */
  readonly byokApplicable?: boolean;
}

/** Provider id of the student's ChatGPT account (Codex): connected by device login, never by API key. */
export const CHATGPT_CODEX_PROVIDER = 'chatgpt-codex';

/** `POST .../chatgpt-codex/device-authorization` answer. */
export interface ChatGptCodexDeviceAuthorization {
  /** Opaque, single use. Never shown, logged or stored outside memory. */
  readonly loginHandle: string;
  readonly userCode: string;
  readonly verificationUri: string;
  readonly intervalSeconds: number;
  readonly expiresAt: string;
}

export type ChatGptCodexPollStatus = 'PENDING' | 'CONNECTED';

/** `POST .../chatgpt-codex/device-authorization/poll` answer; `key` only when `CONNECTED`. */
export interface ChatGptCodexPoll {
  readonly status: ChatGptCodexPollStatus;
  readonly key?: AssistantKeyItem;
}
