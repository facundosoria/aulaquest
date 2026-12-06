/**
 * Timing and wording of the treasure chest's cooldown.
 *
 * Roadmap counts the remaining time in whole seconds, rounding down, so «0» can still mean
 * «not ready yet». These rules keep the panel from showing an empty time or staying stuck on it.
 */

/** How long after the cooldown should end before asking again: it covers the rounded-down second. */
export const CHEST_REFRESH_MARGIN_MS = 1500;

/** Retry delay when the status says «not ready» with no whole second left. */
export const CHEST_RETRY_MS = 1500;

/**
 * When to read the status again after a cooldown answer.
 * @param remainingSeconds the whole seconds Roadmap said are left (0 or less: about to end)
 * @returns the delay in milliseconds
 */
export function chestRefreshDelayMs(remainingSeconds: number): number {
  return remainingSeconds > 0 ? remainingSeconds * 1000 + CHEST_REFRESH_MARGIN_MS : CHEST_RETRY_MS;
}

/**
 * The time left, as the panel shows it. Never blank: under a minute reads as «1m».
 * @param remainingSeconds the whole seconds Roadmap said were left when it answered
 * @param elapsedSeconds the seconds that passed since that answer
 * @returns «2h 5m», «12m» or «1m»
 */
export function formatChestCooldown(remainingSeconds: number, elapsedSeconds: number): string {
  const totalSec = Math.max(0, remainingSeconds - elapsedSeconds);
  const hours = Math.floor(totalSec / 3600);
  const minutes = Math.floor((totalSec % 3600) / 60);
  return hours > 0 ? `${hours}h ${minutes}m` : `${Math.max(1, minutes)}m`;
}
