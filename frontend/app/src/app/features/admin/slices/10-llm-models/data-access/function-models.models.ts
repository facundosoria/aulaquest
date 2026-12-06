import { HttpErrorResponse } from '@angular/common/http';

import { ApiError } from '../../../../../core/models/problem-details.model';
import { ModelKind, ProviderCard } from '../../09-llm-providers/data-access/llm-provider.models';

/** The AI functions an admin or a teacher assigns a model to (llm-service `ModelFunction`). */
export type LlmFunction =
  | 'TUTOR'
  | 'MODERATOR'
  | 'EVALUATOR'
  | 'PRACTICAL_GRADER'
  | 'GENERATOR'
  | 'AUTHORING'
  | 'OPEN_ANSWER_GRADER'
  | 'AGENT'
  | 'CODE_AGENT'
  | 'EMBEDDING';

/**
 * What llm-service can recommend a model for: the card functions and the chat moderation, which is
 * assigned from its own card (`social_moderation`).
 */
export type RecommendedFor = LlmFunction | 'SOCIAL_MODERATION';

/** A function card: its key and which model kind it accepts. Names and texts come from i18n. */
export interface FunctionSpec {
  readonly key: LlmFunction;
  readonly kind: ModelKind;
  /** Only the platform assigns it: a course cannot override it (llm-service `COURSE_FUNCTIONS`). */
  readonly platformOnly?: boolean;
}

/** Same order as the approved mockup; the Generator goes after the Evaluator. */
export const FUNCTIONS: readonly FunctionSpec[] = [
  { key: 'TUTOR', kind: 'chat' },
  { key: 'AGENT', kind: 'chat' },
  { key: 'CODE_AGENT', kind: 'chat' },
  { key: 'MODERATOR', kind: 'chat' },
  { key: 'EVALUATOR', kind: 'chat' },
  { key: 'OPEN_ANSWER_GRADER', kind: 'chat' },
  { key: 'GENERATOR', kind: 'chat', platformOnly: true },
  { key: 'AUTHORING', kind: 'chat' },
  { key: 'PRACTICAL_GRADER', kind: 'chat' },
  { key: 'EMBEDDING', kind: 'embedding' },
];

/** The functions a course may override. */
export const COURSE_FUNCTIONS: readonly FunctionSpec[] = FUNCTIONS.filter(fn => !fn.platformOnly);

/** Functions configured as a failover chain (principal + backups) rather than a single model. */
export const CHAIN_FUNCTIONS: readonly LlmFunction[] = ['TUTOR', 'CODE_AGENT'];

/**
 * A platform function without a model answers 409 on `GET /llm/model-assignments/{function}`: its
 * card shows it empty. Any other failure (403, 5xx, network) is a real load error.
 *
 * @param error what the read failed with
 * @returns whether the function simply has no model assigned
 */
export function isUnassigned(error: unknown): boolean {
  return statusOf(error) === 409;
}

/**
 * The practical grader without a model answers 503 instead of 409: llm-service turns its "no model"
 * into a storage failure, and the Gateway retries it and answers its own 503. Until that is fixed,
 * a 503 on that read means "no model": saving a model takes another path and ends it.
 *
 * @param error what the practical grader read failed with
 * @returns whether to show its card empty
 */
export function isGraderUnassigned(error: unknown): boolean {
  const status = statusOf(error);
  return status === 409 || status === 503;
}

/**
 * The chat moderation without an assignment answers 404 on its candidates read (409, like the other
 * functions, is taken the same way): its card shows it empty. Any other failure is a load error.
 *
 * @param error what the chat moderation read failed with
 * @returns whether the chat moderation simply has no assignment
 */
export function isModerationUnassigned(error: unknown): boolean {
  const status = statusOf(error);
  return status === 404 || status === 409;
}

/**
 * The Code agent without a model answers 404 `LLM_MODEL_NOT_ASSIGNED` on its candidates read: its
 * card shows it empty, the agent is disabled. Any other failure is a load error.
 *
 * @param error what the Code agent read failed with
 * @returns whether the Code agent simply has no model assigned
 */
