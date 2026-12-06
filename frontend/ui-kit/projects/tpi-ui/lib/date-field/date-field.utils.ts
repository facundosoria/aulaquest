/**
 * Pure helpers for `GenericDateField`. Dates travel as `'yyyy-mm-dd'` strings and are computed in
 * UTC, so a user's time zone or daylight saving never shifts a day.
 */

/** A calendar day with a 1-based month. */
export interface DateParts {
  year: number;
  month: number;
  day: number;
}

const ISO = /^(\d{4})-(\d{2})-(\d{2})$/;
const DISPLAY = /^(\d{2})\/(\d{2})\/(\d{4})$/;
// The years a four-digit `'yyyy-mm-dd'` can hold, and their first and last day.
const FIRST_YEAR = 1;
const LAST_YEAR = 9999;
const FIRST_DAY = '0001-01-01';
const LAST_DAY = '9999-12-31';
// Pasted layouts; an optional time after the date is dropped.
const PASTED_DAY_FIRST = /^(\d{1,2})[/.-](\d{1,2})[/.-](\d{4})(?:[T\s].*)?$/;
const PASTED_YEAR_FIRST = /^(\d{4})[/.-](\d{1,2})[/.-](\d{1,2})(?:[T\s].*)?$/;

export function utcDate(year: number, month: number, day: number): Date {
  // setUTCFullYear keeps years 0-99 as typed; Date.UTC would map them to 1900-1999.
  const date = new Date(Date.UTC(2000, 0, 1));
  date.setUTCFullYear(year, month - 1, day);
  return date;
}

/** Number of days in a month (`month` is 1-12). */
export function daysInMonth(year: number, month: number): number {
  return utcDate(year, month + 1, 0).getUTCDate();
}

function isRealDate(year: number, month: number, day: number): boolean {
  return year >= 1 && month >= 1 && month <= 12 && day >= 1 && day <= daysInMonth(year, month);
}

/** Zero-padded `'yyyy-mm-dd'`. */
export function toIso({ year, month, day }: DateParts): string {
  const pad = (n: number, size: number) => String(n).padStart(size, '0');
  return `${pad(year, 4)}-${pad(month, 2)}-${pad(day, 2)}`;
}

/** Parses `'yyyy-mm-dd'`; `null` when it is malformed or not a real day (e.g. 2026-02-30). */
export function parseIso(iso: string): DateParts | null {
  const match = ISO.exec(iso);
  if (!match) return null;
  const [year, month, day] = [Number(match[1]), Number(match[2]), Number(match[3])];
  return isRealDate(year, month, day) ? { year, month, day } : null;
}

/** `'yyyy-mm-dd'` as `'dd/mm/yyyy'`; `''` when the input is not a real date. */
export function toDisplay(iso: string): string {
  const parts = parseIso(iso);
  if (!parts) return '';
  return `${String(parts.day).padStart(2, '0')}/${String(parts.month).padStart(2, '0')}/${String(parts.year).padStart(4, '0')}`;
}

/** Parses a complete `'dd/mm/yyyy'` into `'yyyy-mm-dd'`; `null` when incomplete or not a real day. */
export function parseDisplay(text: string): string | null {
  const match = DISPLAY.exec(text);
  if (!match) return null;
  const [day, month, year] = [Number(match[1]), Number(match[2]), Number(match[3])];
  return isRealDate(year, month, day) ? toIso({ year, month, day }) : null;
}

/**
 * A pasted date in a known layout as `dd/mm/yyyy`, or `null` when the text is not one. Day first
 * (`d/m/yyyy`, `d-m-yyyy`, `d.m.yyyy`) or ISO order (`yyyy-mm-dd`, also with `/` or `.`), with an
 * optional time after it that is dropped. Whether the day exists is checked later, by `parseDisplay`.
 */
