import {
  AttendanceHistory,
  AttendanceStatus,
  collectsMarksWhileOpen,
} from './attendance/attendance.models';
import { RoadmapDataStatus, RoadmapXpTimeline } from './cohort-progress.models';
import { XpWeekRange } from './cohort-xp-weeks';

/** One week of the personal XP series: a net flow, corrections included, so it may be negative. */
export interface StudentXpPoint {
  /** ISO week, such as `2026-W43`. */
  period: string;
  xp: number;
}

/**
 * Weekly XP of one student in a cohort (`GET /roadmap/courses/{cohortId}/students/{studentId}/
 * xp-timeline`), without the envelope. Unlike the cohort series it names no course and counts
 * nobody else, and Roadmap only answers `AVAILABLE` or `NO_DATA` for it.
 */
export interface StudentXpTimeline {
  generatedAt: string;
  granularity: 'week';
  from: string;
  to: string;
  status: Extract<RoadmapDataStatus, 'AVAILABLE' | 'NO_DATA'>;
  points: StudentXpPoint[];
}

/** Attendance of one student in a period, with the formulas of the attendance of Courses. */
export interface StudentPeriodAttendance {
  from: string;
  to: string;
  /** Sum of the values of the marks the student got in the counted classes. */
  present: number;
  /** Classes of the period that count. */
  total: number;
  /** `present` over `total`, 0 to 100 with two decimals; `null` without counted classes, never 0. */
  percent: number | null;
}

/**
 * The personal series in the shape the weekly XP block draws. The answer names no cohort, so the
 * one asked for is set; there are no active students to show for one person.
 *
 * @param timeline the series of the student
 * @param cohortId the cohort it was asked for
 */
export function studentXpAsSeries(
  timeline: StudentXpTimeline,
  cohortId: string,
): RoadmapXpTimeline {
  return {
    courseId: cohortId,
    generatedAt: timeline.generatedAt,
    granularity: timeline.granularity,
    from: timeline.from,
    to: timeline.to,
    status: timeline.status,
    points: timeline.points.map(point => ({
      period: point.period,
      xpTotal: point.xp,
      activeStudents: null,
    })),
  };
}

/**
 * The classes of a period that count in the attendance, as Courses counts them: both class dates
 * included, and a QR or exit QR class still taking attendance left out (nobody is absent from an
 * open class).
 *
 * @param history attendance history of the cohort
 * @param range first and last class dates, both inclusive
 */
export function countedClassesInPeriod(
  history: AttendanceHistory,
  range: XpWeekRange,
): AttendanceHistory['classes'] {
  return history.classes.filter(
    item =>
      item.classDate >= range.from &&
      item.classDate <= range.to &&
      !(collectsMarksWhileOpen(item.method) && item.status === 'OPEN'),
  );
}

/**
 * The attendance of a student between two class dates, both included, worked out from the history
 * of the cohort the same way Courses summarizes it for other services: a QR class still taking
 * attendance is left out (nobody is absent from an open class), each class adds the value of the
 * mark the student got (a class without a mark adds 0), complementary tags add nothing, and the
 * percent is rounded to two decimals.
 *
 * Courses has `GET /course-cohorts/{id}/attendance/students/{studentId}/summary` with these
 * numbers, but only a service principal may call it; when the staff may, this is the one piece
 * to replace.
 *
 * @param history attendance history of the cohort
 * @param statuses statuses of the cohort, which carry the value of each mark; only read when the
 *   period has counted classes, so an empty list is enough otherwise
 * @param studentId user id of the student
 * @param range first and last class dates, both inclusive
 * @returns the attendance in the range, or `null` when the history has no row for the student
 */
export function studentAttendanceInPeriod(
  history: AttendanceHistory,
  statuses: readonly AttendanceStatus[],
  studentId: string,
  range: XpWeekRange,
): StudentPeriodAttendance | null {
  const student = history.students.find(candidate => candidate.studentId === studentId);
  if (!student) {
    return null;
  }
  const valueOf = new Map(statuses.map(status => [status.id, status.value]));
  const counted = countedClassesInPeriod(history, range);
  const present = counted.reduce((sum, item) => {
    const statusId = student.statusByClass[item.id];
    return sum + (statusId ? (valueOf.get(statusId) ?? 0) : 0);
  }, 0);
  const total = counted.length;
  return {
    from: range.from,
    to: range.to,
    present,
    total,
    percent: total > 0 ? Math.round((present * 10000) / total) / 100 : null,
  };
}
