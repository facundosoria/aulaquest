import { formatIsoDay } from '../../../core/format';
import type { RegionalFormatService } from '../../../core/format';
import { CourseStats } from '../../../core/ui/course-card/course-card.component';
import { readCohortSettings } from './cohort-settings.models';
import { CurrentUserIdentity, extractTutorsList } from './cohort-tutors.util';
import { CohortStatus, MyCohortSummary } from './course-cohort.models';
import { compareText } from '../../../core/format';

/**
 * View models for the student "Mis Cursos" redesign
 * (`screen-cursos-alumno` mock).
 */

/** Cycle tabs of the student courses screen. */
export type StudentCourseTab = 'active' | 'history' | 'all';

/** Ordering of the toolbar. `recent` keeps the source order. */
export type StudentCourseSort = 'recent' | 'name';

/** Gamification metrics of the student inside the course. Conforms to canonical CourseStats. */
export interface StudentCourseStats extends CourseStats {
  readonly level?: number;
  readonly currentXp?: number;
  readonly levelXp?: number;
}

/**
 * Lives the student can still put in play: the current ones minus those held by attempts that are
 * not resolved yet, never below zero. It is Accounting's own rule (a challenge reservation needs
 * `currentLives - reservedLives` free), and Accounting sends both numbers but not the result.
 * @param stats the lives of the course
 * @returns the free lives
 */
export function freeLivesOf(stats: Pick<CourseStats, 'lives' | 'reservedLives'>): number {
  return Math.max(0, stats.lives - (stats.reservedLives ?? 0));
}

/** Whether the course reports a level and the XP of it, so the level bar can be drawn. */
export function hasXpMetrics(stats: StudentCourseStats): boolean {
  return stats.level !== undefined && stats.currentXp !== undefined && stats.levelXp !== undefined;
}

/** Progress through the current level, 0–100, rounded; 0 when the course does not report it. */
export function xpPercent(stats: StudentCourseStats): number {
  if (stats.currentXp === undefined || stats.levelXp === undefined || stats.levelXp <= 0) {
    return 0;
  }
  return Math.min(100, Math.max(0, Math.round((stats.currentXp / stats.levelXp) * 100)));
}

/**
 * Kit category (1–8, `--category-N`) for a course without its own colour. Derived from the id, so a
 * course keeps it across tabs, searches, sort orders and screens.
 */
export function courseCategoryOf(courseId: string): number {
  let hash = 0;
  for (const char of courseId) hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  return (hash % 8) + 1;
}

/** Teaching staff member assigned to the cohort. */
export interface StudentProfessor {
  readonly id?: string;
  readonly name: string;
  readonly email?: string;
  readonly role?: string;
  readonly isCurrentUser?: boolean;
}

/** Name, or the email when the name is blank, so a teacher reads the same everywhere. */
export function professorLabel(prof: StudentProfessor): string {
  return prof.name.trim() || (prof.email?.trim() ?? '');
}

/** First letter of a teacher's label for the avatar, `P` when there is none. */
export function professorInitial(label: string): string {
  const trimmed = label.trim();
  return trimmed.length > 0 ? trimmed.charAt(0).toUpperCase() : 'P';
}

/** Visible section summary for the course card. */
export interface StudentSectionPreview {
  readonly id: string;
  readonly title: string;
  readonly description?: string;
  readonly activitiesCount?: number;
}

/** Student course card of the grid and list views. */
export interface StudentCourse {
  /** Course cohort id; the `:id` of `/roadmap/play/:id`. */
  readonly id: string;
  /** Display name of the course (the base course name or cohort override). */
  readonly name: string;
  /** Name of the subject, without the name of the cohort. */
  readonly subject: string;
  /** Long or short description of the course. */
  readonly description?: string;
  /** Cohort period as a readable date range. */
  readonly period: string;
  /** ISO start date of the cohort. */
  readonly startDate: string;
  /** ISO end date of the cohort. */
  readonly endDate: string;
  /** In `En curso` when true, in `Historial` when false. */
  readonly active: boolean;
  /** Underlying lifecycle status. */
  readonly status: CohortStatus;
  /** Modality identifier (e.g. VIRTUAL, PRESENTIAL, HYBRID). */
  readonly modality?: string;
  /** Scheduled start time of the class (e.g. 18:30). */
  readonly startTime?: string;
  /** Scheduled end time of the class (e.g. 22:30). */
  readonly endTime?: string;
  /** Classroom name, room, or meet link. */
  readonly classroom?: string;
  /** Hex color or theme accent for the course card. */
  readonly color?: string;
  /** Configured tags of the cohort. */
  readonly tags?: readonly string[];
  /** Gamification stats (lives, XP, coins, level). */
  readonly stats?: StudentCourseStats;
  /** The account of the course could not be read, so there are no stats to show. */
  readonly balanceUnavailable?: boolean;
  /** Teaching staff / professors. */
  readonly professors?: readonly StudentProfessor[];
  /** Visible sections and modules of the course. */
  readonly sections?: readonly StudentSectionPreview[];
}

function formatDate(
  value: string,
  locale: string,
  regionalFormat?: Pick<RegionalFormatService, 'date'>,
): string {
  const formatted = regionalFormat?.date(value, 'UTC');
  if (formatted) return formatted;
  return formatIsoDay(value, locale) ?? value;
}

