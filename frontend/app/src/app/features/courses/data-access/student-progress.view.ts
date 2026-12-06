import { errorStatus } from '../../../core/http/user-error-message';
import { BlockState, RequestLike, blockStateOf } from '../../../core/utils/block-state';

import { BackendAccountState } from '../../accounting/data-access/accounting-http/backend-accounting.dto';
import { CourseBalance } from '../../accounting/data-access/accounting.models';
import { RiskLevel, StudentActivitySummary } from '../../admin/data-access/reports.models';
import {
  RiskTrend,
  riskTrendOf,
} from '../../admin/slices/16-teacher-panel/data-access/teacher-panel.models';
import { RankingView, Zone } from '../../ranking/data-access/ranking.models';
import { Progress, StudentLevel } from '../../roadmap/data-access/roadmap/roadmap.models';

import { markOfHistoryCell, splitAttendanceStatuses } from './attendance/attendance-marks';
import {
  AttendanceHistory,
  AttendanceMethod,
  AttendanceMyHistory,
  AttendanceStatus,
} from './attendance/attendance.models';
import {
  AttemptCategory,
  ChallengeProgressStatus,
  CourseGradeBreakdown,
  CourseGradeStatus,
  GradeAttemptStatus,
  GradeClosureReason,
  GradeVerdict,
} from './cohort-grades.models';

/** Sections of the student progress screen that load on their own. */
export type StudentProgressBlock =
  'roadmap' | 'level' | 'account' | 'grade' | 'attendance' | 'ranking';

/**
 * State of one section: the shared request states plus "the request answered nothing" and "the
 * reader may not read it".
 */
export type ProgressBlockState = BlockState | 'empty' | 'forbidden';

/** XP, streak and map completion of one student in one course. */
export interface RoadmapProgress {
  readonly xpTotal: number;
  readonly currentStreak: number;
  readonly maxStreak: number;
  readonly totalNodes: number;
  readonly completedNodes: number;
  readonly lockedNodes: number;
  /** Completed nodes over the total, rounded; `null` when the course has no nodes. */
  readonly completionPercent: number | null;
}

/** Level and XP bar of the student. */
export interface LevelProgress {
  readonly level: number;
  readonly totalXp: number;
  readonly currentXp: number;
  /** XP the current level requires; `0` when the student reached the last level. */
  readonly levelXp: number;
  readonly xpToNextLevel: number | null;
  readonly maxLevel: boolean;
  /** Progress through the current level, rounded and clamped; `null` without a next level. */
  readonly percent: number | null;
}

/** Coins and lives of the student in the course. */
export interface AccountProgress {
  readonly coins: number;
  readonly lives: number;
  readonly maxLives: number;
}

/** One challenge of the course grade, as the student sees it. */
export interface GradeChallengeProgress {
  readonly challengeId: string;
  readonly title: string | null;
  readonly mandatory: boolean;
  readonly countedScore: number | null;
  readonly verdict: GradeVerdict | null;
  readonly status: ChallengeProgressStatus;
  readonly attemptsUsed: number | null;
  readonly attemptsLeft: number | null;
  readonly pendingCorrection: boolean;
}

/** Final grade and the challenges that build it. */
export interface GradeProgress {
  readonly finalScore: number | null;
  readonly status: CourseGradeStatus;
  readonly approvalThreshold: number;
  readonly passed: number;
  readonly failed: number;
  readonly pending: number;
  readonly pendingCorrection: number;
  readonly challenges: readonly GradeChallengeProgress[];
}

/** Attendance of the student in the course. */
export interface AttendanceProgress {
  readonly percent: number | null;
  readonly classesGiven: number;
  readonly absences: number;
  readonly flagged: boolean;
  readonly observation: string | null;
}

/** Own row of the course ranking. */
export interface RankingProgress {
  readonly position: number;
  readonly percentile: number;
  readonly zone: Zone;
  readonly totalEnrolled: number;
  readonly xpTotal: number;
  readonly nodeLevel: number | null;
}

/** Everything the progress screen shows, already mapped from the wire models. */
export interface StudentProgressView {
  readonly states: Readonly<Record<StudentProgressBlock, ProgressBlockState>>;
  readonly roadmap: RoadmapProgress | null;
  readonly level: LevelProgress | null;
  readonly account: AccountProgress | null;
  readonly grade: GradeProgress | null;
  readonly attendance: AttendanceProgress | null;
  readonly ranking: RankingProgress | null;
}