export function pastedToDisplay(text: string): string | null {
  const pad = (part: string) => part.padStart(2, '0');
  const dayFirst = PASTED_DAY_FIRST.exec(text.trim());
  if (dayFirst) return `${pad(dayFirst[1])}/${pad(dayFirst[2])}/${dayFirst[3]}`;
  const yearFirst = PASTED_YEAR_FIRST.exec(text.trim());
  return yearFirst ? `${pad(yearFirst[3])}/${pad(yearFirst[2])}/${yearFirst[1]}` : null;
}

/** Keeps the digits of what was typed (at most 8) and lays them out as `dd/mm/yyyy` as they come. */
export function maskDisplay(raw: string): string {
  const digits = raw.replace(/\D/g, '').slice(0, 8);
  const day = digits.slice(0, 2);
  const month = digits.slice(2, 4);
  const year = digits.slice(4);
  return [day, month, year].filter(Boolean).join('/');
}

/** Moves a day by `amount` days. */
export function addDays(iso: string, amount: number): string {
  const parts = parseIso(iso);
  if (!parts) return iso;
  const date = utcDate(parts.year, parts.month, parts.day + amount);
  // Compared as numbers: 'yyyy-mm-dd' strings only sort right while the year has four digits.
  const year = date.getUTCFullYear();
  if (year < FIRST_YEAR) return FIRST_DAY;
  if (year > LAST_YEAR) return LAST_DAY;
  return toIso({ year, month: date.getUTCMonth() + 1, day: date.getUTCDate() });
}

/** Moves a day by `amount` months, keeping the day of the month or the last one if it is shorter. */
export function addMonths(iso: string, amount: number): string {
  const parts = parseIso(iso);
  if (!parts) return iso;
  // Stays inside years 1-9999, the only ones `'yyyy-mm-dd'` can hold.
  const index = Math.min(
    LAST_YEAR * 12 + 11,
    Math.max(FIRST_YEAR * 12, parts.year * 12 + (parts.month - 1) + amount),
  );
  const year = Math.floor(index / 12);
  const month = (index % 12) + 1;
  return toIso({ year, month, day: Math.min(parts.day, daysInMonth(year, month)) });
}

/** Position of a day in a Monday-first week: 0 is Monday, 6 is Sunday. */
export function weekdayIndex(iso: string): number {
  const parts = parseIso(iso);
  if (!parts) return 0;
  return (utcDate(parts.year, parts.month, parts.day).getUTCDay() + 6) % 7;
}

/** Keeps a day inside `[min, max]`; either bound may be `''` (open). Plain string order works. */
export function clampIso(iso: string, min: string, max: string): string {
  if (min && iso < min) return min;
  if (max && iso > max) return max;
  return iso;
}

/** Whether a day is inside `[min, max]`; either bound may be `''` (open). */
export function isWithin(iso: string, min: string, max: string): boolean {
  return clampIso(iso, min, max) === iso;
}

/** First day of the month of `iso`. */
export function startOfMonth(iso: string): string {
  return `${iso.slice(0, 8)}01`;
}

/** Last day of the month of `iso`. */
export function endOfMonth(iso: string): string {
  const parts = parseIso(iso);
  return parts ? toIso({ ...parts, day: daysInMonth(parts.year, parts.month) }) : iso;
}

/** Local calendar day of `date` as `'yyyy-mm-dd'`. */
export function isoOfLocalDate(date: Date): string {
  return toIso({ year: date.getFullYear(), month: date.getMonth() + 1, day: date.getDate() });
}

/**
 * The days of a month as Monday-first weeks. Cells before the 1st and after the last day are
 * `null`, so every week has seven entries.
 */
export function monthWeeks(year: number, month: number): (string | null)[][] {
  const first = toIso({ year, month, day: 1 });
  const cells: (string | null)[] = Array.from({ length: weekdayIndex(first) }, () => null);
  for (let day = 1; day <= daysInMonth(year, month); day++) {
    cells.push(toIso({ year, month, day }));
  }
  while (cells.length % 7) cells.push(null);
  return Array.from({ length: cells.length / 7 }, (_, week) => cells.slice(week * 7, week * 7 + 7));
}
