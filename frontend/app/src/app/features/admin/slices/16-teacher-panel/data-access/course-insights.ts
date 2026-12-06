import { HttpErrorResponse } from '@angular/common/http';

import { GenericChartPoint, GenericTableRow } from '@2026-p4-fe/ui';

import { formatPlatformNumber } from '../../../../../core/format';
import type { I18nPort } from '../../../../../core/i18n';
import { ApiError, httpStatusOf } from '../../../../../core/models/problem-details.model';

import {
  ReportMetric,
  ReportRunRequest,
  ReportRunResponse,
} from '../../../data-access/reports.models';
import { IsoDateRange } from '../../../utils/date-range.util';
import { configRunRequest } from '../../15-report-builder/data-access/report-builder.models';

import { approvalRateLabel } from './teacher-panel.models';

/**
 * Course insights of the teacher panel: the blocks answered by the dynamic report engine
 * (`POST /backoffice/reports/run`, US-15) for the course on screen. Only combinations the engine
 * admits are asked for (backend `MetricRules`): the rates, the average resolution time and the
 * active students can be grouped by challenge; the resolution pace cannot, so it is read per week
 * with the participation. Everything here is a pure function, tested without a TestBed in
 * `course-insights.spec.ts`.
 *
 * A rate grouped by challenge counts students, not attempts (backend `GroupAccumulator`): a
 * student approved the challenge once any of their attempts passed, and failed it only when their
 * last allowed attempt failed. The rate is over the students who settled it either way.
 */

/** Metrics of the "hardest challenges" block, all of them groupable by challenge. */
export const HARDEST_CHALLENGES_METRICS: readonly ReportMetric[] = [
  'APPROVAL_RATE',
  'FAILURE_RATE',
  'AVG_RESOLUTION_TIME',
  'ACTIVE_STUDENTS',
];

/** Metrics of the "weekly participation" block, all of them groupable by week. */
export const WEEKLY_PARTICIPATION_METRICS: readonly ReportMetric[] = [
  'ACTIVE_STUDENTS',
  'WEEKLY_ACTIVITY',
  'RESOLUTION_PACE',
];

/** The metric the challenges are ranked by: without it the block has nothing true to show. */
const HARDEST_CHALLENGES_KEY_METRIC: ReportMetric = 'FAILURE_RATE';

/** The metric that tells whether a rate is over enough students to rank its challenge. */
const HARDEST_CHALLENGES_SAMPLE_METRIC: ReportMetric = 'ACTIVE_STUDENTS';

/** The metric the weekly chart draws: without it the block has nothing true to show. */
const WEEKLY_PARTICIPATION_KEY_METRIC: ReportMetric = 'ACTIVE_STUDENTS';

/**
 * Challenges the "hardest challenges" block lists at most: the worst ones of the course. It also
 * bounds how many titles are looked up, one request each.
 */
export const HARDEST_CHALLENGES_LIMIT = 10;

/**
 * Students a challenge needs (with an attempt in the period, the `ACTIVE_STUDENTS` of its row) to
 * be ranked among the hardest. A rate over one or two students says little: one failure out of one
 * is 100 % and would outrank 40 out of 80. The engine sends no count of the students who settled
 * the challenge, the base of its rates, so the students who tried it are the sample that can be
 * read; they are never fewer than the ones who settled it. Five is a starting point, to be tuned
 * with real courses.
 */
export const HARDEST_CHALLENGES_MIN_STUDENTS = 5;

/** Challenge id the engine groups the attempts that did not say which challenge under. */
export const UNKNOWN_CHALLENGE_ID = 'UNKNOWN';

/** Code the engine answers (400) when the period holds more attempts than it reads at once. */
export const REPORT_TOO_LARGE_CODE = 'BACKOFFICE_REPORT_TOO_LARGE';

/** Dictionary prefix of the insight blocks. */
const KEY = 'admin.teacherPanel.insights';

const HTTP_BAD_REQUEST = 400;
const HTTP_FORBIDDEN = 403;
const HTTP_NOT_FOUND = 404;
const HTTP_UNPROCESSABLE = 422;

const SECONDS_PER_MINUTE = 60;
const SECONDS_PER_HOUR = 3600;
const DAYS_PER_WEEK = 7;
const MILLISECONDS_PER_DAY = 86_400_000;

