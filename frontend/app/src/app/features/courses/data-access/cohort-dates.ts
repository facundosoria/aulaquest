/** Usual length of a cohort, used to prefill the end date from the start date. */
export const DEFAULT_COHORT_LENGTH_MONTHS = 4;

/** Class hours prefilled when a new cohort is created; the person adjusts them afterwards. */
export const DEFAULT_CLASS_START_TIME = '08:00';
export const DEFAULT_CLASS_END_TIME = '14:00';

const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;
const DISPLAY_DATE = /^(\d{1,2})[/-](\d{1,2})[/-](\d{4})$/;

function daysInMonth(year: number, month: number): number {
  return new Date(year, month, 0).getDate();
}

function toIso(year: number, month: number, day: number): string {
  return `${year}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
}

/** `'yyyy-mm-dd'` → `'dd/mm/yyyy'`; anything else → `''`. */
export function formatDisplayDate(iso: string): string {
  const match = ISO_DATE.exec(iso.trim());
  if (!match) return '';
  const [, year, month, day] = match;
  return `${day}/${month}/${year}`;
}

/**
 * `'dd/mm/yyyy'` (also `d/m/yyyy` or with `-`) → `'yyyy-mm-dd'`. Returns `''` for an empty text
 * and `null` for an incomplete or impossible date (e.g. `31/02/2027`).
 */
export function parseDisplayDate(text: string): string | null {
  const trimmed = text.trim();
  if (!trimmed) return '';
  const match = DISPLAY_DATE.exec(trimmed);
  if (!match) return null;
  const day = Number(match[1]);
  const month = Number(match[2]);
  const year = Number(match[3]);
  if (month < 1 || month > 12 || day < 1 || day > daysInMonth(year, month)) return null;
  return toIso(year, month, day);
}

/**
 * Adds days to a `'yyyy-mm-dd'` date. Returns `''` for an invalid date.
 */
export function addDaysIso(iso: string, days: number): string {
  const match = ISO_DATE.exec(iso.trim());
  if (!match) return '';
  const [year, month, day] = [Number(match[1]), Number(match[2]), Number(match[3])];
  const date = new Date(Date.UTC(year, month - 1, day));
  date.setUTCDate(date.getUTCDate() + days);
  return toIso(date.getUTCFullYear(), date.getUTCMonth() + 1, date.getUTCDate());
}

/**
 * Adds whole months to a `'yyyy-mm-dd'` date, clamping the day to the target month
 * (`2027-08-31` + 6 → `2028-02-29`). Returns `''` for an invalid date.
 */
export function addMonthsIso(iso: string, months: number): string {
  const match = ISO_DATE.exec(iso.trim());
  if (!match) return '';
  const monthIndex = Number(match[2]) - 1 + months;
  const year = Number(match[1]) + Math.floor(monthIndex / 12);
  const month = (((monthIndex % 12) + 12) % 12) + 1;
  const day = Math.min(Number(match[3]), daysInMonth(year, month));
  return toIso(year, month, day);
}
