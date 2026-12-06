import { describe, expect, it } from 'vitest';

import { HttpErrorResponse } from '@angular/common/http';

import { CourseBalance } from '../../accounting/data-access/accounting.models';
import { RankingView, RankingRow } from '../../ranking/data-access/ranking.models';
import { Progress, StudentLevel } from '../../roadmap/data-access/roadmap/roadmap.models';

import { AttendanceMyHistory } from './attendance/attendance.models';
import { CourseGradeBreakdown } from './cohort-grades.models';
import {
  accountProgress,
  attendanceProgress,
  gradeProgress,
  levelProgress,
  progressBlockStateOf,
  rankingProgress,
  roadmapProgress,
  studentProgressView,
} from './student-progress.view';

const progress: Progress = {
  studentId: 'student-1',
  courseCohortId: 'cohort-1',
  xpTotal: 120,
  currentLives: 2,
  currentStreak: 3,
  maxStreak: 7,
  nodes: [
    { nodeId: 'n1', status: 'completed' },
    { nodeId: 'n2', status: 'completed' },
    { nodeId: 'n3', status: 'locked' },
    { nodeId: 'n4', status: 'enabled' },
  ],
};

const level: StudentLevel = {
  level: 2,
  totalXp: 150,
  currentLevelXp: 100,
  nextLevelXp: 200,
  xpToNextLevel: 50,
  maxLevel: false,
};

const balance: CourseBalance = {
  courseId: 'cohort-1',
  courseName: 'Programacion IV',
  coins: 30,
  lives: 2,
  maxLives: 3,
};

const attendance: AttendanceMyHistory = {
  classes: [],
  statuses: [],
  statusByClass: {},
  classesGiven: 10,
  absences: 2,
  attendancePercent: 80,
  flagged: false,
  observation: 'Llega puntual.',
};

const rankingRow: RankingRow = {
  studentId: 'student-1',
  position: 2,
  name: 'Ana',
  lastName: 'Lopez',
  fileNumber: '12345',
  avatar: {} as RankingRow['avatar'],
  xpTotal: 120,
  levelProgressPct: null,
  nodeLevel: 2,
  percentile: 90,
  zone: 'p90',
  badges: 1,
  lives: 2,
  coins: 30,
  lostLives: 1,
  completedExercises: 4,
  mandatoryPassedPct: 80,
};

const ranking: RankingView = {
  role: 'STUDENT',
  me: rankingRow,
  top3: [],
  bottom3: [],
  cutoffs: null,
  list: [],
  totalEnrolled: 20,
};

const breakdown: CourseGradeBreakdown = {
  studentId: 'student-1',
  finalScore: 75,
  status: 'APPROVED',
  rule: 'AVERAGE_MANDATORY',
  approvalThreshold: 60,
  calculatedAt: null,
  challenges: [
    {
      challengeId: 'c1',
      title: 'Loops',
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
      attempts: [],
    },
    {
      challengeId: 'c2',
      title: null,
      contentType: 'THEORETICAL',
      mandatory: null,
      weight: 1,
      approvalThreshold: null,
      bestScore: 40,
      countedScore: 40,
      countedAttemptId: 'a2',
      verdict: 'FAILED',
      status: 'FAILED',
      attemptsUsed: 1,
      attemptsLeft: 0,
      pendingCorrection: true,
      attempts: [],
    },
    {
      challengeId: 'c3',
      title: 'Recursion',
      contentType: 'PRACTICAL',
      mandatory: true,
      weight: 1,
      approvalThreshold: 60,
      bestScore: null,
      countedScore: null,
      countedAttemptId: null,
      verdict: 'PENDING',
      status: 'IN_PROGRESS',
      attemptsUsed: 1,
      attemptsLeft: 1,
      pendingCorrection: null,
      attempts: [],
    },
  ],
};

