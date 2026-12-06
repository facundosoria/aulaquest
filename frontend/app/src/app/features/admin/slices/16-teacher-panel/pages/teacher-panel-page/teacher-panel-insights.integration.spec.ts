import { signal } from '@angular/core';
import { HttpInterceptorFn, provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { meWithRole } from '../../../../../../testing/me-with-role.testing';

import {
  ReportRunRequest,
  ReportRunResponse,
  StudentActivitySummary,
} from '../../../../data-access/reports.models';
import { BackofficeStatusService } from '../../../07-admin-dashboard-shell/data-access/backoffice-status.service';
import { KpiDashboardService } from '../../../15-kpi-dashboard/data-access/kpi-dashboard.service';
import { TeacherPanel } from '../../data-access/teacher-panel.models';
import { TeacherPanelCourseInsightsComponent } from '../course-insights/course-insights.component';
import { TeacherPanelPageComponent } from './teacher-panel-page.component';

/** The panel of any course; the id is the part between the two fixed ones. */
const PANEL_URL = /^\/api\/backoffice\/reports\/courses\/([^/]+)\/teacher$/;
const RUN_URL = '/api/backoffice/reports/run';
const PROFILE_URL = '/api/users/profile/';
const MY_COURSES_URL = '/api/course/course-cohorts/me';
/** One cohort of T02 read by its id, to name the course: optional, nobody answers it here. */
const COHORT_URL = '/api/course/course-cohorts/';
/** Title of one challenge from T03: optional, nobody answers it here. */
const PREVIEW_URL = '/api/engine-challenge/challenges/';

/** "Now" in every test, so the days without activity never depend on the day the suite runs. */
const NOW = new Date(2026, 10, 10, 12, 0, 0);

/** An instant the given number of days before `NOW`. */
const daysAgo = (days: number): string => new Date(NOW.getTime() - days * 86_400_000).toISOString();

const student = (overrides: Partial<StudentActivitySummary>): StudentActivitySummary => ({
  courseId: 'CURS-1',
  studentId: 'student-0',
  lastActivityAt: daysAgo(1),
  attempts: 10,
  passed: 6,
  failed: 4,
  livesExhausted: 0,
  riskLevel: 'GREEN',
  riskFactors: null,
  riskComputedAt: daysAgo(1),
  previousRiskLevel: null,
  ...overrides,
});

const panel = (overrides: Partial<TeacherPanel> = {}): TeacherPanel => ({
  courseId: 'CURS-1',
  students: [
    student({ studentId: 'green-01' }),
    student({
      studentId: 'red-0001',
      riskLevel: 'RED',
      previousRiskLevel: 'YELLOW',
      lastActivityAt: daysAgo(20),
      riskFactors: 'INACTIVITY_GT_10_DAYS',
    }),
    student({
      studentId: 'yellow01',
      riskLevel: 'YELLOW',
      livesExhausted: 2,
      riskFactors: 'LIVES_EXHAUSTED',
    }),
  ],
  riskDistribution: { RED: 1, YELLOW: 1, GREEN: 1 },
  courseApprovalRate: 60,
  freshness: null,
  ...overrides,
});

/**
 * Twelve students who need attention in a table of two pages. The table lists the eleven at medium
 * risk first, so the one at low risk is on its second page; with three reasons that student is the
 * most urgent of the attention block.
 */
const twelveNeedingAttention = (): TeacherPanel =>
  panel({
    students: [
      ...Array.from({ length: 11 }, (_, index) =>
        student({
          studentId: `yellow-${`${index}`.padStart(2, '0')}`,
          riskLevel: 'YELLOW',
          lastActivityAt: daysAgo(6),
        }),
      ),
      student({
        studentId: 'late-top',
        riskLevel: 'GREEN',
        lastActivityAt: daysAgo(9),
        currentLives: 0,
        riskFactors: 'FAILURE_RATE_GT_60',
      }),
    ],
    riskDistribution: { YELLOW: 11, GREEN: 1 },
  });

const NAMES: Readonly<Record<string, [string, string]>> = {
  'green-01': ['Gabriela', 'Verde'],
  'red-0001': ['Rosa', 'Rojo'],
  yellow01: ['Yago', 'Amarillo'],
  'late-top': ['Lara', 'Tardía'],
};

const run = (rows: ReportRunResponse['rows']): ReportRunResponse => ({
  metrics: [],
  groupBy: [],
  rows,
  unavailableMetrics: [],
  page: 0,
  size: 100,
  totalElements: rows.length,
  freshness: null,
});

/** What the report engine answers in a test: a status for every run, or data. */
type EnginePolicy = number | 'data';

/** What the panel endpoint answers in a test: the panel, or a status. */
type PanelPolicy = TeacherPanel | number;

/**
 * Rounds of requests a page may take to settle. Each round answers what the page asked for; a page
 * that keeps asking after this many is stuck, and the test fails instead of hanging.
 */
const MAX_ROUNDS = 30;

describe('TeacherPanelPageComponent · attention block and course insights', () => {
  let fixture: ComponentFixture<TeacherPanelPageComponent>;
  let http: HttpTestingController;
  /** Every run the page sent to the report engine, in order. */
  let runs: TestRequest[];
  /** Ids of the accounts the page asked users-service for, in order. */
  let lookedUp: string[];
  /** Requests no test expects: `settle` answers them so the page settles, and `afterEach` fails. */
  let unexpected: string[];
  /** How many requests the page sent so far, counted as they leave (`countRequests`). */
  let sent: number;
  /** Wakes up a test waiting for the next request; set only while one waits. */
  let onRequest: (() => void) | undefined;

  /**
   * Counts every request when the page sends it, so a test waits for that event instead of
   * polling the testing backend with timers.
   */
  const countRequests: HttpInterceptorFn = (request, next) => {
    sent += 1;
    onRequest?.();
    return next(request);
  };

  /** Resolves once the page has sent more requests than `count`. */
  const requestAfter = (count: number): Promise<void> =>
    sent > count
      ? Promise.resolve()
      : new Promise(resolve => {
          onRequest = (): void => {
            onRequest = undefined;
            resolve();
          };
        });

  beforeEach(async () => {
    // The clock is fixed and the refresh timers never fire; requests and rendering stay real.
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(NOW);
    runs = [];
    lookedUp = [];
    unexpected = [];
    sent = 0;
    onRequest = undefined;
    await TestBed.configureTestingModule({
      imports: [TeacherPanelPageComponent],
      providers: [
        provideHttpClient(withInterceptors([countRequests])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        // Provided by the admin shell in the app; a standalone mount has to stub them.
        { provide: BackofficeStatusService, useValue: { alerts: signal([]) } },
        { provide: KpiDashboardService, useValue: { courseKpis: signal([]) } },
      ],
    }).compileComponents();
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TeacherPanelPageComponent);
    // The scenarios below are built around ten rows per page; the default (twenty) has its own test.
    fixture.componentInstance.pageSize.set(10);
  });

  afterEach(() => {
    try {
      // Nothing left open, and nothing answered that no test knows about.
      http.verify();
      expect(unexpected).toEqual([]);
    } finally {
      // Also when the checks fail: the next spec must not inherit the fixed clock.
      vi.useRealTimers();
    }
  });

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const page = (): TeacherPanelPageComponent => fixture.componentInstance;
  const squash = (value: string | null | undefined): string => (value ?? '').replace(/\s+/g, ' ');
  const insights = (): Element | null =>
    element().querySelector('app-teacher-panel-course-insights');
  const insightsText = (): string => squash(insights()?.textContent);
  const attentionText = (): string =>
    squash(element().querySelector('app-teacher-panel-attention-list')?.textContent);
  const liveStatus = (): string =>
    squash(element().querySelector('p.tpi-sr-only[aria-live="polite"]')?.textContent).trim();
  const listedStudents = (): string[] =>
    page()
      .rows()
      .map(row => row.studentId);
  /** Rows of the student table as drawn: the table that is not one of the insight blocks. */
  const studentTableRows = (): string[] => {
    const table = Array.from(element().querySelectorAll('generic-table')).find(
      candidate => !candidate.closest('app-teacher-panel-course-insights'),
    );
    return Array.from(table?.querySelectorAll('tbody tr') ?? []).map(row =>
      squash(row.textContent),
    );
  };
  const buttonWith = (label: string): HTMLButtonElement | undefined =>
    Array.from(element().querySelectorAll('button')).find(button =>
      squash(button.textContent).includes(label),
    );

  function answerRun(request: TestRequest, engine: EnginePolicy): void {
    runs.push(request);
    if (engine !== 'data') {
      request.flush({ message: 'engine said no' }, { status: engine, statusText: 'x' });
      return;
    }
    const body = request.request.body as ReportRunRequest;
    request.flush(
      body.config?.groupBy.includes('CHALLENGE')
        ? run([
            {
              dimensions: { CHALLENGE: 'ch-1' },
              values: {
                FAILURE_RATE: 70,
                APPROVAL_RATE: 30,
                AVG_RESOLUTION_TIME: 90,
                ACTIVE_STUDENTS: 9,
              },
            },
          ])
        : run([]),
    );
  }

  function answerProfile(request: TestRequest): void {
    const id = request.request.url.slice(PROFILE_URL.length);
    lookedUp.push(id);
    const [firstNames, lastNames] = NAMES[id] ?? ['Alumno', id];
    request.flush({
      id,
      firstNames,
      lastNames,
      email: `${id}@alumnos.frc.utn.edu.ar`,
      role: 'STUDENT',
      accountStatus: 'ACTIVE',
      legajo: `L-${id}`,
    });
  }

  /** Answers one open request by what it asks for; one nobody knows is written down. */
  function answerOne(request: TestRequest, body: PanelPolicy, engine: EnginePolicy): void {
    const url = request.request.url;
    const notFound = (): void =>
      request.flush({ message: 'not found' }, { status: 404, statusText: 'x' });
    if (PANEL_URL.test(url)) {
      if (typeof body === 'number') {
        request.flush({ message: 'panel said no' }, { status: body, statusText: 'x' });
      } else {
        request.flush(body);
      }
    } else if (url === RUN_URL) {
      answerRun(request, engine);
    } else if (url.startsWith(MY_COURSES_URL)) {
      request.flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 1 });
    } else if (url.startsWith(PROFILE_URL)) {
      answerProfile(request);
    } else if (url.startsWith(COHORT_URL) || url.startsWith(PREVIEW_URL)) {
      notFound();
    } else {
      unexpected.push(`${request.request.method} ${url}`);
      notFound();
    }
  }

  /**
   * Renders and answers whatever the page asks for, round after round, until it is stable: nothing
   * open (an open request keeps the page from being stable) and nothing left to render. While it
   * waits, a new request wakes it up to answer it, so it never waits on a timer.
   */
  async function settle(body: PanelPolicy, engine: EnginePolicy): Promise<void> {
    for (let round = 0; round < MAX_ROUNDS; round += 1) {
      fixture.detectChanges();
      const answered = sent;
      const open = http.match(() => true);
      open.forEach(request => answerOne(request, body, engine));
      if (open.length > 0) {
        continue;
      }
      const stable = await Promise.race([
        fixture.whenStable().then(() => true),
        requestAfter(answered).then(() => false),
      ]);
      if (stable) {
        fixture.detectChanges();
        return;
      }
    }
    throw new Error(`The page was still asking for data after ${MAX_ROUNDS} rounds`);
  }

  async function openCourse(
    body: PanelPolicy,
    engine: EnginePolicy,
    courseId = 'CURS-1',
  ): Promise<void> {
    fixture.componentRef.setInput('courseId', courseId);
    await settle(body, engine);
  }

  describe('a failure of the report engine', () => {
    for (const status of [500, 404, 422]) {
      it(`panel_engineAnswers${status}_keepsTheStudentTableAndTheAttentionBlock`, async () => {
        // GIVEN / WHEN
        await openCourse(panel(), status);

        // THEN: the table, the summary and the attention block are untouched
        expect(listedStudents()).toEqual(['red-0001', 'yellow01', 'green-01']);
        expect(page().failure()).toBeNull();
        expect(page().refreshFailure()).toBeNull();
        expect(element().querySelector('app-teacher-panel-risk-summary')).not.toBeNull();
        expect(attentionText()).toContain('Rosa Rojo');
        // and each block says by itself that it has no data to show
        expect(insightsText()).toContain(
          status === 500 ? 'No se pudo cargar este bloque' : 'No disponible para este curso',
        );
        expect(insightsText()).not.toContain('engine said no');
      });
    }

    it('panel_engineFails_theStudentRowsAreStillDrawn', async () => {
      // GIVEN / WHEN
      await openCourse(panel(), 500);

      // THEN: in the page itself, not only in its state
      const rows = studentTableRows();
      expect(rows.length).toBe(3);
      expect(rows[0]).toContain('Rojo, Rosa');
      expect(rows[0]).toContain('Riesgo alto');
    });

    it('panel_engineDeniesTheRole_showsAnAccessStateAndKeepsTheStudentTable', async () => {
      // GIVEN / WHEN
      await openCourse(panel(), 403);

      // THEN
      expect(studentTableRows().length).toBe(3);
      expect(page().failure()).toBeNull();
      expect(insightsText()).toContain('Sin acceso a estos datos');
    });

    it('panel_engineFails_isAskedOnlyOncePerBlock', async () => {
      // GIVEN / WHEN
      await openCourse(panel(), 500);

      // THEN: a failed block is retried by the teacher, never by the page
      expect(runs.length).toBe(2);
    });
  });

  describe('the course insights', () => {
    it('panel_engineAnswers_showsBothBlocksUnderTheStudents', async () => {
      // GIVEN / WHEN
      await openCourse(panel(), 'data');

      // THEN
      const text = insightsText();
      expect(text).toContain('Desafíos más difíciles del curso');
      expect(text).toContain('70 %');
      expect(text).toContain('1 min 30 s');
      expect(text).toContain('Desafío sin identificar');
      expect(text).not.toContain('ch-1');
      expect(text).toContain('Participación semanal');
      expect(text).toContain('Todavía no hay datos de este curso');
      expect(runs.length).toBe(2);
    });

    it('panel_courseOnScreen_handsTheInsightsTheStudentsItListsWithoutAskingTheEngine', async () => {
      // GIVEN / WHEN
      const course = panel();
      await openCourse(course, 'data');

      // THEN: the share of the course that took part in a week is read against this number
      const block = fixture.debugElement.query(By.directive(TeacherPanelCourseInsightsComponent))
        .componentInstance as TeacherPanelCourseInsightsComponent;
      expect(course.students.length).toBeGreaterThan(0);
      expect(block.totalStudents()).toBe(course.students.length);
      expect(runs.length).toBe(2);
    });

    it('panel_courseOnScreen_scopesBothRunsToThatCourse', async () => {
      // GIVEN / WHEN
      await openCourse(panel(), 'data');

      // THEN: never the whole platform, never another course
      const asked = runs.map(request => (request.request.body as ReportRunRequest).config);
      expect(asked.map(config => config?.courseId)).toEqual(['CURS-1', 'CURS-1']);
      expect(asked.map(config => config?.groupBy[0]).sort()).toEqual(['CHALLENGE', 'WEEK']);
    });

    it('panel_readAgainInTheBackground_doesNotRunTheInsightsAgain', async () => {
      // GIVEN
      await openCourse(panel(), 'data');

      // WHEN: the read of the minute, or the retry of the panel
      page().refresh();
      await settle(panel(), 'data');

      // THEN: the insights are read once per course
      expect(runs.length).toBe(2);
    });

    it('panel_courseWithoutStudents_stillShowsTheInsights', async () => {
      // GIVEN / WHEN
      await openCourse(panel({ students: [], riskDistribution: {} }), 'data');

      // THEN
      expect(element().querySelector('app-teacher-panel-attention-list')).toBeNull();
      expect(insightsText()).toContain('Desafíos más difíciles del curso');
    });

    it('panel_withoutACourse_sendsNoRun', async () => {
      // GIVEN / WHEN: a professor who has not picked a course yet
      await settle(panel(), 'data');

      // THEN
      expect(insights()).toBeNull();
      expect(runs).toEqual([]);
    });

    it('panel_panelFailsAndTheEngineWouldAnswer_mountsNoInsightsAndSendsNoRun', async () => {
      // GIVEN / WHEN: the panel of the course cannot be read
      await openCourse(500, 'data');

      // THEN: the page tells its own failure, and nothing is asked about a course it could not open
      expect(page().failure()).not.toBeNull();
      expect(insights()).toBeNull();
      expect(runs).toEqual([]);
    });
  });

  describe('students who need attention', () => {
    it('attention_studentsWithAReason_areListedMostUrgentFirstWithTheReasonInWords', async () => {
      // GIVEN / WHEN
      await openCourse(panel(), 'data');

      // THEN: the student who is fine is not there, and no code or id is shown
      expect(page().attentionRows()).toEqual([
        {
          id: 'red-0001',
          name: 'Rosa Rojo',
          // inside one course the rows do not repeat it
          course: '',
          sentence: 'Su riesgo empeoró: pasó de «Riesgo medio» a «Riesgo alto». (y 1 motivo más)',
          riskWords: 'Riesgo alto',
          riskTone: 'danger',
        },
        {
          id: 'yellow01',
          name: 'Yago Amarillo',
          // inside one course the rows do not repeat it
          course: '',
          sentence: 'Se quedó sin vidas.',
          riskWords: 'Riesgo medio',
          riskTone: 'gold',
        },
      ]);
      const text = attentionText();
      expect(text).toContain('Alumnos que necesitan atención');
      expect(text).not.toContain('Gabriela');
      expect(text).not.toContain('INACTIVITY_GT_10_DAYS');
      expect(text).not.toContain('red-0001');
    });

    it('attention_rowActivated_opensTheDetailOfThatStudent', async () => {
      // GIVEN
      await openCourse(panel(), 'data');

      // WHEN
      buttonWith('Yago Amarillo')?.click();
      await settle(panel(), 'data');

      // THEN: the same drawer the table opens
      expect(page().selectedStudentId()).toBe('yellow01');
      expect(page().selectedRow()?.name).toBe('Yago Amarillo');
    });

    it('attention_block_leavesTheTableListingEveryoneAndOffersNoWayToFilterIt', async () => {
      // GIVEN / WHEN: two of the three students need attention
      await openCourse(panel(), 'data');

      // THEN: the table keeps all of them, and the block has no button but its rows
      expect(page().attentionTotal()).toBe(2);
      expect(listedStudents().length).toBe(3);
      expect(studentTableRows().length).toBe(3);
      expect(buttonWith('Ver todos en la tabla')).toBeUndefined();
      expect(liveStatus()).toBe('Panel cargado. Mostrando 3 de 3 alumnos.');
    });

    it('attention_nobodyNeedsIt_saysSoInsteadOfAnEmptyList', async () => {
      // GIVEN / WHEN
      await openCourse(
        panel({ students: [student({ studentId: 'green-01' })], riskDistribution: { GREEN: 1 } }),
        'data',
      );

      // THEN
      expect(page().attentionRows()).toEqual([]);
      expect(attentionText()).toContain('Ningún alumno necesita atención en este momento.');
    });

    describe('a risk filter that matches nobody, so the table is not drawn', () => {
      /** Nobody at medium risk: `?risk=YELLOW` leaves the table empty. */
      const noYellow = (): TeacherPanel =>
        panel({
          students: [
            student({ studentId: 'green-01' }),
            student({
              studentId: 'red-0001',
              riskLevel: 'RED',
              previousRiskLevel: 'YELLOW',
              lastActivityAt: daysAgo(20),
              riskFactors: 'INACTIVITY_GT_10_DAYS',
            }),
          ],
          riskDistribution: { RED: 1, GREEN: 1 },
        });

      it('attention_noPageOnScreen_looksUpTheStudentsOfTheBlockAndNamesThem', async () => {
        // GIVEN
        fixture.componentRef.setInput('risk', 'YELLOW');

        // WHEN
        await openCourse(noYellow(), 'data');

        // THEN: the table has no rows to ask for, so the block asks for its own
        expect(studentTableRows()).toEqual([]);
        expect(lookedUp).toEqual(['red-0001']);
        expect(page().attentionRows()[0].name).toBe('Rosa Rojo');
        expect(attentionText()).not.toContain('Alumno sin datos de cuenta');
      });

      it('attention_namesOnTheirWay_showsASkeletonInsteadOfStudentsWithoutAccountData', async () => {
        // GIVEN
        fixture.componentRef.setInput('risk', 'YELLOW');
        fixture.componentRef.setInput('courseId', 'CURS-1');

        // WHEN: everything answers but users-service, until the block asks it for the names
        const profiles: TestRequest[] = [];
        for (let round = 0; profiles.length === 0; round += 1) {
          if (round === MAX_ROUNDS) {
            throw new Error('The attention block never asked for the names');
          }
          fixture.detectChanges();
          const answered = sent;
          const open = http.match(() => true);
          open.forEach(request => {
            if (request.request.url.startsWith(PROFILE_URL)) {
              profiles.push(request);
            } else {
              answerOne(request, noYellow(), 'data');
            }
          });
          if (open.length === 0) {
            await requestAfter(answered);
          }
        }
        fixture.detectChanges();

        // THEN
        const block = (): Element | null =>
          element().querySelector('app-teacher-panel-attention-list');
        expect(page().attentionNamesPending()).toBe(true);
        expect(block()?.querySelector('generic-skeleton')).not.toBeNull();
        expect(attentionText()).not.toContain('Alumno sin datos de cuenta');

        // and once the name arrives the row is there, named
        profiles.forEach(request => answerProfile(request));
        await settle(noYellow(), 'data');
        expect(page().attentionNamesPending()).toBe(false);
        expect(block()?.querySelector('generic-skeleton')).toBeNull();
        expect(attentionText()).toContain('Rosa Rojo');
      });
    });

    describe('twelve students with a reason and a table of two pages', () => {
      it('attention_moreThanTheBlockLists_showsTheEightMostUrgentAndSaysSo', async () => {
        // GIVEN / WHEN
        await openCourse(twelveNeedingAttention(), 'data');

        // THEN
        expect(page().attentionRows().length).toBe(8);
        expect(page().attentionRows()[0].id).toBe('late-top');
        expect(attentionText()).toContain('Se muestran los 8 más urgentes de 12.');
        expect(studentTableRows().length).toBe(10);
      });

      it('attention_studentOfTheBlockOffTheFirstPage_isLookedUpAndNamed', async () => {
        // GIVEN / WHEN: the most urgent student is on the second page of the table
        await openCourse(twelveNeedingAttention(), 'data');

        // THEN: the account is asked for although the table does not show the student
        expect(studentTableRows().some(row => row.includes('Tardía'))).toBe(false);
        expect(lookedUp).toContain('late-top');
        expect(page().attentionRows()[0].name).toBe('Lara Tardía');
        expect(attentionText()).toContain('Lara Tardía');
        // and nobody else of the second page is: the student neither the block nor the page shows
        expect(lookedUp).not.toContain('yellow-10');
        expect(lookedUp.length).toBe(11);
      });

      it('attention_moreThanTheBlockLists_theTableStillHoldsTheTwelveAcrossItsPages', async () => {
        // GIVEN / WHEN
        await openCourse(twelveNeedingAttention(), 'data');

        // THEN: no button narrows the table down to them
        expect(buttonWith('Ver todos en la tabla')).toBeUndefined();
        expect(page().rows().length).toBe(12);
      });
    });
  });

  describe('the student table', () => {
    const headers = (): string[] =>
      page()
        .columns()
        .map(column => column.header);

    it('table_attempts_areThreeColumnsThatNeverMixTheCounts', async () => {
      // GIVEN / WHEN
      await openCourse(panel(), 'data');

      // THEN
      const attempts = ['Intentos', 'Aprobados', 'Reprobados'];
      expect(headers().filter(header => attempts.includes(header))).toEqual(attempts);
      const [first] = page().tableRows();
      // A count of attempts, the share of them that passed (what its bar shows), and a count.
      expect([first['challenges'], first['passed'], first['failed']]).toEqual([10, 60, 4]);
    });

    it('table_backendSendsNoGamification_hasNoGamificationColumn', async () => {
      // GIVEN / WHEN: the DTO of today, without level, XP, coins or lives
      await openCourse(panel(), 'data');

      // THEN: no column of dashes, and no value made up to fill it
      expect(headers()).not.toContain('Gamificación');
    });

    it('table_someStudentHasLives_keepsTheGamificationColumn', async () => {
      // GIVEN / WHEN
      await openCourse(
        panel({
          students: [student({ studentId: 'green-01', currentLives: 2 })],
          riskDistribution: { GREEN: 1 },
          livesConfig: { initialLives: 3, maxLives: 5, source: 'COHORT' },
        }),
        'data',
      );

      // THEN
      expect(headers()).toContain('Gamificación');
    });
  });
});