export function isCodeAgentUnassigned(error: unknown): boolean {
  return statusOf(error) === 404;
}

/**
 * A course that never had an exception answers 404 `LLM_COURSE_COHORT_NOT_FOUND` on its policy
 * history: it follows the organization, it is not a load error.
 *
 * @param error what the course history read failed with
 * @returns whether the course simply has no exception of its own
 */
export function isCourseWithoutException(error: unknown): boolean {
  return statusOf(error) === 404;
}

function statusOf(error: unknown): number | null {
  if (error instanceof ApiError) {
    return error.problem.status;
  }
  return error instanceof HttpErrorResponse ? error.status : null;
}

/** The Tutor and the Code agent take a principal and up to this many backups. */
export const MAX_BACKUPS = 2;

/**
 * A model the selectors offer, registered or only discovered. `ref` identifies it before it has a
 * deployment id: `credentialId|modelId`.
 */
export interface ModelChoice {
  readonly ref: string;
  readonly credentialId: string;
  readonly providerName: string;
  /** Protocol of the provider (`openai-compatible`...), which with `modelId` tells a model apart. */
  readonly providerKey: string;
  readonly modelId: string;
  /** Unknown for platform models seen from a course (the course list does not say it). */
  readonly kind: ModelKind | null;
  /** Null while the model is only discovered; registering it happens on save. */
  readonly deploymentId: string | null;
  /**
   * Every registered row of this model. Proposing an evaluator candidate registers the model once
   * more, so one model can be held by several rows: the screen lists it once and any of them
   * stands for it. `deploymentId` is the first.
   */
  readonly deploymentIds: readonly string[];
  readonly origin: 'platform' | 'course';
  /** Functions llm-service suggests this model for; only a visual hint. */
  readonly recommendedFor: readonly RecommendedFor[];
}

/** What a function card is editing: the principal and, for the Tutor, its backups. */
export interface FunctionDraft {
  readonly principal: string | null;
  readonly backups: readonly (string | null)[];
}

export const EMPTY_DRAFT: FunctionDraft = { principal: null, backups: [] };

/**
 * @param credentialId provider that offers the model
 * @param modelId the provider's model id
 * @returns the selector value of that model
 */
export function choiceRef(credentialId: string, modelId: string): string {
  return `${credentialId}|${modelId}`;
}

/** A model a connection test found, as the selectors need it. */
interface Discovered {
  readonly modelId: string;
  readonly kind: ModelKind;
  readonly recommendedFor?: readonly string[];
}

const FUNCTION_CODES: Readonly<Record<string, RecommendedFor>> = {
  tutor: 'TUTOR',
  evaluator: 'EVALUATOR',
  generator: 'GENERATOR',
  authoring: 'AUTHORING',
  moderator: 'MODERATOR',
  social_moderation: 'SOCIAL_MODERATION',
};

/**
 * @param values `recommended_for` as llm-service sends it (`tutor`, `evaluator`...)
 * @returns the functions it names; unknown values are ignored, a missing field gives none
 */
export function recommendedFunctions(values?: readonly string[]): RecommendedFor[] {
  return (values ?? []).flatMap(value => (FUNCTION_CODES[value] ? [FUNCTION_CODES[value]] : []));
}

/**
 * The recommendation is per model id: the same model is recommended in every provider that offers
 * it, registered or only discovered.
 *
 * @param discovered models each provider offers, by provider id
 * @returns the recommended functions of each model id
 */
function recommendationsOf(
  discovered: Readonly<Record<string, readonly Discovered[]>>,
): Map<string, RecommendedFor[]> {
  const byModel = new Map<string, RecommendedFor[]>();
  for (const model of Object.values(discovered).flat()) {
    const functions = recommendedFunctions(model.recommendedFor);
    if (functions.length) {
      byModel.set(model.modelId, [
        ...new Set([...(byModel.get(model.modelId) ?? []), ...functions]),
      ]);
    }
  }
  return byModel;
}

