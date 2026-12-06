import type {
  GenericAtRiskStudent,
  GenericCalendarEvent,
  GenericPendingAppeal,
  GenericPendingCorrection,
  GenericPendingEnrollmentGroup,
  GenericTodayClass,
  GenericTodayClassCourse,
} from '@2026-p4-fe/ui';

import type { RiskLevel, StudentActivitySummary } from '../../admin/data-access/reports.models';
import {
  cohortDisplayName,
  readCohortSettings,
} from '../../courses/data-access/cohort-settings.models';
import type { CourseCohortItem } from '../../courses/data-access/course-cohort.models';
import type { Activity, Roadmap, Section } from '../../roadmap/data-access/roadmap/roadmap.models';
import type { ProfessorCourseOverview } from './professor-overview.models';

/**
 * Data of the professor's "Mi resumen" widgets, built from the reads the home already makes (the
 * course overview), the course settings and the roadmap. Each function is pure: the page passes
 * what was read and gets what the kit widget takes. A course whose read failed adds nothing; it
 * never adds zeros.
 */

const WEEKDAYS = ['SUNDAY', 'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY'];

/** `HH:mm` of the given day, in the user's own time zone. */
function at(day: Date, time: string): Date {
  const [hours, minutes] = time.split(':').map(Number);
  const result = new Date(day);
  result.setHours(hours || 0, minutes || 0, 0, 0);
  return result;
}

