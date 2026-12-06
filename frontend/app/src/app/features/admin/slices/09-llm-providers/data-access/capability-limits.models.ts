/**
 * Limits of a model (context window and tokenizer) that calibration needs. llm-service takes them
 * from the provider's catalog; when the provider does not publish them (OpenCode Go, OpenAI,
 * Anthropic) an administrator loads them by hand.
 */

/** Where the certified limits come from. */
export type CapabilityLimitsSource = 'PROVIDER' | 'MANUAL';

/** Flat fields of each model in llm-service (camelCased by the interceptor; contract 4.106.0). */
export interface ModelLimitsFields {
  /** Whether the model has a certified context window. Always sent. */
  readonly limitsCertified?: boolean;
  /** Origin of the certified limits; llm-service omits it when the model is not certified. */
  readonly limitsSource?: CapabilityLimitsSource;
}

/** Body of the manual load: same ranges as llm-service. */
export interface CapabilityLimitsInput {
  readonly contextWindowTokens: number;
  readonly tokenizerId: string;
  readonly reason: string;
}

/** What `PUT .../capability-limits` answers: the stored snapshot. */
export interface CapabilityLimitsSnapshot {
  readonly contextWindowTokens: number;
  readonly tokenizerId: string;
  readonly snapshotVersion?: number | string;
  readonly signature?: string;
  readonly observedAt?: string;
  readonly source: 'MANUAL';
  readonly declaredByUserId?: string;
  readonly reason?: string;
}

export const CONTEXT_WINDOW_MIN = 1024;
export const CONTEXT_WINDOW_MAX = 10_000_000;
export const REASON_MIN = 10;
export const REASON_MAX = 500;

/** A tokenizer the platform can count with: id sent to llm-service and its i18n label key. */
export interface TokenizerOption {
  readonly id: string;
  readonly labelKey: string;
}

/**
 * Tokenizers offered in the form: the only ids llm-service accepts (any other answers 400). The
 * generic one is the safe choice for models that are not OpenAI's.
 */
export const TOKENIZER_OPTIONS: readonly TokenizerOption[] = [
  { id: 'utf8-codepoint/4', labelKey: 'admin.llm.providers.limits.tokenizers.generic' },
  { id: 'jtokkit:o200k_base:ordinary', labelKey: 'admin.llm.providers.limits.tokenizers.o200k' },
  { id: 'jtokkit:cl100k_base', labelKey: 'admin.llm.providers.limits.tokenizers.cl100k' },
];

/** Visible state of a model's limits. */
export type LimitsState = 'provider' | 'manual' | 'missing';

/**
 * @param model what the model reports (`limitsCertified` / `limitsSource`)
 * @returns the state the panel shows: not certified (or no data) counts as missing
 */
export function limitsState(model: ModelLimitsFields | null | undefined): LimitsState {
  if (!model?.limitsCertified) {
    return 'missing';
  }
  return model.limitsSource === 'MANUAL' ? 'manual' : 'provider';
}

/** Field errors as i18n keys; empty when the value is valid. */
export interface LimitsFormErrors {
  readonly contextWindow: string | null;
  readonly tokenizer: string | null;
  readonly reason: string | null;
}

/**
 * @param contextWindow text typed in the context window field
 * @param tokenizerId chosen tokenizer
 * @param reason typed reason
 * @returns the error key of each field (null when valid), with the backend's ranges
 */
export function validateLimits(
  contextWindow: string,
  tokenizerId: string,
  reason: string,
): LimitsFormErrors {
  const text = contextWindow.trim();
  const tokens = Number(text);
  let windowError: string | null = null;
  if (!text) {
    windowError = 'admin.llm.providers.limits.errors.windowRequired';
  } else if (!Number.isInteger(tokens)) {
    windowError = 'admin.llm.providers.limits.errors.windowInteger';
  } else if (tokens < CONTEXT_WINDOW_MIN || tokens > CONTEXT_WINDOW_MAX) {
    windowError = 'admin.llm.providers.limits.errors.windowRange';
  }
  const length = reason.trim().length;
  let reasonError: string | null = null;
  if (!length) {
    reasonError = 'admin.llm.providers.limits.errors.reasonRequired';
  } else if (length < REASON_MIN) {
    reasonError = 'admin.llm.providers.limits.errors.reasonShort';
  } else if (length > REASON_MAX) {
    reasonError = 'admin.llm.providers.limits.errors.reasonLong';
  }
  return {
    contextWindow: windowError,
    tokenizer: tokenizerId ? null : 'admin.llm.providers.limits.errors.tokenizerRequired',
    reason: reasonError,
  };
}

/** @returns whether every field is valid */
export function limitsValid(errors: LimitsFormErrors): boolean {
  return !errors.contextWindow && !errors.tokenizer && !errors.reason;
}

/**
 * @param status HTTP status of a failed save or removal
 * @returns the i18n key that explains it (409 `PROVIDER_LIMITS_PUBLISHED`, the only conflict these routes answer: the provider already
 *   publishes the data and it is never overwritten or removed)
 */
export function limitsFailureKey(status: number): string {
  switch (status) {
    case 400:
      return 'admin.llm.providers.limits.errors.badRequest';
    case 403:
      return 'admin.llm.providers.limits.errors.forbidden';
    case 404:
      return 'admin.llm.providers.limits.errors.notFound';
    case 409:
      return 'admin.llm.providers.limits.errors.providerPublishes';
    default:
      return 'admin.llm.providers.limits.errors.failed';
  }
}