/** Raw models the screen received; the mapper only reads them. */
export interface StudentProgressSources {
  readonly progress?: Progress | null;
  readonly level?: StudentLevel | null;
  readonly account?: CourseBalance | null;
  readonly grade?: CourseGradeBreakdown | null;
  readonly attendance?: AttendanceMyHistory | null;
  readonly ranking?: RankingView | null;
}

/**
 * State of a section from its request and whether it brought content.
 *
 * A 403 is not a failure: it says the reader may not read this section, so it gets its own state
 * and the screen says so instead of offering a retry that would answer 403 again.
 *
 * @param request resource behind the section; absent when the user cannot read it.
 * @param hasContent whether the resource answered something to draw.
 * @returns the request state, `forbidden` when the request was refused, or `empty` when it is ready
 *   without content.
 */
export function progressBlockStateOf(
  request: RequestLike | undefined,
  hasContent: boolean,
): ProgressBlockState {
  if (request?.error() && errorStatus(request.error()) === 403) {
    return 'forbidden';
  }
  const state = blockStateOf(request);
  return state === 'ready' && !hasContent ? 'empty' : state;
}

/** Maps the Roadmap progress; `null` when the read brought nothing. */
export function roadmapProgress(progress: Progress | null | undefined): RoadmapProgress | null {
  if (!progress) {
    return null;
  }
  const countableNodes = progress.nodes.filter(node => node.completionCountable !== false);
  const totalNodes = countableNodes.length;
  const completedNodes = countableNodes.filter(node => node.status === 'completed').length;
  const lockedNodes = countableNodes.filter(node => node.status === 'locked').length;
  return {
    xpTotal: progress.xpTotal,
    currentStreak: progress.currentStreak,
    maxStreak: progress.maxStreak,
    totalNodes,
    completedNodes,
    lockedNodes,
    completionPercent: totalNodes === 0 ? null : Math.round((completedNodes / totalNodes) * 100),
  };
}

/** Maps the Roadmap level; `null` when the read brought nothing. */
export function levelProgress(level: StudentLevel | null | undefined): LevelProgress | null {
  if (!level) {
    return null;
  }
  // Roadmap sends where the current and the next level start: the bar shows the XP within the level.
  const levelXp = levelSpan(level) ?? 0;
  const currentXp = Math.min(levelXp, Math.max(level.totalXp - level.currentLevelXp, 0));
  return {
    level: level.level,
    totalXp: level.totalXp,
    currentXp,
    levelXp,
    xpToNextLevel: level.xpToNextLevel,
    maxLevel: level.maxLevel,
    percent: levelPercent(level),
  };
}

/** Maps the grade Motor computed; `null` when the read brought nothing. */
export function gradeProgress(
  breakdown: CourseGradeBreakdown | null | undefined,
): GradeProgress | null {
  if (!breakdown) {
    return null;
  }
  const challenges = breakdown.challenges.map((challenge): GradeChallengeProgress => ({
    challengeId: challenge.challengeId,
    title: challenge.title,
    mandatory: challenge.mandatory ?? false,
    countedScore: challenge.countedScore,
    verdict: challenge.verdict,
    status: challenge.status,
    attemptsUsed: challenge.attemptsUsed,
    attemptsLeft: challenge.attemptsLeft,
    pendingCorrection: challenge.pendingCorrection === true,
  }));
  return {
    finalScore: breakdown.finalScore,
    status: breakdown.status,
    approvalThreshold: breakdown.approvalThreshold,
    passed: challenges.filter(challenge => challenge.verdict === 'PASSED').length,
    failed: challenges.filter(challenge => challenge.verdict === 'FAILED').length,
    pending: challenges.filter(challenge => challenge.verdict === 'PENDING').length,
    pendingCorrection: challenges.filter(challenge => challenge.pendingCorrection).length,
    challenges,
  };
}

/** The challenges of a grade, split by whether Motor already has a verdict that closes them. */
export interface GradeChallengeGroups {
  /** Passed or failed: someone or something already graded them. */
  readonly graded: readonly GradeChallengeProgress[];
  /** Pending a correction, not delivered, or delivered without a verdict yet. */
  readonly ungraded: readonly GradeChallengeProgress[];
}

/** Splits the challenges into graded and not graded, keeping the order Motor sent them in. */
export function splitGradeChallenges(
  challenges: readonly GradeChallengeProgress[],
): GradeChallengeGroups {
  const isGraded = (challenge: GradeChallengeProgress): boolean =>
    challenge.verdict === 'PASSED' || challenge.verdict === 'FAILED';
  return {
    graded: challenges.filter(isGraded),
    ungraded: challenges.filter(challenge => !isGraded(challenge)),
  };
}

