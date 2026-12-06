import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { NEVER, of, throwError } from 'rxjs';
import { AttemptLifeOutcomeService } from '../../../challenges/data-access/attempt-life-outcome.service';
import type { AttemptLifeOutcomeState } from '../../../challenges/data-access/attempt-life-outcome.models';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { PermissionsService } from '../../../../core/services/permissions.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { StudentProgressService } from '../../../dashboard/data-access/student-progress.service';
import { RankingDataPort } from '../../../ranking/data-access/ranking-data.port';
import { RankingView } from '../../../ranking/data-access/ranking.models';
import { AttendanceService } from '../../data-access/attendance/attendance.service';
import { AttendanceMyHistory } from '../../data-access/attendance/attendance.models';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortDashboardStudentService } from '../../data-access/cohort-dashboard-student.service';
import { CohortGradesService } from '../../data-access/cohort-grades.service';
import { StudentXpTimeline } from '../../data-access/cohort-student-period';
import { CourseGradeBreakdown } from '../../data-access/cohort-grades.models';
import { CourseStreaksService } from '../../data-access/course-streaks.service';
import { CourseStreakProgress } from '../../data-access/course-streaks.models';
import { streakProgressFixture } from '../../data-access/course-streaks.testing';
import { StudentProgressPageComponent } from './student-progress-page.component';

const xpTimeline: StudentXpTimeline = {
  generatedAt: '2026-10-30T10:00:00Z',
  granularity: 'week',
  from: '2026-08-10',
  to: '2026-10-30',
  status: 'AVAILABLE',
  points: [{ period: '2026-W43', xp: 40 }],
};

interface RequestMock<T> {
  value: () => T | undefined;
  error: () => unknown;
  isLoading: () => boolean;
  hasValue: () => boolean;
  reload: ReturnType<typeof vi.fn>;
  set: (value: T | undefined) => void;
  setLoading: (loading: boolean) => void;
  setError: (error: unknown) => void;
}

function requestMock<T>(
  value: T | undefined,
  loading = false,
  error: unknown = undefined,
): RequestMock<T> {
  const current = signal(value);
  const loadingState = signal(loading);
  const errorState = signal<unknown>(error);
  const mock: RequestMock<T> = {
    value: () => {
      // Angular resources throw when value() is read in an error state.
      if (errorState()) {
        throw new Error('Resource is in an error state', { cause: errorState() });
      }
      return current();
    },
    error: errorState.asReadonly(),
    isLoading: loadingState.asReadonly(),
    hasValue: () => !errorState() && current() !== undefined,
    reload: vi.fn(),
    set: (next: T | undefined) => current.set(next),
    setLoading: (next: boolean) => loadingState.set(next),
    setError: (next: unknown) => errorState.set(next),
  };
  return mock;
}

const progress = {
  studentId: 'student-1',
  courseCohortId: 'cohort-1',
  xpTotal: 120,
  currentLives: 2,
  currentStreak: 3,
  maxStreak: 7,
  nodes: [{ nodeId: 'n1', status: 'completed' as const }],
};

const level = {
  level: 2,
  totalXp: 150,
  currentLevelXp: 100,
  nextLevelXp: 200,
  xpToNextLevel: 50,
  maxLevel: false,
};

const balance = {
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
};

const grade: CourseGradeBreakdown = {
  studentId: 'student-1',
  finalScore: 75,
  status: 'APPROVED',
  rule: 'AVERAGE_MANDATORY',
  approvalThreshold: 60,
  calculatedAt: null,
  challenges: [],
};

const ranking = {
  role: 'STUDENT',
  me: {
    studentId: 'student-1',
    position: 2,
    name: 'Ana',
    lastName: 'Lopez',
    fileNumber: '12345',
    avatar: {},
    xpTotal: 120,
    nodeLevel: 2,
    percentile: 90,
    zone: 'p90',
    badges: 1,
    lives: 2,
    coins: 30,
    lostLives: 1,
    completedExercises: 4,
    mandatoryPassedPct: 80,
  },
  top3: [],
  bottom3: [],
  cutoffs: null,
  list: [],
  totalEnrolled: 20,
} as unknown as RankingView;

