import { PercentString } from './ai-consumption.models';

/**
 * Semaphore of the monthly ceiling. The service only sends the percentage (`ceiling_used_pct`); the
 * Backoffice decides what is normal, worrying or critical, so the thresholds live here, named.
 */

/** Usage from which the month is worth watching. */
export const CEILING_WARNING_PCT = 70;

/** Usage from which the ceiling is about to run out. */
export const CEILING_CRITICAL_PCT = 90;

/** Usage from which the ceiling is spent: reached or passed. */
export const CEILING_EXCEEDED_PCT = 100;

/**
 * Full bar, the usage at which the ceiling is spent. A month may go over it, the bar never does.
 */
export const FULL_BAR = CEILING_EXCEEDED_PCT;

/**
 * How close the monthly ceiling is. `unknown` when the service sends no usable percentage: none, not
 * a number or a negative one, which a usage cannot be.
 */
export type CeilingLevel = 'ok' | 'warning' | 'critical' | 'exceeded' | 'unknown';

/**
 * Level of the usage of the ceiling. The percentage is only used to tell the level apart: it never
 * decides anything about an amount.
 *
 * @param usedPct usage as the service sends it (`"69.99"`).
 * @returns the level, `unknown` when there is no usable percentage.
 */
export function ceilingLevelOf(usedPct: PercentString | null | undefined): CeilingLevel {
  const used = toNumber(usedPct);
  if (used === null || used < 0) {
    return 'unknown';
  }
  if (used >= CEILING_EXCEEDED_PCT) {
    return 'exceeded';
  }
  if (used >= CEILING_CRITICAL_PCT) {
    return 'critical';
  }
  return used >= CEILING_WARNING_PCT ? 'warning' : 'ok';
}

/**
 * How much of the bar to fill.
 *
 * @param usedPct usage as the service sends it.
 * @returns the percentage between 0 and 100; an empty bar when there is no usable percentage.
 */
export function barValueOf(usedPct: PercentString | null | undefined): number {
  const used = toNumber(usedPct);
  return used === null ? 0 : Math.min(FULL_BAR, Math.max(0, used));
}

function toNumber(value: PercentString | null | undefined): number | null {
  if (value === null || value === undefined || value.trim() === '') {
    return null;
  }
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}
