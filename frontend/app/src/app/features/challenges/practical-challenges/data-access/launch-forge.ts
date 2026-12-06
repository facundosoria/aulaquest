/** How many gamified phrases the dictionary has for the creation of the repository. */
export const FORGE_PHRASE_COUNT = 8;
/** Time a phrase stays before the next one. */
export const FORGE_PHRASE_MS = 3_600;
/** Time the "ready" notice stays once the repository is created. */
export const FORGE_READY_VISIBLE_MS = 4_000;

/** Estimated duration of the creation, only to pace the bar: the backend reports no percentage. */
const EXPECTED_MS = 20_000;
/** The bar never claims it is done before the backend says so. */
const CEILING = 94;

/**
 * Progress of the bar while the repository is being created. It rises fast and then slows down, so
 * it never stalls and never reaches the end until the backend confirms the repository.
 * @param elapsedMs time since the creation started
 * @returns a percentage from 0 to the ceiling
 */
export function forgeProgress(elapsedMs: number): number {
  const ratio = (1 - Math.exp((-3 * Math.max(0, elapsedMs)) / EXPECTED_MS)) / (1 - Math.exp(-3));
  return Math.min(CEILING, Math.round(Math.min(1, ratio) * 100));
}

/**
 * Index of the next phrase, never the one just shown.
 * @param current index shown now
 * @param count how many phrases there are
 * @returns the next index
 */
export function nextPhraseIndex(current: number, count: number): number {
  return count <= 1 ? 0 : (current + 1) % count;
}
