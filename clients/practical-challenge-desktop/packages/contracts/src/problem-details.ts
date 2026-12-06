import { z } from 'zod';

/** Error shape of `application/problem+json` responses (CON-600). Consumers MUST branch on `type`. */
export interface ProblemDetails {
  readonly timestamp: string;
  readonly status: number;
  readonly error: string;
  readonly message: string;
  /** `https://tpi.utn.frc/errors/<slug>` */
  readonly type: string;
  readonly detail: string;
}

export const ERROR_TYPE_PREFIX = 'https://tpi.utn.frc/errors/';

/**
 * Slugs of the CON-600 table as the backend really emits them (the de facto contract; the ingestion
 * boundary refines the table: a malformed batch or a bad batch hash is `malformed`, and a replay is
 * `chain-break`). Unknown slugs are still tolerated: consumers branch on `type`, never on this list.
 */
export const KNOWN_ERROR_SLUGS = [
  'assessment-disabled',
  'pairing-code-invalid',
  'consent-required',
  'environment-not-eligible',
  'environment-required',
  'session-token-invalid',
  'session-revoked',
  'session-expired',
  'session-not-active',
  'attempt-not-active',
  'signature-invalid',
  'chain-break',
  'batch-too-large',
  'malformed',
  'idempotency-conflict',
  'event-id-conflict',
  'rate-limited',
  'service-overloaded',
  'ai-policy-unknown',
  'app-version-unsupported',
  'unsupported-contract-version',
  'access-denied',
] as const;

export type KnownErrorSlug = (typeof KNOWN_ERROR_SLUGS)[number];

/**
 * Slugs the session API of PR #77 emits that are NOT in the CON-600 table (reported as divergences
 * in `mock-server/README.md`). A consumer still branches on `type`, so these are first-class.
 */
export const IMPLEMENTATION_ERROR_SLUGS = [
  'validation-error',
  'malformed-request-body',
  'assessment-not-configured',
  'pairing-code-conflict',
  'session-not-found',
  'attempt-not-found',
] as const;

/**
 * Lenient envelope of a problem+json body: only `type` matters to a consumer, everything else is
 * optional so a gateway or proxy answer with a partial body is still classified.
 */
export const problemEnvelopeSchema = z.object({
  type: z.string(),
  status: z.number().optional(),
  message: z.string().optional(),
  detail: z.string().optional(),
});

/** Extracts the slug of a problem+json body of unknown shape, or `undefined`. Never throws. */
export function problemSlugOf(body: unknown): string | undefined {
  const parsed = problemEnvelopeSchema.safeParse(body);
  return parsed.success ? errorSlug(parsed.data.type) : undefined;
}

/**
 * Why the backend revoked a session: the `revocation_reason` extension member of a
 * `session-revoked` answer (shared contracts 1.2-draft, CON-600).
 */
export const REVOCATION_REASONS = ['SUPERSEDED', 'LOGOUT', 'ADMIN', 'TECHNICAL_ABORT'] as const;
export type RevocationReason = (typeof REVOCATION_REASONS)[number];

/**
 * Reads the `revocation_reason` of a problem body of unknown shape. Anything that is not one of the
 * known reasons is `undefined`, so an older backend (no member) or a garbled value changes nothing.
 * Never throws.
 */
export function revocationReasonOf(body: unknown): RevocationReason | undefined {
  if (typeof body !== 'object' || body === null) {
    return undefined;
  }
  const value = (body as Record<string, unknown>)['revocation_reason'];
  return (REVOCATION_REASONS as readonly unknown[]).includes(value)
    ? (value as RevocationReason)
    : undefined;
}

/**
 * Slugs for a missing or invalid authentication. The micro emits `unauthenticated` while the
 * API gateway emits `not-authenticated`; both mean the same and are NOT in the CON-600 table.
 */
export const UNAUTHENTICATED_SLUGS = ['unauthenticated', 'not-authenticated'] as const;

const SLUG_PATTERN = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

/** Extracts `<slug>` from `https://tpi.utn.frc/errors/<slug>`. Unknown slugs are returned as-is. */
export function errorSlug(type: string): string | undefined {
  if (!type.startsWith(ERROR_TYPE_PREFIX)) {
    return undefined;
  }
  const slug = type.slice(ERROR_TYPE_PREFIX.length);
  return SLUG_PATTERN.test(slug) ? slug : undefined;
}

export function isKnownErrorSlug(slug: string): slug is KnownErrorSlug {
  return (KNOWN_ERROR_SLUGS as readonly string[]).includes(slug);
}

/** True for `unauthenticated` (micro) and `not-authenticated` (gateway). */
export function isUnauthenticatedSlug(slug: string): boolean {
  return (UNAUTHENTICATED_SLUGS as readonly string[]).includes(slug);
}
