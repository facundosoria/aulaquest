/** Calendar date in ISO-8601, UTC, as llm-service reads and writes it (`yyyy-MM-dd`). */
type IsoDate = string;

/** Longest range the timeseries accepts, in months (llm-service `TimeseriesQuery.MAX_MONTHS`). */
export const MAX_RANGE_MONTHS = 12;

/** Years llm-service accepts in `from` and `to` (`ConsumptionFilter.MIN_YEAR`/`MAX_YEAR`). */
export const MIN_YEAR = 2000;
export const MAX_YEAR = 2100;

/** Why a range cannot be sent; the server would answer `422 invalid_parameter`. */
export type RangeProblem = 'missing' | 'invalidDate' | 'yearOutOfRange' | 'fromAfterTo' | 'tooLong';

const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;

/** Milliseconds in a day: UTC days have no daylight saving shifts, so they all last this long. */
const MS_PER_DAY = 86_400_000;

/** Calendar date without time zone, so nothing shifts with the browser offset. */
export interface CivilDate {
  readonly year: number;
  readonly month: number;
  readonly day: number;
}

/**
 * Reads a `yyyy-MM-dd` date, rejecting impossible days such as 2026-02-30.
 *
 * @param value Text typed in a date field.
 * @returns The date, or `null` when it is not a real ISO date.
 */
export function parseIsoDate(value: IsoDate): CivilDate | null {
  const match = ISO_DATE.exec(value);
  if (!match) {
    return null;
  }
  const date = { year: Number(match[1]), month: Number(match[2]), day: Number(match[3]) };
  if (
    date.month < 1 ||
    date.month > 12 ||
    date.day < 1 ||
    date.day > daysInMonth(date.year, date.month)
  ) {
    return null;
  }
  return date;
}

/**
 * A civil date at 00:00 UTC. `Date.UTC` reads the years 0–99 as 1900–1999 (0002 would be 1902),
 * so the year is set with `setUTCFullYear`, which takes it as written. Month and day may overflow,
 * as in `Date.UTC`.
 *
 * @param monthIndex Zero-based month.
 */
export function utcDateOf(year: number, monthIndex: number, day: number): Date {
  const date = new Date(0);
  date.setUTCFullYear(year, monthIndex, day);
  return date;
}

function daysInMonth(year: number, month: number): number {
  return utcDateOf(year, month, 0).getUTCDate();
}

