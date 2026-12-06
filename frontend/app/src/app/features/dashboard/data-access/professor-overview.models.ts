import type { CourseCohortItem } from '../../courses/data-access/course-cohort.models';

import type { PendingAppeal } from '../../challenges/theoretical-challenges/data-access/appeal.models';
import type { PendingByContent } from '../../challenges/theoretical-challenges/data-access/manual-correction.models';

/** What the professor home shows of one course. `null` means the value could not be read. */
export interface ProfessorCourseOverview {
  readonly id: string;
  readonly name: string;
  /** Students active in the last seven days. */
  readonly active: number | null;
  readonly enrolled: number | null;
  /** Challenges with at least one answer waiting for the professor. */
  readonly pendingChallenges: number | null;
  /** The content whose answers the professor grades first; the queue of answers opens on it. */
  readonly answersContentId: string | null;
  /** Closest deadline of the pending answers (ISO-8601 UTC). */
  readonly nextDueAt: string | null;
  readonly appeals: number | null;
  readonly requests: number | null;
  /** Pending answers by content, as read; the home widgets list them. `null` when unread. */
  readonly pendingByContent?: readonly PendingByContent[] | null;
  /**
   * Attempts waiting for a grade, by content: the answers of one student to one content are one
   * attempt. `null` when the pending answers could not be read; the counts then fall back to the
   * answers.
   */
  readonly pendingAttempts?: ReadonlyMap<string, number> | null;
  /** Pending appeals, as read (anonymous by design). `null` when unread. */
  readonly pendingAppeals?: readonly PendingAppeal[] | null;
}

/** What the home sums over every course it read. `null` means no course could tell. */
export interface ProfessorTotals {
  readonly challenges: number | null;
  /** Closest deadline of the pending challenges (ISO-8601 UTC). */
  readonly firstDue: string | null;
  readonly appeals: number | null;
  readonly requests: number | null;
  /** Students active in the last seven days, over the courses that report both numbers. */
  readonly active: number | null;
  readonly enrolled: number | null;
}

function sum(values: readonly (number | null)[]): number | null {
  const known = values.filter((value): value is number => value !== null);
  return known.length > 0 ? known.reduce((total, value) => total + value, 0) : null;
}

/**
 * Totals of every course for the summary on top of the home. A value no course could read stays
 * `null`, so the home leaves it out instead of showing a false 0.
 *
 * @param courses the courses the home read
 * @returns the totals
 */
export function professorTotals(courses: readonly ProfessorCourseOverview[]): ProfessorTotals {
  const reporting = courses.filter(course => course.active !== null && !!course.enrolled);
  const dues = courses
    .filter(course => !!course.pendingChallenges)
    .map(course => course.nextDueAt)
    .filter((due): due is string => !!due)
    .sort();
  return {
    challenges: sum(courses.map(course => course.pendingChallenges)),
    firstDue: dues[0] ?? null,
    appeals: sum(courses.map(course => course.appeals)),
    requests: sum(courses.map(course => course.requests)),
    active: reporting.length > 0 ? sum(reporting.map(course => course.active)) : null,
    enrolled: reporting.length > 0 ? sum(reporting.map(course => course.enrolled)) : null,
  };
}

const dayOf = (iso: string): string => iso.slice(0, 10);

/**
 * The courses the home reads first: the ones being taught today, which hold the answers and the
 * appeals, then the ones still to start, then the finished ones; each group keeps the order it
 * came in. The list arrives newest first, so courses of the next term would fill the few the home
 * reads and leave out the running ones.
 *
 * @param cohorts the courses of the professor, in the order the list sends them
 * @param today the current day (`YYYY-MM-DD`)
 * @returns the same courses, the running ones first
 */
export function runningCoursesFirst(
  cohorts: readonly CourseCohortItem[],
  today: string,
): CourseCohortItem[] {
  const rank = (cohort: CourseCohortItem): number => {
    if (dayOf(cohort.startDate) > today) return 1;
    return dayOf(cohort.endDate) < today ? 2 : 0;
  };
  return cohorts
    .map((cohort, index) => ({ cohort, index, rank: rank(cohort) }))
    .sort((a, b) => a.rank - b.rank || a.index - b.index)
    .map(entry => entry.cohort);
}
