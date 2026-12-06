import { PendingSurvey } from './survey.models';

/**
 * Days after the archive a student can leave the survey for later. The Courses backend has no
 * deadline of its own (it only lists the survey as pending), so the grace period lives here:
 * a change needs a deploy. Past it, the survey blocks the student again.
 */
export const SURVEY_GRACE_DAYS = 5;

const DAY_MS = 24 * 60 * 60 * 1000;

/**
 * Whole days the student has left to answer, counting a started day as one (so the last day reads
 * "1 day left"). 0 when the grace period is over; null when the archive date is unknown or not a
 * date, so the caller does not block the student for something it cannot measure.
 *
 * @param archivedAt instant the cohort was archived, as the backend sends it
 * @param now instant to measure from
 */
export function surveyDaysLeft(archivedAt: string | null | undefined, now: Date): number | null {
  if (!archivedAt) return null;
  const archived = Date.parse(archivedAt);
  if (Number.isNaN(archived)) return null;
  const remaining = archived + SURVEY_GRACE_DAYS * DAY_MS - now.getTime();
  return Math.min(SURVEY_GRACE_DAYS, Math.max(0, Math.ceil(remaining / DAY_MS)));
}

/** Whether the grace period of a pending survey is over, so it must be answered now. */
export function isSurveyOverdue(survey: Pick<PendingSurvey, 'archivedAt'>, now: Date): boolean {
  return surveyDaysLeft(survey.archivedAt, now) === 0;
}

/** The first pending survey that is past its grace period, if any. */
export function firstOverdueSurvey<T extends Pick<PendingSurvey, 'archivedAt'>>(
  surveys: readonly T[] | null | undefined,
  now: Date,
): T | undefined {
  return surveys?.find(survey => isSurveyOverdue(survey, now));
}

/**
 * The one pending survey every screen talks about: the first one past its grace period, else the
 * oldest, and one without a valid archive date last. Courses list and student home share it, so
 * both name the same course.
 *
 * @param surveys the pending surveys of the student
 * @param now instant to measure from
 */
export function pickPendingSurvey<T extends Pick<PendingSurvey, 'archivedAt'>>(
  surveys: readonly T[] | null | undefined,
  now: Date,
): T | undefined {
  if (!surveys?.length) return undefined;
  const overdue = firstOverdueSurvey(surveys, now);
  if (overdue) return overdue;
  const archivedAt = (survey: T): number => {
    const time = survey.archivedAt ? Date.parse(survey.archivedAt) : Number.NaN;
    return Number.isNaN(time) ? Number.POSITIVE_INFINITY : time;
  };
  // Compared, not subtracted: two undated surveys are both Infinity, and Infinity - Infinity is NaN.
  return [...surveys].sort((a, b) => Math.sign(archivedAt(a) - archivedAt(b) || 0))[0];
}

/**
 * i18n key of the sentence that tells the student about a pending survey: the reminder with the
 * days left (singular on the last day), the mandatory wording once the period is over, or a plain
 * line when the archive date is unknown (nothing is measured, so nothing is promised or enforced).
 */
export function surveyReminderKey(daysLeft: number | null): string {
  if (daysLeft === null) return 'surveys.banner.descriptionNoDeadline';
  if (daysLeft === 0) return 'surveys.banner.description';
  return daysLeft === 1 ? 'surveys.banner.descriptionSoonOne' : 'surveys.banner.descriptionSoon';
}
