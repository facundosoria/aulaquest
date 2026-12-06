/**
 * Retry delay rule of IDE-019, also applied to the retries the app originates (DSK-006):
 * exponential backoff with FULL jitter, `Retry-After` honored, and a cap.
 */
export interface BackoffPolicy {
  /** Ceiling of the first retry's jitter window. */
  readonly baseMs: number;
  /** Largest value of the exponential window. */
  readonly capMs: number;
  /** A `Retry-After` above this is clamped: waiting an hour to renew a 30 minute token is useless. */
  readonly maxRetryAfterMs: number;
}

export const DEFAULT_BACKOFF: BackoffPolicy = {
  baseMs: 1_000,
  capMs: 5 * 60_000,
  maxRetryAfterMs: 10 * 60_000,
};

/**
 * Retries after a LOST ANSWER: the request failed at the network level (reset, timeout), so the
 * server may have applied it. After a renewal the previous token stays valid for a short overlap
 * (60 s in the backend), so the app retries quickly, inside that window, before falling back to the
 * normal capped backoff.
 */
export interface QuickRetryPolicy {
  /** How many consecutive network failures are retried quickly. */
  readonly attempts: number;
  /** Jitter window of each quick retry: uniform in `[minMs, maxMs)`. */
  readonly minMs: number;
  readonly maxMs: number;
}

/** Three tries of 1-5 s each: they fit in the 60 s overlap even when every attempt times out first. */
export const DEFAULT_QUICK_RETRY: QuickRetryPolicy = { attempts: 3, minMs: 1_000, maxMs: 5_000 };

/** Delay of a quick retry: uniform in `[minMs, maxMs)`. */
export function quickRetryDelayMs(policy: QuickRetryPolicy, random: () => number): number {
  const spread = Math.max(0, policy.maxMs - policy.minMs);
  return policy.minMs + Math.floor(clamp01(random()) * spread);
}

/**
 * Delay before retry number `attempt` (0 for the first retry).
 *
 * - The window grows as `base * 2^attempt` up to `cap`; the wait is uniform in `[0, window)` (full
 *   jitter), so clients that fail together do not retry together.
 * - With `Retry-After`, the wait is at least that long PLUS the jitter ("at least 30 s plus
 *   jitter", IDE-019).
 *
 * @param random a function returning a number in `[0, 1)`; injected so tests control the jitter.
 */
export function backoffDelayMs(
  attempt: number,
  policy: BackoffPolicy,
  random: () => number,
  retryAfterSec?: number,
): number {
  const exponent = Math.min(Math.max(0, Math.trunc(attempt)), 30);
  const window = Math.min(policy.capMs, policy.baseMs * 2 ** exponent);
  const jitter = Math.floor(clamp01(random()) * window);
  if (retryAfterSec === undefined || !Number.isFinite(retryAfterSec) || retryAfterSec <= 0) {
    return jitter;
  }
  return Math.min(retryAfterSec * 1000, policy.maxRetryAfterMs) + jitter;
}

function clamp01(value: number): number {
  if (!Number.isFinite(value)) {
    return 0;
  }
  return Math.min(Math.max(value, 0), 0.999999999);
}
