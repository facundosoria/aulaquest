import { RoadmapCohortProgress, RoadmapXpTimeline } from './cohort-progress.models';
import { formatDayText, parseIsoWeek } from './cohort-xp-weeks';

/** Why a block of Roadmap shows no numbers at all. */
export type ProgressBlockReason = 'noData' | 'insufficientSample';

/** What a number of the progress card can show: the value, or the reason there is none. Never a 0. */
export type ProgressMetric =
  | { readonly kind: 'value'; readonly value: number }
  | { readonly kind: ProgressBlockReason | 'unavailable' };

/** What the progress card shows. Every number is what Roadmap sent, never recalculated. */
export interface CohortProgressView {
  /** Mean progress of the students, from 0 to 100. */
  averageProgressPercent: ProgressMetric;
  averageXp: ProgressMetric;
  activeLast7Days: ProgressMetric;
  /** Students of the population of Roadmap, which is not the one of Courses: only a reference. */
  totalEnrolled: number;
  /** Set when Roadmap hides the whole block, so the card says so once instead of on each number. */
  blockReason: ProgressBlockReason | null;
}

function blockReasonOf(status: RoadmapCohortProgress['status']): ProgressBlockReason | null {
  if (status === 'NO_DATA') {
    return 'noData';
  }
  return status === 'INSUFFICIENT_SAMPLE' ? 'insufficientSample' : null;
}

/**
 * A `null` of Roadmap is a value it could not calculate, so it is never drawn as 0; a real 0 is.
 *
 * @param progress progress summary of the cohort, as Roadmap sent it
 * @returns the numbers of the progress card
 */
export function toProgressView(progress: RoadmapCohortProgress): CohortProgressView {
  const blockReason = blockReasonOf(progress.status);
  const metric = (value: number | null | undefined): ProgressMetric => {
    if (blockReason) {
      return { kind: blockReason };
    }
    return typeof value === 'number' ? { kind: 'value', value } : { kind: 'unavailable' };
  };
  return {
    averageProgressPercent: metric(progress.nodes?.completedPctAverage),
    averageXp: metric(progress.xp?.average),
    activeLast7Days: metric(progress.activeLast7Days),
    totalEnrolled: progress.totalEnrolled,
    blockReason,
  };
}

/** One week of the XP chart and of its table. */
export interface XpWeekRow {
  /** ISO week as Roadmap sends it, such as `2026-W43`. */
  period: string;
  /** Number of the ISO week. */
  week: number;
  /** Short label of the chart: the day the week starts on. */
  label: string;
  /** First and last day of the week, written for the table. */
  rangeText: string;
  /** XP generated that week: a flow, not an accumulated total. */
  xp: number;
  /** Students active that week; the weeks must not be added to get the unique students. */
  activeStudents: number | null;
}

/** What the weekly XP block shows. */
export type XpTimelineView =
  | { readonly kind: 'ready'; readonly rows: readonly XpWeekRow[] }
  | { readonly kind: ProgressBlockReason | 'unavailable' };

/**
 * Weeks come in the order of their date, whatever order Roadmap sent them in. A week with no
 * movements is a real 0 and stays; weeks Roadmap hides for a small sample are not filled with
 * zeros, the whole series is explained instead. A series that cannot be read with confidence
 * (a week that is not an ISO week, an XP that is not a number) is not drawn.
 *
 * @param timeline weekly XP of the cohort, as Roadmap sent it
 * @param locale BCP 47 tag of the active language, to write the days
 * @returns the rows of the chart and the table, or the reason there are none
 */
export function toXpTimelineView(timeline: RoadmapXpTimeline, locale: string): XpTimelineView {
  const blockReason = blockReasonOf(timeline.status);
  if (blockReason) {
    return { kind: blockReason };
  }
  const rows: (XpWeekRow & { monday: string })[] = [];
  for (const point of timeline.points) {
    const week = parseIsoWeek(point.period);
    if (!week || typeof point.xpTotal !== 'number') {
      return { kind: 'unavailable' };
    }
    rows.push({
      period: point.period,
      week: week.week,
      monday: week.monday,
      label: formatDayText(week.monday, locale),
      rangeText: `${formatDayText(week.monday, locale)} – ${formatDayText(week.sunday, locale)}`,
      xp: point.xpTotal,
      activeStudents: typeof point.activeStudents === 'number' ? point.activeStudents : null,
    });
  }
  if (rows.length === 0) {
    return { kind: 'unavailable' };
  }
  // `YYYY-MM-DD` sorts as text, so the Monday orders the weeks across a change of year.
  rows.sort((a, b) => a.monday.localeCompare(b.monday));
  return { kind: 'ready', rows: rows.map(({ monday: _monday, ...row }) => row) };
}
