import { HttpErrorResponse } from '@angular/common/http';
import { ApplicationRef, WritableSignal, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';

import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import { TeacherPanelService } from '../../../admin/slices/16-teacher-panel/data-access/teacher-panel.service';
import { StudentProgressService } from '../../../dashboard/data-access/student-progress.service';
import { RankingDataPort } from '../../../ranking/data-access/ranking-data.port';

import { AttendanceService } from '../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortDashboardStudentService } from '../../data-access/cohort-dashboard-student.service';
import { CohortGradesService } from '../../data-access/cohort-grades.service';
import { CohortRosterService } from '../../data-access/cohort-roster.service';
import { StaffStudentProgressPageComponent } from './staff-student-progress-page.component';

/** The part of a resource the page reads, with signals a spec can drive. */
interface FakeResource<T> {
  value: (() => T | undefined) & { set: (next: T | undefined) => void };
  isLoading: WritableSignal<boolean>;
  error: WritableSignal<unknown>;
  hasValue: () => boolean;
  reload: ReturnType<typeof vi.fn>;
}

/**
 * Behaves like an Angular 22 resource: in error it has no value and reading `value()` throws, so a
 * page that forgets to guard the read fails here as it would in the browser.
 */
function fakeResource<T>(initial?: T): FakeResource<T> {
  const raw = signal<T | undefined>(initial);
  const error = signal<unknown>(undefined);
  const value = Object.assign(
    (): T | undefined => {
      if (error() !== undefined) {
        throw new Error('ResourceValueError: the resource is in error state');
      }
      return raw();
    },
    { set: (next: T | undefined): void => raw.set(next) },
  );
  return {
    value,
    isLoading: signal(false),
    error,
    hasValue: () => error() === undefined && raw() !== undefined,
    reload: vi.fn(),
  };
}

const group = (id: string, name: string): object => ({
  id,
  courseCohortId: 'cohort-1',
  name,
});

const participant = (groups: object[]): object => ({
  id: 'membership-1',
  userId: 'u1',
  fullName: 'Ana Lopez',
  email: 'usuario14@example.com',
  role: 'STUDENT',
  status: 'ACTIVE',
  groups,
});

const staffRanking = {
  role: 'TEACHER',
  rows: [
    {
      studentId: 'u1',
      position: 3,
      percentile: 80,
      zone: 'none',
      xpTotal: 250,
      nodeLevel: 4,
    },
  ],
  cutoffs: null,
  totalEnrolled: 30,
};

const attendanceHistory = {
  classes: [],
  summary: { classesGiven: 10, averageAttendancePercent: 80, flaggedCount: 0 },
  students: [
    { studentId: 'u1', statusByClass: {}, absences: 2, attendancePercent: 80, flagged: false },
  ],
};

const attendanceStatuses = [
  {
    id: 's-present',
    code: 'PRESENT',
    name: 'Presente',
    letter: 'P',
    color: 'GREEN',
    value: 1,
    systemDefined: true,
    active: true,
    sortOrder: 1,
  },
  {
    id: 's-absent',
    code: 'ABSENT',
    name: 'Ausente',
    letter: 'A',
    color: 'RED',
    value: 0,
    systemDefined: true,
    active: true,
    sortOrder: 2,
  },
];

const attendanceClasses = [
  {
    id: 'c1',
    courseCohortId: 'cohort-1',
    classDate: '2026-10-01',
    label: 'Teoría',
    method: 'MANUAL',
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
];

const panel = {
  courseId: 'cohort-1',
  students: [
    {
      courseId: 'cohort-1',
      studentId: 'u1',
      lastActivityAt: null,
      attempts: 1,
      passed: 0,
      failed: 1,
      livesExhausted: 0,
      riskLevel: 'RED',
      riskFactors: 'LIVES_EXHAUSTED',
      riskComputedAt: null,
      previousRiskLevel: 'GREEN',
    },
  ],
  riskDistribution: {},
  courseApprovalRate: null,
  freshness: null,
};

const url = (query = ''): string => `/courses/cohort-1/students/u1/progress${query}`;

const xpTimeline = {
  generatedAt: '2026-10-30T10:00:00Z',
  granularity: 'week' as const,
  from: '2026-08-10',
  to: '2026-10-30',
  status: 'AVAILABLE' as const,
  points: [{ period: '2026-W43', xp: 40 }],
};

describe('StaffStudentProgressPageComponent', () => {
  let progress: FakeResource<unknown>;
  let level: FakeResource<unknown>;
  let account: FakeResource<unknown>;
  let grade: FakeResource<unknown>;
  let attendance: FakeResource<unknown>;
  let attendanceSettings: FakeResource<unknown>;
  let studentInRoster: FakeResource<unknown>;
  let panelResource: FakeResource<unknown>;
  let xpResource: FakeResource<unknown>;

  let progressRef: () => unknown;
  let levelRef: () => unknown;
  let accountRef: () => unknown;
  let gradeRef: () => unknown;
  let rosterRef: () => unknown;

  let canReviewEvidence: boolean;

  let harness: RouterTestingHarness;

  const open = async (
    query = '',
    roster: object | null = participant([]),
  ): Promise<StaffStudentProgressPageComponent> => {
    studentInRoster.value.set(roster);
    const page = await harness.navigateByUrl(url(query), StaffStudentProgressPageComponent);
    harness.detectChanges();
    return page;
  };

  const text = (): string => harness.routeNativeElement!.textContent ?? '';

  beforeEach(async () => {
    progress = fakeResource<unknown>();
    level = fakeResource<unknown>();
    account = fakeResource<unknown>();
    grade = fakeResource<unknown>();
    canReviewEvidence = true;
    attendance = fakeResource<unknown>(attendanceHistory);
    attendanceSettings = fakeResource<unknown>({ statuses: attendanceStatuses });
    studentInRoster = fakeResource<unknown>();
    panelResource = fakeResource<unknown>(panel);
    xpResource = fakeResource<unknown>(xpTimeline);

    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'courses/:cohortId/students/:studentId/progress',
            component: StaffStudentProgressPageComponent,
          },
        ]),
        provideFakeI18n(),
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal({ id: 'cohort-1', courseBaseName: 'Programación IV' }) },
        },
        {
          provide: StudentProgressService,
          useValue: {
            progressResource: vi.fn((ref: () => unknown) => {
              progressRef = ref;
              return progress;
            }),
            studentLevelResource: vi.fn((ref: () => unknown) => {
              levelRef = ref;
              return level;
            }),
          },
        },
        {
          provide: AccountingApiService,
          useValue: {
            studentAccountResource: vi.fn((ref: () => unknown) => {
              accountRef = ref;
              return account;
            }),
          },
        },
        {
          provide: CohortGradesService,
          useValue: {
            studentBreakdown: vi.fn((ref: () => unknown) => {
              gradeRef = ref;
              return grade;
            }),
          },
        },
        { provide: PermissionsService, useValue: { can: vi.fn(() => canReviewEvidence) } },
        {
          provide: AttendanceService,
          useValue: {
            history: vi.fn(() => attendance),
            settings: vi.fn(() => attendanceSettings),
          },
        },
        { provide: RankingDataPort, useValue: { getRanking: vi.fn(() => of(staffRanking)) } },
        {
          provide: CohortRosterService,
          useValue: {
            participantResource: vi.fn((ref: () => unknown) => {
              rosterRef = ref;
              return studentInRoster;
            }),
          },
        },
        {
          provide: CohortDashboardStudentService,
          useValue: { xpTimelineResource: () => xpResource },
        },
        { provide: TeacherPanelService, useValue: { panelResource: vi.fn(() => panelResource) } },
      ],
    });
    harness = await RouterTestingHarness.create();
  });

  it('asks every explicit-student read for the student of the route, not for the signed-in user', async () => {
    await open();

    expect(rosterRef()).toEqual({ cohortId: 'cohort-1', userId: 'u1' });
    expect(levelRef()).toEqual({ courseId: 'cohort-1', studentId: 'u1' });
    expect(accountRef()).toEqual({ courseId: 'cohort-1', studentId: 'u1' });
    expect(gradeRef()).toEqual({ cohortId: 'cohort-1', studentId: 'u1' });
    expect(progressRef()).toEqual({ courseId: 'cohort-1', studentId: 'u1' });
  });

  it('names the student in the title and offers none of the student-only links', async () => {
    await open();
    const root = harness.routeNativeElement!;

    expect(text()).toContain('dashboard.studentProgress.staff.titleNamed');
    expect(text()).toContain('Programación IV');
    // The title comes from <app-page>; the shared view must not draw a second one.
    expect(root.querySelector('#student-progress-heading')).toBeNull();
    expect(root.querySelector('a[href*="my-attempts"]')).toBeNull();
    expect(root.querySelector('a[href*="my-attendance"]')).toBeNull();
  });

  it('picks the student out of the cohort-wide reads: attendance, ranking and risk', async () => {
    const page = await open();
    await TestBed.inject(ApplicationRef).whenStable();

    expect(page.view().attendance).toMatchObject({ classesGiven: 10, absences: 2, percent: 80 });
    expect(page.view().ranking).toMatchObject({ position: 3, totalEnrolled: 30, xpTotal: 250 });
    expect(page.view().risk).toMatchObject({ level: 'RED', trend: 'WORSENED' });
    expect(page.view().riskState).toBe('ready');
  });

  it('says there is no risk when the panel has no row for the student', async () => {
    panelResource.value.set({ ...panel, students: [] });
    const page = await open();

    expect(page.view().risk).toBeNull();
    expect(page.view().riskState).toBe('empty');
  });

  it('keeps a failed section on its own: the risk fails while the rest still has data', async () => {
    panelResource.value.set(undefined);
    panelResource.error.set(new Error('503'));
    const page = await open();

    expect(page.view().riskState).toBe('error');
    expect(page.view().states.attendance).toBe('ready');
  });

  it('survives every source failing, as a staff member without permission would see', async () => {
    for (const resource of [
      studentInRoster,
      progress,
      level,
      account,
      grade,
      attendance,
      attendanceSettings,
      panelResource,
      xpResource,
    ]) {
      resource.value.set(undefined);
      resource.error.set(new HttpErrorResponse({ status: 403 }));
    }
    const page = await open('', null);

    expect(() => page.view()).not.toThrow();
    // A 403 is not a failure: every refused section says the reader may not see it.
    expect(page.view().states).toMatchObject({
      roadmap: 'forbidden',
      level: 'forbidden',
      account: 'forbidden',
      grade: 'forbidden',
      attendance: 'forbidden',
    });
    expect(page.view().riskState).toBe('forbidden');
    expect(page.view().attendanceClassesState).toBe('forbidden');
    expect(page.studentName()).toBe('');
    expect(page.groups()).toEqual([]);
  });

  describe('a student who is not in the course', () => {
    it('says so, draws no section and reads nothing', async () => {
      await open('', null);

      expect(text()).toContain('dashboard.studentProgress.staff.notInCourse.title');
      expect(harness.routeNativeElement!.querySelector('app-student-progress-view')).toBeNull();
      expect(progressRef()).toBeUndefined();
      expect(levelRef()).toBeUndefined();
      expect(accountRef()).toBeUndefined();
      expect(gradeRef()).toBeUndefined();
    });

    it('does not say it while the roster is still loading', async () => {
      studentInRoster.isLoading.set(true);
      await open('', null);

      expect(text()).not.toContain('dashboard.studentProgress.staff.notInCourse.title');
      expect(levelRef()).toEqual({ courseId: 'cohort-1', studentId: 'u1' });
    });

    it('warns that the student could not be read, with a retry, instead of saying nothing', async () => {
      studentInRoster.value.set(undefined);
      studentInRoster.error.set(new Error('503'));
      await open('', null);

      expect(text()).toContain('dashboard.studentProgress.staff.rosterError.title');
      const retry = harness.routeNativeElement?.querySelector<HTMLButtonElement>(
        'generic-callout[tone="danger"] button',
      );
      expect(retry).not.toBeNull();
      retry!.click();
      expect(studentInRoster.reload).toHaveBeenCalled();
    });

    it('does not warn about the roster when it was read', async () => {
      await open('', participant([]));

      expect(text()).not.toContain('dashboard.studentProgress.staff.rosterError.title');
    });

    it('does not say it when the roster could not be read', async () => {
      studentInRoster.value.set(undefined);
      studentInRoster.error.set(new Error('503'));
      await open('', null);

      expect(text()).not.toContain('dashboard.studentProgress.staff.notInCourse.title');
      expect(levelRef()).toEqual({ courseId: 'cohort-1', studentId: 'u1' });
    });
  });

  it('offers the help of the screen in the header, beside the title and not inside it', async () => {
    await open();
    const hint = harness.routeNativeElement!.querySelector('app-help-hint');

    expect(hint?.querySelector('button[aria-haspopup="dialog"]')).not.toBeNull();
    expect(hint?.closest('.actions')).not.toBeNull();
    expect(hint?.closest('generic-title, h1')).toBeNull();
  });

  describe('back link', () => {
    const href = (): string | null =>
      harness.routeNativeElement!.querySelector('app-back-link a')?.getAttribute('href') ?? null;

    it('goes back to the participants of the course by default', async () => {
      await open();

      expect(href()).toBe('/courses/cohort-1/participants');
    });

    it('goes back to the screen that linked here', async () => {
      await open('?returnTo=/admin/reports/teacher/cohort-1');

      expect(href()).toBe('/admin/reports/teacher/cohort-1');
    });

    it.each(['https://evil.example/phish', '//evil.example', 'javascript:alert(1)'])(
      'ignores a return address that could leave the app: %s',
      async returnTo => {
        await open(`?returnTo=${encodeURIComponent(returnTo)}`);

        expect(href()).toBe('/courses/cohort-1/participants');
      },
    );
  });

  describe('groups', () => {
    const select = (): Element | null =>
      harness.routeNativeElement!.querySelector('generic-select');

    it('sends no group for a student with none or with one', async () => {
      await open('', participant([]));
      expect(progressRef()).toEqual({ courseId: 'cohort-1', studentId: 'u1' });
      expect(select()).toBeNull();

      await open('', participant([group('g1', 'A')]));
      expect(progressRef()).toEqual({ courseId: 'cohort-1', studentId: 'u1' });
      expect(select()).toBeNull();
    });

    it('holds the progress read and asks for a group when the student has several', async () => {
      const page = await open('', participant([group('g1', 'A'), group('g2', 'B')]));

      expect(page.needsGroup()).toBe(true);
      expect(progressRef()).toBeUndefined();
      expect(select()).not.toBeNull();
      expect(text()).toContain('dashboard.studentProgress.staff.group.title');
      expect(text()).toContain('dashboard.studentProgress.staff.group.waiting');
      expect(text()).not.toContain('dashboard.studentProgress.roadmap.empty');
      // Nothing else waits for the group.
      expect(levelRef()).toEqual({ courseId: 'cohort-1', studentId: 'u1' });
    });

    it('reads the progress of the group that was picked', async () => {
      const page = await open('?group=g2', participant([group('g1', 'A'), group('g2', 'B')]));

      expect(page.needsGroup()).toBe(false);
      expect(progressRef()).toEqual({ courseId: 'cohort-1', studentId: 'u1', groupId: 'g2' });
    });

    it('does not trust a group that is not one of the student', async () => {
      const page = await open('?group=other', participant([group('g1', 'A'), group('g2', 'B')]));

      expect(page.needsGroup()).toBe(true);
      expect(progressRef()).toBeUndefined();
    });

    it('waits for the groups to load before it reads the progress', async () => {
      studentInRoster.isLoading.set(true);
      await open('', null);
      studentInRoster.value.set(undefined);

      expect(progressRef()).toBeUndefined();

      studentInRoster.isLoading.set(false);
      expect(progressRef()).toEqual({ courseId: 'cohort-1', studentId: 'u1' });
    });

    it('keeps the pick in the url, next to the rest of the query', async () => {
      const page = await open(
        '?returnTo=/admin/reports/teacher/cohort-1',
        participant([group('g1', 'A'), group('g2', 'B')]),
      );

      page.chooseGroup('g1');
      await harness.fixture.whenStable();

      const router = TestBed.inject(Router);
      expect(router.url).toContain('group=g1');
      expect(router.url).toContain('returnTo=');
    });

    it('drops the pick from the url when it is cleared', async () => {
      const page = await open('?group=g2', participant([group('g1', 'A'), group('g2', 'B')]));

      page.chooseGroup('');
      await harness.fixture.whenStable();

      expect(TestBed.inject(Router).url).not.toContain('group=');
    });
  });

  describe('practical deliveries', () => {
    const practicalBreakdown = {
      studentId: 'u1',
      finalScore: 75,
      status: 'APPROVED',
      rule: 'AVERAGE_MANDATORY',
      approvalThreshold: 60,
      calculatedAt: null,
      challenges: [
        {
          challengeId: 'p1',
          title: 'Proyecto integrador',
          contentType: 'PRACTICAL',
          mandatory: true,
          weight: 1,
          approvalThreshold: 60,
          bestScore: 80,
          countedScore: 80,
          countedAttemptId: 'a2',
          verdict: 'PASSED',
          status: 'COMPLETED',
          attemptsUsed: 2,
          attemptsLeft: 1,
          pendingCorrection: false,
          attempts: [
            { attemptId: 'a1', attemptNumber: 1, status: 'COMPLETED', score: 40 },
            { attemptId: 'a2', attemptNumber: 2, status: 'COMPLETED', score: 80 },
          ],
        },
        {
          challengeId: 't1',
          title: 'Cuestionario',
          contentType: 'THEORETICAL',
          mandatory: false,
          attempts: [{ attemptId: 'a3', attemptNumber: 1, status: 'COMPLETED', score: 90 }],
        },
      ],
    };

    const entryLinks = (): number =>
      harness.routeNativeElement!.querySelectorAll('app-evidence-entry-link').length;

    it('lists the practical attempts of the same breakdown the grade uses', async () => {
      grade.value.set(practicalBreakdown);
      const page = await open();

      expect(page.view().states.grade).toBe('ready');
      expect(page.view().practicalAttempts?.map(item => item.challengeId)).toEqual(['p1']);
      expect(page.view().practicalAttempts?.[0].attempts.map(item => item.attemptId)).toEqual([
        'a2',
        'a1',
      ]);
    });

    it('shows the section in the page, with practical challenges only', async () => {
      grade.value.set(practicalBreakdown);
      await open();
      const section =
        harness.routeNativeElement!.querySelector('app-student-staff-practical')?.textContent ?? '';

      expect(section).toContain('dashboard.studentProgress.staff.practical.title');
      expect(section).toContain('Proyecto integrador');
      // The grade card lists every challenge, but the deliveries are practical ones only.
      expect(section).not.toContain('Cuestionario');
    });

    it('gives the professor a way into the delivery of every attempt', async () => {
      grade.value.set(practicalBreakdown);
      const page = await open();

      expect(page.canReviewEvidence()).toBe(true);
      expect(entryLinks()).toBe(2);
    });

    it('lists the attempts but gives no way in to someone who is not the professor', async () => {
      canReviewEvidence = false;
      grade.value.set(practicalBreakdown);
      const page = await open();

      expect(page.canReviewEvidence()).toBe(false);
      expect(entryLinks()).toBe(0);
      expect(text()).toContain('dashboard.studentProgress.staff.practical.noAccess');
      expect(text()).toContain('Proyecto integrador');
    });

    it('is empty, not an empty list, while there is no breakdown', async () => {
      const page = await open();

      expect(page.view().practicalAttempts).toBeNull();
      expect(page.view().states.grade).toBe('empty');
    });

    it('fails with the grade, since the attempts come from it', async () => {
      grade.error.set(new Error('503'));
      const page = await open();

      expect(page.view().states.grade).toBe('error');
    });
  });

  describe('attendance by class', () => {
    const withClasses = (): void => {
      attendance.value.set({
        ...attendanceHistory,
        classes: attendanceClasses,
        students: [
          {
            studentId: 'u1',
            statusByClass: { c1: 's-present' },
            absences: 1,
            attendancePercent: 50,
            flagged: false,
          },
        ],
      });
    };

    it('joins the history and the statuses of the cohort into the mark of every class', async () => {
      withClasses();
      const page = await open();

      expect(page.view().attendanceClassesState).toBe('ready');
      expect(page.view().attendanceClasses?.map(item => [item.classId, item.base.name])).toEqual([
        ['c2', 'Ausente'],
        ['c1', 'Presente'],
      ]);
    });

    it('shows the section in the page', async () => {
      withClasses();
      await open();

      expect(text()).toContain('dashboard.studentProgress.staff.attendanceClasses.title');
    });

    it('is loading while either read is loading', async () => {
      withClasses();
      attendanceSettings.isLoading.set(true);
      attendanceSettings.value.set(undefined);
      const page = await open();

      expect(page.view().attendanceClassesState).toBe('loading');
    });

    it('fails when the statuses cannot be read, while the rest of the attendance stays', async () => {
      withClasses();
      attendanceSettings.value.set(undefined);
      attendanceSettings.error.set(new Error('403'));
      const page = await open();

      expect(page.view().attendanceClassesState).toBe('error');
      expect(page.view().attendanceClasses).toBeNull();
      // The summary card only needs the history, so it keeps its data.
      expect(page.view().states.attendance).toBe('ready');
      expect(page.view().attendance).toMatchObject({ absences: 1, percent: 50 });
    });

    it('is empty, not a list of absences, when the student is not in the history', async () => {
      withClasses();
      attendance.value.set({ ...attendanceHistory, classes: attendanceClasses, students: [] });
      const page = await open();

      expect(page.view().attendanceClassesState).toBe('empty');
      expect(page.view().attendanceClasses).toBeNull();
    });
  });

  it('reloads every section when one asks for a retry', async () => {
    const page = await open();

    page.retry();

    for (const resource of [
      studentInRoster,
      progress,
      level,
      account,
      grade,
      attendance,
      attendanceSettings,
      panelResource,
    ]) {
      expect(resource.reload).toHaveBeenCalledTimes(1);
    }
  });

  it('draws the weekly XP of the student of the route', async () => {
    const page = await open();

    expect(page.xpTimeline()?.status).toBe('AVAILABLE');
    expect(harness.routeNativeElement!.querySelector('app-cohort-xp-timeline')).not.toBeNull();
  });

  it('shows an empty series, not an error, when Roadmap refuses a student without enrolment', async () => {
    xpResource.value.set(undefined);
    xpResource.error.set(new HttpErrorResponse({ status: 404 }));
    const page = await open();

    expect(page.xpState()).toBe('ready');
    expect(page.xpTimeline()?.status).toBe('NO_DATA');
  });

  it('tells the staff the series is forbidden instead of offering a retry', async () => {
    xpResource.value.set(undefined);
    xpResource.error.set(new HttpErrorResponse({ status: 403 }));
    const page = await open();

    expect(page.xpForbidden()).toBe(true);
    expect(page.xpState()).toBe('error');
  });
});
