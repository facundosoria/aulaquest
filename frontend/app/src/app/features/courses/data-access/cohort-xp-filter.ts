import { GenericSelectOption } from '@2026-p4-fe/ui';
import { I18nPort } from '../../../core/i18n';
import { RoadmapXpTimeline } from './cohort-progress.models';
import { formatDayText, parseIsoWeek, XpWeekRange } from './cohort-xp-weeks';

export type XpPeriodUnit = 'week' | 'month' | 'year';

export interface XpPeriodPoint {
  label: string;
  xp: number;
}

const KEYS = 'dashboards.course.summary.xp';

/**
 * Builds the options for the first select: Semana, Mes, Año.
 */
export function buildPeriodUnitOptions(i18n: I18nPort): GenericSelectOption[] {
  return [
    { value: 'week', label: i18n.t(`${KEYS}.filters.unitWeek`) },
    { value: 'month', label: i18n.t(`${KEYS}.filters.unitMonth`) },
    { value: 'year', label: i18n.t(`${KEYS}.filters.unitYear`) },
  ];
}

/**
 * Generates options for the second select:
 * - 'week': "Last N weeks" (e.g. 1, 2, 4, 6, 8, 12 weeks), capped by cohort antiquity.
 * - 'month': "Last N months" (e.g. 1, 2, 3, 6, 12 months), capped by cohort antiquity.
 * - 'year': Specific years available (e.g. 2026, 2025), capped by cohort antiquity.
 */
export function buildTargetOptions(
  unit: XpPeriodUnit,
  todayStr: string,
  cohortStartDateStr: string | undefined,
  i18n: I18nPort,
): GenericSelectOption[] {
  const [currY, currM, currD] = todayStr.split('-').map(Number);
  const startLimit = cohortStartDateStr ? cohortStartDateStr.slice(0, 10) : undefined;
  const todayDate = new Date(Date.UTC(currY, currM - 1, currD));

  if (unit === 'week') {
    const candidateWeeks = [1, 2, 4, 6, 8, 12];
    let maxAllowedWeeks = 12;

    if (startLimit) {
      const [startY, startM, startD] = startLimit.split('-').map(Number);
      const startDate = new Date(Date.UTC(startY, startM - 1, startD));
      const diffMs = Math.max(0, todayDate.getTime() - startDate.getTime());
      const diffDays = Math.floor(diffMs / (24 * 60 * 60 * 1000));
      // Calculate how many weeks elapsed since start
      const elapsedWeeks = Math.max(1, Math.ceil((diffDays + 1) / 7));
      maxAllowedWeeks = Math.min(12, elapsedWeeks);
    }

    const availableWeeks = candidateWeeks.filter((w, idx) => w <= maxAllowedWeeks || idx === 0);

    return availableWeeks.map(w => ({
      value: String(w),
      label:
        w === 1
          ? i18n.t(`${KEYS}.filters.lastOneWeek`)
          : i18n.t(`${KEYS}.filters.lastWeeks`, { count: w }),
    }));
  }

  if (unit === 'month') {
    const candidateMonths = [1, 2, 3, 6, 12];
    let maxAllowedMonths = 12;

    if (startLimit) {
      const [startY, startM] = startLimit.split('-').map(Number);
      const elapsedMonths = (currY - startY) * 12 + (currM - startM) + 1;
      maxAllowedMonths = Math.min(12, Math.max(1, elapsedMonths));
    }

    const availableMonths = candidateMonths.filter((m, idx) => m <= maxAllowedMonths || idx === 0);

    return availableMonths.map(m => ({
      value: String(m),
      label:
        m === 1
          ? i18n.t(`${KEYS}.filters.lastOneMonth`)
          : i18n.t(`${KEYS}.filters.lastMonths`, { count: m }),
    }));
  }

  // Year unit: candidate years starting from currY backwards (up to 5 years or capped by cohort antiquity)
  let maxAllowedYears = 5;

  if (startLimit) {
    const startY = Number(startLimit.slice(0, 4));
    const elapsedYears = Math.max(1, currY - startY + 1);
    maxAllowedYears = Math.min(5, elapsedYears);
  }

  const availableYears: number[] = [];
  for (let i = 0; i < maxAllowedYears; i++) {
    availableYears.push(currY - i);
  }

  return availableYears.map(year => ({
    value: String(year),
    label: i18n.t(`${KEYS}.filters.yearOption`, { year }),
  }));
}

/**
 * Computes the date range (`from` and `to`) needed to request Roadmap weekly XP for the selected unit & target.
 */
