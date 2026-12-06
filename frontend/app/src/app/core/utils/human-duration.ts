/** Seconds in a minute, hour and day, to pick the unit of a duration. */
const MINUTE = 60;
const HOUR = 3600;
const DAY = 86400;

/**
 * Human duration of an amount of seconds (e.g. the median first response of a community): whole
 * seconds, minutes, hours or days, or null when there is no value.
 * @param seconds the duration in seconds, or null
 * @returns the i18n key of the unit and the amount, or null
 */
export function humanDuration(seconds: number | null): { unit: string; count: number } | null {
  if (seconds === null || !Number.isFinite(seconds) || seconds < 0) return null;
  if (seconds < MINUTE) return { unit: 'seconds', count: Math.round(seconds) };
  if (seconds < HOUR) return { unit: 'minutes', count: Math.round(seconds / MINUTE) };
  if (seconds < DAY) return { unit: 'hours', count: Math.round(seconds / HOUR) };
  return { unit: 'days', count: Math.round(seconds / DAY) };
}
