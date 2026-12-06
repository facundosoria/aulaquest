import { HttpErrorResponse } from '@angular/common/http';

import { ModelLimitsFields } from './capability-limits.models';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { KeyFunds } from '../../17-ai-consumption/data-access/ai-consumption.models';

/**
 * Where an LLM provider key lives: the whole platform (ADMIN), one course (legacy course keys),
 * or the calling teacher ("Mis claves", usable in every course they teach). Same screens and the
 * same API shapes for all three (ADR-027 and its 16/10 amendment).
 */
export type LlmScope =
  | { readonly kind: 'global' }
  | { readonly kind: 'course'; readonly courseId: string }
  | { readonly kind: 'mine' };

/** Platform-wide scope. */
export const GLOBAL_SCOPE: LlmScope = { kind: 'global' };

/** The calling teacher's own keys ("Mis claves"). */
export const MINE_SCOPE: LlmScope = { kind: 'mine' };

/** Longest secret a key field accepts: room for a service-account JSON, not for an endless paste. */
export const SECRET_MAX_LENGTH = 4096;

/** A field an installed protocol asks for when adding a provider (`GET /llm/admin/providers`). */
export interface CredentialField {
  readonly key: string;
  readonly label: string;
  readonly secret: boolean;
  readonly required: boolean;
  readonly hint: string | null;
}

/** An installed protocol (adapter): openai-compatible, anthropic, gemini, onnx-local... */
export interface ProviderProtocol {
  readonly key: string;
  readonly displayName: string;
  readonly credentialFields: readonly CredentialField[];
}

/** Model type: the Embeddings function only accepts `embedding` models, the rest only `chat`. */
export type ModelKind = 'chat' | 'embedding' | 'moderation';

/** A model registered for a provider. */
export interface ProviderModel extends ModelLimitsFields {
  readonly id: string;
  readonly modelId: string;
  readonly kind: ModelKind;
}

/** "Used by": a function that uses one of the provider's models, globally or in a course. */
export interface ProviderUsage {
  readonly function: string;
  readonly role: string;
  readonly deploymentId: string;
  readonly modelId: string;
  readonly courseCohortId: string | null;
}

/** A configured provider as the card shows it. The key never comes back, only its mask. */
export interface ProviderCard {
  readonly id: string;
  readonly providerKey: string;
  readonly displayName: string;
  readonly configuration: Readonly<Record<string, string>>;
  readonly mask: string;
  readonly state: string;
  readonly createdAt: string;
  readonly rotatedAt: string | null;
  readonly models: readonly ProviderModel[];
  readonly usage: readonly ProviderUsage[];
  /** Approximate balance of the key [4.17.0]; absent or null when llm-service does not compute it. */
  readonly funds?: KeyFunds | null;
}

/** A model the provider offers, from a connection test. */
export interface DiscoveredModel {
  readonly modelId: string;
  readonly displayName: string;
  readonly kind: ModelKind;
  /** Functions llm-service suggests this model for (`tutor`, `evaluator`...); absent when none. */
  readonly recommendedFor?: readonly string[];
}

/** Result of "Probar conexión". */
export interface ConnectionTest {
  readonly latencyMs: number;
  readonly models: readonly DiscoveredModel[];
}

/** Status line of the providers screen. */
export interface SecretStoreStatus {
  readonly store: 'VAULT' | 'LOCAL';
  readonly reachable: boolean;
}

/** What the add-provider form sends. `secrets` travels once and is never kept. */
export interface NewProvider {
  readonly providerKey: string;
  readonly displayName: string;
  readonly configuration: Readonly<Record<string, string>>;
  readonly secrets: Readonly<Record<string, string>>;
}

/** Error codes the providers API returns in the `error` field of its RFC 7807 problems. */
export type ProviderErrorCode =
  | 'credential_duplicated'
  | 'credential_in_use'
  | 'model_limit'
  | 'secret_store_unavailable'
  | 'validation_error'
  | 'provider_unavailable';

/** What the screen needs from a failed call (problem+json, already camelCased). */
export interface ProviderProblem {
  readonly status: number;
  readonly error: ProviderErrorCode | null;
  readonly detail: string | null;
  /** Form field to mark on `credential_duplicated`: `display_name` or `baseUrl`. */
  readonly field: string | null;
  /** Who uses it, on `credential_in_use`. */
  readonly usages: readonly string[];
}