export function getQueryRangeForSelection(
  unit: XpPeriodUnit,
  target: string,
  todayStr: string,
): XpWeekRange {
  const [currY, currM, currD] = todayStr.split('-').map(Number);
  const todayDate = new Date(Date.UTC(currY, currM - 1, currD));
  const DAY_MS = 24 * 60 * 60 * 1000;

  if (unit === 'week') {
    const count = Number(target) || 1;
    // Current Monday
    const dayOfWeek = (todayDate.getUTCDay() + 6) % 7;
    const currentMonday = new Date(todayDate.getTime() - dayOfWeek * DAY_MS);
    const startMonday = new Date(currentMonday.getTime() - (count - 1) * 7 * DAY_MS);
    return {
      from: startMonday.toISOString().slice(0, 10),
      to: todayStr,
    };
  }

  if (unit === 'month') {
    const count = Number(target) || 1;
    // Go back count months from first of current month (count=1 -> current month; count=3 -> current and 2 previous)
    const startMonthDate = new Date(Date.UTC(currY, currM - count, 1));
    return {
      from: startMonthDate.toISOString().slice(0, 10),
      to: todayStr,
    };
  }

  // Year unit: target is the count of years (1..12) or an explicit 4-digit year
  const num = Number(target) || 1;
  const startYear = num > 1900 ? num : currY - (num - 1);
  const from = `${startYear}-01-01`;
  const to = num > 1900 && num !== currY ? `${num}-12-31` : todayStr;
  return { from, to };
}

/**
 * Finds the Thursday date of an ISO week, which definitively identifies the ISO year and month.
 */
export function thursdayOfIsoWeek(mondayStr: string): Date {
  const [y, m, d] = mondayStr.split('-').map(Number);
  const monday = new Date(Date.UTC(y, m - 1, d));
  return new Date(monday.getTime() + 3 * 24 * 60 * 60 * 1000);
}

/**
 * Transforms Roadmap timeline points according to the chosen period unit.
 * Only points with real activity or within the valid period are included (no empty ghost items).
 *
 * - 'week': shows the weeks in the selected range, labeled by their start day via formatDayText.
 * - 'month': aggregates weekly points by month (using Thursday of each ISO week for month placement).
 * - 'year': aggregates points by year.
 */
export function transformTimelineForPeriod(
  timeline: RoadmapXpTimeline,
  unit: XpPeriodUnit,
  locale: string,
): XpPeriodPoint[] {
  if (timeline?.status !== 'AVAILABLE' || !timeline.points || timeline.points.length === 0) {
    return [];
  }

  if (unit === 'week') {
    const points: XpPeriodPoint[] = [];
    for (const pt of timeline.points) {
      const parsed = parseIsoWeek(pt.period);
      if (parsed && typeof pt.xpTotal === 'number') {
        const label = formatDayText(parsed.monday, locale);
        points.push({ label, xp: pt.xpTotal });
      }
    }
    return points;
  }

  if (unit === 'month') {
    const monthlyMap = new Map<string, { date: Date; xp: number }>();

    for (const pt of timeline.points) {
      const parsed = parseIsoWeek(pt.period);
      if (parsed && typeof pt.xpTotal === 'number') {
        const thursday = thursdayOfIsoWeek(parsed.monday);
        const y = thursday.getUTCFullYear();
        const m = thursday.getUTCMonth();
        const key = `${y}-${String(m + 1).padStart(2, '0')}`;

        const existing = monthlyMap.get(key);
        if (existing) {
          existing.xp += pt.xpTotal;
        } else {
          monthlyMap.set(key, { date: thursday, xp: pt.xpTotal });
        }
      }
    }

    const sortedEntries = Array.from(monthlyMap.entries()).sort((a, b) => a[0].localeCompare(b[0]));
    return sortedEntries.map(([, data]) => {
      const monthLabel = new Intl.DateTimeFormat(locale, {
        month: 'short',
        year: 'numeric',
        timeZone: 'UTC',
      }).format(data.date);
      return { label: monthLabel, xp: data.xp };
    });
  }

  // Year unit: aggregates by year
  const yearlyMap = new Map<string, number>();
  for (const pt of timeline.points) {
    const parsed = parseIsoWeek(pt.period);
    if (parsed && typeof pt.xpTotal === 'number') {
      const thursday = thursdayOfIsoWeek(parsed.monday);
      const year = String(thursday.getUTCFullYear());
      yearlyMap.set(year, (yearlyMap.get(year) ?? 0) + pt.xpTotal);
    }
  }
  return Array.from(yearlyMap.entries())
    .sort((a, b) => a[0].localeCompare(b[0]))
    .map(([label, xp]) => ({ label, xp }));
}
