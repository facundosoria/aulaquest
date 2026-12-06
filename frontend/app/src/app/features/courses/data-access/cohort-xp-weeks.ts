import { PLATFORM_TIME_ZONE } from '../../../core/format';

/** Calendar weeks the summary tab asks for, the current one included. */
export const XP_WEEKS = 12;

/** Days of the range asked from Roadmap, both inclusive, as `YYYY-MM-DD`. */
export interface XpWeekRange {
  from: string;
  to: string;
}

const DAY_MS = 24 * 60 * 60 * 1000;
const WEEK_DAYS = 7;
const ISO_WEEK = /^(\d{4})-W(\d{2})$/;

/**
 * @param now moment to read the day of
 * @returns that moment's day in the zone Roadmap uses, which is not always the one of the browser
 */
export function dayInStudentZone(now: Date = new Date()): string {
  // The `en-CA` locale writes dates as YYYY-MM-DD.
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: PLATFORM_TIME_ZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(now);
}

function parseDay(day: string): Date {
  const [year, month, date] = day.split('-').map(Number);
  return new Date(Date.UTC(year, month - 1, date));
}

function formatDay(date: Date): string {
  return date.toISOString().slice(0, 10);
}

function addDays(date: Date, days: number): Date {
  return new Date(date.getTime() + days * DAY_MS);
}

/** Days since the Monday of the week of `date` (ISO weeks start on Monday). */
function daysSinceMonday(date: Date): number {
  return (date.getUTCDay() + 6) % WEEK_DAYS;
}

/**
 * The ISO weeks Roadmap should answer: from the Monday of the week `weeks - 1` weeks before the
 * current one, up to today. Both ends are sent on purpose: left to itself, Roadmap goes back twelve
 * weeks from today, which touches thirteen ISO weeks.
 *
 * @param today day to count from, as `YYYY-MM-DD` in the student zone
 * @param weeks how many ISO weeks, the current one included
 * @returns the first and the last day to ask
 */
export function lastIsoWeeksRange(today: string, weeks: number = XP_WEEKS): XpWeekRange {
  const todayDate = parseDay(today);
  const currentMonday = addDays(todayDate, -daysSinceMonday(todayDate));
  return { from: formatDay(addDays(currentMonday, -(weeks - 1) * WEEK_DAYS)), to: today };
}

/** A parsed ISO week: its year, its number and the Monday it starts on. */
export interface IsoWeek {
  year: number;
  week: number;
  /** Monday of the week, as `YYYY-MM-DD`. */
  monday: string;
  /** Sunday of the week, as `YYYY-MM-DD`. */
  sunday: string;
}

/**
 * Reads an ISO week such as `2026-W43`. It does not go through `Date`'s own parser, which rejects
 * that form; the week 1 of a year is the one with its January 4th, so its Monday is found from it.
 *
 * @param period the week, as Roadmap sends it
 * @returns the week, or `null` when `period` is not an ISO week
 */
export function parseIsoWeek(period: string): IsoWeek | null {
  const match = ISO_WEEK.exec(period);
  if (!match) {
    return null;
  }
  const year = Number(match[1]);
  const week = Number(match[2]);
  const january4 = new Date(Date.UTC(year, 0, 4));
  const firstMonday = addDays(january4, -daysSinceMonday(january4));
  const monday = addDays(firstMonday, (week - 1) * WEEK_DAYS);
  return { year, week, monday: formatDay(monday), sunday: formatDay(addDays(monday, 6)) };
}

/**
 * @param day a day as `YYYY-MM-DD`
 * @param locale BCP 47 tag of the active language
 * @param options which parts of the date to write
 * @returns the day written for the language, without moving it by the zone of the browser
 */
export function formatDayText(
  day: string,
  locale: string,
  options: Intl.DateTimeFormatOptions = { day: 'numeric', month: 'short' },
): string {
  return new Intl.DateTimeFormat(locale, { ...options, timeZone: 'UTC' }).format(parseDay(day));
}