/** Whether the student never delivered the challenge: Motor counted no attempt at all. */
export function isChallengeNotDelivered(challenge: GradeChallengeProgress): boolean {
  return challenge.verdict === null && challenge.attemptsUsed === 0;
}

/** Maps the attendance history; `null` when the read brought nothing. */
export function attendanceProgress(
  history: AttendanceMyHistory | null | undefined,
): AttendanceProgress | null {
  if (!history) {
    return null;
  }
  return {
    percent: history.attendancePercent ?? null,
    classesGiven: history.classesGiven,
    absences: history.absences,
    flagged: history.flagged,
    observation: history.observation ?? null,
  };
}

/** Maps the own ranking row; `null` for staff views or a student without a row. */
export function rankingProgress(view: RankingView | null | undefined): RankingProgress | null {
  if (view?.role !== 'STUDENT' || !view.me) {
    return null;
  }
  return {
    position: view.me.position,
    percentile: view.me.percentile,
    zone: view.me.zone,
    totalEnrolled: view.totalEnrolled,
    xpTotal: view.me.xpTotal,
    nodeLevel: view.me.nodeLevel,
  };
}

/** Maps the course account; `null` when Accounting did not bring it. */
export function accountProgress(balance: CourseBalance | null | undefined): AccountProgress | null {
  if (!balance) {
    return null;
  }
  return {
    coins: balance.coins,
    lives: balance.lives,
    maxLives: balance.maxLives,
  };
}

/** Joins the mapped sections and their states into the screen model. */
export function studentProgressView(
  sources: StudentProgressSources,
  states: Readonly<Record<StudentProgressBlock, ProgressBlockState>>,
): StudentProgressView {
  return {
    states,
    roadmap: roadmapProgress(sources.progress),
    level: levelProgress(sources.level),
    account: accountProgress(sources.account),
    grade: gradeProgress(sources.grade),
    attendance: attendanceProgress(sources.attendance),
    ranking: rankingProgress(sources.ranking),
  };
}

/** XP the current level spans, or `null` at the last level or when Roadmap sends no usable span. */
function levelSpan(level: StudentLevel): number | null {
  if (level.nextLevelXp === null || level.nextLevelXp <= level.currentLevelXp) {
    return null;
  }
  return level.nextLevelXp - level.currentLevelXp;
}

/** Percent through the current level, or `100` on the last level; `null` without a bar. */
function levelPercent(level: StudentLevel): number | null {
  if (level.maxLevel) {
    return 100;
  }
  const span = levelSpan(level);
  if (span === null) {
    return null;
  }
  const within = level.totalXp - level.currentLevelXp;
  return Math.min(100, Math.max(0, Math.round((within / span) * 100)));
}

// --- Staff view: a professor reads the progress of one student -------------------------------------

/** i18n key suffix of every risk factor the Backoffice classifier emits, by its code. */
const RISK_FACTOR_KEYS: Readonly<Record<string, string>> = {
  INACTIVITY_GT_10_DAYS: 'inactivityOver10Days',
  INACTIVITY_5_TO_10_DAYS: 'inactivity5To10Days',
  FAILURE_RATE_GT_60: 'failureRateOver60',
  FAILURE_RATE_40_TO_60: 'failureRate40To60',
  APPROVAL_RATE_GE_70: 'approvalRate70Plus',
  INSUFFICIENT_SAMPLE: 'insufficientSample',
  LIVES_EXHAUSTED: 'livesExhausted',
  MODERATE_PERFORMANCE_GAP: 'moderatePerformanceGap',
};

/** One reason behind a risk level: the code, and its text key when the front knows the code. */
export interface RiskFactorProgress {
  readonly code: string;
  /** Full i18n key, or `null` for a code the front does not know yet (shown as it arrives). */
  readonly labelKey: string | null;
}

/** Academic risk Backoffice computed for the student. */
export interface RiskProgress {
  readonly level: RiskLevel | null;
  readonly previousLevel: RiskLevel | null;
  readonly trend: RiskTrend;
  readonly factors: readonly RiskFactorProgress[];
  readonly computedAt: string | null;
  readonly lastActivityAt: string | null;
  readonly livesExhausted: number;
}

/** One class as one student lived it: present or absent, the tags that go with it and the note. */
export interface AttendanceClassMark {
  readonly classId: string;
  /** ISO date, `YYYY-MM-DD`. */
  readonly classDate: string;
  /** Label the professor gave the class; empty when there is none. */
  readonly label: string;
  readonly method: AttendanceMethod;
  readonly present: boolean;
  /** The system status the mark stands for: present, or absent when nobody saved a mark. */
  readonly base: AttendanceStatus;
  /** Complementary statuses (late, left early...) that go with the mark. */
  readonly tags: readonly AttendanceStatus[];
  readonly observation: string;
}

