import { I18nPort } from '../../../core/i18n';

/** Where a cohort stands between its start and end dates. */
export type CohortTimelinePhase = 'upcoming' | 'ongoing' | 'finished';

/** Elapsed share of a cohort's period, ready to render as a progress bar. */
export interface CohortTimeline {
  readonly phase: CohortTimelinePhase;
  /** Elapsed share of the period, 0–100. */
  readonly percent: number;
  /** Summary in the active language, e.g. `En curso · faltan 12 días`. */
  readonly label: string;
}

const MS_PER_DAY = 24 * 60 * 60 * 1000;

/**
 * Computes how far a cohort's period has run on `today`. Dates are compared as
 * calendar days (no time of day, no timezone shift), because the backend sends
 * date-only ISO strings that `new Date()` would parse as UTC midnight.
 *
 * @param i18n translation port, read in the active language
 * @returns the timeline, or `null` when a date is missing, malformed or the
 *   period ends before it starts.
 */
export function cohortTimeline(
  i18n: I18nPort,
  startDate: string,
  endDate: string,
  today: Date = new Date(),
): CohortTimeline | null {
  const start = toDayNumber(startDate);
  const end = toDayNumber(endDate);
  if (start === null || end === null || end < start) {
    return null;
  }
  const current = Math.floor(
    Date.UTC(today.getFullYear(), today.getMonth(), today.getDate()) / MS_PER_DAY,
  );

  if (current < start) {
    return { phase: 'upcoming', percent: 0, label: startsInLabel(i18n, start - current) };
  }
  if (current > end) {
    return {
      phase: 'finished',
      percent: 100,
      label: i18n.t('marketplace.misc.vitrina.timeline.finished'),
    };
  }
  const total = end - start;
  const percent = total === 0 ? 100 : Math.round(((current - start) / total) * 100);
  return { phase: 'ongoing', percent, label: remainingLabel(i18n, end - current) };
}

/** Parses `YYYY-MM-DD` (time part ignored) into a day count since the epoch. */
function toDayNumber(value: string): number | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(value ?? '');
  if (!match) {
    return null;
  }
  const [, year, month, day] = match;
  const time = Date.UTC(Number(year), Number(month) - 1, Number(day));
  return Number.isNaN(time) ? null : Math.floor(time / MS_PER_DAY);
}

function startsInLabel(i18n: I18nPort, days: number): string {
  return days === 1
    ? i18n.t('marketplace.misc.vitrina.timeline.startsTomorrow')
    : i18n.t('marketplace.misc.vitrina.timeline.startsIn', { days });
}

function remainingLabel(i18n: I18nPort, days: number): string {
  if (days === 0) {
    return i18n.t('marketplace.misc.vitrina.timeline.endsToday');
  }
  return days === 1
    ? i18n.t('marketplace.misc.vitrina.timeline.oneDayLeft')
    : i18n.t('marketplace.misc.vitrina.timeline.daysLeft', { days });
}