/** Local `YYYY-MM-DD` of a date. */
function localDay(date: Date): string {
  const pad = (value: number): string => String(value).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

export function todayClassCourses(cohorts: readonly CourseCohortItem[]): GenericTodayClassCourse[] {
  return cohorts.map(cohort => ({ id: cohort.id, name: cohortDisplayName(cohort) }));
}

/**
 * Classes of today from each course's schedule. "Today" is the user's own day, not UTC, so a class
 * at 23:00 stays on its day.
 */
export function todayClasses(
  cohorts: readonly CourseCohortItem[],
  overview: readonly ProfessorCourseOverview[],
  now: Date,
  modalityLabel: (modality: string) => string = modality => modality,
): GenericTodayClass[] {
  const today = WEEKDAYS[now.getDay()];
  return cohorts.flatMap(cohort => {
    const settings = readCohortSettings(cohort.settings);
    if (!settings.startTime || !settings.classDays.some(day => day === today)) return [];
    const end = settings.endTime || settings.startTime;
    const enrolled = overview.find(course => course.id === cohort.id)?.enrolled ?? null;
    return [
      {
        id: cohort.id,
        courseId: cohort.id,
        course: cohortDisplayName(cohort),
        commission: '',
        room: settings.classroom || (settings.modality ? modalityLabel(settings.modality) : ''),
        start: settings.startTime,
        end,
        live: now >= at(now, settings.startTime) && now < at(now, end),
        ...(enrolled === null ? {} : { studentsCount: enrolled }),
      },
    ];
  });
}

/** Every activity of a roadmap, its subsections included. */
function activitiesOf(sections: readonly Section[]): Activity[] {
  return sections.flatMap(section => [
    ...section.activities,
    ...activitiesOf(section.subsections ?? []),
  ]);
}

/** Name of each challenge of the roadmaps, by challenge id, to title the pending corrections. */
export function challengeNames(roadmaps: ReadonlyMap<string, Roadmap | null>): Map<string, string> {
  const names = new Map<string, string>();
  for (const roadmap of roadmaps.values()) {
    for (const activity of activitiesOf(roadmap?.sections ?? [])) {
      if (activity.challengeId) names.set(activity.challengeId, activity.name);
    }
  }
  return names;
}

/**
 * Contents with answers waiting for the professor, the closest professor deadline first (after it
 * the AI grades). These are theoretical corrections: the practical ones have no list here yet.
 */
export function pendingCorrections(
  overview: readonly ProfessorCourseOverview[],
  names: ReadonlyMap<string, string>,
  untitled: string,
): GenericPendingCorrection[] {
  return overview
    .flatMap(course =>
      (course.pendingByContent ?? [])
        .filter(item => item.pending > 0)
        .map(item => {
          const due = item.nextTeacherDueAt ?? item.nextDueAt;
          return {
            challengeId: item.contentId,
            title: (item.challengeId ? names.get(item.challengeId) : undefined) ?? untitled,
            course: course.name,
            // Attempts, not answers: a quiz with three open questions is one submission.
            count: course.pendingAttempts?.get(item.contentId) ?? item.pending,
            ...(due ? { aiDueAt: new Date(due) } : {}),
            practical: false,
          };
        }),
    )
    .sort((a, b) => (a.aiDueAt?.getTime() ?? Infinity) - (b.aiDueAt?.getTime() ?? Infinity));
}

/** «60/100»: the grade before the appeal over the question's maximum. Appeals are anonymous. */
export function pendingAppeals(
  overview: readonly ProfessorCourseOverview[],
): GenericPendingAppeal[] {
  return overview
    .flatMap(course =>
      (course.pendingAppeals ?? []).map(appeal => ({
        id: appeal.appealId,
        statement: appeal.statement,
        course: course.name,
        points: appeal.previousPoints,
        max: appeal.points,
        createdAt: new Date(appeal.createdAt),
      })),
    )
    .sort((a, b) => a.createdAt.getTime() - b.createdAt.getTime());
}

/** A course with something waiting for the professor, for the home's course chooser. */
export interface CourseToResolve {
  readonly courseId: string;
  readonly course: string;
  readonly count: number;
  readonly oldestAt: Date | null;
}

/** Oldest first; a course whose oldest date is unknown goes last. */
function oldestFirst(a: CourseToResolve, b: CourseToResolve): number {
  return (a.oldestAt?.getTime() ?? Infinity) - (b.oldestAt?.getTime() ?? Infinity);
}

/** The courses with open appeals, with how many and the oldest one, oldest first. */
export function appealCourses(overview: readonly ProfessorCourseOverview[]): CourseToResolve[] {
  return overview
    .flatMap(course => {
      const appeals = course.pendingAppeals ?? [];
      if (!appeals.length) return [];
      const oldest = Math.min(...appeals.map(appeal => new Date(appeal.createdAt).getTime()));
      return [
        {
          courseId: course.id,
          course: course.name,
          count: appeals.length,
          oldestAt: Number.isFinite(oldest) ? new Date(oldest) : null,
        },
      ];
    })
    .sort(oldestFirst);
}

/** The challenges to grade of one course, for the home's full list. */
export interface CourseCorrections {
  readonly courseId: string;
  readonly course: string;
  readonly items: GenericPendingCorrection[];
}

/**
 * Every challenge to grade, grouped by course: the widget shows two, this list shows them all. The
 * course whose correction is due first goes on top, and each course keeps the widget's order.
 */
export function correctionsByCourse(
  overview: readonly ProfessorCourseOverview[],
  names: ReadonlyMap<string, string>,
  untitled: string,
): CourseCorrections[] {
  const due = (group: CourseCorrections): number => group.items[0].aiDueAt?.getTime() ?? Infinity;
  return overview
    .map(course => ({
      courseId: course.id,
      course: course.name,
      items: pendingCorrections([course], names, untitled),
    }))
    .filter(group => group.items.length > 0)
    .sort((a, b) => due(a) - due(b));
}

/** The courses with enrollment requests, oldest request first. */
export function enrollmentCourses(
  groups: readonly GenericPendingEnrollmentGroup[],
): CourseToResolve[] {
  return groups
    .map(group => ({
      courseId: group.courseId,
      course: group.course,
      count: group.pending,
      oldestAt: group.oldestAt,
    }))
    .sort(oldestFirst);
}

/** Courses with enrollment requests waiting, with the oldest one when it could be read. */
export function pendingEnrollments(
  overview: readonly ProfessorCourseOverview[],
  oldest: ReadonlyMap<string, Date | null>,
): GenericPendingEnrollmentGroup[] {
  return overview.flatMap(course => {
    const since = oldest.get(course.id);
    return course.requests && since
      ? [{ courseId: course.id, course: course.name, pending: course.requests, oldestAt: since }]
      : [];
  });
}

/** One student at risk, with where to find them; the name is read apart. */
export interface AtRiskEntry {
  readonly courseId: string;
  readonly course: string;
  readonly student: StudentActivitySummary;
  readonly maxLives: number | null;
}

const SEVERITY: Record<RiskLevel, number> = { RED: 0, YELLOW: 1, GREEN: 2 };

/** RED first, then the longest without activity (none at all is the longest). GREEN is left out. */
export function mostAtRisk(entries: readonly AtRiskEntry[], limit: number): AtRiskEntry[] {
  const since = (entry: AtRiskEntry): number =>
    entry.student.lastActivityAt ? Date.parse(entry.student.lastActivityAt) : -Infinity;
  return entries
    .filter(entry => entry.student.riskLevel === 'RED' || entry.student.riskLevel === 'YELLOW')
    .sort(
      (a, b) =>
        SEVERITY[a.student.riskLevel ?? 'GREEN'] - SEVERITY[b.student.riskLevel ?? 'GREEN'] ||
        since(a) - since(b),
    )
    .slice(0, limit);
}

const PREVIOUS: Record<RiskLevel, 'high' | 'medium' | 'low'> = {
  RED: 'high',
  YELLOW: 'medium',
  GREEN: 'low',
};

/** «Riesgo alto» is RED, «Riesgo medio» YELLOW; «0 de 3 vidas» is current over the course maximum. */
export function atRiskStudents(
  entries: readonly AtRiskEntry[],
  names: ReadonlyMap<string, string>,
  unnamed: string,
): GenericAtRiskStudent[] {
  return entries.map(({ courseId, course, student, maxLives }) => {
    const lives = student.currentLives ?? student.lives ?? 0;
    return {
      id: `${courseId}:${student.studentId}`,
      name: names.get(student.studentId) ?? unnamed,
      course,
      risk: student.riskLevel === 'RED' ? 'high' : 'medium',
      ...(student.previousRiskLevel ? { previousRisk: PREVIOUS[student.previousRiskLevel] } : {}),
      lives,
      maxLives: maxLives ?? student.maxLives ?? lives,
      lastActivityAt: new Date(student.lastActivityAt ?? 0),
    };
  });
}

/** Texts of the calendar events, already translated by the page. */
export interface CalendarLabels {
  readonly classOf: (course: string) => string;
  readonly aiGrades: (title: string) => string;
}

/**
 * Events of the calendar month around `month`: the classes of every course (from its schedule),
 * when the AI grades the pending answers, and when challenges close (from the roadmap).
 */
export function calendarEvents(
  cohorts: readonly CourseCohortItem[],
  corrections: readonly GenericPendingCorrection[],
  roadmaps: ReadonlyMap<string, Roadmap | null>,
  month: Date,
  labels: CalendarLabels,
): GenericCalendarEvent[] {
  const events: GenericCalendarEvent[] = [];
  const first = new Date(month.getFullYear(), month.getMonth(), 1);
  const days = new Date(month.getFullYear(), month.getMonth() + 1, 0).getDate();
  for (const cohort of cohorts) {
    const settings = readCohortSettings(cohort.settings);
    if (!settings.classDays.length) continue;
    const name = cohortDisplayName(cohort);
    for (let day = 0; day < days; day++) {
      const date = new Date(first.getFullYear(), first.getMonth(), day + 1);
      if (!settings.classDays.some(classDay => classDay === WEEKDAYS[date.getDay()])) continue;
      const time = settings.startTime
        ? `${settings.startTime}–${settings.endTime || settings.startTime}`
        : '';
      events.push({
        date: localDay(date),
        type: 'class',
        title: labels.classOf(name),
        detail: time,
      });
    }
  }
  for (const correction of corrections) {
    if (!correction.aiDueAt) continue;
    events.push({
      date: localDay(correction.aiDueAt),
      type: 'ai',
      title: labels.aiGrades(correction.title),
      detail: correction.course,
    });
  }
  for (const cohort of cohorts) {
    const roadmap = roadmaps.get(cohort.id);
    for (const activity of activitiesOf(roadmap?.sections ?? [])) {
      if (!activity.availableUntil) continue;
      events.push({
        date: localDay(new Date(activity.availableUntil)),
        type: 'close',
        title: activity.name,
        detail: cohortDisplayName(cohort),
      });
    }
  }
  return events;
}

/** Answers waiting for the professor, and in how many contents; `null` when none could be read. */
export function ungradedTotals(
  overview: readonly ProfessorCourseOverview[],
): { readonly answers: number; readonly contents: number } | null {
  const read = overview.filter(course => course.pendingByContent);
  if (read.length === 0) return null;
  const open = read.flatMap(course =>
    (course.pendingByContent ?? [])
      .filter(item => item.pending > 0)
      .map(item => course.pendingAttempts?.get(item.contentId) ?? item.pending),
  );
  // `answers` counts the attempts behind them, as the "Para corregir" rows do.
  return { answers: open.reduce((sum, count) => sum + count, 0), contents: open.length };
}

/**
 * Challenges that close from now to the end of this week (Sunday, the user's own day), or `null`
 * when no roadmap could be read.
 */
export function closingThisWeek(
  roadmaps: ReadonlyMap<string, Roadmap | null>,
  now: Date,
): number | null {
  const read = [...roadmaps.values()].filter((roadmap): roadmap is Roadmap => roadmap !== null);
  if (read.length === 0) return null;
  const end = new Date(now.getFullYear(), now.getMonth(), now.getDate() + ((7 - now.getDay()) % 7));
  end.setHours(23, 59, 59, 999);
  return read
    .flatMap(roadmap => activitiesOf(roadmap.sections))
    .filter(activity => activity.challengeId && activity.availableUntil)
    .filter(activity => {
      const until = Date.parse(activity.availableUntil ?? '');
      return until >= now.getTime() && until <= end.getTime();
    }).length;
}