describe('progressBlockStateOf', () => {
  it('progressBlockStateOf_whenRequestIsMissingWithoutContent_returnsEmpty', () => {
    expect(progressBlockStateOf(undefined, false)).toBe('empty');
  });

  it('progressBlockStateOf_whenRequestIsMissingWithContent_returnsReady', () => {
    expect(progressBlockStateOf(undefined, true)).toBe('ready');
  });

  it('progressBlockStateOf_whenRequestFailed_returnsError', () => {
    const request = {
      error: (): Error => new Error('boom'),
      isLoading: (): boolean => false,
      hasValue: (): boolean => false,
    };
    expect(progressBlockStateOf(request, false)).toBe('error');
  });

  it('progressBlockStateOf_whenTheRequestIsRefused_returnsForbidden', () => {
    const request = {
      error: (): HttpErrorResponse => new HttpErrorResponse({ status: 403 }),
      isLoading: (): boolean => false,
      hasValue: (): boolean => false,
    };
    expect(progressBlockStateOf(request, false)).toBe('forbidden');
  });

  it('progressBlockStateOf_whenLoadingWithoutValue_returnsLoading', () => {
    const request = {
      error: (): undefined => undefined,
      isLoading: (): boolean => true,
      hasValue: (): boolean => false,
    };
    expect(progressBlockStateOf(request, false)).toBe('loading');
  });

  it('progressBlockStateOf_whenReadyWithoutContent_returnsEmpty', () => {
    const request = {
      error: (): undefined => undefined,
      isLoading: (): boolean => false,
      hasValue: (): boolean => true,
    };
    expect(progressBlockStateOf(request, false)).toBe('empty');
  });

  it('progressBlockStateOf_whenReadyWithContent_returnsReady', () => {
    const request = {
      error: (): undefined => undefined,
      isLoading: (): boolean => false,
      hasValue: (): boolean => true,
    };
    expect(progressBlockStateOf(request, true)).toBe('ready');
  });
});

describe('roadmapProgress', () => {
  it('roadmapProgress_whenProgressIsMissing_returnsNull', () => {
    expect(roadmapProgress(null)).toBeNull();
  });

  it('roadmapProgress_whenNodesExist_countsEachStatus', () => {
    expect(roadmapProgress(progress)).toEqual({
      xpTotal: 120,
      currentStreak: 3,
      maxStreak: 7,
      totalNodes: 4,
      completedNodes: 2,
      lockedNodes: 1,
      completionPercent: 50,
    });
  });

  it('roadmapProgress_excludesStructuralAndWaitingRecoveryNodes', () => {
    const mapped = roadmapProgress({
      ...progress,
      nodes: [
        { nodeId: 'start', status: 'enabled', completionCountable: false },
        { nodeId: 'objective', status: 'completed', completionCountable: true },
        { nodeId: 'recovery', status: 'locked', completionCountable: false },
        { nodeId: 'next', status: 'locked', completionCountable: true },
      ],
    });

    expect(mapped).toMatchObject({
      totalNodes: 2,
      completedNodes: 1,
      lockedNodes: 1,
      completionPercent: 50,
    });
  });

  it('roadmapProgress_keepsStreakCountsAboveOneHundred', () => {
    expect(roadmapProgress({ ...progress, currentStreak: 150, maxStreak: 180 })).toMatchObject({
      currentStreak: 150,
      maxStreak: 180,
    });
  });

  it('roadmapProgress_whenCourseHasNoNodes_returnsNullCompletion', () => {
    expect(roadmapProgress({ ...progress, nodes: [] })?.completionPercent).toBeNull();
  });
});

describe('levelProgress', () => {
  it('levelProgress_whenLevelIsMissing_returnsNull', () => {
    expect(levelProgress(undefined)).toBeNull();
  });

  it('levelProgress_whenNextLevelExists_mapsTheBar', () => {
    expect(levelProgress(level)).toEqual({
      level: 2,
      totalXp: 150,
      currentXp: 50,
      levelXp: 100,
      xpToNextLevel: 50,
      maxLevel: false,
      percent: 50,
    });
  });

  it('levelProgress_whenMaxLevel_returnsFullBar', () => {
    const mapped = levelProgress({
      ...level,
      level: 10,
      nextLevelXp: null,
      xpToNextLevel: null,
      maxLevel: true,
    });
    expect(mapped?.percent).toBe(100);
    expect(mapped?.levelXp).toBe(0);
  });

  it('levelProgress_whenNextLevelXpIsZero_returnsNullPercent', () => {
    expect(levelProgress({ ...level, nextLevelXp: 0 })?.percent).toBeNull();
  });

  it('levelProgress_whenNextLevelStartsBeforeTheCurrentOne_hidesTheBar', () => {
    const mapped = levelProgress({ ...level, nextLevelXp: 80 });
    expect(mapped?.levelXp).toBe(0);
    expect(mapped?.percent).toBeNull();
  });

  it('levelProgress_whenTotalXpExceedsNextLevel_clampsToFullBar', () => {
    for (const totalXp of [200, 250, 350]) {
      const mapped = levelProgress({ ...level, totalXp });
      expect(mapped?.percent).toBe(100);
      expect(mapped?.currentXp).toBe(100);
      expect(mapped?.levelXp).toBe(100);
      expect(mapped?.totalXp).toBe(totalXp);
    }
  });

  it('levelProgress_whenTotalXpIsBelowTheLevelStart_clampsToZero', () => {
    const mapped = levelProgress({ ...level, totalXp: 90 });
    expect(mapped?.percent).toBe(0);
    expect(mapped?.currentXp).toBe(0);
  });
});

