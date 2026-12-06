import { GroupProgress, ProgressGroup } from './group-progress.models';

/**
 * Aggregated metrics for one commission/group in the teacher's comparison view (HU-45, T-45.10).
 */
export interface GroupProgressSummary {
  group: ProgressGroup;
  totalStudents: number;
  /** Average completion rate as an integer percentage [0, 100]. */
  averageProgress: number;
  /** Average XP across students in the group, rounded to the nearest integer. */
  averageXp: number;
  /** Count of students who have completed 0 nodes. */
  studentsWithoutProgress: number;
  error?: false;
}

/** Row item for the comparison table (either successful summary or error state). */
export interface GroupComparisonRow {
  group: ProgressGroup;
  totalStudents?: number;
  averageProgress?: number;
  averageXp?: number;
  studentsWithoutProgress?: number;
  error?: boolean;
}

/**
 * Pure function that computes group comparison metrics from raw group progress data.
 * - Students with `totalNodes === 0` are excluded from the average progress calculation.
 * - `averageProgress` and `averageXp` are rounded to the nearest integer.
 * - `studentsWithoutProgress` counts any student with `completedNodes === 0`.
 */
export function summarizeGroupProgress(progress: GroupProgress): GroupProgressSummary {
  const students = progress.students;
  const totalStudents = progress.totalStudents ?? students.length;

  // These values are computed over the entire group by Roadmap, independently of the page.
  // Older versions omit them, so keep the full-roster fallback for compatibility.
  if (
    progress.averageProgress !== undefined &&
    progress.averageXp !== undefined &&
    progress.studentsWithoutProgress !== undefined
  ) {
    return {
      group: progress.group,
      totalStudents,
      averageProgress: progress.averageProgress,
      averageXp: progress.averageXp,
      studentsWithoutProgress: progress.studentsWithoutProgress,
    };
  }

  const eligibleForProgress = students.filter(student => student.totalNodes > 0);
  const averageProgress =
    eligibleForProgress.length > 0
      ? Math.round(
          (eligibleForProgress.reduce(
            (sum, student) => sum + student.completedNodes / student.totalNodes,
            0,
          ) /
            eligibleForProgress.length) *
            100,
        )
      : 0;

  const averageXp =
    students.length > 0
      ? Math.round(students.reduce((sum, student) => sum + student.xpTotal, 0) / students.length)
      : 0;

  const studentsWithoutProgress = students.filter(student => student.completedNodes === 0).length;

  return {
    group: progress.group,
    totalStudents,
    averageProgress,
    averageXp,
    studentsWithoutProgress,
  };
}