function toIso({ year, month, day }: CivilDate): IsoDate {
  return `${String(year).padStart(4, '0')}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
}

/**
 * Adds whole months like Java's `LocalDate.plusMonths`: the day is clamped to the end of the target
 * month, so 2026-01-31 plus one month is 2026-02-28.
 */
function plusMonths(date: CivilDate, months: number): CivilDate {
  const monthIndex = date.year * 12 + (date.month - 1) + months;
  const year = Math.floor(monthIndex / 12);
  const month = (monthIndex % 12) + 1;
  return { year, month, day: Math.min(date.day, daysInMonth(year, month)) };
}

function plusDays(date: CivilDate, days: number): CivilDate {
  const shifted = utcDateOf(date.year, date.month - 1, date.day + days);
  return {
    year: shifted.getUTCFullYear(),
    month: shifted.getUTCMonth() + 1,
    day: shifted.getUTCDate(),
  };
}

function compare(a: CivilDate, b: CivilDate): number {
  return a.year - b.year || a.month - b.month || a.day - b.day;
}

/**
 * Last `to` the server accepts for a given `from`: `from` plus 12 months minus one day, exactly as
 * llm-service computes it (`from.plusMonths(12).minusDays(1)`).
 *
 * @param from Start of the range, `yyyy-MM-dd`.
 * @returns The last allowed end, or `null` when `from` is not a valid date.
 */
export function lastAllowedTo(from: IsoDate): IsoDate | null {
  const start = parseIsoDate(from);
  return start ? toIso(plusDays(plusMonths(start, MAX_RANGE_MONTHS), -1)) : null;
}

/** First and last day the server accepts in `from` and `to` (years `MIN_YEAR` to `MAX_YEAR`). */
export const MIN_DATE: IsoDate = `${MIN_YEAR}-01-01`;
export const MAX_DATE: IsoDate = `${MAX_YEAR}-12-31`;

/**
 * First `from` the server accepts for a given `to`: the inverse of {@link lastAllowedTo}. Months
 * of different lengths make plain subtraction off by a day or two, so the guess is moved until it
 * is the earliest start whose 12 months still reach `to`.
 *
 * @param to End of the range, `yyyy-MM-dd`.
 * @returns The first allowed start, or `null` when `to` is not a valid date.
 */
export function firstAllowedFrom(to: IsoDate): IsoDate | null {
  const end = parseIsoDate(to);
  if (!end) {
    return null;
  }
  const reaches = (start: CivilDate): boolean =>
    compare(plusDays(plusMonths(start, MAX_RANGE_MONTHS), -1), end) >= 0;
  let start = plusDays(plusMonths(end, -MAX_RANGE_MONTHS), 1);
  while (!reaches(start)) {
    start = plusDays(start, 1);
  }
  while (reaches(plusDays(start, -1))) {
    start = plusDays(start, -1);
  }
  return toIso(start);
}

/** Limits the date pickers offer, so they never propose a range the server would refuse. */
export interface DateBounds {
  readonly fromMin: IsoDate;
  readonly fromMax: IsoDate;
  readonly toMin: IsoDate;
  readonly toMax: IsoDate;
}

/**
 * Limits of "Desde" and "Hasta" for the dates on screen: within the years the server accepts,
 * "Desde" never after "Hasta" nor more than 12 months before it, and the other way round. A date
 * that cannot be read leaves the other field with the year limits only.
 *
 * @param from Start of the range as typed.
 * @param to End of the range as typed.
 */
export function dateBounds(from: IsoDate, to: IsoDate): DateBounds {
  const validFrom = parseIsoDate(from) ? from : null;
  const validTo = parseIsoDate(to) ? to : null;
  const earliestFrom = validTo ? firstAllowedFrom(validTo) : null;
  const latestTo = validFrom ? lastAllowedTo(validFrom) : null;
  return {
    fromMin: maxIso(MIN_DATE, earliestFrom),
    fromMax: minIso(MAX_DATE, validTo),
    toMin: maxIso(MIN_DATE, validFrom),
    toMax: minIso(MAX_DATE, latestTo),
  };
}

/** ISO dates sort as text, so the larger one is the later date. */
function maxIso(limit: IsoDate, value: IsoDate | null): IsoDate {
  return value !== null && value > limit ? value : limit;
}

function minIso(limit: IsoDate, value: IsoDate | null): IsoDate {
  return value !== null && value < limit ? value : limit;
}

/**
 * Checks a range before asking the server, with the same rules llm-service applies. The server
 * still validates it: a `422` that gets through is shown as it comes.
 *
 * @param from Start of the range, inclusive.
 * @param to End of the range, inclusive.
 * @returns The first problem found, or `null` when the range can be sent.
 */
export function validateRange(from: IsoDate, to: IsoDate): RangeProblem | null {
  if (!from || !to) {
    return 'missing';
  }
  const start = parseIsoDate(from);
  const end = parseIsoDate(to);
  if (!start || !end) {
    return 'invalidDate';
  }
  if ([start, end].some(date => date.year < MIN_YEAR || date.year > MAX_YEAR)) {
    return 'yearOutOfRange';
  }
  if (compare(start, end) > 0) {
    return 'fromAfterTo';
  }
  return compare(end, plusDays(plusMonths(start, MAX_RANGE_MONTHS), -1)) > 0 ? 'tooLong' : null;
}

/** Date field a range problem is shown on. */
export type RangeField = 'from' | 'to';

/**
 * Field to show a range problem on: the date that is missing, unreadable or out of the years, and
 * "Hasta" for a range that is reversed or too long, since that is the date usually moved to fix it.
 *
 * @param from Start of the range.
 * @param to End of the range.
 * @param problem Problem found by {@link validateRange}.
 */
export function rangeProblemField(from: IsoDate, to: IsoDate, problem: RangeProblem): RangeField {
  switch (problem) {
    case 'missing':
      return from ? 'to' : 'from';
    case 'invalidDate':
      return parseIsoDate(from) ? 'to' : 'from';
    case 'yearOutOfRange': {
      const start = parseIsoDate(from);
      return start && start.year >= MIN_YEAR && start.year <= MAX_YEAR ? 'to' : 'from';
    }
    default:
      return 'to';
  }
}

/**
 * Range of the same length that ends the day before `from`, to compare the total against it.
 *
 * @param from Start of a valid range.
 * @param to End of a valid range.
 * @returns The previous range, or `null` when the range is invalid or the previous one would
 *   start before the years the server accepts.
 */
export function previousRange(from: IsoDate, to: IsoDate): { from: IsoDate; to: IsoDate } | null {
  const start = parseIsoDate(from);
  const end = parseIsoDate(to);
  if (!start || !end || validateRange(from, to)) {
    return null;
  }
  const days = Math.round(
    (utcDateOf(end.year, end.month - 1, end.day).getTime() -
      utcDateOf(start.year, start.month - 1, start.day).getTime()) /
      MS_PER_DAY,
  );
  const previousEnd = plusDays(start, -1);
  const previous = { from: toIso(plusDays(previousEnd, -days)), to: toIso(previousEnd) };
  // Same days, but around a 29th of February the 12-month rule of the server may still refuse it.
  return validateRange(previous.from, previous.to) ? null : previous;
}

/**
 * Range the screen opens with: the last three calendar months up to today. It fits in the 12-month
 * limit and shows a few weeks or months whatever the granularity.
 *
 * "Today" is the date on the admin's calendar, not the UTC one: at 22:00 in Buenos Aires it is
 * already tomorrow in UTC, and "Hasta" would open on a day that has not come yet. The range is
 * still sent and cut in UTC, as the hints of the date fields say.
 *
 * @param now Current instant.
 * @returns `from` (first day of the month two months back) and `to` (today, local calendar).
 */
export function defaultRange(now: Date): { from: IsoDate; to: IsoDate } {
  const today = localCivilDate(now);
  const start = plusMonths({ ...today, day: 1 }, -2);
  return { from: toIso(start), to: toIso(today) };
}

/**
 * Today on the admin's calendar, as an ISO date: a period that starts after it has not come yet.
 *
 * @param now Current instant.
 */
export function localToday(now: Date): IsoDate {
  return toIso(localCivilDate(now));
}

function localCivilDate(now: Date): CivilDate {
  return { year: now.getFullYear(), month: now.getMonth() + 1, day: now.getDate() };
}