/**
 * Registered and discovered models of every provider, without repeats.
 *
 * @param cards providers of the scope
 * @param discovered models each provider offers (from a connection test), by provider id
 * @param origin where these providers live
 * @returns one choice per model
 */
/**
 * @param choice a model of the selectors
 * @param deploymentId a registered row
 * @returns whether that row is one of the ones this model stands for
 */
export function holds(choice: ModelChoice, deploymentId: string | null): boolean {
  return deploymentId !== null && choice.deploymentIds.includes(deploymentId);
}

export function choicesOf(
  cards: readonly ProviderCard[],
  discovered: Readonly<Record<string, readonly Discovered[]>>,
  origin: ModelChoice['origin'],
): ModelChoice[] {
  const recommended = recommendationsOf(discovered);
  return cards.flatMap(card => {
    // A model registered twice (a candidate of the evaluator is one more row) is listed once.
    const rows = new Map<string, (typeof card.models)[number][]>();
    for (const model of card.models) {
      rows.set(model.modelId, [...(rows.get(model.modelId) ?? []), model]);
    }
    const registered = [...rows.values()].map(([model, ...others]) => ({
      ref: choiceRef(card.id, model.modelId),
      credentialId: card.id,
      providerName: card.displayName,
      providerKey: card.providerKey,
      modelId: model.modelId,
      kind: model.kind,
      deploymentId: model.id,
      deploymentIds: [model.id, ...others.map(other => other.id)],
      origin,
      recommendedFor: recommended.get(model.modelId) ?? [],
    }));
    const known = new Set(card.models.map(model => model.modelId));
    const extra = (discovered[card.id] ?? [])
      .filter(model => !known.has(model.modelId))
      .map(model => ({
        ref: choiceRef(card.id, model.modelId),
        credentialId: card.id,
        providerName: card.displayName,
        providerKey: card.providerKey,
        modelId: model.modelId,
        kind: model.kind,
        deploymentId: null,
        deploymentIds: [],
        origin,
        recommendedFor: recommended.get(model.modelId) ?? [],
      }));
    return [...registered, ...extra];
  });
}

/**
 * Whether a model can be offered for a function. Platform models seen from a course carry no
 * kind; the back rejects a wrong one with 400.
 *
 * @param choice the model
 * @param kind what the function accepts
 * @returns whether it fits
 */
export function fitsKind(choice: ModelChoice, kind: ModelKind): boolean {
  return choice.kind === null || choice.kind === kind;
}

/**
 * The Tutor rule of the back: a principal, and every model from a different configured provider.
 *
 * @param draft the Tutor being edited
 * @param choices every model offered
 * @returns `missing`, `sameProvider` or null when it can be saved
 */
export function tutorProblem(
  draft: FunctionDraft,
  choices: readonly ModelChoice[],
): 'missing' | 'sameProvider' | null {
  const refs = [draft.principal, ...draft.backups];
  if (refs.some(ref => !ref)) {
    return 'missing';
  }
  const providers = refs.map(
    ref => choices.find(choice => choice.ref === ref)?.credentialId ?? ref,
  );
  return new Set(providers).size === providers.length ? null : 'sameProvider';
}

/**
 * @param a one draft
 * @param b another draft
 * @returns whether both pick the same models in the same order
 */
export function sameDraft(a: FunctionDraft, b: FunctionDraft): boolean {
  return (
    a.principal === b.principal &&
    a.backups.length === b.backups.length &&
    a.backups.every((ref, i) => ref === b.backups[i])
  );
}

/** A backup in llm-service payloads. */
export interface BackupEntry {
  readonly modelDeploymentId: string;
  readonly priority: number;
}

/** `GET /llm/model-assignments/tutor/candidates`. */
export interface TutorChain {
  readonly enabled?: boolean;
  readonly principalModelDeploymentId: string;
  readonly backups: readonly BackupEntry[];
}

