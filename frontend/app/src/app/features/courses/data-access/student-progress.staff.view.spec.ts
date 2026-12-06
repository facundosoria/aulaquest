import { describe, expect, it } from 'vitest';

import { BackendAccountState } from '../../accounting/data-access/accounting-http/backend-accounting.dto';
import { StudentActivitySummary } from '../../admin/data-access/reports.models';
import { RankingRow, RankingView } from '../../ranking/data-access/ranking.models';

import { AttendanceHistory, AttendanceStatus } from './attendance/attendance.models';
import {
  CourseGradeAttempt,
  CourseGradeBreakdown,
  CourseGradeChallenge,
} from './cohort-grades.models';
import {
  ProgressBlockState,
  StudentProgressBlock,
  riskProgress,
  staffAccountProgress,
  staffAttendanceClasses,
  staffAttendanceProgress,
  staffPracticalAttempts,
  staffRankingProgress,
  staffStudentProgressView,
} from './student-progress.view';

const account: BackendAccountState = {
  availableBalance: 40,
  totalBalance: 50,
  reservedBalance: 10,
  currentLives: 2,
  maxLives: 3,
  reservedLives: 0,
  totalLivesLost: 1,
  isActive: true,
};

const history: AttendanceHistory = {
  classes: [],
  summary: { classesGiven: 12, averageAttendancePercent: 75, flaggedCount: 1 },
  students: [
    { studentId: 'u1', statusByClass: {}, absences: 1, attendancePercent: 91.7, flagged: false },
    {
      studentId: 'u2',
      statusByClass: {},
      absences: 5,
      attendancePercent: null,
      flagged: true,
      observation: 'Viaja desde lejos.',
    },
  ],
};

const rankingRow = (studentId: string, position: number): RankingRow => ({
  studentId,
  position,
  name: 'Ana',
  lastName: 'Lopez',
  fileNumber: '1',
  avatar: {} as RankingRow['avatar'],
  xpTotal: 100 - position,
  levelProgressPct: null,
  nodeLevel: 2,
  percentile: 90,
  zone: 'p90',
  badges: 0,
  lives: 3,
  coins: 0,
  lostLives: 0,
  completedExercises: 0,
  mandatoryPassedPct: 0,
});

const staffRanking: RankingView = {
  role: 'TEACHER',
  rows: [rankingRow('u1', 1), rankingRow('u2', 2)],
  cutoffs: null,
  totalEnrolled: 20,
};

const studentRanking: RankingView = {
  role: 'STUDENT',
  me: rankingRow('u1', 1),
  top3: [],
  bottom3: [],
  cutoffs: null,
  list: [],
  totalEnrolled: 20,
};

const panelRow = (overrides: Partial<StudentActivitySummary> = {}): StudentActivitySummary => ({
  courseId: 'cohort-1',
  studentId: 'u1',
  lastActivityAt: '2026-10-20T10:00:00Z',
  attempts: 4,
  passed: 2,
  failed: 2,
  livesExhausted: 1,
  riskLevel: 'RED',
  riskFactors: 'INACTIVITY_GT_10_DAYS,SOMETHING_NEW, LIVES_EXHAUSTED ,',
  riskComputedAt: '2026-10-21T08:00:00Z',
  previousRiskLevel: 'YELLOW',
  ...overrides,
});

const states: Record<StudentProgressBlock, ProgressBlockState> = {
  roadmap: 'ready',
  level: 'ready',
  account: 'ready',
  grade: 'ready',
  attendance: 'ready',
  ranking: 'ready',
};

describe('staffAccountProgress', () => {
  it('maps the available coins and the lives of the student', () => {
    expect(staffAccountProgress(account)).toEqual({ coins: 40, lives: 2, maxLives: 3 });
  });

  it('answers null when Accounting brought nothing', () => {
    expect(staffAccountProgress(undefined)).toBeNull();
    expect(staffAccountProgress(null)).toBeNull();
  });
});