describe('StudentProgressPageComponent', () => {
  let fixture: ComponentFixture<StudentProgressPageComponent>;
  let streakResource: RequestMock<CourseStreakProgress>;
  let mayReadAttempts: ReturnType<typeof signal<boolean>>;
  let progressResource: RequestMock<typeof progress>;
  let levelResource: RequestMock<typeof level>;
  let accountResource: RequestMock<{ courses: (typeof balance)[] }>;
  let gradeResource: RequestMock<CourseGradeBreakdown>;
  let attendanceResource: RequestMock<AttendanceMyHistory>;
  let cohort: ReturnType<typeof signal<{ id: string; courseBaseName?: string } | null>>;
  let membership: ReturnType<typeof signal<{ role: string } | null>>;
  let currentUser: ReturnType<typeof signal<{ id: string } | null>>;
  let progressResourceSpy: ReturnType<typeof vi.fn>;
  let levelResourceSpy: ReturnType<typeof vi.fn>;
  let gradeSpy: ReturnType<typeof vi.fn>;
  let attendanceSpy: ReturnType<typeof vi.fn>;
  let getRanking: ReturnType<typeof vi.fn>;
  let xpResource: RequestMock<StudentXpTimeline>;
  let resolveLifeOutcome: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    streakResource = requestMock(streakProgressFixture());
    mayReadAttempts = signal(true);
    progressResource = requestMock(progress);
    levelResource = requestMock(level);
    accountResource = requestMock({ courses: [balance] });
    gradeResource = requestMock(grade);
    attendanceResource = requestMock(attendance);
    cohort = signal<{ id: string; courseBaseName?: string } | null>({
      id: ' cohort-1 ',
      courseBaseName: ' Programacion IV ',
    });
    membership = signal<{ role: string } | null>({ role: 'STUDENT' });
    currentUser = signal<{ id: string } | null>({ id: ' student-1 ' });
    progressResourceSpy = vi.fn(() => progressResource);
    levelResourceSpy = vi.fn(() => levelResource);
    gradeSpy = vi.fn(() => gradeResource);
    attendanceSpy = vi.fn(() => attendanceResource);
    getRanking = vi.fn(() => of(ranking));
    xpResource = requestMock(xpTimeline);
    resolveLifeOutcome = vi.fn((id: string) =>
      of({ kind: 'confirmed', attemptId: id } as AttemptLifeOutcomeState),
    );

    await TestBed.configureTestingModule({
      imports: [StudentProgressPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: PermissionsService, useValue: { can: () => mayReadAttempts() } },
        {
          provide: CourseStreaksService,
          useValue: {
            progressResource: () => streakResource,
          },
        },
        {
          provide: CohortContextFacade,
          useValue: { cohort: cohort.asReadonly(), membership: membership.asReadonly() },
        },
        {
          provide: AuthService,
          useValue: { currentUser: currentUser.asReadonly() },
        },
        {
          provide: StudentProgressService,
          useValue: {
            progressResource: progressResourceSpy,
            ownLevelResource: levelResourceSpy,
          },
        },
        {
          provide: CohortDashboardStudentService,
          useValue: { xpTimelineResource: () => xpResource },
        },
        { provide: AccountingService, useValue: { userAccounting: accountResource } },
        {
          provide: CohortGradesService,
          useValue: { ownBreakdown: gradeSpy },
        },
        { provide: AttemptLifeOutcomeService, useValue: { resolve: resolveLifeOutcome } },
        { provide: AttendanceService, useValue: { myHistory: attendanceSpy } },
        { provide: RankingDataPort, useValue: { getRanking } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(StudentProgressPageComponent);
  });

  it('cohortId_whenCohortHasId_returnsTrimmedId', () => {
    expect(fixture.componentInstance.cohortId()).toBe('cohort-1');
  });

  it('cohortId_whenCohortIsMissing_returnsUndefined', () => {
    cohort.set(null);
    expect(fixture.componentInstance.cohortId()).toBeUndefined();
    expect(fixture.componentInstance.account()).toBeNull();
  });

  it('cohortId_whenCohortIdIsBlank_returnsUndefined', () => {
    cohort.set({ id: '   ' });
    expect(fixture.componentInstance.cohortId()).toBeUndefined();
  });

  it('levelRef_whenTheCohortChanges_tracksTheCourseOrBecomesUndefined', () => {
    const ref = levelResourceSpy.mock.calls[0][0] as () => string | undefined;
    expect(ref()).toBe('cohort-1');
    cohort.set(null);
    expect(ref()).toBeUndefined();
  });

  it('gradeAndAttendanceRefs_whenTheCohortChanges_trackItsId', () => {
    const gradeRef = gradeSpy.mock.calls[0][0] as () => string | undefined;
    const attendanceRef = attendanceSpy.mock.calls[0][0] as () => string | undefined;
    expect(gradeRef()).toBe('cohort-1');
    expect(attendanceRef()).toBe('cohort-1');
    cohort.set(null);
    expect(gradeRef()).toBeUndefined();
    expect(attendanceRef()).toBeUndefined();
  });

  it('studentReads_whenTheMemberIsNotAStudent_areSkipped', () => {
    const progressRef = progressResourceSpy.mock.calls[0][0] as () => unknown;
    const levelRef = levelResourceSpy.mock.calls[0][0] as () => string | undefined;
    expect(progressRef()).toBeDefined();
    expect(levelRef()).toBe('cohort-1');

    membership.set({ role: 'PROFESSOR' });

    expect(progressRef()).toBeUndefined();
    expect(levelRef()).toBeUndefined();
  });

  it('retry_whenTheViewEmits_reloadsEverySection', () => {
    fixture.detectChanges();
    const view = fixture.debugElement.query(By.css('app-student-progress-view'));
    (view.componentInstance as { retry: { emit(): void } }).retry.emit();
    expect(progressResource.reload).toHaveBeenCalled();
  });

  it('progressRef_whenUserIsMissing_returnsUndefined', () => {
    const ref = progressResourceSpy.mock.calls[0][0] as () => unknown;
    expect(ref()).toBeDefined();
    currentUser.set(null);
    expect(ref()).toBeUndefined();
  });

  it('account_whenCourseHasBalance_returnsThatBalance', () => {
    expect(fixture.componentInstance.account()).toEqual(balance);
    expect(fixture.componentInstance.states().account).toBe('ready');
  });

  it('account_whenCourseIsNotInTheAccountingAnswer_returnsNull', () => {
    accountResource.set({ courses: [] });
    expect(fixture.componentInstance.account()).toBeNull();
    expect(fixture.componentInstance.states().account).toBe('empty');
  });

  it('states_whenRequestsAreReady_returnsReadyAndMapsTheView', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    const states = fixture.componentInstance.states();
    expect(states).toEqual({
      roadmap: 'ready',
      level: 'ready',
      account: 'ready',
      grade: 'ready',
      attendance: 'ready',
      ranking: 'ready',
    });
    const view = fixture.componentInstance.view();
    expect(view.roadmap?.xpTotal).toBe(120);
    expect(view.level?.level).toBe(2);
    expect(view.account?.coins).toBe(30);
    expect(view.grade?.finalScore).toBe(75);
    expect(view.attendance?.classesGiven).toBe(10);
    expect(view.ranking?.position).toBe(2);
  });

  it('states_whenRequestsAreLoading_returnsLoading', () => {
    progressResource.set(undefined);
    progressResource.setLoading(true);
    gradeResource.set(undefined);
    gradeResource.setLoading(true);
    expect(fixture.componentInstance.states().roadmap).toBe('loading');
    expect(fixture.componentInstance.states().grade).toBe('loading');
  });

  it('states_whenARequestFails_returnsError', () => {
    progressResource.set(undefined);
    progressResource.setError(new Error('boom'));
    expect(fixture.componentInstance.states().roadmap).toBe('error');
  });

  it('view_whenOtherSourcesFail_keepsTheResolvedLevelAndItsBar', async () => {
    // GIVEN
    const failure = new Error('Source unavailable');
    for (const request of [progressResource, accountResource, gradeResource, attendanceResource]) {
      request.setError(failure);
    }
    getRanking.mockReturnValue(throwError(() => failure));

    // WHEN
    fixture.detectChanges();
    await fixture.whenStable();
    const view = fixture.componentInstance.view();

    // THEN
    expect(view.states).toEqual({
      roadmap: 'error',
      level: 'ready',
      account: 'error',
      grade: 'error',
      attendance: 'error',
      ranking: 'error',
    });
    expect(view.level?.currentXp).toBe(50);
    expect(view.level?.levelXp).toBe(100);
    expect(view.roadmap).toBeNull();
    expect(view.account).toBeNull();
    expect(view.grade).toBeNull();
    expect(view.attendance).toBeNull();
    expect(view.ranking).toBeNull();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.level-xp [role="progressbar"]'),
    ).not.toBeNull();
  });

  it('retry_whenCalled_reloadsEverySection', () => {
    fixture.componentInstance.retry();
    expect(progressResource.reload).toHaveBeenCalledOnce();
    expect(levelResource.reload).toHaveBeenCalledOnce();
    expect(accountResource.reload).toHaveBeenCalledOnce();
    expect(gradeResource.reload).toHaveBeenCalledOnce();
    expect(attendanceResource.reload).toHaveBeenCalledOnce();
  });

  it('ranking_whenCohortIsMissing_readsNoRanking', async () => {
    cohort.set(null);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.componentInstance.states().ranking).toBe('empty');
    expect(getRanking).not.toHaveBeenCalled();
  });

  it('ranking_whenCohortExists_readsTheRanking', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    expect(getRanking).toHaveBeenCalledWith('cohort-1');
  });

  it('view_whenEverySourceIsEmpty_mapsNullSections', async () => {
    progressResource.set(undefined);
    levelResource.set(undefined);
    accountResource.set(undefined);
    gradeResource.set(undefined);
    attendanceResource.set(undefined);
    cohort.set(null);
    fixture.detectChanges();
    await fixture.whenStable();
    const view = fixture.componentInstance.view();
    expect(view.roadmap).toBeNull();
    expect(view.level).toBeNull();
    expect(view.account).toBeNull();
    expect(view.grade).toBeNull();
    expect(view.attendance).toBeNull();
    expect(view.ranking).toBeNull();
  });

  it('xpTimeline_whenRoadmapAnswers_drawsTheSeriesOfTheStudent', () => {
    fixture.detectChanges();

    expect(fixture.componentInstance.xpTimeline()?.status).toBe('AVAILABLE');
    expect(fixture.componentInstance.xpState()).toBe('ready');
    expect(fixture.debugElement.query(By.css('app-cohort-xp-timeline'))).not.toBeNull();
  });

  it('xpTimeline_whenTheStudentHasNoActiveEnrolment_isAnEmptySeriesNotAnError', () => {
    xpResource.set(undefined);
    xpResource.setError(new HttpErrorResponse({ status: 404 }));
    fixture.detectChanges();

    expect(fixture.componentInstance.xpState()).toBe('ready');
    expect(fixture.componentInstance.xpTimeline()?.status).toBe('NO_DATA');
  });

  it('xpForbidden_whenRoadmapRefusesTheSeries_isTrueAndNotAnEmptySeries', () => {
    xpResource.set(undefined);
    xpResource.setError(new HttpErrorResponse({ status: 403 }));
    fixture.detectChanges();

    expect(fixture.componentInstance.xpForbidden()).toBe(true);
    expect(fixture.componentInstance.xpState()).toBe('error');
  });

  describe('weekXp', () => {
    /** Wednesday 2026-10-28 at noon in Buenos Aires: ISO week 2026-W44 (26 oct – 1 nov). */
    const WEDNESDAY_OF_W44 = new Date('2026-10-28T15:00:00Z');

    /** Builds the page again on a fixed day, since the range of weeks is read once on creation. */
    function createOnWednesdayOfW44(points: { period: string; xp: number }[]): void {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(WEDNESDAY_OF_W44);
      xpResource.set({ ...xpTimeline, to: '2026-10-28', points });
      fixture = TestBed.createComponent(StudentProgressPageComponent);
    }

    afterEach(() => {
      vi.useRealTimers();
    });

    it('weekXp_whenTheSeriesReachesTheCurrentWeek_isTheXpOfThatWeek', () => {
      // GIVEN
      createOnWednesdayOfW44([
        { period: '2026-W43', xp: 25 },
        { period: '2026-W44', xp: 40 },
      ]);

      // WHEN
      fixture.detectChanges();

      // THEN: the value reaches the view, which lists it among the facts of the level
      expect(fixture.componentInstance.weekXp()).toBe(40);
      const view = fixture.debugElement.query(By.css('app-student-progress-view'));
      expect((view.componentInstance as { weekXp: () => number | null }).weekXp()).toBe(40);
      const facts = (fixture.nativeElement as HTMLElement).querySelector('.game-part dl.facts');
      expect(facts?.textContent).toContain('XP esta semana');
      expect(facts?.textContent).toContain('40');
    });

    it('weekXp_whenTheCurrentWeekHasNoXp_isZero', () => {
      // GIVEN
      createOnWednesdayOfW44([
        { period: '2026-W43', xp: 25 },
        { period: '2026-W44', xp: 0 },
      ]);

      // THEN
      expect(fixture.componentInstance.weekXp()).toBe(0);
    });

    it('weekXp_whenTheSeriesEndsBeforeToday_isNull', () => {
      // GIVEN: the last week Roadmap sent is the previous one
      createOnWednesdayOfW44([
        { period: '2026-W42', xp: 10 },
        { period: '2026-W43', xp: 25 },
      ]);

      // WHEN
      fixture.detectChanges();

      // THEN: last week's XP is never shown as this week's
      expect(fixture.componentInstance.weekXp()).toBeNull();
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('XP esta semana');
    });

    it('weekXp_whenTheSeriesHasNoPoints_isNull', () => {
      // GIVEN
      createOnWednesdayOfW44([]);

      // THEN
      expect(fixture.componentInstance.weekXp()).toBeNull();
    });

    it('weekXp_whenRoadmapHasNoData_isNull', () => {
      // GIVEN
      createOnWednesdayOfW44([{ period: '2026-W44', xp: 40 }]);
      xpResource.set({ ...xpTimeline, status: 'NO_DATA', points: [] });

      // THEN
      expect(fixture.componentInstance.xpTimeline()?.status).toBe('NO_DATA');
      expect(fixture.componentInstance.weekXp()).toBeNull();
    });

    it('weekXp_whenTheStudentHasNoActiveEnrolment_isNull', () => {
      // GIVEN: Roadmap answers 404, which the page turns into a NO_DATA series
      createOnWednesdayOfW44([{ period: '2026-W44', xp: 40 }]);
      xpResource.setError(new HttpErrorResponse({ status: 404 }));

      // THEN
      expect(fixture.componentInstance.xpTimeline()?.status).toBe('NO_DATA');
      expect(fixture.componentInstance.weekXp()).toBeNull();
    });

    it('weekXp_whenTheSeriesIsStillLoading_isNull', () => {
      // GIVEN
      createOnWednesdayOfW44([]);
      xpResource.set(undefined);
      xpResource.setLoading(true);

      // THEN
      expect(fixture.componentInstance.xpTimeline()).toBeUndefined();
      expect(fixture.componentInstance.weekXp()).toBeNull();
    });

    it('onXpFilterChange_updatesFilterRangeAndEmitsNewQuery', () => {
      // GIVEN
      createOnWednesdayOfW44([{ period: '2026-W44', xp: 40 }]);

      // WHEN
      fixture.componentInstance.onXpFilterChange({ unit: 'month', target: '3' });
      fixture.detectChanges();

      // THEN: page updates its dynamic range and remains in valid state
      expect(fixture.componentInstance.xpState()).toBe('ready');
      expect(fixture.componentInstance.xpTimeline()?.status).toBe('AVAILABLE');
    });
  });

  describe('safeGrade', () => {
    const gradedChallenge = {
      challengeId: 'c-1',
      title: 'Quiz',
      contentType: 'THEORETICAL',
      mandatory: true,
      weight: 1,
      approvalThreshold: 60,
      bestScore: 80,
      countedScore: 80,
      countedAttemptId: 'attempt-1',
      verdict: 'PASSED',
      status: 'COMPLETED',
      attemptsUsed: 1,
      attemptsLeft: 1,
      pendingCorrection: false,
      attempts: [],
    } as CourseGradeBreakdown['challenges'][number];

    it('safeGrade_whenTheLifeOutcomeIsNotConfirmed_withholdsTheScoreAndTheFinalGrade', async () => {
      gradeResource.set({ ...grade, challenges: [gradedChallenge] });
      resolveLifeOutcome.mockReturnValue(of({ kind: 'pending', attemptId: 'attempt-1' }));
      fixture.detectChanges();
      await fixture.whenStable();

      const safe = fixture.componentInstance.safeGrade();
      expect(safe?.finalScore).toBeNull();
      expect(safe?.challenges[0].countedScore).toBeNull();
      expect(safe?.challenges[0].verdict).toBeNull();
      expect(safe?.challenges[0].pendingCorrection).toBe(true);
    });

    it('safeGrade_whenTheLifeOutcomeIsConfirmed_keepsTheScore', async () => {
      gradeResource.set({ ...grade, challenges: [gradedChallenge] });
      fixture.detectChanges();
      await fixture.whenStable();

      const safe = fixture.componentInstance.safeGrade();
      expect(resolveLifeOutcome).toHaveBeenCalledWith('attempt-1', { retryDelaysMs: [] });
      expect(safe?.finalScore).toBe(75);
      expect(safe?.challenges[0].countedScore).toBe(80);
    });

    it('safeGrade_whileTheConfirmationIsLoading_withholdsTheScore', () => {
      gradeResource.set({ ...grade, challenges: [gradedChallenge] });
      resolveLifeOutcome.mockReturnValue(NEVER);

      const safe = fixture.componentInstance.safeGrade();
      expect(safe?.finalScore).toBeNull();
      expect(safe?.challenges[0].countedScore).toBeNull();
    });
  });

  it('template_projectsTheOwnXpTimelineOpenInsideTheActivitySection', async () => {
    // WHEN
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    // THEN
    const root = fixture.nativeElement as HTMLElement;
    const timeline = root.querySelector(
      'app-student-progress-view .activity app-cohort-xp-timeline',
    );
    expect(timeline).not.toBeNull();
    expect(timeline?.textContent).toContain('Tu XP por semana');
    // With the filters on, the timeline draws its own bar chart (and a table), not the generic chart.
    expect(timeline?.querySelector('.xp-figma-chart')).not.toBeNull();
  });
});