/** `GET /llm/model-assignments/social_moderation/candidates`: the same chain as the Tutor's. */
export type ChatModerationChain = TutorChain;

/** The chat moderation takes a principal that decides and at most one backup (OpenAPI 4.6.0). */
export const MAX_CHAT_MODERATION_BACKUPS = 1;

/**
 * A warning that comes with a valid assignment without blocking it. The code is stable so the screen
 * picks its own text; it is never shown as it is.
 */
export interface AssignmentWarning {
  readonly code: 'EVALUATOR_B_SAME_FAMILY' | (string & {});
  readonly message?: string;
}

/** `GET /llm/model-assignments/{function}`. */
export interface SingleAssignment {
  readonly modelDeploymentId: string | null;
  /** Retained by the service for compatibility. */
  readonly inheritedFrom?: null;
  /** Present only when the assignment is valid but deserves a notice. */
  readonly warning?: AssignmentWarning | null;
}

/**
 * @param saved the answer of an assignment
 * @returns whether the second evaluator was assigned from the same model family as the principal
 */
export function hasSameFamilyWarning(saved: unknown): boolean {
  const warning = (saved as { warning?: AssignmentWarning | null } | null)?.warning;
  return warning?.code === 'EVALUATOR_B_SAME_FAMILY';
}

/** An evaluator deployment (`/llm/admin/evaluator-models/**`). */
export interface EvaluatorDeployment {
  readonly id: string;
  readonly credentialId: string;
  readonly credentialName: string;
  readonly modelId: string;
  readonly state: string;
  readonly createdAt: string;
  /** The candidate slot (1..3) it holds; absent for a model registered without one. */
  readonly candidateSlot?: number | null;
  /** When a test chat with it last succeeded. */
  readonly chatVerifiedAt?: string | null;
}

/** llm-service keeps at most three evaluator candidates, one per slot. */
export const EVALUATOR_CANDIDATE_SLOTS: readonly number[] = [1, 2, 3];

/**
 * A slot no candidate holds. Registering in a held slot archives its candidate, so the slot of the
 * evaluator in use is never offered even when the list misses it.
 *
 * @param candidates the evaluator candidates (`GET /llm/admin/evaluator-models`)
 * @param active the evaluator in use, if any
 * @returns the first free slot, or null when the three are taken
 */
export function freeEvaluatorSlot(
  candidates: readonly EvaluatorDeployment[],
  active: EvaluatorDeployment | null,
): number | null {
  const taken = new Set(
    [...candidates, ...(active ? [active] : [])]
      .map(candidate => candidate.candidateSlot)
      .filter((slot): slot is number => slot !== null && slot !== undefined),
  );
  return EVALUATOR_CANDIDATE_SLOTS.find(slot => !taken.has(slot)) ?? null;
}

/** llm-service refuses to calibrate a disabled candidate, so it is never reused. */
export const DISABLED_EVALUATOR_STATE = 'DISABLED';

/** The three candidate slots are taken: one must be dropped before proposing another model. */
export class NoFreeEvaluatorSlotError extends Error {
  /** @param droppable the candidates holding a slot, the evaluator in use left out */
  constructor(readonly droppable: readonly EvaluatorDeployment[]) {
    super('Every evaluator candidate slot is taken');
    this.name = 'NoFreeEvaluatorSlotError';
  }
}

/** What a course uses for a function (`GET /llm/courses/{id}/model-assignments`). */
export interface CourseAssignment {
  readonly function: LlmFunction;
  readonly source: 'COURSE' | 'GLOBAL';
  readonly principalModelDeploymentId: string | null;
  readonly backups: readonly BackupEntry[];
  readonly activationState: 'ACTIVE' | 'PENDING_CALIBRATION';
  /** Who changed it last in the course; the last assignment wins. Absent when GLOBAL. */
  readonly assignedByUserId?: string | null;
  /** When (ISO-8601). */
  readonly assignedAt?: string | null;
  /** Present only when the assignment is valid but deserves a notice. */
  readonly warning?: AssignmentWarning | null;
}