describe('gradeProgress', () => {
  it('gradeProgress_whenBreakdownIsMissing_returnsNull', () => {
    expect(gradeProgress(undefined)).toBeNull();
  });

  it('gradeProgress_whenChallengesExist_countsVerdictsAndCorrections', () => {
    const mapped = gradeProgress(breakdown);
    expect(mapped?.passed).toBe(1);
    expect(mapped?.failed).toBe(1);
    expect(mapped?.pending).toBe(1);
    expect(mapped?.pendingCorrection).toBe(1);
    expect(mapped?.challenges[1]).toMatchObject({
      title: null,
      mandatory: false,
      pendingCorrection: true,
    });
    expect(mapped?.challenges[2].pendingCorrection).toBe(false);
  });

  it('gradeProgress_whenChallengeHasNoFlags_defaultsMandatoryAndCorrection', () => {
    const mapped = gradeProgress({
      ...breakdown,
      challenges: [
        {
          ...breakdown.challenges[0],
          mandatory: null,
          pendingCorrection: null,
        },
      ],
    });
    expect(mapped?.challenges[0].mandatory).toBe(false);
    expect(mapped?.challenges[0].pendingCorrection).toBe(false);
  });
});

describe('attendanceProgress', () => {
  it('attendanceProgress_whenHistoryIsMissing_returnsNull', () => {
    expect(attendanceProgress(null)).toBeNull();
  });

  it('attendanceProgress_whenHistoryExists_mapsTheSummary', () => {
    expect(attendanceProgress(attendance)).toEqual({
      percent: 80,
      classesGiven: 10,
      absences: 2,
      flagged: false,
      observation: 'Llega puntual.',
    });
  });

  it('attendanceProgress_whenOptionalFieldsAreAbsent_returnsNulls', () => {
    const mapped = attendanceProgress({
      ...attendance,
      attendancePercent: undefined,
      observation: undefined,
    });
    expect(mapped?.percent).toBeNull();
    expect(mapped?.observation).toBeNull();
  });
});

describe('rankingProgress', () => {
  it('rankingProgress_whenViewIsMissing_returnsNull', () => {
    expect(rankingProgress(undefined)).toBeNull();
  });

  it('rankingProgress_whenViewIsStaff_returnsNull', () => {
    expect(rankingProgress({ role: 'TEACHER' } as RankingView)).toBeNull();
  });

  it('rankingProgress_whenStudentHasNoRow_returnsNull', () => {
    expect(rankingProgress({ ...ranking, me: null })).toBeNull();
  });

  it('rankingProgress_whenStudentHasRow_mapsTheOwnRow', () => {
    expect(rankingProgress(ranking)).toEqual({
      position: 2,
      percentile: 90,
      zone: 'p90',
      totalEnrolled: 20,
      xpTotal: 120,
      nodeLevel: 2,
    });
  });
});

describe('accountProgress', () => {
  it('accountProgress_whenBalanceIsMissing_returnsNull', () => {
    expect(accountProgress(undefined)).toBeNull();
  });

  it('accountProgress_whenBalanceExists_mapsCoinsAndLives', () => {
    expect(accountProgress(balance)).toEqual({ coins: 30, lives: 2, maxLives: 3 });
  });
});

describe('studentProgressView', () => {
  it('studentProgressView_whenEverySourceExists_mapsEverySection', () => {
    const states = {
      roadmap: 'ready',
      level: 'ready',
      account: 'ready',
      grade: 'ready',
      attendance: 'ready',
      ranking: 'ready',
    } as const;
    const view = studentProgressView(
      { progress, level, account: balance, grade: breakdown, attendance, ranking },
      states,
    );
    expect(view.states).toBe(states);
    expect(view.roadmap?.xpTotal).toBe(120);
    expect(view.level?.level).toBe(2);
    expect(view.account?.coins).toBe(30);
    expect(view.grade?.finalScore).toBe(75);
    expect(view.attendance?.classesGiven).toBe(10);
    expect(view.ranking?.position).toBe(2);
  });

  it('studentProgressView_whenSourcesAreMissing_returnsNullSections', () => {
    const view = studentProgressView(
      {},
      {
        roadmap: 'empty',
        level: 'empty',
        account: 'empty',
        grade: 'empty',
        attendance: 'empty',
        ranking: 'empty',
      },
    );
    expect(view.roadmap).toBeNull();
    expect(view.level).toBeNull();
    expect(view.account).toBeNull();
    expect(view.grade).toBeNull();
    expect(view.attendance).toBeNull();
    expect(view.ranking).toBeNull();
  });
});
