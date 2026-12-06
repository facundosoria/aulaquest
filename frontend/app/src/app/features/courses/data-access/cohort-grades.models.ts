/**
 * Gradebook of a course cohort ("Calificaciones" tab).
 *
 * Motor (engine-challenge) computes every grade; Courses only shows it. Motor does not know which
 * challenges belong to a cohort nor its roster, so the columns come from the Roadmap nodes and the
 * rows from the cohort participants. Motor DTOs below are the camelCase shape left by the
 * case-converter interceptor.
 */

import { PaginatedResponse } from '../../../core/models';
import { CohortParticipantFocus } from './cohort-participant.models';

/** Motor grades every challenge and the course on a 0-100 scale. */
export const GRADE_SCALE_MAX = 100;

/** Course-level outcome of a student, as resolved by Motor. */
export type CourseGradeStatus = 'APPROVED' | 'FAILED' | 'IN_PROGRESS' | 'NOT_STARTED';

/** Aggregation rule Motor applied to compute the final score. */
export type CourseGradeRule = 'AVERAGE_MANDATORY' | 'AVERAGE_ALL';

/** Progress of a student in one challenge. */
export type ChallengeProgressStatus = 'NOT_STARTED' | 'IN_PROGRESS' | 'COMPLETED' | 'FAILED';

/** Academic verdict of a graded attempt or challenge. */
export type GradeVerdict = 'PASSED' | 'FAILED' | 'PENDING';

/** Content type of a challenge. */
export type GradeContentType = 'THEORETICAL' | 'PRACTICAL';

/** Origin of an attempt: only NORMAL attempts define the grade. */
export type AttemptCategory = 'NORMAL' | 'RECOVERY' | 'LLM';

/** Lifecycle status of an attempt. */
export type GradeAttemptStatus =
  | 'PROVISIONING'
  | 'STARTED'
  | 'SUBMITTED'
  | 'EVALUATING'
  | 'PENDING_MANUAL'
  | 'COMPLETED'
  | 'FAILED';

/** Reason that closed an attempt without a grade. */
export type GradeClosureReason = 'EXPIRED' | 'CANCELLED' | 'ABANDONED';

/** Column header of Motor's grade matrix. */
export interface CourseGradeMatrixChallenge {
  challengeId: string;
  title: string | null;
  contentType: GradeContentType | null;
  /** Null when neither the caller nor any attempt reported whether it is mandatory. */
  mandatory: boolean | null;
  weight: number | null;
  approvalThreshold: number | null;
}

/** Grade of one student in one challenge of the matrix. */
export interface CourseGradeMatrixCell {
  challengeId: string;
  countedScore: number | null;
  countedAttemptId: string | null;
  verdict: GradeVerdict | null;
  status: ChallengeProgressStatus;
  attemptsUsed: number | null;
  pendingCorrection: boolean | null;
  /** Submitted after the deadline; optional because older Motor builds do not send it. */
  late?: boolean | null;
}

/** One student of Motor's grade matrix. */
export interface CourseGradeMatrixRow {
  studentId: string;
  finalScore: number | null;
  status: CourseGradeStatus;
  cells: CourseGradeMatrixCell[];
}

/** `POST /engine-challenge/courses/{courseId}/grades/matrix` response (scope in the body). */
export interface CourseGradeMatrix {
  courseId: string;
  calculatedAt: string | null;
  rule: CourseGradeRule;
  approvalThreshold: number;
  challenges: CourseGradeMatrixChallenge[];
  rows: CourseGradeMatrixRow[];
  /** Students of the whole roster when Motor paged it (no `student_ids`); absent in older Motor. */
  totalElements?: number;
}

/** One attempt of the grade breakdown. */
export interface CourseGradeAttempt {
  attemptId: string;
  attemptNumber: number | null;
  category: AttemptCategory | null;
  status: GradeAttemptStatus;
  score: number | null;
  verdict: GradeVerdict | null;
  late: boolean | null;
  closureReason: GradeClosureReason | null;
  startedAt: string | null;
  submittedAt: string | null;
  completedAt: string | null;
  evaluatedAt: string | null;
  durationMinutes: number | null;
  resolutionDurationSeconds: number | null;
}

