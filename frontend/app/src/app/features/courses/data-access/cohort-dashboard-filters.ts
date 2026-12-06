import { XpWeekRange, lastIsoWeeksRange } from './cohort-xp-weeks';

/**
 * Longest period, in days counting the first and the last, that every block of the tab answers.
 * The AI usage is the shortest: LLM refuses 366 days or more between the two ends
 * (`CourseConsumptionQuery.MAX_DAYS`), while Roadmap takes up to 53 weeks and Courses has no cap.
 */
export const MAX_PERIOD_DAYS = 366;

/** Query parameters that keep the filters of the summary tab in the URL. */
export const STUDENT_QUERY_PARAM = 'student';
export const FROM_QUERY_PARAM = 'from';
export const TO_QUERY_PARAM = 'to';

const DAY_MS = 24 * 60 * 60 * 1000;
const ISO_DAY = /^(\d{4})-(\d{2})-(\d{2})$/;

/** What the summary tab is filtered by. */
export interface CohortDashboardFilters {
  /** User id of the chosen student; empty for the whole cohort. */
  studentId: string;
  /** First day of the period, `YYYY-MM-DD`, inclusive; empty while it is not a complete date. */
  from: string;
  /** Last day of the period, `YYYY-MM-DD`, inclusive; empty while it is not a complete date. */
  to: string;
}

/** A student the summary tab can be filtered by. */
export interface CohortDashboardStudentOption {
  /** User id of the student. */
  id: string;
  name: string;
}

/**
 * The days of a cohort the default period comes from, as the cohort context has them. Either may
 * be missing or empty: a cohort without a start falls back to the last twelve ISO weeks.
 */
export interface CohortDates {
  startDate?: string | null;
  endDate?: string | null;
}

/** Why a period cannot be asked for. */
export type PeriodProblem = 'incomplete' | 'inverted' | 'future' | 'tooLong';

/** The filters as the URL carries them; a missing parameter is `null` or absent. */
export interface CohortDashboardQuery {
  student?: string | null;
  from?: string | null;
  to?: string | null;
}

/** Days since the epoch of a `YYYY-MM-DD` day, or `null` when it is not a real day. */
function dayNumber(day: string): number | null {
  const match = ISO_DAY.exec(day);
  if (!match) {
    return null;
  }
  const [year, month, date] = [Number(match[1]), Number(match[2]), Number(match[3])];
  const time = Date.UTC(year, month - 1, date);
  // `Date.UTC` rolls 2026-02-30 over to March: a real day survives the round trip.
  return new Date(time).toISOString().slice(0, 10) === day ? time / DAY_MS : null;
}

/** `YYYY-MM-DD` of a day number (days since the epoch). */
function dayText(day: number): string {
  return new Date(day * DAY_MS).toISOString().slice(0, 10);
}

/** The day of a date of the cohort, also when it carries a time; `null` when it is not one. */
function cohortDay(value: string | null | undefined): string | null {
  const day = value?.slice(0, 10) ?? '';
  return dayNumber(day) === null ? null : day;
}

/**
 * The period the tab opens with: the course of the cohort, so a cohort that ended months ago does
 * not open on weeks without classes or XP. It ends on the last day of the cohort or today,
 * whichever comes first (the future cannot be asked), and starts on the first day of the cohort,
 * or `MAX_PERIOD_DAYS` before the end, counting both, when the cohort is longer: the longest period
 * every block answers.
 *
 * - Without a readable start: the last twelve ISO weeks, the period the tab always had.
 * - Without an end: up to today.
 * - Not started yet: only today, since no day of the cohort can be asked; it moves on its own
 *   once the cohort starts. The toolbar says when it starts (see `upcomingStartOf`), since the
 *   blocks of the period have nothing to show until then.
 *
 * @param today latest day that may be asked, `YYYY-MM-DD` in the student zone
 * @param cohort the days of the cohort, or `null` while they are not known
 * @returns a period `periodProblem` accepts
 */