interface RawProblem {
  readonly error?: unknown;
  readonly detail?: unknown;
  readonly field?: unknown;
  readonly usages?: unknown;
}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null;

/** A problem body that arrived as text (a stream or another `responseType: 'text'` call). */
function asBody(raw: unknown): Record<string, unknown> {
  if (isRecord(raw)) {
    return raw;
  }
  if (typeof raw !== 'string') {
    return {};
  }
  try {
    const parsed: unknown = JSON.parse(raw);
    return isRecord(parsed) ? parsed : {};
  } catch {
    return {};
  }
}

const asString = (value: unknown): string | null =>
  typeof value === 'string' && value ? value : null;

/**
 * Reads a failed call. The Gateway's own errors (401/429/503/504) carry no `error` code; the
 * screen tells them apart by `status`.
 *
 * @param failure what the HTTP call threw
 * @returns the status, code, user-facing detail, field and usages
 */
export function toProviderProblem(failure: unknown): ProviderProblem {
  if (!(failure instanceof HttpErrorResponse) && !(failure instanceof ApiError)) {
    return { status: 0, error: null, detail: null, field: null, usages: [] };
  }
  const raw: unknown = failure instanceof ApiError ? failure.problem : failure.error;
  const body: RawProblem = asBody(raw);
  return {
    status: failure instanceof ApiError ? failure.problem.status : failure.status,
    error: asString(body.error) as ProviderErrorCode | null,
    detail: asString(body.detail),
    field: asString(body.field),
    usages: Array.isArray(body.usages)
      ? body.usages.filter((u): u is string => typeof u === 'string')
      : [],
  };
}

/**
 * @param status HTTP status of a failed connection test
 * @returns whether the provider refused the key (400/422); 401, 403, 404 and 429 are about the
 *   session, the permission or the rate, and 5xx or a network error may be transient
 */
export function isKeyRefusal(status: number): boolean {
  return status === 400 || status === 422;
}

/** @returns whether a protocol needs a key (ONNX local, for instance, does not) */
export function needsKey(protocol: ProviderProtocol): boolean {
  return protocol.credentialFields.some(field => field.secret);
}

/** @returns the protocol's base URL field, if it has one (openai-compatible does) */
export function hasBaseUrl(protocol: ProviderProtocol): boolean {
  return protocol.credentialFields.some(field => field.key === 'baseUrl');
}

/**
 * @param fn function code as llm-service sends it ("TUTOR", "EVALUATOR")
 * @param i18n translation port
 * @returns its translated name ("Tutor"), or a generic name when there is no translation: the code
 *   is an identifier and is never shown
 */
export function functionName(fn: string, i18n: Pick<Translator, 't'>): string {
  const key = `admin.llm.functions.${fn}.name`;
  const name = i18n.t(key);
  return name === key ? i18n.t('admin.llm.functions.unknownName') : name;
}

/**
 * "Tutor · Principal", "Tutor · Respaldo 1": how the "Usado por" chips read. llm-service sends the
 * function as a code and the role in Spanish ("principal", "respaldo 1", "candidato").
 *
 * @param usage one usage of the provider
 * @param i18n translation port
 * @returns the translated function and role, without the course
 */
export function usageLabel(usage: ProviderUsage, i18n: Pick<Translator, 't'>): string {
  const backup = /^respaldo (\d+)$/.exec(usage.role);
  let role = usage.role;
  if (usage.role === 'principal') {
    role = i18n.t('admin.llm.functions.principal');
  } else if (backup) {
    role = i18n.t('admin.llm.functions.backup', { n: backup[1] });
  } else if (usage.role === 'candidato') {
    role = i18n.t('admin.llm.functions.candidateRole');
  }
  return `${functionName(usage.function, i18n)} · ${role}`;
}

/** What `keyDateText` needs from the translation port. */
interface Translator {
  t(key: string, params?: Record<string, string | number>): string;
  locale(): string;
}

/**
 * "Rotada el 02/10/2026" when the key was rotated, "Cargada el 11/08/2026" otherwise.
 *
 * @param card the provider
 * @param i18n translation port
 * @param formatDay the day of an instant with the system settings (`RegionalFormatService.date`),
 *   so the pattern of SYS-03 and the zone of SYS-02 apply
 * @returns the line under the mask, or an empty string when the provider carries no date
 */