/** Weeks the weekly participation looks back, so the chart has a series and not a handful of bars. */
export const WEEKLY_PARTICIPATION_WEEKS = 12;

/**
 * Days the weekly participation covers: it starts on the Monday of the week `WEEKLY_PARTICIPATION_WEEKS - 1`
 * weeks before the current one, so every week of the chart is whole but the current one. Never
 * fewer than the period of the other blocks and never more than the longest period a report
 * accepts (SYS-05 `maxDays`).
 *
 * @param today the day the period ends on, `yyyy-MM-dd` in the platform zone (SYS-02)
 * @param defaultDays length of the default period of a report
 * @param maxDays longest period a report accepts
 */
export function weeklyParticipationDays(
  today: string,
  defaultDays: number,
  maxDays: number,
): number {
  // getUTCDay of the day read as UTC midnight is its weekday on the calendar, in any zone.
  const weekday = new Date(`${today}T00:00:00Z`).getUTCDay();
  const sinceMonday = Number.isNaN(weekday) ? 0 : (weekday + DAYS_PER_WEEK - 1) % DAYS_PER_WEEK;
  const wholeWeeks = (WEEKLY_PARTICIPATION_WEEKS - 1) * DAYS_PER_WEEK;
  return Math.min(maxDays, Math.max(defaultDays, wholeWeeks + sinceMonday + 1));
}

/**
 * The day a number of days before another one, both `yyyy-MM-dd`. Civil-calendar arithmetic
 * (`Date.UTC`), so a daylight saving change cannot skip or repeat a day.
 */
function daysBefore(day: string, days: number): string {
  const [year, month, date] = day.split('-').map(Number);
  return new Date(Date.UTC(year, month - 1, date - days)).toISOString().slice(0, 10);
}

/**
 * The period the insights cover: the default one of a report (SYS-05 `defaultDays`), ending today,
 * with both ends included as the engine counts them. Today is the day of the platform zone
 * (SYS-02, `RegionalFormatService.todayKey`), never the one of the browser: at night in another
 * zone they differ, and the period would end a day off.
 *
 * @param today the day the period ends on, `yyyy-MM-dd` in the platform zone
 * @param days inclusive length of the period
 */
export function insightsPeriod(today: string, days: number): IsoDateRange {
  return { from: daysBefore(today, days - 1), to: today };
}

/** Run of one course over a period, grouped by a single dimension and without a risk filter. */
function courseRunRequest(
  courseId: string,
  period: IsoDateRange,
  metrics: readonly ReportMetric[],
  dimension: 'CHALLENGE' | 'WEEK',
): ReportRunRequest {
  return configRunRequest({
    courseId,
    metrics: [...metrics],
    groupBy: [dimension],
    riskLevels: [],
    from: period.from,
    to: period.to,
  });
}

/**
 * Request of the "hardest challenges" block: only its top `HARDEST_CHALLENGES_LIMIT`, ranked by the
 * Backoffice over every challenge of the course (the rules of `isRankable` and the order of
 * `toHardestChallenges`), so the block reads one short page instead of the whole report.
 */
export function hardestChallengesRequest(courseId: string, period: IsoDateRange): ReportRunRequest {
  return {
    ...courseRunRequest(courseId, period, HARDEST_CHALLENGES_METRICS, 'CHALLENGE'),
    page: 0,
    size: HARDEST_CHALLENGES_LIMIT,
    exclude: [{ dimension: 'CHALLENGE', values: [UNKNOWN_CHALLENGE_ID] }],
    ranges: [
      { metric: HARDEST_CHALLENGES_KEY_METRIC, min: 0, minExclusive: true },
      { metric: HARDEST_CHALLENGES_SAMPLE_METRIC, min: HARDEST_CHALLENGES_MIN_STUDENTS },
    ],
    sort: [
      `${HARDEST_CHALLENGES_KEY_METRIC},desc`,
      `${HARDEST_CHALLENGES_SAMPLE_METRIC},desc`,
      'APPROVAL_RATE,asc',
      'AVG_RESOLUTION_TIME,desc',
      'CHALLENGE,asc',
    ],
  };
}

/** Request of the "weekly participation" block: students, attempts and pace of every week. */
export function weeklyParticipationRequest(
  courseId: string,
  period: IsoDateRange,
): ReportRunRequest {
  return courseRunRequest(courseId, period, WEEKLY_PARTICIPATION_METRICS, 'WEEK');
}