describe('staffAttendanceProgress', () => {
  it('picks the row of the student out of the cohort history', () => {
    expect(staffAttendanceProgress(history, 'u2')).toEqual({
      percent: null,
      classesGiven: 12,
      absences: 5,
      flagged: true,
      observation: 'Viaja desde lejos.',
    });
  });

  it('keeps the percent and drops a missing observation', () => {
    expect(staffAttendanceProgress(history, 'u1')).toMatchObject({
      percent: 91.7,
      observation: null,
    });
  });

  it('answers null for a student that is not in the history or without history', () => {
    expect(staffAttendanceProgress(history, 'nobody')).toBeNull();
    expect(staffAttendanceProgress(null, 'u1')).toBeNull();
  });
});

describe('staffRankingProgress', () => {
  it('picks the row of the student out of the staff ranking', () => {
    expect(staffRankingProgress(staffRanking, 'u2')).toEqual({
      position: 2,
      percentile: 90,
      zone: 'p90',
      totalEnrolled: 20,
      xpTotal: 98,
      nodeLevel: 2,
    });
  });

  it('answers null for the student view, a missing row or no ranking', () => {
    expect(staffRankingProgress(studentRanking, 'u1')).toBeNull();
    expect(staffRankingProgress(staffRanking, 'nobody')).toBeNull();
    expect(staffRankingProgress(undefined, 'u1')).toBeNull();
  });
});

describe('riskProgress', () => {
  it('maps the level, how it moved and the reasons', () => {
    const risk = riskProgress(panelRow());

    expect(risk).toMatchObject({
      level: 'RED',
      previousLevel: 'YELLOW',
      trend: 'WORSENED',
      computedAt: '2026-10-21T08:00:00Z',
      lastActivityAt: '2026-10-20T10:00:00Z',
      livesExhausted: 1,
    });
  });

  it('gives each known reason its text key and keeps an unknown code as it arrives', () => {
    const risk = riskProgress(panelRow());

    expect(risk?.factors).toEqual([
      {
        code: 'INACTIVITY_GT_10_DAYS',
        labelKey: 'dashboard.studentProgress.staff.risk.factors.inactivityOver10Days',
      },
      { code: 'SOMETHING_NEW', labelKey: null },
      {
        code: 'LIVES_EXHAUSTED',
        labelKey: 'dashboard.studentProgress.staff.risk.factors.livesExhausted',
      },
    ]);
  });

  it('has no reasons when the classifier sent none', () => {
    expect(riskProgress(panelRow({ riskFactors: null }))?.factors).toEqual([]);
  });

  it('does not know how a risk moved when it was computed only once', () => {
    expect(riskProgress(panelRow({ previousRiskLevel: null }))?.trend).toBe('UNKNOWN');
  });

  it('answers null when the panel has no row for the student', () => {
    expect(riskProgress(null)).toBeNull();
    expect(riskProgress(undefined)).toBeNull();
  });
});

const status = (overrides: Partial<AttendanceStatus> = {}): AttendanceStatus => ({
  id: 's-present',
  code: 'PRESENT',
  name: 'Presente',
  letter: 'P',
  color: 'GREEN',
  value: 1,
  systemDefined: true,
  active: true,
  sortOrder: 1,
  ...overrides,
});

const cohortStatuses: AttendanceStatus[] = [
  status(),
  status({ id: 's-absent', code: 'ABSENT', name: 'Ausente', letter: 'A', color: 'RED', value: 0 }),
  status({
    id: 's-late',
    code: 'LATE',
    name: 'Tarde',
    letter: 'T',
    color: 'AMBER',
    systemDefined: false,
  }),
];