/** One attempt of a practical challenge, as a professor reads it in the list of deliveries. */
export interface PracticalAttemptRow {
  readonly attemptId: string;
  /** Position of the attempt among the ones of the student; `null` when Motor did not number it. */
  readonly number: number | null;
  readonly category: AttemptCategory | null;
  readonly status: GradeAttemptStatus;
  readonly score: number | null;
  readonly verdict: GradeVerdict | null;
  readonly late: boolean;
  /** Why the attempt was closed without a grade (expired, annulled, abandoned), if it was. */
  readonly closureReason: GradeClosureReason | null;
  readonly submittedAt: string | null;
  /** Whether this is the attempt that counts for the grade of the challenge. */
  readonly counted: boolean;
}

/** A practical challenge with every attempt the student made at it. */
export interface PracticalChallengeAttempts {
  readonly challengeId: string;
  readonly title: string | null;
  readonly mandatory: boolean;
  /** Newest first. */
  readonly attempts: readonly PracticalAttemptRow[];
}

/** What the staff screen shows: the student's progress plus what only staff can see. */
export interface StaffStudentProgressView extends StudentProgressView {
  readonly risk: RiskProgress | null;
  readonly riskState: ProgressBlockState;
  /**
   * The practical challenges the student has attempts at, from the same grade breakdown the grade
   * card uses, so it adds no read. Its state is the one of the grade.
   */
  readonly practicalAttempts: readonly PracticalChallengeAttempts[] | null;
  /** Every class of the course with what the student got in it, newest first. */
  readonly attendanceClasses: readonly AttendanceClassMark[] | null;
  readonly attendanceClassesState: ProgressBlockState;
}

/** Raw models the staff screen received for one student. */
export interface StaffStudentProgressSources extends Omit<
  StudentProgressSources,
  'account' | 'attendance' | 'ranking'
> {
  /** User id of the student the screen is about; picks their row out of the cohort-wide reads. */
  readonly studentId: string;
  readonly accountState?: BackendAccountState | null;
  readonly attendanceHistory?: AttendanceHistory | null;
  /** Statuses of the cohort, which the history leaves out and the per-class marks need. */
  readonly attendanceStatuses?: readonly AttendanceStatus[] | null;
  readonly rankingView?: RankingView | null;
  /** Row of the student in the teacher panel, when the panel brought it. */
  readonly student?: StudentActivitySummary | null;
}

/** Maps the account of a student read by staff; `null` when Accounting did not bring it. */
export function staffAccountProgress(
  account: BackendAccountState | null | undefined,
): AccountProgress | null {
  if (!account) {
    return null;
  }
  return {
    coins: account.availableBalance,
    lives: account.currentLives,
    maxLives: account.maxLives,
  };
}

/**
 * Picks one student out of the attendance of the whole cohort. `null` when the cohort has no
 * history or the student does not appear in it.
 */
export function staffAttendanceProgress(
  history: AttendanceHistory | null | undefined,
  studentId: string,
): AttendanceProgress | null {
  const student = history?.students.find(candidate => candidate.studentId === studentId);
  if (!history || !student) {
    return null;
  }
  return {
    percent: student.attendancePercent ?? null,
    classesGiven: history.summary.classesGiven,
    absences: student.absences,
    flagged: student.flagged,
    observation: student.observation ?? null,
  };
}

/**
 * Picks one student out of the staff ranking. `null` when the view is the student one (it only
 * identifies the caller) or the student has no row.
 */
export function staffRankingProgress(
  view: RankingView | null | undefined,
  studentId: string,
): RankingProgress | null {
  if (view?.role !== 'TEACHER') {
    return null;
  }
  const row = view.rows.find(candidate => candidate.studentId === studentId);
  if (!row) {
    return null;
  }
  return {
    position: row.position,
    percentile: row.percentile,
    zone: row.zone,
    totalEnrolled: view.totalEnrolled,
    xpTotal: row.xpTotal,
    nodeLevel: row.nodeLevel,
  };
}