/** What a block shows: its data, or why there is none. */
export type InsightStatus =
  'loading' | 'ready' | 'empty' | 'forbidden' | 'unavailable' | 'tooLarge' | 'error';

/** A plain object, so its fields can be read. */
const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null;

/**
 * Contract code of a failed run (e.g. `BACKOFFICE_REPORT_TOO_LARGE`), whether the failure arrives
 * as an `ApiError`, as a raw `HttpErrorResponse` or wrapped as the cause of a resource error.
 * Null when the answer carries none.
 */
export function errorCodeOf(error: unknown): string | null {
  if (error instanceof ApiError) {
    return error.code;
  }
  if (error instanceof HttpErrorResponse) {
    const body: unknown = error.error;
    const code = isRecord(body) ? body['code'] : null;
    return typeof code === 'string' ? code : null;
  }
  const cause = isRecord(error) ? error['cause'] : null;
  return cause && cause !== error ? errorCodeOf(cause) : null;
}

/**
 * State of an insight block from the state of its run. A 403 is an access state, never a crash; a
 * period with more attempts than the engine reads at once has its own text and no retry (asking
 * again answers the same); any other 400, a 404 or a 422 means the engine cannot answer that
 * course or period; anything else (5xx, network) is a failure worth retrying. An answer that lacks
 * the data the block is about is "unavailable", never an empty course and never a zero. No rows is
 * an empty course, not an error.
 *
 * @param run whether the run is in flight, what it failed with, how many rows it brought (`null`
 *   while there is no answer) and whether the answer lacks the metric the block is about
 */
export function insightStatus(run: {
  isLoading: boolean;
  error: unknown;
  rowCount: number | null;
  missingData?: boolean;
}): InsightStatus {
  if (run.isLoading) {
    return 'loading';
  }
  if (run.error) {
    const status = httpStatusOf(run.error);
    if (status === HTTP_FORBIDDEN) {
      return 'forbidden';
    }
    if (errorCodeOf(run.error) === REPORT_TOO_LARGE_CODE) {
      return 'tooLarge';
    }
    return status === HTTP_BAD_REQUEST || status === HTTP_NOT_FOUND || status === HTTP_UNPROCESSABLE
      ? 'unavailable'
      : 'error';
  }
  if (run.rowCount === null) {
    return 'loading';
  }
  if (run.missingData) {
    return 'unavailable';
  }
  return run.rowCount === 0 ? 'empty' : 'ready';
}

/** A number the engine sent, or null when it sent none (or something that is not a number). */
const metricValue = (value: number | null | undefined): number | null =>
  typeof value === 'number' && Number.isFinite(value) ? value : null;

/** True when the engine says it cannot compute the given metric today (`unavailableMetrics`). */
const lacksMetric = (response: ReportRunResponse, metric: ReportMetric): boolean =>
  (response.unavailableMetrics ?? []).includes(metric);

/**
 * Whether a run by challenge lacks the failure rate, the metric the challenges are ranked by, or
 * the active students, which tell a rate worth ranking (`HARDEST_CHALLENGES_MIN_STUDENTS`). The
 * other metrics may be missing: their column says "no data".
 */
export function challengesLackData(response: ReportRunResponse): boolean {
  return (
    lacksMetric(response, HARDEST_CHALLENGES_KEY_METRIC) ||
    lacksMetric(response, HARDEST_CHALLENGES_SAMPLE_METRIC)
  );
}

/**
 * Whether a run by week lacks the active students, the metric the chart draws: the engine says it
 * is unavailable, or a week arrived without it. The other metrics may be missing: their column
 * says "no data".
 */
export function weeklyLacksData(response: ReportRunResponse): boolean {
  return (
    lacksMetric(response, WEEKLY_PARTICIPATION_KEY_METRIC) ||
    response.rows.some(row => metricValue(row.values.ACTIVE_STUDENTS) === null)
  );
}