const classesHistory: AttendanceHistory = {
  classes: [
    {
      id: 'c1',
      courseCohortId: 'cohort-1',
      classDate: '2026-10-01',
      label: 'Teoría',
      method: 'MANUAL',
      status: 'CLOSED',
    },
    {
      id: 'c3',
      courseCohortId: 'cohort-1',
      classDate: '2026-10-15',
      label: 'QR',
      method: 'QR',
      status: 'CLOSED',
    },
    {
      id: 'c2',
      courseCohortId: 'cohort-1',
      classDate: '2026-10-08',
      label: null,
      method: 'QR',
      status: 'CLOSED',
    },
  ],
  summary: { classesGiven: 3, averageAttendancePercent: 66, flaggedCount: 0 },
  students: [
    {
      studentId: 'u1',
      statusByClass: { c1: 's-present', c2: 's-present' },
      tagsByClass: { c2: ['s-late', 's-deleted'] },
      observationByClass: { c2: 'Llegó 20 minutos tarde' },
      absences: 1,
      attendancePercent: 66.7,
      flagged: false,
    },
  ],
};

describe('staffAttendanceClasses', () => {
  it('lists every class of the course, the newest first', () => {
    const classes = staffAttendanceClasses(classesHistory, cohortStatuses, 'u1');

    expect(classes?.map(item => item.classId)).toEqual(['c3', 'c2', 'c1']);
  });

  it('keeps the mark of a class with its tags and its note', () => {
    const second = staffAttendanceClasses(classesHistory, cohortStatuses, 'u1')?.find(
      item => item.classId === 'c2',
    );

    expect(second).toMatchObject({
      present: true,
      classDate: '2026-10-08',
      method: 'QR',
      observation: 'Llegó 20 minutos tarde',
    });
    expect(second?.base.name).toBe('Presente');
    // A tag the cohort no longer has is left out instead of drawn without a name.
    expect(second?.tags.map(tag => tag.name)).toEqual(['Tarde']);
  });

  it('counts a class nobody marked as absent', () => {
    const third = staffAttendanceClasses(classesHistory, cohortStatuses, 'u1')?.find(
      item => item.classId === 'c3',
    );

    expect(third).toMatchObject({ present: false, tags: [], observation: '' });
    expect(third?.base.name).toBe('Ausente');
  });

  it('turns a missing label into an empty text', () => {
    const classes = staffAttendanceClasses(classesHistory, cohortStatuses, 'u1');

    expect(classes?.find(item => item.classId === 'c2')?.label).toBe('');
    expect(classes?.find(item => item.classId === 'c1')?.label).toBe('Teoría');
  });

  it('does not reorder the history it was given', () => {
    staffAttendanceClasses(classesHistory, cohortStatuses, 'u1');

    expect(classesHistory.classes.map(item => item.id)).toEqual(['c1', 'c3', 'c2']);
  });

  it('answers null without the statuses, instead of calling every class absent', () => {
    expect(staffAttendanceClasses(classesHistory, undefined, 'u1')).toBeNull();
    expect(staffAttendanceClasses(classesHistory, null, 'u1')).toBeNull();
    expect(staffAttendanceClasses(classesHistory, [], 'u1')).toBeNull();
  });

  it('answers null when the cohort has no present or no absent status', () => {
    expect(staffAttendanceClasses(classesHistory, [status()], 'u1')).toBeNull();
    expect(staffAttendanceClasses(classesHistory, [cohortStatuses[1]], 'u1')).toBeNull();
  });

  it('answers null for a student that is not in the history, or without a history', () => {
    expect(staffAttendanceClasses(classesHistory, cohortStatuses, 'nobody')).toBeNull();
    expect(staffAttendanceClasses(null, cohortStatuses, 'u1')).toBeNull();
    expect(staffAttendanceClasses(undefined, cohortStatuses, 'u1')).toBeNull();
  });

  it('answers an empty list for a course that has no classes yet', () => {
    const none: AttendanceHistory = { ...classesHistory, classes: [] };

    expect(staffAttendanceClasses(none, cohortStatuses, 'u1')).toEqual([]);
  });
});

