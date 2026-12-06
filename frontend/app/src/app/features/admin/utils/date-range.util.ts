import { linkedSignal, type Signal, type WritableSignal } from '@angular/core';

import { DEFAULT_SYSTEM_SETTINGS, type ReportLimits } from '../../../core/config/system-settings';

/**
 * Date helpers shared by the admin filters that talk to native date controls.
 * Both build their value in the browser's local time, which is what the
 * `date` and `datetime-local` inputs use, so a `min`/`max` comparison against
 * these strings matches what the user sees in the picker.
 */

/** Shortest period a report may cover, in days with both ends included (SYS-05). */
export const MIN_PERIOD_DAYS = 7;

/** Length of the period a report starts with, in days with both ends included (SYS-05). */
export const DEFAULT_PERIOD_DAYS = 30;

/** Longest period a report may cover, in days with both ends included (SYS-05). */
export const MAX_PERIOD_DAYS = 180;

/** Shared i18n key when a date range is shorter than SYS-05 `minDays`. */
export const PERIOD_TOO_SHORT_KEY = 'admin.reportBuilder.validation.periodTooShort';

/** Shared i18n key when a date range is longer than SYS-05 `maxDays`. */
export const PERIOD_TOO_LONG_KEY = 'admin.reportBuilder.validation.periodTooLong';

export type PeriodBoundsViolation = 'PERIOD_TOO_SHORT' | 'PERIOD_TOO_LONG';

const MILLISECONDS_PER_DAY = 86_400_000;
const ISO_INSTANT_SUFFIX_REGEX = /[zZ]|[+-]\d{2}:?\d{2}$/;

export interface IsoDateRange {
  readonly from: string;
  readonly to: string;
}

export interface LinkedDateRange {
  readonly range: WritableSignal<IsoDateRange>;
  readonly from: WritableSignal<string>;
  readonly to: WritableSignal<string>;
  reset(): void;
  clear(): void;
}

/**
 * Creates an atomic `{ from, to }` date range backed by `linkedSignal`.
 * Automatically tracks reactive changes to `source` (e.g., SYS-05 `defaultDays`)
 * as long as neither `from` nor `to` has diverged from the previous default range.
 * Once the user modifies `from` or `to` (or clears the range), manual edits are
 * preserved until `reset()` is called.
 */
export function createLinkedDateRange(
  source: () => IsoDateRange,
  initialValue?: IsoDateRange,
): LinkedDateRange {
  const range = linkedSignal<IsoDateRange, IsoDateRange>({
    source,
    computation: (nextDefault, previous) => {
      if (!previous) {
        return initialValue ?? nextDefault;
      }
      const wasModified =
        previous.value.from !== previous.source.from || previous.value.to !== previous.source.to;
      return wasModified ? previous.value : nextDefault;
    },
  });

  const createFieldSignal = (key: 'from' | 'to'): WritableSignal<string> => {
    const getter = ((): string => range()[key]) as WritableSignal<string>;
    getter.set = (value: string): void => {
      range.update(curr => (curr[key] === value ? curr : { ...curr, [key]: value }));
    };
    getter.update = (updater: (value: string) => string): void => {
      range.update(curr => {
        const next = updater(curr[key]);
        return curr[key] === next ? curr : { ...curr, [key]: next };
      });
    };
    getter.asReadonly = (): Signal<string> => getter;
    return getter;
  };

  return {
    range,
    from: createFieldSignal('from'),
    to: createFieldSignal('to'),
    reset(): void {
      range.set(source());
    },
    clear(): void {
      range.set({ from: '', to: '' });
    },
  };
}

/** Today's date as a `yyyy-MM-dd` value for a native `date` input, in local time. */
export function todayIsoDate(now: Date = new Date()): string {
  const year = now.getFullYear();
  const month = `${now.getMonth() + 1}`.padStart(2, '0');
  const day = `${now.getDate()}`.padStart(2, '0');
  return `${year}-${month}-${day}`;
}