/** Source accounting contract for mapping stats. Level/XP are optional as CourseBalance only guarantees coins and lives. */
export interface CourseStatsSource {
  readonly lives: number;
  readonly maxLives: number;
  readonly reservedLives?: number;
  readonly coins: number;
  readonly xp?: number | null;
  readonly level?: number;
  readonly currentXp?: number;
  readonly levelXp?: number;
}

/** Maps a cohort of the authenticated student onto the card model. */
export function toStudentCourse(
  cohort: MyCohortSummary,
  accounting?: CourseStatsSource | null,
  professors?: readonly StudentProfessor[],
  sections?: readonly StudentSectionPreview[],
  currentUser?: CurrentUserIdentity | null,
  locale = 'es-AR',
  regionalFormat?: Pick<RegionalFormatService, 'date'>,
): StudentCourse {
  const parsedSettings = readCohortSettings(cohort.settings);
  const rawCohort: Record<string, unknown> = cohort;
  const nameVal = rawCohort['name'];
  const rawCohortName =
    typeof nameVal === 'string' && nameVal.trim().length > 0 ? nameVal.trim() : undefined;

  const shortDescVal = rawCohort['shortDescription'];
  const rawShortDesc =
    typeof shortDescVal === 'string' && shortDescVal.trim().length > 0
      ? shortDescVal.trim()
      : undefined;

  const descVal = rawCohort['description'];
  const rawCohortDesc =
    typeof descVal === 'string' && descVal.trim().length > 0 ? descVal.trim() : undefined;

  const description =
    rawShortDesc ??
    (parsedSettings.description.length > 0 ? parsedSettings.description : rawCohortDesc);
  const color = parsedSettings.color.length > 0 ? parsedSettings.color : undefined;
  const modality = parsedSettings.modality.length > 0 ? parsedSettings.modality : undefined;
  const startTime = parsedSettings.startTime.length > 0 ? parsedSettings.startTime : undefined;
  const endTime = parsedSettings.endTime.length > 0 ? parsedSettings.endTime : undefined;
  const classroom = parsedSettings.classroom.length > 0 ? parsedSettings.classroom : undefined;
  const displayName = parsedSettings.displayName || (rawCohortName ?? cohort.courseBaseName);
  const tags = parsedSettings.tags.length > 0 ? parsedSettings.tags : undefined;

  const stats: StudentCourseStats | undefined = accounting
    ? {
        lives: accounting.lives,
        maxLives: accounting.maxLives,
        ...(accounting.reservedLives === undefined
          ? {}
          : { reservedLives: accounting.reservedLives }),
        coins: accounting.coins,
        xp: accounting.xp ?? null,
        ...(accounting.level !== undefined ? { level: accounting.level } : {}),
        ...(accounting.currentXp !== undefined ? { currentXp: accounting.currentXp } : {}),
        ...(accounting.levelXp !== undefined ? { levelXp: accounting.levelXp } : {}),
      }
    : undefined;

  const tutorsList = extractTutorsList(cohort.settings, currentUser);
  const mappedProfessors: readonly StudentProfessor[] | undefined =
    professors ??
    (tutorsList.length > 0
      ? tutorsList.map(t => ({
          ...(t.id !== undefined ? { id: t.id } : {}),
          name: t.name,
          ...(t.email !== undefined ? { email: t.email } : {}),
          ...(t.role !== undefined ? { role: t.role } : {}),
          ...(t.isCurrentUser ? { isCurrentUser: true } : {}),
        }))
      : undefined);

  const mappedSections: readonly StudentSectionPreview[] | undefined =
    sections ??
    (Array.isArray(cohort.settings?.['sections'])
      ? (cohort.settings['sections'] as readonly StudentSectionPreview[])
      : undefined);

  return {
    id: cohort.id,
    name: displayName,
    description,
    subject: cohort.courseBaseName,
    startDate: cohort.startDate,
    endDate: cohort.endDate,
    period: `${formatDate(cohort.startDate, locale, regionalFormat)} – ${formatDate(cohort.endDate, locale, regionalFormat)}`,
    active: cohort.status === 'ACTIVE',
    status: cohort.status,
    color,
    modality,
    startTime,
    endTime,
    classroom,
    tags,
    stats,
    professors: mappedProfessors,
    sections: mappedSections,
  };
}

/**
 * Applies the toolbar state (tab and sort) to the server-filtered student
 * courses. Pure function so it stays unit-testable without a component fixture.
 */
export function filterStudentCourses(
  courses: readonly StudentCourse[],
  tab: StudentCourseTab,
  sort: StudentCourseSort,
  accessTimestamps?: Record<string, number>,
  locale?: string,
): StudentCourse[] {
  const visible = courses.filter(course => {
    if (tab === 'active' && !course.active) return false;
    if (tab === 'history' && course.active) return false;
    return true;
  });

  if (sort === 'name') {
    return [...visible].sort((left, right) => compareText(left.name, right.name, locale));
  }
  if (sort === 'recent' && accessTimestamps) {
    const hasAnyTimestamp = visible.some(c => (accessTimestamps[c.id] ?? 0) > 0);
    if (hasAnyTimestamp) {
      return [...visible].sort((left, right) => {
        const timeA = accessTimestamps[left.id] ?? 0;
        const timeB = accessTimestamps[right.id] ?? 0;
        return timeB - timeA;
      });
    }
  }
  return [...visible];
}