/** Why the platform cut a personal key: no balance left at the provider, or repeated failures. */
export type SuspendedReason = 'PROVIDER_ECONOMIC_QUOTA' | 'REPEATED_FAILURES';

/**
 * What a personal key can be activated for in a course. The generator is one per teacher; every
 * other use is one per course.
 */
export type PersonalKeyUse =
  | 'generator'
  | 'tutor'
  | 'moderator'
  | 'authoring'
  | 'practical_grader'
  | 'open_answer_grader'
  | 'agent'
  | 'code_agent'
  | 'evaluator'
  | 'embedding';

/**
 * A personal key activated in a course (`GET /llm/courses/{id}/personal-keys`). The generator is
 * one per teacher (only the requests of that teacher use it); the tutor is one per course (the
 * students use it). Another teacher only sees whose tutor it is, never key data.
 */
export interface PersonalKeyActivation {
  readonly function: PersonalKeyUse;
  readonly ownerUserId: string;
  readonly mine: boolean;
  /**
   * `UNAVAILABLE` when the key or the model was disabled or removed; `SUSPENDED` when the platform
   * cut the key (see `suspendedReason`). In both the platform answers meanwhile.
   */
  readonly status: 'ACTIVE' | 'UNAVAILABLE' | 'SUSPENDED';
  /** Why the key is suspended; only for its owner. */
  readonly suspendedReason?: SuspendedReason | null;
  /** When it was suspended (ISO-8601); only for its owner. */
  readonly suspendedAt?: string | null;
  /** Only for `REPEATED_FAILURES`: when the suspension ends by itself (ISO-8601). */
  readonly suspendedUntil?: string | null;
  /** Only for its owner. */
  readonly model?: {
    readonly modelDeploymentId: string;
    readonly modelId: string;
    readonly credentialId: string;
    readonly credentialName: string;
  } | null;
  /** `false` when the model is no longer admitted for grading; the platform answers meanwhile. */
  readonly allowed?: boolean;
  /** Last failed call with the key in the course in the last 24 h (ISO-8601), only for its owner. */
  readonly lastFailureAt?: string | null;
  /** Per-student cap in USD, only for its owner; `null` or absent: the historical rule applies. */
  readonly studentCapUsd?: number | null;
  /** Period the student cap is counted over, only for its owner. */
  readonly studentCapPeriod?: FallbackCapPeriod | null;
  /** Version of the data terms the owner accepted; `null` on activations that predate them. */
  readonly termsVersion?: string | null;
  /** When the owner accepted them (ISO-8601). */
  readonly termsAcceptedAt?: string | null;
  readonly updatedAt: string;
}

/** `GET /llm/personal-keys/terms`: the data terms in force, which a teacher accepts to activate a key. */
export interface PersonalKeyTerms {
  readonly version: string;
  readonly text: string;
  /** ISO-8601; the contract may not send it. */
  readonly publishedAt?: string | null;
}

/**
 * `GET .../personal-keys/embedding/reindex-estimate`: what turning the embedding key on (or off)
 * re-embeds, always with the new key. No money amount: the contract sends none.
 */
export interface EmbeddingReindexEstimate {
  /** Text chunks of the active documents of the course. */
  readonly chunksToReindex: number;
  /** `provider:model` the index is tied to now; null when the course has no index model. */
  readonly currentModel?: string | null;
}

/** Contract code of a model that does not give the vectors the index needs (or is not that kind). */
export const DEPLOYMENT_KIND_MISMATCH = 'LLM_DEPLOYMENT_KIND_MISMATCH';

/** Uses that carry no student, so a per-student cap makes no sense there. */
export const PERSONAL_KEY_USES_WITHOUT_STUDENT_CAP: readonly PersonalKeyUse[] = [
  'generator',
  'authoring',
  'embedding',
];