const attempt = (overrides: Partial<CourseGradeAttempt> = {}): CourseGradeAttempt => ({
  attemptId: 'a1',
  attemptNumber: 1,
  category: 'NORMAL',
  status: 'COMPLETED',
  score: 80,
  verdict: 'PASSED',
  late: false,
  closureReason: null,
  startedAt: null,
  submittedAt: '2026-10-20T10:30:00',
  completedAt: null,
  evaluatedAt: null,
  durationMinutes: null,
  resolutionDurationSeconds: null,
  ...overrides,
});

const gradedChallenge = (overrides: Partial<CourseGradeChallenge> = {}): CourseGradeChallenge => ({
  challengeId: 'p1',
  title: 'Proyecto integrador',
  contentType: 'PRACTICAL',
  mandatory: true,
  weight: 1,
  approvalThreshold: 60,
  bestScore: 80,
  countedScore: 80,
  countedAttemptId: 'a1',
  verdict: 'PASSED',
  status: 'COMPLETED',
  attemptsUsed: 1,
  attemptsLeft: 2,
  pendingCorrection: false,
  attempts: [attempt()],
  ...overrides,
});

const breakdownOf = (challenges: CourseGradeChallenge[]): CourseGradeBreakdown => ({
  studentId: 'u1',
  finalScore: 75,
  status: 'APPROVED',
  rule: 'AVERAGE_MANDATORY',
  approvalThreshold: 60,
  calculatedAt: null,
  challenges,
});

describe('staffPracticalAttempts', () => {
  it('answers null when there is no breakdown', () => {
    expect(staffPracticalAttempts(null)).toBeNull();
    expect(staffPracticalAttempts(undefined)).toBeNull();
  });

  it('keeps the practical challenges the student has attempts at, and nothing else', () => {
    const challenges = staffPracticalAttempts(
      breakdownOf([
        gradedChallenge({ challengeId: 'p1' }),
        gradedChallenge({ challengeId: 't1', contentType: 'THEORETICAL' }),
        gradedChallenge({ challengeId: 'p2', attempts: [] }),
        gradedChallenge({ challengeId: 'x1', contentType: null }),
      ]),
    );

    expect(challenges?.map(item => item.challengeId)).toEqual(['p1']);
  });

  it('answers an empty list when the student has no practical attempts', () => {
    expect(
      staffPracticalAttempts(breakdownOf([gradedChallenge({ contentType: 'THEORETICAL' })])),
    ).toEqual([]);
  });

  it('lists the attempts newest first, and the ones Motor did not number last', () => {
    const challenges = staffPracticalAttempts(
      breakdownOf([
        gradedChallenge({
          attempts: [
            attempt({ attemptId: 'first', attemptNumber: 1 }),
            attempt({ attemptId: 'unnumbered', attemptNumber: null }),
            attempt({ attemptId: 'third', attemptNumber: 3 }),
            attempt({ attemptId: 'second', attemptNumber: 2 }),
          ],
        }),
      ]),
    );

    expect(challenges?.[0].attempts.map(item => item.attemptId)).toEqual([
      'third',
      'second',
      'first',
      'unnumbered',
    ]);
  });

  it('marks only the attempt that counts for the grade of the challenge', () => {
    const challenges = staffPracticalAttempts(
      breakdownOf([
        gradedChallenge({
          countedAttemptId: 'second',
          attempts: [
            attempt({ attemptId: 'first', attemptNumber: 1 }),
            attempt({ attemptId: 'second', attemptNumber: 2 }),
          ],
        }),
      ]),
    );

    expect(challenges?.[0].attempts.map(item => [item.attemptId, item.counted])).toEqual([
      ['second', true],
      ['first', false],
    ]);
  });

  it('marks none as counted when the challenge has no counted attempt', () => {
    const challenges = staffPracticalAttempts(
      breakdownOf([gradedChallenge({ countedAttemptId: null })]),
    );

    expect(challenges?.[0].attempts.every(item => !item.counted)).toBe(true);
  });

  it('carries what the professor reads about each attempt', () => {
    const challenges = staffPracticalAttempts(
      breakdownOf([
        gradedChallenge({
          attempts: [
            attempt({
              attemptId: 'a9',
              attemptNumber: 2,
              category: 'RECOVERY',
              status: 'FAILED',
              score: null,
              verdict: null,
              late: true,
              closureReason: 'CANCELLED',
              submittedAt: null,
            }),
          ],
        }),
      ]),
    );

    expect(challenges?.[0].attempts[0]).toEqual({
      attemptId: 'a9',
      number: 2,
      category: 'RECOVERY',
      status: 'FAILED',
      score: null,
      verdict: null,
      late: true,
      closureReason: 'CANCELLED',
      submittedAt: null,
      counted: false,
    });
  });

  it('reads a missing lateness or mandatory flag as false', () => {
    const challenges = staffPracticalAttempts(
      breakdownOf([gradedChallenge({ mandatory: null, attempts: [attempt({ late: null })] })]),
    );

    expect(challenges?.[0].mandatory).toBe(false);
    expect(challenges?.[0].attempts[0].late).toBe(false);
  });

  it('keeps a challenge without a title as it arrives, for the screen to name', () => {
    const challenges = staffPracticalAttempts(breakdownOf([gradedChallenge({ title: null })]));

    expect(challenges?.[0].title).toBeNull();
  });
});