/** One challenge of the grade breakdown: which attempt counts and every attempt behind it. */
export interface CourseGradeChallenge extends CourseGradeMatrixChallenge {
  bestScore: number | null;
  countedScore: number | null;
  countedAttemptId: string | null;
  verdict: GradeVerdict | null;
  status: ChallengeProgressStatus;
  attemptsUsed: number | null;
  attemptsLeft: number | null;
  pendingCorrection: boolean | null;
  attempts: CourseGradeAttempt[];
  xp?: number | null;
  coins?: number | null;
  xpReward?: number | null;
  coinsReward?: number | null;
}

/** `POST /engine-challenge/courses/{courseId}/students/{studentId}/grade/breakdown` response (scope in the body). */
export interface CourseGradeBreakdown {
  studentId: string;
  finalScore: number | null;
  status: CourseGradeStatus;
  rule: CourseGradeRule;
  approvalThreshold: number;
  calculatedAt: string | null;
  challenges: CourseGradeChallenge[];
}

/** Challenge-level state filter of the attempt history (the `GradeCellState` values with attempts). */
export type AttemptHistoryState = 'passed' | 'failed' | 'pendingCorrection' | 'inProgress';

/** Challenge type filter of the attempt history. */
export type AttemptHistoryType = 'THEORETICAL' | 'PRACTICAL';

/** Inputs of one attempt history page; empty `search` and undefined filters are not sent. */
export interface AttemptHistoryQuery {
  courseId: string | undefined;
  /** Zero-based; ignored by the backend when `challengeId` is present. */
  page: number;
  pageSize: number;
  search?: string;
  state?: AttemptHistoryState;
  type?: AttemptHistoryType;
  /** Deep-link target: the backend answers the page that contains it. */
  challengeId?: string;
}

/**
 * Course-wide totals of the attempt history, independent of page and filters: the course-level
 * fields of `CourseGradeBreakdown` plus the earned XP and coins.
 */
export interface AttemptHistorySummary extends Omit<CourseGradeBreakdown, 'challenges'> {
  challengesTotal: number;
  challengesPassed: number;
  mandatoryTotal: number;
  mandatoryPassed: number;
  pendingCorrection: number;
  xp: number;
  coins: number;
}

/** Where the deep-linked challenge landed; `found: false` means it is not in the filtered set. */
export interface AttemptHistoryFocus {
  found: boolean;
  page: number;
  index: number;
}

/** `GET /engine-challenge/courses/{courseId}/students/me/grade/attempt-history` response. */
export interface AttemptHistoryResponse extends PaginatedResponse<CourseGradeChallenge> {
  summary: AttemptHistorySummary;
  focus?: AttemptHistoryFocus;
}

/** Roadmap node fields the gradebook needs; the rest of the editor contract is ignored. */
export interface GradebookRoadmapNodeDto {
  type?: string | null;
  name?: string | null;
  sortOrder?: number | null;
  mandatory?: boolean | null;
  challengeId?: string | null;
}

/** Roadmap section fields the gradebook needs. */
export interface GradebookRoadmapSectionDto {
  id: string;
  name?: string | null;
  sortOrder?: number | null;
  nodes?: GradebookRoadmapNodeDto[] | null;
}

/** `GET /roadmap/courses/{courseId}` payload, inside an `ApiResponse`. */
export interface GradebookRoadmapDto {
  sections?: GradebookRoadmapSectionDto[] | null;
}

/** A challenge column of the gradebook, in roadmap order. */
export interface GradebookColumn {
  challengeId: string;
  /** Motor's title, falling back to the roadmap node name. */
  title: string;
  sectionId: string;
  sectionName: string;
  mandatory: boolean;
  approvalThreshold: number | null;
  contentType?: GradeContentType | null;
}