/** How hard a challenge was for the course over the period. */
export interface ChallengeDifficulty {
  /** Id of the challenge as the engine groups it; `UNKNOWN` when the attempts did not say which. */
  challengeId: string;
  /** Percentage of the students who settled the challenge that failed it, or null without any. */
  failureRate: number | null;
  /** Percentage of the students who settled the challenge that approved it, or null without any. */
  approvalRate: number | null;
  /** Average resolution time in seconds, or null when no attempt informed it. */
  avgResolutionSeconds: number | null;
  /** Students with an attempt at the challenge in the period, or null when the engine sent none. */
  activeStudents: number | null;
}

/** Compares two values with the given order, always placing a missing one last. */
const nullsLast = (
  a: number | null,
  b: number | null,
  order: (a: number, b: number) => number,
): number => {
  if (a === null || b === null) {
    return a === b ? 0 : a === null ? 1 : -1;
  }
  return order(a, b);
};

const descending = (a: number, b: number): number => b - a;
const ascending = (a: number, b: number): number => a - b;

/**
 * Whether a challenge can be ranked among the hardest: it is a challenge the engine identified (not
 * its `UNKNOWN` group, which mixes attempts of any challenge), some student failed it (a 0 % is not
 * hard, even when the course has fewer than `HARDEST_CHALLENGES_LIMIT` challenges) and enough
 * students tried it for its rate to mean something (`HARDEST_CHALLENGES_MIN_STUDENTS`).
 */
function isRankable(challenge: ChallengeDifficulty): boolean {
  return (
    challenge.challengeId !== '' &&
    challenge.challengeId !== UNKNOWN_CHALLENGE_ID &&
    challenge.failureRate !== null &&
    challenge.failureRate > 0 &&
    challenge.activeStudents !== null &&
    challenge.activeStudents >= HARDEST_CHALLENGES_MIN_STUDENTS
  );
}

/**
 * The hardest challenges of a run, from the worst to the best: only the ones `isRankable` admits,
 * the highest failure rate first; between equal rates, the one more students tried (the same rate
 * over more students is the bigger problem); then the lowest approval rate, the longest average
 * time and the id. The engine orders its rows by dimension and never by a metric, so the order is
 * worked out here. Empty when no challenge qualifies, even if the run has rows.
 *
 * @param response run grouped by challenge
 */
export function toHardestChallenges(response: ReportRunResponse): ChallengeDifficulty[] {
  return response.rows
    .map(row => ({
      challengeId: (row.dimensions.CHALLENGE ?? '').trim(),
      failureRate: metricValue(row.values.FAILURE_RATE),
      approvalRate: metricValue(row.values.APPROVAL_RATE),
      avgResolutionSeconds: metricValue(row.values.AVG_RESOLUTION_TIME),
      activeStudents: metricValue(row.values.ACTIVE_STUDENTS),
    }))
    .filter(isRankable)
    .sort(
      (a, b) =>
        nullsLast(a.failureRate, b.failureRate, descending) ||
        nullsLast(a.activeStudents, b.activeStudents, descending) ||
        nullsLast(a.approvalRate, b.approvalRate, ascending) ||
        nullsLast(a.avgResolutionSeconds, b.avgResolutionSeconds, descending) ||
        a.challengeId.localeCompare(b.challengeId),
    );
}

/** Ids of the challenges of a run whose title can be looked up. */
export function challengeIdsOf(challenges: readonly ChallengeDifficulty[]): string[] {
  return challenges.map(challenge => challenge.challengeId).filter(id => id !== '');
}

/**
 * A duration in words: seconds under a minute, minutes (and seconds) under an hour, hours and
 * minutes from there on.
 *
 * @param seconds duration in seconds, as the engine reports the resolution time
 * @param i18n translation port
 */