describe('staffStudentProgressView', () => {
  it('joins the explicit-student reads and the risk, and carries the states', () => {
    const view = staffStudentProgressView(
      {
        studentId: 'u1',
        accountState: account,
        attendanceHistory: history,
        rankingView: staffRanking,
        student: panelRow(),
      },
      states,
      'ready',
    );

    expect(view.states).toBe(states);
    expect(view.account).toEqual({ coins: 40, lives: 2, maxLives: 3 });
    expect(view.attendance?.classesGiven).toBe(12);
    expect(view.ranking?.position).toBe(1);
    expect(view.risk?.level).toBe('RED');
    expect(view.riskState).toBe('ready');
    expect(view.roadmap).toBeNull();
    expect(view.level).toBeNull();
    expect(view.grade).toBeNull();
  });

  it('takes the practical attempts from the same breakdown as the grade', () => {
    const view = staffStudentProgressView(
      { studentId: 'u1', grade: breakdownOf([gradedChallenge()]) },
      states,
      'ready',
    );

    expect(view.practicalAttempts?.map(item => item.challengeId)).toEqual(['p1']);
    expect(view.grade?.finalScore).toBe(75);
  });

  it('has no practical attempts without a breakdown', () => {
    expect(
      staffStudentProgressView({ studentId: 'u1' }, states, 'ready').practicalAttempts,
    ).toBeNull();
  });

  it('carries the attendance by class and the state the page gave it', () => {
    const view = staffStudentProgressView(
      { studentId: 'u1', attendanceHistory: classesHistory, attendanceStatuses: cohortStatuses },
      states,
      'ready',
      'loading',
    );

    expect(view.attendanceClasses?.length).toBe(3);
    expect(view.attendanceClassesState).toBe('loading');
  });

  it('has no attendance by class until it is given the statuses, and reads as ready by default', () => {
    const view = staffStudentProgressView(
      { studentId: 'u1', attendanceHistory: classesHistory },
      states,
      'ready',
    );

    expect(view.attendanceClasses).toBeNull();
    expect(view.attendanceClassesState).toBe('ready');
  });

  it('leaves every staff-only section empty when nothing was read', () => {
    const view = staffStudentProgressView({ studentId: 'u1' }, states, 'empty');

    expect(view.account).toBeNull();
    expect(view.attendance).toBeNull();
    expect(view.ranking).toBeNull();
    expect(view.risk).toBeNull();
    expect(view.riskState).toBe('empty');
  });
});