/** What a teacher sends with the model to activate a key: the terms and, optionally, the cap. */
export interface PersonalKeyActivationOptions {
  /** The version of the terms in force (mandatory). */
  readonly acceptTermsVersion: string;
  readonly studentCapUsd?: number | null;
  /** Required with `studentCapUsd`. */
  readonly studentCapPeriod?: FallbackCapPeriod | null;
  /** Confirms replacing the active activation of another teacher (one per course). */
  readonly replace?: boolean;
}

/** `PATCH .../student-cap` body: `studentCapUsd: null` removes the cap. */
export interface PersonalKeyStudentCap {
  readonly studentCapUsd: number | null;
  readonly studentCapPeriod: FallbackCapPeriod | null;
}

/** Codes of the personal-key activation flow that the screen answers itself. */
export const PERSONAL_KEY_TERMS_REQUIRED = 'LLM_PERSONAL_KEY_TERMS_REQUIRED';
export const PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED =
  'LLM_PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED';
export const PERSONAL_KEY_DEACTIVATION_FORBIDDEN = 'LLM_PERSONAL_KEY_DEACTIVATION_FORBIDDEN';

/** A course that overrides a function (`GET /llm/admin/course-model-overrides`). */
export interface CourseOverride {
  readonly function: LlmFunction;
  readonly courseCohortId: string;
  readonly activationState: 'ACTIVE' | 'PENDING_CALIBRATION';
}

/** A model a course may pick (`GET /llm/courses/{id}/model-deployments`). */
export interface CourseDeployment {
  readonly id: string;
  /** Protocol key (`openai-compatible`, `anthropic`...). */
  readonly provider: string;
  readonly modelId: string;
  readonly state: string;
  /** `chat` or `embedding`, so Embeddings only offers embedding models (OpenAPI 3.15.0). */
  readonly kind?: ModelKind;
  /** Key the model comes from; two keys of the same protocol are two providers. */
  readonly credentialId?: string;
  /** Name of the key the model comes from ("Groq A"). */
  readonly credentialName?: string;
  /**
   * `GLOBAL` (platform) or `COURSE` (course key). Since 2026-10-21 the back no longer lists `USER`
   * (personal keys); the type keeps it to drop one if an older back sends it.
   */
  readonly credentialScope?: 'GLOBAL' | 'COURSE' | 'USER';
  /** Deprecated: always false since the back stopped listing personal keys. */
  readonly mine?: boolean;
}

/**
 * Builds the selector choices of a course: its own keys' models, and every platform model the
 * course may pick that is not one of them.
 *
 * @param courseCards the course's own providers
 * @param discovered models each course provider offers, by provider id
 * @param deployments every model the course may pick
 * @returns the course choices first, then the platform ones
 */
export function courseChoicesOf(
  courseCards: readonly ProviderCard[],
  discovered: Readonly<Record<string, readonly Discovered[]>>,
  deployments: readonly CourseDeployment[],
): ModelChoice[] {
  const own = choicesOf(courseCards, discovered, 'course');
  const recommended = recommendationsOf(discovered);
  const ownIds = new Set(own.flatMap(choice => choice.deploymentIds));
  // The course functions never use a personal key (decision of 2026-10-21).
  const visible = deployments.filter(
    deployment => !ownIds.has(deployment.id) && deployment.credentialScope !== 'USER',
  );
  // Grouped by key, not by protocol: Groq A and OpenAI are both `openai-compatible`. A model that
  // the platform registered twice (an evaluator candidate is one more row) is listed once.
  const keyOf = (deployment: CourseDeployment): string =>
    `platform:${deployment.credentialId ?? deployment.credentialName ?? deployment.provider}`;
  const groups = new Map<string, CourseDeployment[]>();
  for (const deployment of visible) {
    const key = `${keyOf(deployment)}|${deployment.modelId}`;
    groups.set(key, [...(groups.get(key) ?? []), deployment]);
  }
  const platform = [...groups.values()].map(([deployment, ...others]) => ({
    ref: `platform|${deployment.id}`,
    credentialId: keyOf(deployment),
    providerName: deployment.credentialName ?? deployment.provider,
    providerKey: deployment.provider,
    modelId: deployment.modelId,
    kind: deployment.kind ?? null,
    deploymentId: deployment.id,
    deploymentIds: [deployment.id, ...others.map(other => other.id)],
    origin: 'platform' as const,
    recommendedFor: recommended.get(deployment.modelId) ?? [],
  }));
  return [...own, ...platform];
}