export function durationText(seconds: number, i18n: I18nPort): string {
  const total = Math.max(0, Math.round(seconds));
  if (total < SECONDS_PER_MINUTE) {
    return i18n.t(`${KEY}.duration.seconds`, { seconds: total });
  }
  if (total < SECONDS_PER_HOUR) {
    const minutes = Math.floor(total / SECONDS_PER_MINUTE);
    const rest = total % SECONDS_PER_MINUTE;
    return rest === 0
      ? i18n.t(`${KEY}.duration.minutes`, { minutes })
      : i18n.t(`${KEY}.duration.minutesSeconds`, { minutes, seconds: rest });
  }
  const hours = Math.floor(total / SECONDS_PER_HOUR);
  const minutes = Math.floor((total % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE);
  return i18n.t(`${KEY}.duration.hoursMinutes`, { hours, minutes });
}

/**
 * What a figure the engine did not send holds in its column: a number no real figure takes (they
 * are never negative), so a column still holds numbers only. The block tells it apart and sorts
 * it after every real figure, in both directions. It is never shown.
 */
export const NO_VALUE_SORT = -1;

/**
 * Rows of the "hardest challenges" table, in the order given. A challenge shows its title; one
 * whose title is not known (not resolved yet, no permission to read it, or the `UNKNOWN` group of
 * the engine) reads as unidentified. Its id is never shown, and a value the engine did not send
 * reads as "no data", never as zero.
 *
 * The kit table sorts the value of a row under the key of its column, so every figure keeps its
 * number there (`failureRate`, `approvalRate`, `students` and `avgTime` in seconds, or
 * `NO_VALUE_SORT`) and the words shown live in `<key>Text`, like the student table. Sorting the
 * text would put "9 %" over "10 %".
 *
 * @param challenges challenges from the worst to the best
 * @param titles titles resolved so far, by challenge id
 * @param i18n translation port
 */
export function toChallengeRows(
  challenges: readonly ChallengeDifficulty[],
  titles: ReadonlyMap<string, string>,
  i18n: I18nPort,
): GenericTableRow[] {
  const noData = i18n.t('admin.teacherPanel.noData');
  return challenges.map((challenge, index) => ({
    id: `${index}-${challenge.challengeId}`,
    challenge:
      titles.get(challenge.challengeId) ?? i18n.t('admin.reportBuilder.results.unknownChallenge'),
    failureRate: challenge.failureRate ?? NO_VALUE_SORT,
    failureRateText: approvalRateLabel(challenge.failureRate, i18n),
    approvalRate: challenge.approvalRate ?? NO_VALUE_SORT,
    approvalRateText: approvalRateLabel(challenge.approvalRate, i18n),
    students: challenge.activeStudents ?? NO_VALUE_SORT,
    studentsText: challenge.activeStudents ?? noData,
    avgTime: challenge.avgResolutionSeconds ?? NO_VALUE_SORT,
    avgTimeText:
      challenge.avgResolutionSeconds === null
        ? noData
        : durationText(challenge.avgResolutionSeconds, i18n),
  }));
}

/** Activity of the course in one week. */
export interface WeekParticipation {
  /** ISO date of the Monday the week starts on. */
  week: string;
  /** Students with at least one closed attempt in the week; null when the engine sent none. */
  activeStudents: number | null;
  /** Closed attempts of the week; null when the engine sent none. */
  attempts: number | null;
  /** Challenges passed per active student in the week, or null without activity. */
  pace: number | null;
  /**
   * True when the period only holds a part of the week: the one it starts in (unless it starts on
   * a Monday) and the one it ends in, the week in progress (unless it ends on a Sunday that is
   * already over: a period that ends today is still being counted, Sunday included).
   */
  partial: boolean;
}

/** Milliseconds of an ISO day read as UTC midnight, or NaN when it is not a day. */
const utcDay = (isoDate: string): number =>
  /^\d{4}-\d{2}-\d{2}$/.test(isoDate) ? Date.parse(`${isoDate}T00:00:00Z`) : Number.NaN;

/** The ISO date of an instant read in UTC. */
const isoDay = (time: number): string => new Date(time).toISOString().slice(0, 10);

/**
 * The Monday of the week of a day, as an ISO date; the same week the engine groups by. Empty when
 * the day cannot be read.
 */
export function mondayOf(isoDate: string): string {
  const time = utcDay(isoDate);
  if (Number.isNaN(time)) {
    return '';
  }
  // getUTCDay counts from Sunday; a Sunday belongs to the week of the Monday six days before.
  const sinceMonday = (new Date(time).getUTCDay() + DAYS_PER_WEEK - 1) % DAYS_PER_WEEK;
  return isoDay(time - sinceMonday * MILLISECONDS_PER_DAY);
}

/** Every Monday from the week of `from` to the week of `to`, both included. */
function weeksOf(period: IsoDateRange): string[] {
  const first = utcDay(mondayOf(period.from));
  const last = utcDay(mondayOf(period.to));
  if (Number.isNaN(first) || Number.isNaN(last)) {
    return [];
  }
  const weeks: string[] = [];
  for (let time = first; time <= last; time += DAYS_PER_WEEK * MILLISECONDS_PER_DAY) {
    weeks.push(isoDay(time));
  }
  return weeks;
}

/**
 * Whether the period holds only a part of the week that starts on the given Monday: it starts
 * after the Monday, or it ends before the Sunday, or it ends on a day that is not over yet (today
 * or later). The engine counts up to the end of `to`, so a week that ends today, even on a Sunday,
 * is still filling up and must not be compared with a whole one as if it had dropped.
 *
 * @param monday ISO date of the Monday of the week
 * @param period period the run was asked for
 * @param today ISO date of the day in progress, in the same calendar as the period
 */
function isPartialWeek(monday: string, period: IsoDateRange, today: string): boolean {
  const start = utcDay(monday);
  if (Number.isNaN(start)) {
    return false;
  }
  const sunday = isoDay(start + (DAYS_PER_WEEK - 1) * MILLISECONDS_PER_DAY);
  // ISO days order like the calendar.
  const startsInside = period.from > monday && period.from <= sunday;
  const endsInWeek = period.to >= monday && period.to <= sunday;
  const endsInside = endsInWeek && (period.to < sunday || period.to >= today);
  return startsInside || endsInside;
}

/**
 * The weekly series of a run, oldest week first. The engine only answers the weeks that had
 * attempts, so a week of the period it left out had none: it is listed with zero students and
 * zero attempts (and no pace), which is what happened, so a drop in participation shows. A value
 * the engine did not send for a week it did answer stays null: it is unknown, not zero, and so do
 * the attempts of the weeks left out when the engine cannot compute them at all. A run without any
 * row stays empty: a course without data is not drawn as a row of zeros.
 *
 * @param response run grouped by week
 * @param period period the run was asked for
 * @param today ISO date of the day in progress in the platform zone (SYS-02), which is never a
 *   whole day yet
 */
export function toWeeklyParticipation(
  response: ReportRunResponse,
  period: IsoDateRange,
  today: string,
): WeekParticipation[] {
  const answered = new Map<string, WeekParticipation>();
  for (const row of response.rows) {
    const week = (row.dimensions.WEEK ?? '').trim();
    if (week !== '') {
      answered.set(week, {
        week,
        activeStudents: metricValue(row.values.ACTIVE_STUDENTS),
        attempts: metricValue(row.values.WEEKLY_ACTIVITY),
        pace: metricValue(row.values.RESOLUTION_PACE),
        partial: isPartialWeek(week, period, today),
      });
    }
  }
  if (answered.size === 0) {
    return [];
  }
  const noStudents = lacksMetric(response, 'ACTIVE_STUDENTS') ? null : 0;
  const noAttempts = lacksMetric(response, 'WEEKLY_ACTIVITY') ? null : 0;
  const weeks = new Set([...weeksOf(period), ...answered.keys()]);
  return [...weeks].sort().map(
    week =>
      answered.get(week) ?? {
        week,
        activeStudents: noStudents,
        attempts: noAttempts,
        pace: null,
        partial: isPartialWeek(week, period, today),
      },
  );
}

/** One week of the participation block, ready to print. */
export interface WeekRowView {
  week: string;
  /** The Monday of the week in the regional date format. */
  label: string;
  /** The same day without its year, e.g. `26/10`: what fits under every point of the chart. */
  shortLabel: string;
  /** Null when the engine sent no value: its card says "no data" and the chart leaves it out. */
  activeStudents: number | null;
  attempts: number | null;
  /** Challenges passed per active student, or null without activity. */
  pace: number | null;
  /** True when the period only holds a part of the week. */
  partial: boolean;
}

/**
 * Weeks of the participation block, in the order given.
 *
 * @param weeks weekly series, oldest first
 * @param formatDay regional format of a calendar day
 */
export function toWeekRows(
  weeks: readonly WeekParticipation[],
  formatDay: (isoDate: string) => string,
): WeekRowView[] {
  return weeks.map(week => {
    const label = formatDay(week.week);
    return {
      week: week.week,
      label,
      shortLabel: withoutYear(label, week.week),
      activeStudents: week.activeStudents,
      attempts: week.attempts,
      pace: week.pace,
      partial: week.partial,
    };
  });
}

/**
 * A formatted day without its year, whatever the regional order: `26/10` from `26/10/2026`,
 * `10-26` from `2026-10-26`. The same text when the year is not written in it with four digits.
 *
 * @param day day in the regional date format
 * @param isoDate the same day as an ISO date, where the year is read from
 */
function withoutYear(day: string, isoDate: string): string {
  const year = isoDate.slice(0, 4);
  if (!/^\d{4}$/.test(year)) {
    return day;
  }
  const short = day.replace(new RegExp(`^${year}[\\s./-]+|[\\s./-]+${year}(?!\\d)`), '').trim();
  return short === '' ? day : short;
}

/**
 * Points of the weekly chart: the active students of every week under a short label (the day
 * without its year), so every week has one. A partial week is labelled like any other: the
 * caption of the chart, its table and the name it is announced with say it is partial. A week
 * without a value is left out instead of being drawn as zero.
 */
export function toWeeklyChartPoints(weeks: readonly WeekRowView[]): GenericChartPoint[] {
  return weeks.flatMap(week =>
    week.activeStudents === null ? [] : [{ label: week.shortLabel, value: week.activeStudents }],
  );
}

/** Intervals the kit chart splits its value axis into: 0, 25 %, 50 %, 75 % and 100 %. */
const WEEKLY_AXIS_INTERVALS = 4;

/**
 * Top of the scale of the weekly chart: the busiest week rounded up to a multiple of the axis
 * intervals, so every tick is a whole number of students ("20 alumnos" at the top of a peak of
 * 20, never "1,75 alumnos"). At least one student per interval, for a course with no activity.
 */
export function weeklyChartScaleMax(points: readonly GenericChartPoint[]): number {
  const peak = Math.max(0, ...points.map(point => point.value));
  return Math.max(
    WEEKLY_AXIS_INTERVALS,
    Math.ceil(peak / WEEKLY_AXIS_INTERVALS) * WEEKLY_AXIS_INTERVALS,
  );
}

/**
 * How the weekly chart writes a count, with what it counts: the ticks of its axis, the value of
 * each point when it is pointed at or focused, and its bars and table in the other views. A
 * number alone at the top of the axis did not say it was students.
 */
export function weeklyStudentsText(value: number, i18n: I18nPort): string {
  const count = formatPlatformNumber(value, '1.0-0', i18n.locale());
  return i18n.t(`${KEY}.weekly.${value === 1 ? 'studentsOne' : 'studentsMany'}`, { count });
}

/**
 * Caption of the weekly chart with the days it goes from and to, year included: the labels under
 * its points are short, so the year is read here. A week at either end the period only holds a
 * part of (the one in progress, as a rule) is said partial in words, so the drop of its point is
 * not read as a drop in participation without relying on color or on the table.
 *
 * @param weeks weeks of the period, oldest first
 * @param caption what the chart draws, already translated
 * @param i18n translation port
 */
export function weeklyChartCaption(
  weeks: readonly WeekRowView[],
  caption: string,
  i18n: I18nPort,
): string {
  const first = weeks.at(0);
  const last = weeks.at(-1);
  if (!first || !last) {
    return caption;
  }
  const day = (week: WeekRowView): string =>
    week.partial ? i18n.t(`${KEY}.weekly.chartPartial`, { date: week.label }) : week.label;
  return `${caption} \u00B7 ${day(first)} \u2013 ${day(last)}`;
}

/**
 * The weekly chart as it is announced: what it draws and every week by its full date with its
 * active students, a partial week said in words. It is the text alternative of the line, so it
 * does not use the short labels.
 *
 * @param weeks weeks of the period, oldest first
 * @param caption what the chart draws, already translated
 * @param i18n translation port
 */
export function weeklyChartName(
  weeks: readonly WeekRowView[],
  caption: string,
  i18n: I18nPort,
): string {
  const points = weeks.flatMap(week => {
    if (week.activeStudents === null) {
      return [];
    }
    const day = week.partial
      ? i18n.t(`${KEY}.weekly.chartPartial`, { date: week.label })
      : week.label;
    return [`${day} ${week.activeStudents}`];
  });
  return points.length > 0 ? `${caption}: ${points.join(', ')}` : caption;
}

/** How many students of the course took part in a week, and how many did not. */
export interface WeekParticipationShare {
  /** The week it is about, as `WeekRowView` labels it. */
  week: WeekRowView;
  /** Students with at least one closed attempt in the week. */
  active: number;
  /** The rest of the course; never negative. */
  inactive: number;
}

/**
 * Participation of the course in the last full week: the active students of that week against
 * the students of the course. Null when it cannot be told: the size of the course is not known
 * (or is zero), the period holds no full week, or the engine sent no active students for it. A
 * course listed with fewer students than were active (the list and the engine are read apart)
 * counts nobody as inactive instead of a negative number.
 *
 * @param weeks weeks of the period, oldest first
 * @param totalStudents students of the course, as the panel lists them; null when unknown
 */
export function lastWeekParticipation(
  weeks: readonly WeekRowView[],
  totalStudents: number | null,
): WeekParticipationShare | null {
  const { last } = lastFullWeeks(weeks);
  const active = last?.activeStudents ?? null;
  if (last === null || active === null || totalStudents === null || !(totalStudents > 0)) {
    return null;
  }
  return { week: last, active, inactive: Math.max(0, totalStudents - active) };
}

/** A figure of the last full week; also the key of its texts in the dictionary. */
export type WeeklyFigureKey = 'activeStudents' | 'attempts' | 'pace';

/** One figure of the last full week of the participation block, ready to print. */
export interface WeeklyFigureView {
  key: WeeklyFigureKey;
  /** The figure, or the "no data" text when the week has no value for it. */
  value: string;
  /** How it moved against the full week before; empty when either week has no value for it. */
  change: string;
}

/** Decimals the pace is shown with: two figures are compared as they are read. */
const PACE_DECIMALS = 100;

const roundPace = (pace: number): number => Math.round(pace * PACE_DECIMALS) / PACE_DECIMALS;

/**
 * The last week the period holds whole and the whole week before it. A partial week (the one the
 * period starts in, the one in progress) is never one of them: it holds fewer days, so it would
 * read as a drop.
 *
 * @param weeks weeks of the period, oldest first
 */
export function lastFullWeeks(weeks: readonly WeekRowView[]): {
  last: WeekRowView | null;
  previous: WeekRowView | null;
} {
  const full = weeks.filter(week => !week.partial);
  return { last: full.at(-1) ?? null, previous: full.at(-2) ?? null };
}

/**
 * The words for how a figure moved against the week before: the size of the change with its sign,
 * or that it is the same. Empty when either figure is unknown: a change is never guessed.
 */
function weeklyChangeText(
  current: number | null,
  previous: number | null,
  format: (value: number) => string,
  i18n: I18nPort,
): string {
  if (current === null || previous === null) {
    return '';
  }
  const change = roundPace(current - previous);
  if (change === 0) {
    return i18n.t(`${KEY}.weekly.change.same`);
  }
  return i18n.t(`${KEY}.weekly.change.${change > 0 ? 'up' : 'down'}`, {
    value: format(Math.abs(change)),
  });
}

/**
 * The three figures of the last full week: active students, attempts and resolution pace, each
 * with how it moved against the full week before. Without a full week every figure says "no data".
 *
 * @param weeks weeks of the period, oldest first
 * @param i18n translation port
 */
export function toWeeklyFigures(weeks: readonly WeekRowView[], i18n: I18nPort): WeeklyFigureView[] {
  const { last, previous } = lastFullWeeks(weeks);
  const noData = i18n.t('admin.teacherPanel.noData');
  const count = (value: number): string => String(value);
  const pace = (value: number): string => formatPlatformNumber(value, '1.0-2', i18n.locale());
  const figure = (
    key: WeeklyFigureKey,
    current: number | null,
    before: number | null,
    format: (value: number) => string,
  ): WeeklyFigureView => ({
    key,
    value: current === null ? noData : format(current),
    change: weeklyChangeText(current, before, format, i18n),
  });
  // The pace is compared as it is read, with two decimals, so "1,5" against "1,5" is never a change.
  const shownPace = (week: WeekRowView | null): number | null => {
    const value = week?.pace ?? null;
    return value === null ? null : roundPace(value);
  };
  return [
    figure('activeStudents', last?.activeStudents ?? null, previous?.activeStudents ?? null, count),
    figure('attempts', last?.attempts ?? null, previous?.attempts ?? null, count),
    figure('pace', shownPace(last), shownPace(previous), pace),
  ];
}