/** Maps the panel row of a student into their risk; `null` when the panel has no row for them. */
export function riskProgress(
  student: StudentActivitySummary | null | undefined,
): RiskProgress | null {
  if (!student) {
    return null;
  }
  const codes = (student.riskFactors ?? '')
    .split(',')
    .map(code => code.trim())
    .filter(code => code !== '');
  return {
    level: student.riskLevel,
    previousLevel: student.previousRiskLevel,
    trend: riskTrendOf(student),
    factors: codes.map(code => ({
      code,
      labelKey: RISK_FACTOR_KEYS[code]
        ? `dashboard.studentProgress.staff.risk.factors.${RISK_FACTOR_KEYS[code]}`
        : null,
    })),
    computedAt: student.riskComputedAt,
    lastActivityAt: student.lastActivityAt,
    livesExhausted: student.livesExhausted,
  };
}

/**
 * What one student got in every class of the course, from the history of the whole cohort. A class
 * nobody marked counts as absent, like everywhere else in attendance. The answer needs the present
 * and the absent status of the cohort to tell which is which: without them it is `null`, never a
 * list that calls everyone absent.
 *
 * @param history attendance of the cohort.
 * @param statuses statuses of the cohort.
 * @param studentId user id of the student.
 * @returns the classes, newest first; `null` when the student or the statuses are missing.
 */
export function staffAttendanceClasses(
  history: AttendanceHistory | null | undefined,
  statuses: readonly AttendanceStatus[] | null | undefined,
  studentId: string,
): readonly AttendanceClassMark[] | null {
  const student = history?.students.find(candidate => candidate.studentId === studentId);
  const { present, absent } = splitAttendanceStatuses(statuses ?? []);
  if (!history || !statuses || !student || !present || !absent) {
    return null;
  }
  const statusById = new Map(statuses.map(status => [status.id, status]));
  return [...history.classes]
    .sort((a, b) => b.classDate.localeCompare(a.classDate))
    .map((item): AttendanceClassMark => {
      const mark = markOfHistoryCell(
        {
          statusId: student.statusByClass[item.id],
          tagIds: student.tagsByClass?.[item.id],
          observation: student.observationByClass?.[item.id],
        },
        present.id,
      );
      return {
        classId: item.id,
        classDate: item.classDate,
        label: item.label ?? '',
        method: item.method,
        present: mark.present,
        base: mark.present ? present : absent,
        tags: mark.tagIds
          .map(id => statusById.get(id))
          .filter((tag): tag is AttendanceStatus => tag !== undefined),
        observation: mark.observation,
      };
    });
}

/**
 * The practical challenges a student has attempts at, newest attempt first. Theoretical challenges
 * are left out (they have no evidence to review) and so are challenges the student never tried.
 *
 * @param breakdown grade breakdown of the student.
 * @returns the challenges, in the order of the breakdown; `null` when there is no breakdown.
 */
export function staffPracticalAttempts(
  breakdown: CourseGradeBreakdown | null | undefined,
): readonly PracticalChallengeAttempts[] | null {
  if (!breakdown) {
    return null;
  }
  return breakdown.challenges
    .filter(challenge => challenge.contentType === 'PRACTICAL' && challenge.attempts.length > 0)
    .map((challenge): PracticalChallengeAttempts => ({
      challengeId: challenge.challengeId,
      title: challenge.title,
      mandatory: challenge.mandatory ?? false,
      attempts: [...challenge.attempts]
        .sort((a, b) => (b.attemptNumber ?? -1) - (a.attemptNumber ?? -1))
        .map((attempt): PracticalAttemptRow => ({
          attemptId: attempt.attemptId,
          number: attempt.attemptNumber,
          category: attempt.category,
          status: attempt.status,
          score: attempt.score,
          verdict: attempt.verdict,
          late: attempt.late === true,
          closureReason: attempt.closureReason,
          submittedAt: attempt.submittedAt,
          counted: attempt.attemptId === challenge.countedAttemptId,
        })),
    }));
}

/** Joins the mapped sections of a student read by staff into the screen model. */
export function staffStudentProgressView(
  sources: StaffStudentProgressSources,
  states: Readonly<Record<StudentProgressBlock, ProgressBlockState>>,
  riskState: ProgressBlockState,
  attendanceClassesState: ProgressBlockState = 'ready',
): StaffStudentProgressView {
  const base = studentProgressView(
    { progress: sources.progress, level: sources.level, grade: sources.grade },
    states,
  );
  return {
    ...base,
    account: staffAccountProgress(sources.accountState),
    attendance: staffAttendanceProgress(sources.attendanceHistory, sources.studentId),
    ranking: staffRankingProgress(sources.rankingView, sources.studentId),
    risk: riskProgress(sources.student),
    riskState,
    practicalAttempts: staffPracticalAttempts(sources.grade),
    attendanceClasses: staffAttendanceClasses(
      sources.attendanceHistory,
      sources.attendanceStatuses,
      sources.studentId,
    ),
    attendanceClassesState,
  };
}
