import { CourseGradeRule, GradebookColumn, GradebookRow } from './cohort-grades.models';

/**
 * Grades summary of a course cohort (course dashboard, "Resumen" tab).
 *
 * This is the camelCase shape of Motor's `GET /courses/{courseId}/grades/summary`: Motor adds up
 * the whole cohort, so the browser never holds more than the numbers it draws.
 */

/** Where the numbers come from. Motor is the only source; the field stays so a view says so. */
export type GradesSummarySource = 'engine';

/** `NO_DATA` means no student or no challenge to grade, not an error. */
export type GradesSummaryStatus = 'AVAILABLE' | 'NO_DATA';

/** Buckets of the final score distribution; the last one includes 100. */
export const FINAL_SCORE_BUCKETS = ['0-19', '20-39', '40-59', '60-79', '80-100'] as const;
export type FinalScoreBucket = (typeof FINAL_SCORE_BUCKETS)[number];

/** Students of the cohort by course status. The four states add up to `total`. */
export interface GradesSummaryStudents {
  total: number;
  approved: number;
  failed: number;
  inProgress: number;
  notStarted: number;
  /** Attempts waiting for a manual correction. */
  pendingCorrectionAttempts: number;
}

/** Final score of the students that have one; `null` when nobody does. */
export interface GradesSummaryFinalScore {
  average: number | null;
  median: number | null;
  distribution: Record<FinalScoreBucket, number>;
}

/** One challenge of the cohort; a `null` metric means "not known", never zero. */
export interface GradesSummaryChallenge {
  challengeId: string;
  title: string;
  mandatory: boolean;
  /** Passed over passed + failed students; `null` when nobody has a verdict yet. */
  approvalRatePct: number | null;
  averageAttempts: number | null;
  avgResolutionSeconds: number | null;
  lateSubmissions: number | null;
  /** Students waiting for a correction in this challenge. */
  pendingCorrection: number;
  /** Students with a delivery: passed, failed or waiting for a correction. */
  submitted: number;
  /** Students whose counted result passed. */
  passed: number;
  /** Students whose counted result failed. */
  failed: number;
  annulledAttempts: number | null;
}

/**
 * Student-by-challenge grades for the heatmap. The summary does not answer them (they are per
 * student), so they come from the gradebook.
 */
export interface GradesSummaryGradebook {
  columns: GradebookColumn[];
  /** The first page of the roster only: the heatmap draws a handful of students. */
  rows: GradebookRow[];
  /** Students of the whole roster, so the heatmap can say it shows only some. */
  total: number;
}

export interface CourseGradesSummaryView {
  courseId: string;
  generatedAt: string | null;
  status: GradesSummaryStatus;
  source: GradesSummarySource;
  rule: CourseGradeRule | null;
  approvalThreshold: number | null;
  students: GradesSummaryStudents;
  finalScore: GradesSummaryFinalScore;
  challenges: GradesSummaryChallenge[];
}

/** One challenge of Motor's summary, as it arrives once the interceptor turns keys to camelCase. */
export interface EngineGradesSummaryChallengeDto {
  challengeId: string;
  title: string | null;
  mandatory: boolean | null;
  approvalRatePct: number | null;
  averageAttempts: number | null;
  avgResolutionSeconds: number | null;
  lateSubmissions: number;
  pendingCorrection: number;
  annulledAttempts: number;
  passed: number;
  failed: number;
  submitted: number;
}

/** Motor's `GET /courses/{courseId}/grades/summary`, in camelCase. */
export interface EngineGradesSummaryDto {
  courseId: string;
  generatedAt: string | null;
  status: GradesSummaryStatus;
  rule: CourseGradeRule | null;
  approvalThreshold: number | null;
  students: GradesSummaryStudents;
  finalScore: GradesSummaryFinalScore;
  challenges: EngineGradesSummaryChallengeDto[];
}
