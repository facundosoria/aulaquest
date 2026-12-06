import { CourseStats } from '../../../core/ui/course-card/course-card.component';
import { cohortDisplayName } from '../../courses/data-access/cohort-settings.models';
import { MyCohortSummary } from '../../courses/data-access/course-cohort.models';
import { compareText } from '../../../core/format';

/**
 * View models for the student home (dashboard) redesign.
 *
 * These types describe what the `screen-dashboard-alumno` mock renders: the
 * course carousel and the deadline timeline. The carousel is mapped from
 * GET /course/course-cohorts/me; the timeline has no backend contract yet.
 */

/** Deadline filter of the student timeline (mock `timeline-filter-select`); `''` is "all". */
export type TimelineFilter = '' | 'overdue' | 'upcoming';

/** Ordering of the student timeline (mock `timeline-sort-select`). */
export type TimelineSort = 'date' | 'course';

/** Deadline state of a timeline activity. */
export type TimelineStatus = 'overdue' | 'urgent' | 'open';

/** Course card of the home carousel, mapped from one of the user's cohorts. */
export interface RecentCourseCard {
  /** Course cohort id; the card links to its roadmap. */
  readonly cohortId: string;
  /** Display name (cohort override or course base name). */
  readonly name: string;
  /** Cohort dates (e.g. `mar 2026 – jul 2026`); empty when they are missing. */
  readonly period: string;
  /** XP, coins and lives of the student in the course; absent while unknown. */
  readonly stats?: CourseStats | null;
}

const MONTHS = ['ene', 'feb', 'mar', 'abr', 'may', 'jun', 'jul', 'ago', 'sep', 'oct', 'nov', 'dic'];

/**
 * `YYYY-MM-DD` (or a full ISO timestamp) as `mmm YYYY`. Reads the parts
 * directly instead of going through `Date`, so the time zone never shifts the
 * month. Returns `null` for anything else.
 */
function monthYear(isoDate: string | undefined): string | null {
  const match = /^(\d{4})-(\d{2})/.exec(isoDate ?? '');
  if (!match) return null;
  const month = MONTHS[Number(match[2]) - 1];
  return month ? `${month} ${match[1]}` : null;
}

/** Maps a cohort of GET /course/course-cohorts/me to its carousel card. */
export function toRecentCourseCard(
  cohort: MyCohortSummary,
  stats: CourseStats | null = null,
): RecentCourseCard {
  const start = monthYear(cohort.startDate);
  const end = monthYear(cohort.endDate);
  return {
    cohortId: cohort.id,
    name: cohortDisplayName(cohort),
    period: start && end ? `${start} – ${end}` : (start ?? end ?? ''),
    stats: stats ?? undefined,
  };
}

/** Deadline entry of the student timeline. */
export interface TimelineActivity {
  readonly id: string;
  /** Human-readable date (e.g. `jueves, 24 de septiembre de 2026`). */
  readonly dateLabel: string;
  readonly title: string;
  readonly courseName: string;
  readonly status: TimelineStatus;
  /** Student-facing status chip (e.g. `Atrasados`, `Próximo a vencer`). */
  readonly statusLabel: string;
  /** Activity kind (e.g. `Vencimiento de Tarea`, `Cuestionario Práctico`). */
  readonly kind: string;
  /** Game-flavoured reward line (e.g. `+15 Monedas TPI · +40 XP`). */
  readonly reward: string;
  /** Call to action (e.g. `Resolver Misión`). */
  readonly actionLabel: string;
}

/**
 * Applies the timeline toolbar state (filter, sort, free-text search) to a
 * list of activities. Pure function so it stays unit-testable without a
 * component fixture. `date` keeps the source order (already chronological).
 */
export function filterTimelineActivities(
  activities: readonly TimelineActivity[],
  filter: TimelineFilter,
  sort: TimelineSort,
  query: string,
  locale?: string,
): TimelineActivity[] {
  const normalizedQuery = query.trim().toLowerCase();
  const visible = activities.filter(activity => {
    if (filter === 'overdue' && activity.status !== 'overdue') return false;
    if (filter === 'upcoming' && activity.status === 'overdue') return false;
    if (normalizedQuery.length === 0) return true;
    return (
      activity.title.toLowerCase().includes(normalizedQuery) ||
      activity.courseName.toLowerCase().includes(normalizedQuery) ||
      activity.kind.toLowerCase().includes(normalizedQuery)
    );
  });
  if (sort === 'course') {
    return [...visible].sort((left, right) =>
      compareText(left.courseName, right.courseName, locale),
    );
  }
  return [...visible];
}