/** A student row source: a validated student of the cohort. */
export interface GradebookStudent {
  userId: string;
  fullName: string;
  studentNumber: string | null;
  groupIds: string[];
}

/** Everything the gradebook page renders, loaded together. */
export interface GradebookSnapshot {
  columns: GradebookColumn[];
  students: GradebookStudent[];
  /** Null when the cohort has no graded challenge, so Motor was not asked. */
  matrix: CourseGradeMatrix | null;
}

/** How the students of the course are doing on one challenge, for the submissions page. */
export interface ChallengeSubmissions {
  challengeId: string;
  title: string;
  contentType: GradeContentType | null;
  /** Students of the roster, the base of every count. */
  students: number;
  /** Students with a delivered attempt: passed, failed or waiting for a correction. */
  submitted: number;
  passed: number;
  pendingCorrection: number;
}

/** What a gradebook cell tells the professor, independent of how it is drawn. */
export type GradeCellState =
  'notStarted' | 'inProgress' | 'pendingCorrection' | 'passed' | 'failed';

/** One cell of the rendered gradebook. */
export interface GradebookCell {
  challengeId: string;
  score: number | null;
  state: GradeCellState;
}

/** One rendered row: a student with a cell per column and the course outcome. */
export interface GradebookRow {
  student: GradebookStudent;
  finalScore: number | null;
  status: CourseGradeStatus;
  cells: GradebookCell[];
  passedChallenges: number;
  pendingCorrections: number;
}

/** Gradebook filters that narrow the visible students. Challenge selection narrows grade columns. */
export interface GradebookFilters {
  /** Free text matched against the student name and file number. */
  search: string;
  groupId: string | null;
  /** Selected challenge id; empty string means all challenges. */
  challengeId: string;
}

/** Filters that show every student. */
export const NO_GRADEBOOK_FILTERS: GradebookFilters = {
  search: '',
  groupId: null,
  challengeId: '',
};

/** Inputs of the gradebook load. */
export interface GradebookContext {
  cohortId: string;
}

/** Page size used to walk the roster for CSV export (Courses' maximum). */
export const GRADEBOOK_CSV_BATCH_SIZE = 100;

/** Inputs of one page of the professor gradebook. */
export interface GradebookPageQuery {
  cohortId: string | undefined;
  /** Zero-based page index; Courses ignores it when `focusUserId` is sent. */
  page: number;
  size: number;
  search?: string;
  groupId?: string | null;
  /** Deep-link target: Courses answers the page containing this user. */
  focusUserId?: string;
}

/** Pagination metadata of a gradebook page. */
export interface GradebookPagePagination {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** One rendered page of the professor gradebook. */
export interface GradebookPage {
  columns: GradebookColumn[];
  /** Validated students of the page, in Courses' order (no frontend re-sorting). */
  students: GradebookStudent[];
  /** Null when the page has no students or the cohort has no challenges, so Motor was skipped. */
  matrix: CourseGradeMatrix | null;
  pagination: GradebookPagePagination;
  focus?: CohortParticipantFocus;
}

/** Inputs of one student's breakdown. */
export interface GradeBreakdownContext {
  cohortId: string;
  studentId: string;
  columns: GradebookColumn[];
}

export const GRADEBOOK_ROADMAP_ENDPOINT = '/roadmap/courses/{cohortId}';
export const GRADEBOOK_MATRIX_ENDPOINT = '/engine-challenge/courses/{cohortId}/grades/matrix';
export const GRADEBOOK_BREAKDOWN_ENDPOINT =
  '/engine-challenge/courses/{cohortId}/students/{studentId}/grade/breakdown';
/** Paged own attempt history ("Mis intentos"); the student comes from the session. */
export const OWN_ATTEMPT_HISTORY_ENDPOINT =
  '/engine-challenge/courses/{cohortId}/students/me/grade/attempt-history';