export function defaultPeriod(today: string, cohort?: CohortDates | null): XpWeekRange {
  const start = cohortDay(cohort?.startDate);
  const last = dayNumber(today);
  if (!start || last === null) {
    return lastIsoWeeksRange(today);
  }
  const end = cohortDay(cohort?.endDate);
  const to = end && end < today ? end : today;
  const earliest = dayText((dayNumber(to) ?? last) - (MAX_PERIOD_DAYS - 1));
  const from = start > earliest ? start : earliest;
  // A cohort that has not started (or a start after its end) leaves a period of one day.
  return { from: from < to ? from : to, to };
}

/**
 * The first day of a cohort that has not started yet, so the toolbar can say why the period has
 * no classes or XP.
 *
 * @param today latest day that may be asked, `YYYY-MM-DD` in the student zone
 * @param cohort the days of the cohort, or `null` while they are not known
 * @returns the first day, `YYYY-MM-DD`, when it comes after `today`; `null` otherwise or when
 *   either day cannot be read
 */
export function upcomingStartOf(today: string, cohort?: CohortDates | null): string | null {
  const start = cohortDay(cohort?.startDate);
  return start && dayNumber(today) !== null && start > today ? start : null;
}

/**
 * The filters the tab opens with: the whole cohort and its default period.
 *
 * @param today day to count from, as `YYYY-MM-DD` in the student zone
 * @param cohort the days of the cohort; without them, the last twelve ISO weeks
 */
export function defaultDashboardFilters(
  today: string,
  cohort?: CohortDates | null,
): CohortDashboardFilters {
  return { studentId: '', ...defaultPeriod(today, cohort) };
}

/**
 * @param from first day, `YYYY-MM-DD`
 * @param to last day, `YYYY-MM-DD`
 * @param today latest day that may be asked, `YYYY-MM-DD`
 * @returns why the period cannot be asked for, or `null` when it can
 */
export function periodProblem(from: string, to: string, today: string): PeriodProblem | null {
  const start = dayNumber(from);
  const end = dayNumber(to);
  const last = dayNumber(today);
  if (start === null || end === null || last === null) {
    return 'incomplete';
  }
  if (start > last || end > last) {
    return 'future';
  }
  if (start > end) {
    return 'inverted';
  }
  // Both ends count: `end - start` is one less than the days of the period.
  return end - start >= MAX_PERIOD_DAYS ? 'tooLong' : null;
}

/**
 * Reads the filters of a link. A period that cannot be asked for (missing, half written, inverted)
 * falls back to the default one as a whole, so a bad link never sends a bad request.
 *
 * @param query parameters of the URL
 * @param today latest day that may be asked, `YYYY-MM-DD`
 * @param cohort the days of the cohort the default period comes from
 */
export function filtersFromQuery(
  query: CohortDashboardQuery,
  today: string,
  cohort?: CohortDates | null,
): CohortDashboardFilters {
  const defaults = defaultDashboardFilters(today, cohort);
  const studentId = query.student?.trim() ?? '';
  const from = query.from ?? '';
  const to = query.to ?? '';
  return periodProblem(from, to, today) === null
    ? { studentId, from, to }
    : { ...defaults, studentId };
}

/**
 * The parameters to write in the URL; a value equal to the default is removed (`null`), so the
 * plain tab keeps its plain URL.
 *
 * @param filters filters to keep, already valid
 * @param today latest day that may be asked, `YYYY-MM-DD`
 * @param cohort the days of the cohort the default period comes from
 */
export function filtersToQuery(
  filters: CohortDashboardFilters,
  today: string,
  cohort?: CohortDates | null,
): Record<string, string | null> {
  const defaults = defaultDashboardFilters(today, cohort);
  const defaultPeriod = filters.from === defaults.from && filters.to === defaults.to;
  return {
    [STUDENT_QUERY_PARAM]: filters.studentId || null,
    [FROM_QUERY_PARAM]: defaultPeriod ? null : filters.from,
    [TO_QUERY_PARAM]: defaultPeriod ? null : filters.to,
  };
}

/** Whether two sets of filters say the same. */
export function sameDashboardFilters(
  first: CohortDashboardFilters,
  second: CohortDashboardFilters,
): boolean {
  return (
    first.studentId === second.studentId && first.from === second.from && first.to === second.to
  );
}