/** Whether students can chat with the course agent about course material. */
export interface CourseAgentSetting {
  readonly enabled: boolean;
  readonly updatedAt?: string | null;
  readonly updatedBy?: string | null;
}

/** How an organization covers an AI function (llm-service `FunctionAvailabilityPolicy`, ADR-032). */
export type FunctionMode = 'ORGANIZATION' | 'TEACHER_KEY_ONLY' | 'OFF';

/** The modes an admin picks from, in the order the selector shows them. */
export const FUNCTION_MODES: readonly FunctionMode[] = ['ORGANIZATION', 'TEACHER_KEY_ONLY', 'OFF'];

/**
 * Every function with a policy offers the three modes: the Code agent takes the teacher key like the
 * Tutor (tpi-llm V278).
 *
 * @param _fn the function of the policy
 * @returns the modes the administrator may pick for it
 */
export function modesOf(_fn: LlmFunction): readonly FunctionMode[] {
  return FUNCTION_MODES;
}

/** The modes that take effect on a date and warn the teachers; `ORGANIZATION` is immediate. */
export const SCHEDULED_MODES: readonly FunctionMode[] = ['TEACHER_KEY_ONLY', 'OFF'];

/** Days until a change to `TEACHER_KEY_ONLY` or `OFF` takes effect when the admin picks no date. */
export const DEFAULT_MODE_DELAY_DAYS = 7;

/** Hours a job without a key nor backup waits before it goes to manual grading. */
export const DEFAULT_AI_HOLD_HOURS = 72;

/** Period a fallback cap is counted over. */
export type FallbackCapPeriod = 'MONTH' | 'WEEK' | 'COURSE';

export const FALLBACK_CAP_PERIODS: readonly FallbackCapPeriod[] = ['MONTH', 'WEEK', 'COURSE'];

/**
 * Normalizes a fallback spending cap using the policy editor rule: a cap is active only when
 * `cap` is a finite number greater than zero and `period` is set.
 *
 * @param cap fallback cap amount in USD, if any
 * @param period period the cap is counted over, if any
 * @returns `{ amount, period }` when capped, or `null` when it reads as no cap
 */
export function fallbackCapOf(
  cap: number | null | undefined,
  period: FallbackCapPeriod | null | undefined,
): { amount: number; period: FallbackCapPeriod } | null {
  if (typeof cap !== 'number' || !Number.isFinite(cap) || cap <= 0 || !period) {
    return null;
  }
  return { amount: cap, period };
}

/**
 * `GET /llm/function-policies` item.
 * Social moderation has no policy: it is platform-wide and always `ORGANIZATION`.
 */
export interface FunctionPolicy {
  readonly function: LlmFunction;
  readonly mode: FunctionMode | null;
  readonly fallbackToOrganization: boolean;
  readonly fallbackCapUsd?: number | null;
  readonly fallbackCapPeriod?: FallbackCapPeriod | null;
  readonly aiHoldHours: number;
  /** Mode scheduled to apply at `pendingEffectiveAt`, if any. */
  readonly pendingMode?: FunctionMode | null;
  /** ISO-8601. */
  readonly pendingEffectiveAt?: string | null;
  readonly pendingRequestedBy?: string | null;
  /** ISO-8601. */
  readonly pendingRequestedAt?: string | null;
  /**
   * Fallback that applies together with the scheduled mode (OpenAPI 4.132.0). Null without a
   * scheduled change, or when it keeps the fallback in force.
   */
  readonly pendingFallbackToOrganization?: boolean | null;
  /** Cap of the scheduled fallback (OpenAPI 4.132.0). */
  readonly pendingFallbackCapUsd?: number | null;
  /** Period of the scheduled fallback cap (OpenAPI 4.132.0). */
  readonly pendingFallbackCapPeriod?: FallbackCapPeriod | null;
  /** 0 while the function has no row of its own. */
  readonly version: number;
  readonly updatedBy?: string | null;
  /** ISO-8601; null while the function has no row of its own. */
  readonly updatedAt: string | null;
  /** The function has no row and the default applies (OpenAPI 4.68.0 `is_default`). */
  readonly isDefault: boolean;
  readonly courseExceptions?: number;
}