/** Date one week (7 days) before now as a `yyyy-MM-dd` value for a native `date` input, in local time. */
export function weekAgoIsoDate(now: Date = new Date()): string {
  const past = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 7);
  return todayIsoDate(past);
}

/** Current instant as a `yyyy-MM-ddTHH:mm` value for a native `datetime-local` input, in local time. */
export function nowLocalDateTime(now: Date = new Date()): string {
  const hours = `${now.getHours()}`.padStart(2, '0');
  const minutes = `${now.getMinutes()}`.padStart(2, '0');
  return `${todayIsoDate(now)}T${hours}:${minutes}`;
}

/**
 * First day of the default period, the one that ends on the day of `now`: it
 * covers the requested days with both ends included, as the backend resolves
 * a missing start. The day is moved on the calendar, not by a number
 * of milliseconds, so a daylight saving change does not shift it.
 *
 * @param now instant the period ends on; defaults to the current one
 * @param days inclusive period length, from SYS-05 when supplied by the caller
 * @returns the first day, `yyyy-MM-dd`, in local time
 */
export function defaultPeriodStartIsoDate(
  now: Date = new Date(),
  days = DEFAULT_PERIOD_DAYS,
): string {
  const start = new Date(now.getFullYear(), now.getMonth(), now.getDate() - (days - 1));
  return todayIsoDate(start);
}

/**
 * Calendar days of a period, both ends included (a single day is 1), the way
 * the backend counts it.
 * - For `yyyy-MM-dd` or local `datetime-local` strings, each date is read as UTC
 *   midnight so the count does not depend on the browser's time zone or DST.
 * - For ISO-8601 instants with `Z` or timezone offset (e.g. `2026-05-05T03:00:00.000Z`
 *   to `2026-11-01T02:59:59.999Z`), computes `Math.floor((toMs - fromMs) / 86_400_000) + 1`
 *   to match the backend's `ChronoUnit.DAYS.between(from, to) + 1` without UTC midnight skew.
 *
 * @param from first day (`yyyy-MM-dd`, `datetime-local`, or ISO instant)
 * @param to last day (`yyyy-MM-dd`, `datetime-local`, or ISO instant)
 * @returns the number of days, or NaN when a date is malformed
 */
export function periodDays(from: string, to: string): number {
  if (!from || !to) {
    return Number.NaN;
  }
  if (ISO_INSTANT_SUFFIX_REGEX.test(from) || ISO_INSTANT_SUFFIX_REGEX.test(to)) {
    const fromMs = Date.parse(from);
    const toMs = Date.parse(to);
    if (Number.isNaN(fromMs) || Number.isNaN(toMs)) {
      return Number.NaN;
    }
    return Math.floor((toMs - fromMs) / MILLISECONDS_PER_DAY) + 1;
  }
  return Math.round((utcDay(to) - utcDay(from)) / MILLISECONDS_PER_DAY) + 1;
}

/**
 * Shared validator for report, dashboard, and audit date ranges against SYS-05
 * `ReportLimits` (`minDays` / `maxDays`).
 */
export function validatePeriodBounds(
  from: string,
  to: string,
  limits: ReportLimits = DEFAULT_SYSTEM_SETTINGS.reportLimits,
): PeriodBoundsViolation | null {
  const days = periodDays(from, to);
  if (Number.isNaN(days)) {
    return null;
  }
  if (days < limits.minDays) {
    return 'PERIOD_TOO_SHORT';
  }
  if (days > limits.maxDays) {
    return 'PERIOD_TOO_LONG';
  }
  return null;
}

/**
 * Returns the shared i18n key when `[from, to]` violates SYS-05 `minDays` or `maxDays`,
 * or `null` when the period length is within bounds.
 */
export function periodBoundsErrorKey(
  from: string,
  to: string,
  limits: ReportLimits = DEFAULT_SYSTEM_SETTINGS.reportLimits,
): string | null {
  const violation = validatePeriodBounds(from, to, limits);
  if (violation === 'PERIOD_TOO_SHORT') {
    return PERIOD_TOO_SHORT_KEY;
  }
  if (violation === 'PERIOD_TOO_LONG') {
    return PERIOD_TOO_LONG_KEY;
  }
  return null;
}

