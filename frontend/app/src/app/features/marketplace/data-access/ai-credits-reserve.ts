/**
 * Rules of the AI credits quota a professor reserves when publishing a package (guide MK2b).
 * Pure functions: the form reads the course pool, these tell what the typed values mean for it.
 */

/** Packages a quota may hold (llm-service rejects 0 and anything above 100.000). */
export const MAX_AI_CREDITS_PACKAGES = 100_000;

/** The slice of `GET /llm/courses/{C}/ai-budget/credits` the publish form reads. */
export interface AiCreditsPoolRead {
  /** Credits the course can still reserve: a string holding an integer. */
  readonly distributableCredits?: string | null;
  /** `false` when the course may not sell credits; absent on an llm-service older than LB5. */
  readonly marketSalesEnabled?: boolean | null;
}

/** What the form knows about the course pool; `null` credits means not known (yet). */
export interface AiCreditsPoolView {
  readonly distributable: number | null;
  /** `false` only when the pool says so: an absent field is unknown and keeps the type enabled. */
  readonly salesEnabled: boolean | undefined;
}

/** Why publishing is blocked, when it is. */
export type AiCreditsBlock = 'salesDisabled' | 'exceeds';

/**
 * The pool as the form reads it.
 * @param pool the answer of the pool read, when there is one
 * @returns the distributable credits (null unless a whole non-negative number) and the sales flag
 */
export function aiCreditsPoolView(pool: AiCreditsPoolRead | undefined | null): AiCreditsPoolView {
  const raw = pool?.distributableCredits;
  const distributable = typeof raw === 'string' && /^\d+$/.test(raw) ? Number(raw) : null;
  return {
    distributable:
      distributable !== null && Number.isSafeInteger(distributable) ? distributable : null,
    salesEnabled:
      typeof pool?.marketSalesEnabled === 'boolean' ? pool.marketSalesEnabled : undefined,
  };
}

/**
 * A whole number of packages from 1 to {@link MAX_AI_CREDITS_PACKAGES}, as typed.
 * @param text the field text
 * @returns the number, or null when the text is not a valid amount
 */
export function aiCreditsPackagesOf(text: string): number | null {
  const raw = text.trim();
  if (!/^\d{1,6}$/.test(raw)) return null;
  const value = Number(raw);
  return value >= 1 && value <= MAX_AI_CREDITS_PACKAGES ? value : null;
}

/**
 * Credits a publication takes out of the course pool: credits per package x packages.
 * @returns the reserve, or null while either amount is not valid
 */
export function aiCreditsReserveOf(
  packageCredits: number | null,
  packages: number | null,
): number | null {
  return packageCredits === null || packages === null ? null : packageCredits * packages;
}

/**
 * What stops the publication, if anything: a course that may not sell credits, or a reserve above
 * what the course has left. An unknown pool never blocks: the reservation itself answers then.
 * @param pool what the form knows about the course pool
 * @param reserve the credits the typed values would reserve, when valid
 * @returns the block, or null when the publication may go on
 */
export function aiCreditsBlockOf(
  pool: AiCreditsPoolView,
  reserve: number | null,
): AiCreditsBlock | null {
  if (pool.salesEnabled === false) return 'salesDisabled';
  return reserve !== null && pool.distributable !== null && reserve > pool.distributable
    ? 'exceeds'
    : null;
}