/** A complete per-course function policy returned by the course exception endpoints. */
export interface CourseFunctionPolicy extends Omit<FunctionPolicy, 'function' | 'isDefault'> {
  readonly function: LlmFunction;
  readonly courseId: string;
  readonly courseName?: string | null;
  readonly pendingRemoval: boolean;
}

/** Request body for an atomic bulk update of course function exceptions. */
export interface BulkCourseFunctionPolicyChange extends FunctionPolicyChange {
  readonly courseIds: readonly string[];
  readonly versions?: Readonly<Record<string, number>>;
}

/** Request body for an atomic bulk removal of course function exceptions. */
export interface BulkCourseFunctionPolicyRemoval {
  readonly courseIds: readonly string[];
  readonly reason: string;
  readonly effectiveAt?: string | null;
  readonly versions?: Readonly<Record<string, number>>;
  readonly acknowledgeDependents?: boolean;
}

/** Aggregated impact of a bulk course policy operation. */
export interface BulkFunctionPolicyImpact extends FunctionPolicyImpact {
  readonly perCourse?: readonly {
    readonly courseId: string;
    readonly impact: FunctionPolicyImpact;
  }[];
}

/** Body of `PUT /llm/function-policies/{function}`. */
export interface FunctionPolicyChange {
  readonly mode: FunctionMode;
  /** ISO-8601. Omitted: now for `ORGANIZATION`, +7 days for the others. */
  readonly effectiveAt?: string | null;
  readonly fallbackToOrganization: boolean;
  readonly fallbackCapUsd?: number | null;
  readonly fallbackCapPeriod?: FallbackCapPeriod | null;
  readonly aiHoldHours?: number | null;
  /** Confirms the functions that depend on this one (the Moderator dialog). */
  readonly acknowledgeDependents?: boolean;
  readonly reason: string;
}

/** A function that depends on the one being changed, with the courses it reaches. */
export interface DependentFunction {
  readonly function: LlmFunction;
  readonly courses: number;
}

/** `GET /llm/function-policies/{function}/impact?mode=`: what changing the mode would do. */
export interface FunctionPolicyImpact {
  readonly function: LlmFunction;
  readonly mode: FunctionMode;
  readonly coursesAffected: number;
  /** Courses left without tutor or agent because of the Moderator dependency. */
  readonly coursesWithoutTutor?: number | null;
  readonly dependentFunctions?: readonly DependentFunction[] | null;
  readonly teacherKeysAffected?: number | null;
}

/** What a history entry records; `CANCELLED` is the one the plan fixes. */
export type FunctionPolicyAction = 'CHANGED' | 'SCHEDULED' | 'APPLIED' | 'CANCELLED' | 'REMOVED';

/** `GET /llm/function-policies/{function}/history` item (insert-only). */
export interface FunctionPolicyHistoryEntry {
  readonly action: FunctionPolicyAction;
  /** On `CANCELLED`, the change that was cancelled. */
  readonly mode?: FunctionMode | null;
  /** ISO-8601. */
  readonly effectiveAt?: string | null;
  readonly fallbackToOrganization: boolean;
  readonly fallbackCapUsd?: number | null;
  readonly fallbackCapPeriod?: FallbackCapPeriod | null;
  readonly aiHoldHours: number;
  readonly reason: string;
  /** Null when the system applied the change. */
  readonly changedBy?: string | null;
  /** ISO-8601. */
  readonly changedAt: string;
  readonly courseCohortId?: string | null;
}