/** UTC offset of Argentina, where the platform's days start and end (it has no daylight saving). */
export const ARGENTINA_UTC_OFFSET = '-03:00';

const ISO_DATE_PREFIX_REGEX = /^\d{4}-\d{2}-\d{2}/;

/** Cohort date bounds used to check whether a course overlaps a `[from, to]` filter. */
export interface CourseDateRangeTarget {
  readonly status?: string | null;
  readonly startDate?: string | null;
  readonly endDate?: string | null;
}

/**
 * Extracts the leading `yyyy-MM-dd` date from an ISO string, or an empty string
 * when missing or malformed.
 */
export function extractIsoDate(value?: string | null): string {
  if (!value) {
    return '';
  }
  const trimmed = value.trim();
  return ISO_DATE_PREFIX_REGEX.test(trimmed) ? trimmed.slice(0, 10) : '';
}

/**
 * Returns whether a course overlaps the inclusive `[from, to]` ISO-date filter.
 * Open ends (`''` or `undefined`) leave that side unconstrained, and courses without
 * catalog dates remain visible instead of being hidden silently.
 */
export function isCourseInRange(
  course: CourseDateRangeTarget,
  from?: string,
  to?: string,
): boolean {
  const start = extractIsoDate(course.startDate);
  const end = extractIsoDate(course.endDate);

  if (!start && !end) {
    return true;
  }
  if (from && end && end < from) {
    return false;
  }
  if (to && start && start > to) {
    return false;
  }
  if (from && !end && start && start < from && course.status === 'ARCHIVED') {
    return false;
  }
  return true;
}

/** Bounds of a backend economy window: `from` included, `to` excluded; an unset end stays open. */
export interface EconomyWindowBounds {
  readonly from?: string;
  readonly to?: string;
}

/**
 * Turns the days of a filter into the zoned instants the accounting economy endpoints expect
 * (`ZonedDateTime`, ISO date-time): the start of the `from` day and the start of the day after
 * `to`, in Argentina, because the backend reads `to` as exclusive. A value that already carries a
 * zone (`Z` or an offset) is an instant on purpose and goes through unchanged. A missing or
 * malformed day leaves that end open.
 *
 * @param from first day of the filter (`yyyy-MM-dd`, `datetime-local` or a zoned instant)
 * @param to last day of the filter, included (`yyyy-MM-dd`, `datetime-local` or a zoned instant)
 * @returns the zoned `from` and `to` to send, each one only when it is set
 */
export function economyWindowBounds(from?: string, to?: string): EconomyWindowBounds {
  const start = zonedDayStart(from, 0);
  const end = zonedDayStart(to, 1);
  return { ...(start ? { from: start } : {}), ...(end ? { to: end } : {}) };
}

/** Argentina start of the day `dayOffset` days after `value`'s; a zoned `value` as it is. */
function zonedDayStart(value: string | undefined, dayOffset: number): string | null {
  const trimmed = value?.trim() ?? '';
  if (trimmed.includes('T') && ISO_INSTANT_SUFFIX_REGEX.test(trimmed)) {
    return trimmed;
  }
  if (!ISO_DATE_PREFIX_REGEX.test(trimmed)) {
    return null;
  }
  const day = new Date(`${trimmed.slice(0, 10)}T00:00:00Z`);
  if (Number.isNaN(day.getTime())) {
    return null;
  }
  day.setUTCDate(day.getUTCDate() + dayOffset);
  return `${day.toISOString().slice(0, 10)}T00:00:00${ARGENTINA_UTC_OFFSET}`;
}

/** UTC midnight of a `yyyy-MM-dd` (or `datetime-local`) date, in milliseconds; NaN when malformed. */
function utcDay(isoDate: string): number {
  const datePart = isoDate.includes('T') ? isoDate.slice(0, 10) : isoDate;
  const [year, month, day] = datePart.split('-').map(Number);
  return Date.UTC(year, month - 1, day);
}
