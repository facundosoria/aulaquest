import { I18nPort } from '../../../../core/i18n';

/** Whole time between two instants, split for a sentence ("17 days 4 h"). */
export interface TimeLeft {
  /** True when the deadline is now or already behind. */
  readonly past: boolean;
  readonly days: number;
  readonly hours: number;
  readonly minutes: number;
}

const MS_PER_MINUTE = 60_000;
const MINUTES_PER_HOUR = 60;
const MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR;

/**
 * Splits the time until a deadline into whole days, hours and minutes (seconds are dropped).
 * @param deadline ISO-8601 instant, or null/undefined when the attempt has no deadline
 * @param nowMs current time in milliseconds
 * @returns the split, or null without a (valid) deadline
 */
export function timeLeftUntil(deadline: string | null | undefined, nowMs: number): TimeLeft | null {
  if (!deadline) {
    return null;
  }
  const target = Date.parse(deadline);
  if (Number.isNaN(target)) {
    return null;
  }
  const totalMinutes = Math.floor((target - nowMs) / MS_PER_MINUTE);
  if (target <= nowMs) {
    return { past: true, days: 0, hours: 0, minutes: 0 };
  }
  return {
    past: false,
    days: Math.floor(totalMinutes / MINUTES_PER_DAY),
    hours: Math.floor((totalMinutes % MINUTES_PER_DAY) / MINUTES_PER_HOUR),
    minutes: totalMinutes % MINUTES_PER_HOUR,
  };
}

const KEY = 'attemptLaunch.timeLeft';

/**
 * Writes the time left as the two largest non-zero units: "17 days 4 h", "3 h 20 min", "12 min".
 * Under a minute it says so, and a deadline already behind says it expired.
 * @param i18n translation port, read in the active language
 * @param left result of {@link timeLeftUntil}
 * @returns the sentence fragment, e.g. "faltan 17 días 4 h"
 */
export function formatTimeLeft(i18n: Pick<I18nPort, 't'>, left: TimeLeft): string {
  if (left.past) {
    return i18n.t(`${KEY}.elapsed`);
  }
  const days =
    left.days === 1 ? i18n.t(`${KEY}.oneDay`) : i18n.t(`${KEY}.days`, { count: left.days });
  const hours = i18n.t(`${KEY}.hours`, { count: left.hours });
  const minutes = i18n.t(`${KEY}.minutes`, { count: left.minutes });
  const amount = amountOf(left, { days, hours, minutes });
  return amount === null ? i18n.t(`${KEY}.lessThanMinute`) : i18n.t(`${KEY}.remaining`, { amount });
}

function amountOf(
  left: TimeLeft,
  text: { readonly days: string; readonly hours: string; readonly minutes: string },
): string | null {
  if (left.days > 0) {
    return left.hours > 0 ? `${text.days} ${text.hours}` : text.days;
  }
  if (left.hours > 0) {
    return left.minutes > 0 ? `${text.hours} ${text.minutes}` : text.hours;
  }
  return left.minutes > 0 ? text.minutes : null;
}
