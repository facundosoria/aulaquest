import { ConsumptionFilters } from './ai-consumption.models';

/**
 * Month helpers of the summary screen. The llm-service (Servicio de LLM / Inteligencia Artificial) measures everything in UTC and
 * the summary covers the month that contains `to`, so every calendar decision here reads the UTC
 * fields of a date, never the local ones: from UTC-3 the local day is already tomorrow after 21:00.
 */

/** A month as `YYYY-MM`: how the service names it and what the month selector keeps. */
export type MonthKey = string;

/** How many months the selector offers, the current one included. */
export const MONTHS_OFFERED = 12;

const MONTH_PATTERN = /^(\d{4})-(0[1-9]|1[0-2])$/;

const TWO_DIGITS = 2;

const YEAR_LENGTH = 4;

/**
 * Whether a value is a month written as `YYYY-MM`.
 *
 * @param value value to check, for example the value of the select.
 * @returns true when it is a valid month.
 */
export function isMonthKey(value: unknown): value is MonthKey {
  return typeof value === 'string' && MONTH_PATTERN.test(value);
}

/**
 * Month a date belongs to, by its UTC calendar.
 *
 * @param day any instant.
 * @returns its month as `YYYY-MM`.
 */
export function monthKeyOf(day: Date): MonthKey {
  return `${day.getUTCFullYear()}-${pad(day.getUTCMonth() + 1)}`;
}

/**
 * Months the selector offers: the current one and the ones before it, newest first.
 *
 * @param now current instant.
 * @param count how many months to offer.
 * @returns the months as `YYYY-MM`.
 */
export function monthKeysOffered(now: Date, count: number = MONTHS_OFFERED): MonthKey[] {
  return Array.from({ length: count }, (_, back) =>
    monthKeyOf(new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() - back, 1))),
  );
}

/**
 * Filters that make the service measure a month. The current month needs no dates: the service
 * defaults to day 1 and today by its own (UTC) clock, which is the one that counts. A past month
 * goes from its first to its last day, both inclusive.
 *
 * @param month month to measure; anything that is not a month falls back to the current one.
 * @param includeNonAi whether courses without AI are counted.
 * @param now current instant, to know which month is the current one.
 * @returns the filters of the request.
 */
export function filtersForMonth(
  month: MonthKey,
  includeNonAi: boolean,
  now: Date,
): ConsumptionFilters {
  if (!isMonthKey(month) || month === monthKeyOf(now)) {
    return { includeNonAi };
  }
  const [year, number] = parts(month);
  const lastDay = new Date(Date.UTC(year, number, 0)).getUTCDate();
  return { from: `${month}-01`, to: `${month}-${pad(lastDay)}`, includeNonAi };
}

/**
 * Writes a month for the admin, in the language of the user and always in UTC.
 *
 * @param month month as `YYYY-MM`.
 * @param locale locale of the active language (`I18nPort.locale()`).
 * @returns the month and the year with a capital letter, or the input when it is not a month.
 */
export function formatMonth(month: MonthKey, locale: string): string {
  if (!isMonthKey(month)) {
    return month;
  }
  const [year, number] = parts(month);
  const text = new Intl.DateTimeFormat(locale, {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(Date.UTC(year, number - 1, 1)));
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/**
 * Years that hold at least one of the offered months, newest first.
 *
 * @param months offered months as `YYYY-MM`.
 * @returns the years as text, without repeats.
 */
export function yearsOf(months: readonly MonthKey[]): string[] {
  return [...new Set(months.filter(isMonthKey).map(month => month.slice(0, YEAR_LENGTH)))];
}

/**
 * Month the selector lands on when the admin changes the year: the same month number when that
 * year offers it, otherwise the newest offered month of that year.
 *
 * @param year year picked, as text.
 * @param current month on display.
 * @param months offered months as `YYYY-MM`, newest first.
 * @returns the month to show, or the current one when the year offers none.
 */
export function monthForYear(
  year: string,
  current: MonthKey,
  months: readonly MonthKey[],
): MonthKey {
  const sameNumber = `${year}${current.slice(YEAR_LENGTH)}`;
  return months.includes(sameNumber)
    ? sameNumber
    : (months.find(month => month.startsWith(`${year}-`)) ?? current);
}

/**
 * Writes only the name of a month, in the language of the user and always in UTC.
 *
 * @param month month as `YYYY-MM`.
 * @param locale locale of the active language (`I18nPort.locale()`).
 * @returns the month name with a capital letter, or the input when it is not a month.
 */
export function formatMonthName(month: MonthKey, locale: string): string {
  if (!isMonthKey(month)) {
    return month;
  }
  const [year, number] = parts(month);
  const text = new Intl.DateTimeFormat(locale, { month: 'long', timeZone: 'UTC' }).format(
    new Date(Date.UTC(year, number - 1, 1)),
  );
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** Year and month number of a valid `YYYY-MM`. */
function parts(month: MonthKey): [number, number] {
  const [year, number] = month.split('-');
  return [Number(year), Number(number)];
}

function pad(value: number): string {
  return String(value).padStart(TWO_DIGITS, '0');
}