export function keyDateText(
  card: Pick<ProviderCard, 'createdAt' | 'rotatedAt'>,
  i18n: Pick<Translator, 't'>,
  formatDay: (value: string) => string,
): string {
  const instant = card.rotatedAt ?? card.createdAt;
  if (!instant) {
    return '';
  }
  return i18n.t(
    card.rotatedAt ? 'admin.llm.providers.card.rotatedAt' : 'admin.llm.providers.card.createdAt',
    { date: formatDay(instant) },
  );
}

/** Result of the last "Probar conexión" of a provider. */
export type ProviderTestState =
  | { readonly status: 'running' }
  | { readonly status: 'ok'; readonly latencyMs: number }
  | { readonly status: 'error'; readonly message: string };

/** A badge of the provider status. */
export interface ProviderBadge {
  readonly tone: 'success' | 'danger' | 'neutral';
  readonly text: string;
}

/**
 * The state llm-service reports for the credential: "Activo", "Deshabilitado", or a neutral
 * badge that names a state this screen does not know yet, never a green one.
 *
 * @param state `state` of the provider
 * @param i18n translation port
 * @returns the badge of the state
 */
export function providerStateBadge(state: string, i18n: Pick<Translator, 't'>): ProviderBadge {
  switch (state) {
    case 'ACTIVE':
      return { tone: 'success', text: i18n.t('admin.llm.providers.status.active') };
    case 'DISABLED':
      return { tone: 'neutral', text: i18n.t('admin.llm.providers.status.disabled') };
    default:
      return {
        tone: 'neutral',
        text: i18n.t('admin.llm.providers.status.unknown', { state: state || '—' }),
      };
  }
}

/**
 * The finished result of the last connection test, or null while it runs or when there is none.
 *
 * @param test result of the last test
 * @param i18n translation port
 * @returns the badge of the result
 */
export function providerTestBadge(
  test: ProviderTestState | null,
  i18n: Pick<Translator, 't'>,
): ProviderBadge | null {
  if (test?.status === 'error') {
    return { tone: 'danger', text: test.message };
  }
  if (test?.status === 'ok') {
    return { tone: 'success', text: i18n.t('admin.llm.common.testOk', { ms: test.latencyMs }) };
  }
  return null;
}

/**
 * Name of a model type. A type llm-service adds later shows as it comes, not as "Chat".
 *
 * @param kind `kind` of the model
 * @param i18n translation port
 * @returns the translated type
 */
export function modelKindLabel(kind: string, i18n: Pick<Translator, 't'>): string {
  if (kind === 'chat') {
    return i18n.t('admin.llm.providers.detail.kindChat');
  }
  if (kind === 'embedding') {
    return i18n.t('admin.llm.providers.detail.kindEmbedding');
  }
  return kind || '—';
}

/** How much of the loaded balance of a key is spent, for the bar of the card and the detail. */
export interface KeyFundsMeter {
  /** Share of the loaded balance already spent, 0 to 100. */
  readonly percent: number;
  /** Nothing is left: the provider will refuse the calls of the key. */
  readonly depleted: boolean;
  /** Colour of the bar: red once spent, amber from 80 % spent, the brand colour before. */
  readonly tone: 'primary' | 'gold' | 'danger';
}

/**
 * The bar of a key: only a key with a loaded balance has one.
 *
 * @param funds approximate balance of the key, when llm-service sends it
 * @returns the share spent, or null when no balance was ever loaded
 */
export function keyFundsMeter(funds: KeyFunds | null | undefined): KeyFundsMeter | null {
  if (!funds?.lastMovement) {
    return null;
  }
  const funded = Number(funds.fundedUsd);
  if (!(funded > 0)) {
    return null;
  }
  // `Number(null)` and `Number('')` are 0: a balance that did not arrive is not an empty one.
  const remaining = funds.remainingUsd ? Number(funds.remainingUsd) : NaN;
  if (!Number.isFinite(funded) || !Number.isFinite(remaining)) {
    return null;
  }
  const percent = Math.min(100, Math.max(0, Math.round(((funded - remaining) / funded) * 100)));
  const depleted = remaining <= 0;
  return { percent, depleted, tone: depleted ? 'danger' : percent >= 80 ? 'gold' : 'primary' };
}
