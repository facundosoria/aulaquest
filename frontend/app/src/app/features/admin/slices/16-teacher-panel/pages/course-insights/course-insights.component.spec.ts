import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { vi } from 'vitest';

import { GenericChart } from '@2026-p4-fe/ui';

import { SystemSettingsService } from '../../../../../../core/config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { meWithRole } from '../../../../../../testing/me-with-role.testing';

import {
  ReportMetric,
  ReportRow,
  ReportRunRequest,
  ReportRunResponse,
} from '../../../../data-access/reports.models';
import { TeacherPanelCourseInsightsComponent } from './course-insights.component';

const RUN_URL = '/api/backoffice/reports/run';
const PREVIEW_URL = '/api/engine-challenge/challenges/';

/**
 * "Today" in every test: Tuesday 10 November 2026 at noon in the platform zone (SYS-02, Córdoba),
 * whatever the zone of the machine, so the default 30 days start on 12 October.
 */
const TODAY = new Date('2026-11-10T12:00:00-03:00');

const answerWith = (
  rows: ReportRow[],
  unavailableMetrics: ReportMetric[] = [],
): ReportRunResponse => ({
  metrics: [],
  groupBy: [],
  rows,
  unavailableMetrics,
  page: 0,
  size: 100,
  totalElements: rows.length,
  freshness: null,
});

const CHALLENGE_ROWS: ReportRow[] = [
  {
    dimensions: { CHALLENGE: 'ch-easy' },
    values: { FAILURE_RATE: 10, APPROVAL_RATE: 90, ACTIVE_STUDENTS: 14 },
  },
  {
    dimensions: { CHALLENGE: 'ch-hard' },
    values: {
      FAILURE_RATE: 75,
      APPROVAL_RATE: 25,
      AVG_RESOLUTION_TIME: 754,
      ACTIVE_STUDENTS: 16,
    },
  },
];
const CHALLENGES = answerWith(CHALLENGE_ROWS);

/** The week in progress (Monday 9 November) and a whole one before it. */
const WEEKS = answerWith([
  {
    dimensions: { WEEK: '2026-11-02' },
    values: { ACTIVE_STUDENTS: 7, WEEKLY_ACTIVITY: 33, RESOLUTION_PACE: 2 },
  },
  {
    dimensions: { WEEK: '2026-11-09' },
    values: { ACTIVE_STUDENTS: 5, WEEKLY_ACTIVITY: 21, RESOLUTION_PACE: 1.5 },
  },
]);

describe('TeacherPanelCourseInsightsComponent', () => {
  let fixture: ComponentFixture<TeacherPanelCourseInsightsComponent>;
  let http: HttpTestingController;
  let settings: SystemSettingsStub;

  beforeEach(async () => {
    settings = createSystemSettingsStub();
    // Only the clock is fixed: requests and rendering keep their real timers.
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(TODAY);
    await TestBed.configureTestingModule({
      imports: [TeacherPanelCourseInsightsComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: settings },
      ],
    }).compileComponents();
    // A role that may read the titles of the challenges from T03.
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TeacherPanelCourseInsightsComponent);
  });

  afterEach(() => {
    try {
      http.verify();
    } finally {
      // Also when a request was left open: the next spec must not inherit the fixed clock.
      vi.useRealTimers();
    }
  });

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => (element().textContent ?? '').replace(/\s+/g, ' ');

  const block = (selector: string): HTMLElement =>
    element().querySelector<HTMLElement>(selector) ?? element();
  const challengesBlock = (): HTMLElement => block('app-teacher-panel-hardest-challenges');
  const weeklyBlock = (): HTMLElement => block('app-teacher-panel-weekly-participation');
  const textOf = (host: HTMLElement): string => (host.textContent ?? '').replace(/\s+/g, ' ');
  const challengeRows = (): string[] =>
    Array.from(challengesBlock().querySelectorAll('tbody tr')).map(row =>
      (row.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
  /**
   * Label, value and change of every card of the last full week, as the kit draws them: the
   * change is the muted suffix (`.tpi-of`) beside the value.
   */
  const weeklyCards = (): string[][] =>
    Array.from(weeklyBlock().querySelectorAll('.last-week-cards > li')).map(card => {
      const part = (selector: string): string =>
        (card.querySelector(selector)?.textContent ?? '').replace(/\s+/g, ' ').trim();
      const change = part('.tpi-v .tpi-of');
      const valueLine = part('.tpi-v');
      return [
        part('.tpi-k'),
        change === '' ? valueLine : valueLine.slice(0, -change.length).trim(),
        change,
      ];
    });
  const retryIn = (host: HTMLElement): HTMLButtonElement | undefined =>
    Array.from(host.querySelectorAll('button')).find(button =>
      (button.textContent ?? '').includes('Reintentar'),
    );

  const bodyOf = (request: TestRequest): ReportRunRequest =>
    request.request.body as ReportRunRequest;

  const settingsStub = (): SystemSettingsStub => settings;

  /**
   * The type the kit draws each chart of the weekly block with, in the order they are on screen:
   * what the teacher sees first, after the platform default view (SYS-09) has had its say.
   */
  const drawnChartTypes = (): string[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericChart))
      .map(chart => (chart.componentInstance as GenericChart).type());

  /** Which week the cards are about, as the line above them says it. */
  const lastWeekLine = (): string =>
    (weeklyBlock().querySelector('.last-week generic-text')?.textContent ?? '')
      .replace(/\s+/g, ' ')
      .trim();

  function openCourse(courseId = 'CURS-1'): void {
    fixture.componentRef.setInput('courseId', courseId);
    fixture.detectChanges();
  }

  /** The open runs: the one grouped by challenge and the one grouped by week. */
  function openRuns(): { challenges: TestRequest; weekly: TestRequest } {
    const open = http.match(request => request.url === RUN_URL && request.method === 'POST');
    const by = (dimension: string): TestRequest => {
      const found = open.find(request =>
        bodyOf(request).config?.groupBy.includes(dimension as never),
      );
      if (!found) {
        throw new Error(`No open run grouped by ${dimension}`);
      }
      return found;
    };
    expect(open.length).toBe(2);
    return { challenges: by('CHALLENGE'), weekly: by('WEEK') };
  }

  const fail = (request: TestRequest, status: number, body: object = {}): void =>
    request.flush({ message: 'engine said no', ...body }, { status, statusText: 'x' });

  async function settle(): Promise<void> {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  /** Answers the title lookups that are open: with the given titles, 404 for any other id. */
  async function answerTitles(titles: Record<string, string> = {}): Promise<string[]> {
    const open = http.match(request => request.url.startsWith(PREVIEW_URL));
    const asked = open.map(request =>
      decodeURIComponent(request.request.url.slice(PREVIEW_URL.length).replace('/preview', '')),
    );
    open.forEach((request, index) => {
      const title = titles[asked[index]];
      if (title) {
        request.flush({ title });
      } else {
        request.flush({ message: 'not found' }, { status: 404, statusText: 'x' });
      }
    });
    await settle();
    return asked;
  }

  /** Opens the course and answers both runs. */
  async function answerBoth(
    challenges: ReportRunResponse,
    weekly: ReportRunResponse,
  ): Promise<void> {
    openCourse();
    const runs = openRuns();
    runs.challenges.flush(challenges);
    runs.weekly.flush(weekly);
    await settle();
  }

  it('insights_courseOnScreen_sendsOneRunPerBlockScopedToThatCourse', async () => {
    // GIVEN / WHEN
    openCourse('CURS-1');
    const { challenges, weekly } = openRuns();

    // THEN: only combinations the engine admits, for the course on screen, in silence
    expect(bodyOf(challenges).templateId).toBeNull();
    expect(bodyOf(challenges).config).toEqual({
      courseId: 'CURS-1',
      metrics: ['APPROVAL_RATE', 'FAILURE_RATE', 'AVG_RESOLUTION_TIME', 'ACTIVE_STUDENTS'],
      groupBy: ['CHALLENGE'],
      riskLevels: [],
      from: '2026-10-12',
      to: '2026-11-10',
    });
    expect(bodyOf(weekly).config).toEqual({
      courseId: 'CURS-1',
      metrics: ['ACTIVE_STUDENTS', 'WEEKLY_ACTIVITY', 'RESOLUTION_PACE'],
      groupBy: ['WEEK'],
      riskLevels: [],
      from: '2026-08-24',
      to: '2026-11-10',
    });
    expect(challenges.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(weekly.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    challenges.flush(answerWith([]));
    weekly.flush(answerWith([]));
    await settle();
  });

  it('insights_hardestChallenges_asksTheBackofficeForTheRankedTopOnly', async () => {
    // GIVEN / WHEN
    openCourse('CURS-1');
    const { challenges, weekly } = openRuns();

    // THEN: one page of ten, ranked over every challenge by the rules of the block
    const body = bodyOf(challenges);
    expect(body.page).toBe(0);
    expect(body.size).toBe(10);
    expect(body.exclude).toEqual([{ dimension: 'CHALLENGE', values: ['UNKNOWN'] }]);
    expect(body.ranges).toEqual([
      { metric: 'FAILURE_RATE', min: 0, minExclusive: true },
      { metric: 'ACTIVE_STUDENTS', min: 5 },
    ]);
    expect(body.sort).toEqual([
      'FAILURE_RATE,desc',
      'ACTIVE_STUDENTS,desc',
      'APPROVAL_RATE,asc',
      'AVG_RESOLUTION_TIME,desc',
      'CHALLENGE,asc',
    ]);
    // The weekly series is read whole: the chart draws every week.
    expect(bodyOf(weekly).sort).toBeUndefined();

    challenges.flush(answerWith([]));
    weekly.flush(answerWith([]));
    await settle();
  });

  it('insights_noChallengePassesTheRanking_saysNoneStandsOutWhenTheCourseHasChallenges', async () => {
    // GIVEN: the Backoffice computed three challenges and none passed the ranking
    const ranked = { ...answerWith([]), unfilteredElements: 3 };

    // WHEN
    await answerBoth(ranked, answerWith([]));

    // THEN
    const shown = textOf(challengesBlock());
    expect(shown).toContain('Ningún desafío se destaca por su dificultad');
    expect(shown).not.toContain('Todavía no hay datos');
  });

  it('insights_runsInFlight_showBothBlocksLoading', () => {
    // GIVEN / WHEN
    openCourse();

    // THEN
    expect(element().querySelectorAll('[aria-busy="true"]').length).toBe(2);
    expect(element().querySelectorAll('[role="status"]').length).toBe(2);
    // No line above the blocks says their period: each block says what it shows.
    expect(element().querySelector('.course-insights > p')).toBeNull();
    expect(text()).not.toContain('últimos 30 días');

    const { challenges, weekly } = openRuns();
    challenges.flush(answerWith([]));
    weekly.flush(answerWith([]));
  });

  it('insights_bothAnswered_listTheHardestChallengesByTitleAndTheWeeklySeries', async () => {
    // GIVEN / WHEN
    await answerBoth(CHALLENGES, WEEKS);
    const asked = await answerTitles({ 'ch-hard': 'Recursividad I', 'ch-easy': 'Variables' });

    // THEN: worst first, by title, with the rates, the students and the average time
    expect(asked.sort()).toEqual(['ch-easy', 'ch-hard']);
    const rows = challengeRows();
    expect(rows.length).toBe(2);
    expect(rows[0]).toContain('Recursividad I');
    expect(rows[0]).toContain('75 %');
    expect(rows[0]).toContain('25 %');
    expect(rows[0]).toContain('16');
    expect(rows[0]).toContain('12 min 34 s');
    expect(rows[1]).toContain('Variables');
    expect(textOf(challengesBlock())).not.toContain('ch-hard');

    const chart = fixture.debugElement.query(By.directive(GenericChart))
      .componentInstance as GenericChart;
    expect(chart.data().map(point => point.value)).toEqual([0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 7, 5]);
    // The cards are about the last whole week (2 November), against the week before, which had
    // no activity; the week in progress (5 students, 21 attempts, pace 1,5) is not their week.
    expect(lastWeekLine()).toBe('Última semana completa: Semana del 02/11/2026');
    expect(weeklyCards()).toEqual([
      ['Alumnos activos', '7', '+7 vs. la anterior'],
      ['Intentos', '33', '+33 vs. la anterior'],
      ['Ritmo de resolución', '2', ''],
    ]);
  });

  it('insights_sizeOfTheCourseKnown_drawTheShareOfTheLastFullWeekBesideTheLine', async () => {
    // GIVEN: the panel lists 10 students
    fixture.componentRef.setInput('totalStudents', 10);

    // WHEN
    await answerBoth(answerWith([]), WEEKS);

    // THEN: the week of 2 November (7 active), not the one in progress (5). The settings are
    // loaded with the default view of the platform, a donut (SYS-09): the share follows it, the
    // weeks are still drawn as a line.
    expect(settingsStub().isLoaded()).toBe(true);
    expect(settingsStub().settings().defaultChartType).toBe('donut');
    expect(drawnChartTypes()).toEqual(['line', 'donut']);
    const donut = fixture.debugElement
      .queryAll(By.directive(GenericChart))
      .map(chart => chart.componentInstance as GenericChart)[1];
    expect(donut.data().map(slice => [slice.label, slice.value])).toEqual([
      ['Con actividad', 7],
      ['Sin actividad', 3],
    ]);
    expect(donut.caption()).toBe('Participación en la última semana completa (02/11/2026)');
  });

  it('insights_sizeOfTheCourseUnknown_drawOnlyTheLine', async () => {
    // GIVEN / WHEN: nobody told the block how many students the course has
    await answerBoth(answerWith([]), WEEKS);

    // THEN: a line, even with the default view of the platform loaded as a donut (SYS-09)
    expect(settingsStub().settings().defaultChartType).toBe('donut');
    expect(drawnChartTypes()).toEqual(['line']);
  });

  it('insights_weekInProgress_isLabelledLikeTheOthersAndSaidPartialInTheCaption', async () => {
    // GIVEN / WHEN: the period ends on a Tuesday, in the week of Monday 9 November
    await answerBoth(answerWith([]), WEEKS);

    // THEN: the first week is whole (the period starts on a Monday); the last one is not
    const chart = fixture.debugElement.query(By.directive(GenericChart))
      .componentInstance as GenericChart;
    const labels = chart.data().map(point => point.label);
    expect(labels.length).toBe(12);
    expect(labels.every(label => /^\d{2}\/\d{2}$/.test(label))).toBe(true);
    expect(labels.at(-1)).toBe('09/11');
    expect(labels.at(-2)).toBe('02/11');
    // Every week has its label under its point, and the chart is announced with the full dates.
    expect(chart.labelMode()).toBe('rotate');
    const name =
      weeklyBlock().querySelector('.weekly-chart[role="group"]')?.getAttribute('aria-label') ?? '';
    expect(name).toContain('02/11/2026 7, 09/11/2026 (parcial) 5');
    // The caption under the line says it on screen, in words.
    expect(chart.caption()).toBe('Alumnos activos por semana · 24/08/2026 – 09/11/2026 (parcial)');
    expect(textOf(weeklyBlock())).toContain('09/11/2026 (parcial)');
  });

  it('insights_sameFailureRate_putTheChallengeMoreStudentsTriedFirst', async () => {
    // GIVEN: the same rate over 6 students and over 40 (both above the minimum sample)
    const tied = answerWith([
      {
        dimensions: { CHALLENGE: 'ch-few' },
        values: { FAILURE_RATE: 50, APPROVAL_RATE: 50, ACTIVE_STUDENTS: 6 },
      },
      {
        dimensions: { CHALLENGE: 'ch-many' },
        values: { FAILURE_RATE: 50, APPROVAL_RATE: 50, ACTIVE_STUDENTS: 40 },
      },
    ]);

    // WHEN
    await answerBoth(tied, answerWith([]));
    await answerTitles({ 'ch-few': 'Pocos', 'ch-many': 'Muchos' });

    // THEN
    const rows = challengeRows();
    expect(rows[0]).toContain('Muchos');
    expect(rows[0]).toContain('40');
    expect(rows[1]).toContain('Pocos');
  });

  it('insights_titleCannotBeRead_saysUnidentifiedAndNeverTheId', async () => {
    // GIVEN
    await answerBoth(CHALLENGES, answerWith([]));

    // WHEN: T03 does not know one of the challenges
    await answerTitles({ 'ch-easy': 'Variables' });

    // THEN
    const shown = textOf(challengesBlock());
    expect(shown).toContain('Desafío sin identificar');
    expect(shown).toContain('Variables');
    expect(shown).not.toContain('ch-hard');
  });

  it('insights_roleWithoutThePreviewPermission_asksNoTitleAndKeepsThePlaceholder', async () => {
    // GIVEN: a role T03 would answer 403 to on every title
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('STUDENT'));

    // WHEN
    await answerBoth(CHALLENGES, answerWith([]));

    // THEN
    http.expectNone(request => request.url.startsWith(PREVIEW_URL));
    expect(textOf(challengesBlock())).toContain('Desafío sin identificar');
    expect(textOf(challengesBlock())).not.toContain('ch-hard');
  });

  it('insights_onASunday_theWeekOfTodayIsStillPartialAndTheCardsAreAboutTheOneBefore', async () => {
    // GIVEN: Sunday 15 November at noon; the engine counts today until the day is over
    vi.setSystemTime(new Date('2026-11-15T12:00:00-03:00'));
    const weeks = answerWith([
      {
        dimensions: { WEEK: '2026-11-02' },
        values: { ACTIVE_STUDENTS: 7, WEEKLY_ACTIVITY: 33, RESOLUTION_PACE: 2 },
      },
      {
        dimensions: { WEEK: '2026-11-09' },
        values: { ACTIVE_STUDENTS: 3, WEEKLY_ACTIVITY: 9, RESOLUTION_PACE: 1 },
      },
    ]);

    // WHEN
    await answerBoth(answerWith([]), weeks);

    // THEN: the week of 9 November is not compared with a whole one as if it had dropped
    expect(lastWeekLine()).toBe('Última semana completa: Semana del 02/11/2026');
    expect(weeklyCards()[0]).toEqual(['Alumnos activos', '7', '+7 vs. la anterior']);
  });

  it('insights_noRows_sayThereIsNoDataYetWithoutAnError', async () => {
    // GIVEN / WHEN
    await answerBoth(answerWith([]), answerWith([]));

    // THEN
    expect(textOf(challengesBlock())).toContain('Todavía no hay datos de este curso');
    expect(textOf(weeklyBlock())).toContain('Todavía no hay datos de este curso');
    expect(element().querySelector('[role="alert"]')).toBeNull();
  });

  it('insights_challengesButNoneHard_sayNoneStandsOutInsteadOfNoDataAndLookUpNoTitle', async () => {
    // GIVEN: one nobody failed, one tried by two students and the unidentified group of the engine
    const noneHard = answerWith([
      {
        dimensions: { CHALLENGE: 'ch-easy' },
        values: { FAILURE_RATE: 0, APPROVAL_RATE: 100, ACTIVE_STUDENTS: 30 },
      },
      {
        dimensions: { CHALLENGE: 'ch-tiny' },
        values: { FAILURE_RATE: 100, APPROVAL_RATE: 0, ACTIVE_STUDENTS: 2 },
      },
      {
        dimensions: { CHALLENGE: 'UNKNOWN' },
        values: { FAILURE_RATE: 80, APPROVAL_RATE: 20, ACTIVE_STUDENTS: 40 },
      },
    ]);

    // WHEN
    await answerBoth(noneHard, answerWith([]));

    // THEN: the course has data, so "no data yet" would be wrong
    const shown = textOf(challengesBlock());
    expect(shown).toContain('Ningún desafío se destaca por su dificultad');
    expect(shown).toContain(
      'Ningún desafío que hayan intentado al menos 5 alumnos tuvo reprobaciones en el período.',
    );
    expect(shown).not.toContain('Todavía no hay datos');
    expect(challengesBlock().querySelector('table')).toBeNull();
    http.expectNone(request => request.url.startsWith(PREVIEW_URL));
  });

  it('insights_engineCannotComputeTheMetricOfABlock_sayItIsNotAvailableNeverEmptyNorZero', async () => {
    // GIVEN / WHEN: the engine answers, without rows, that it cannot compute the key metric today
    await answerBoth(answerWith([], ['FAILURE_RATE']), answerWith([], ['ACTIVE_STUDENTS']));

    // THEN: "no data yet" would be a lie, and so would a row of zeros
    for (const host of [challengesBlock(), weeklyBlock()]) {
      expect(textOf(host)).toContain('No disponible para este curso');
      expect(textOf(host)).not.toContain('Todavía no hay datos');
      expect(host.querySelector('table')).toBeNull();
    }
    expect(fixture.debugElement.query(By.directive(GenericChart))).toBeNull();
  });

  it('insights_engineCannotComputeASecondaryMetric_keepTheBlockAndSayNoDataInItsColumn', async () => {
    // GIVEN / WHEN: no average time and no attempts; the rates and the students are there
    const withoutTime = answerWith(
      CHALLENGE_ROWS.map(row => ({
        dimensions: row.dimensions,
        values: { ...row.values, AVG_RESOLUTION_TIME: null },
      })),
      ['AVG_RESOLUTION_TIME'],
    );
    const withoutAttempts = answerWith(
      [{ dimensions: { WEEK: '2026-11-02' }, values: { ACTIVE_STUDENTS: 7 } }],
      ['WEEKLY_ACTIVITY'],
    );
    await answerBoth(withoutTime, withoutAttempts);
    await answerTitles();

    // THEN
    const rows = challengeRows();
    expect(rows.length).toBe(2);
    expect(rows[0]).toContain('75 %');
    expect(rows[0]).toContain('Sin datos');
    // The students are there for every week, the ones without activity as zero.
    const chart = fixture.debugElement.query(By.directive(GenericChart))
      .componentInstance as GenericChart;
    expect(chart.data().map(point => point.value)).toEqual([0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 7, 0]);
    // The attempts say "no data" and are not compared: not even the week before, which had no
    // activity, counts as 0 attempts.
    expect(weeklyCards()).toEqual([
      ['Alumnos activos', '7', '+7 vs. la anterior'],
      ['Intentos', 'Sin datos', ''],
      ['Ritmo de resolución', 'Sin datos', ''],
    ]);
  });

  it('insights_engineDeniesTheRole_showAnAccessStateInsteadOfFailing', async () => {
    // GIVEN
    openCourse();
    const { challenges, weekly } = openRuns();

    // WHEN
    fail(challenges, 403);
    fail(weekly, 403);
    await settle();

    // THEN: no retry, since asking again answers the same, and nothing of the backend text
    expect(textOf(challengesBlock())).toContain('Sin acceso a estos datos');
    expect(textOf(weeklyBlock())).toContain('Sin acceso a estos datos');
    expect(text()).not.toContain('engine said no');
    expect(text()).not.toContain('Reintentar');
  });

  it('insights_engineAnswers404Or422_sayTheBlockIsNotAvailable', async () => {
    // GIVEN
    openCourse();
    const { challenges, weekly } = openRuns();

    // WHEN
    fail(challenges, 404);
    fail(weekly, 422);
    await settle();

    // THEN
    expect(textOf(challengesBlock())).toContain('No disponible para este curso');
    expect(textOf(weeklyBlock())).toContain('No disponible para este curso');
  });

  it('insights_periodWithTooManyAttempts_saysSoInItsOwnWordsWithoutRetry', async () => {
    // GIVEN
    openCourse();
    const { challenges, weekly } = openRuns();

    // WHEN: the engine reads at most 20,000 attempts at once
    fail(challenges, 400, { code: 'BACKOFFICE_REPORT_TOO_LARGE' });
    weekly.flush(answerWith([]));
    await settle();

    // THEN
    expect(textOf(challengesBlock())).toContain('Demasiados datos para calcular este bloque');
    expect(textOf(challengesBlock())).not.toContain('No disponible para este curso');
    expect(retryIn(challengesBlock())).toBeUndefined();
  });

  it('insights_oneBlockFails_theOtherStillShowsItsData', async () => {
    // GIVEN
    openCourse();
    const { challenges, weekly } = openRuns();

    // WHEN: the run by challenge fails and the one by week answers
    fail(challenges, 500);
    weekly.flush(WEEKS);
    await settle();

    // THEN
    expect(textOf(challengesBlock())).toContain('No se pudo cargar este bloque');
    expect(fixture.debugElement.query(By.directive(GenericChart))).not.toBeNull();
    expect(textOf(weeklyBlock())).not.toContain('No se pudo cargar este bloque');
  });

  it('insights_networkFailureAndRetry_readsOnlyThatBlockAgain', async () => {
    // GIVEN: the run by challenge could not reach the server
    openCourse();
    const first = openRuns();
    first.challenges.error(new ProgressEvent('error'));
    first.weekly.flush(answerWith([]));
    await settle();
    expect(textOf(challengesBlock())).toContain('No se pudo cargar este bloque');

    // WHEN
    retryIn(challengesBlock())?.click();
    fixture.detectChanges();

    // THEN: one run, the one that failed
    const retried = http.expectOne(RUN_URL);
    expect(bodyOf(retried).config?.groupBy).toEqual(['CHALLENGE']);
    retried.flush(CHALLENGES);
    await settle();
    await answerTitles();
    expect(textOf(challengesBlock())).not.toContain('No se pudo cargar este bloque');
    expect(challengeRows().length).toBe(2);
  });

  it('insights_sameCourseOnScreen_neverReadsAgainByItself', async () => {
    // GIVEN: both runs answered
    await answerBoth(answerWith([]), answerWith([]));

    // WHEN: the page keeps rendering and the same course is set again
    fixture.componentRef.setInput('courseId', 'CURS-1');
    fixture.detectChanges();
    await settle();

    // THEN: no polling and no repeated run
    http.expectNone(RUN_URL);
  });

  it('insights_settingsStillLoading_waitAndThenAskOnceWithTheConfiguredLength', async () => {
    // GIVEN: SYS-05 has not answered yet
    settingsStub().isLoaded.set(false);
    settingsStub().isLoading.set(true);
    openCourse();
    await settle();

    // THEN: nothing goes out with a length that may not be the configured one
    http.expectNone(RUN_URL);
    expect(element().querySelectorAll('[aria-busy="true"]').length).toBe(2);

    // WHEN: the settings arrive with a default of 60 days
    settingsStub().settings.update(current => ({
      ...current,
      reportLimits: { minDays: 45, defaultDays: 60, maxDays: 180 },
    }));
    settingsStub().isLoaded.set(true);
    settingsStub().isLoading.set(false);
    fixture.detectChanges();

    // THEN: one run per block, with that period
    const { challenges, weekly } = openRuns();
    expect(bodyOf(challenges).config?.from).toBe('2026-09-12');
    // the weekly block looks back twelve weeks, from the Monday of the first one
    expect(bodyOf(weekly).config?.from).toBe('2026-08-24');
    expect(bodyOf(challenges).config?.to).toBe(bodyOf(weekly).config?.to);
    challenges.flush(answerWith([]));
    weekly.flush(answerWith([]));
    await settle();
  });

  it('insights_settingsReadAgainWithTheSameLength_doNotSendTheRunsTwice', async () => {
    // GIVEN
    await answerBoth(answerWith([]), answerWith([]));

    // WHEN: another setting changes; the length of a report stays
    settingsStub().settings.update(current => ({
      ...current,
      reportLimits: { ...current.reportLimits },
    }));
    fixture.detectChanges();
    await settle();

    // THEN
    http.expectNone(RUN_URL);
  });

  it('insights_settingsReloaded_keepTheRunsAndTheirDataWithoutAskingAgain', async () => {
    // GIVEN: both blocks answered, the weekly one with data
    await answerBoth(answerWith([]), WEEKS);
    expect(weeklyCards()[0]).toEqual(['Alumnos activos', '7', '+7 vs. la anterior']);

    // WHEN: the settings are read again (they stay loaded meanwhile) and an unrelated one changes
    settingsStub().isLoading.set(true);
    fixture.detectChanges();
    settingsStub().settings.update(current => ({
      ...current,
      dateTimeFormat: 'yyyy-MM-dd HH:mm',
      defaultChartType: 'table',
    }));
    settingsStub().isLoading.set(false);
    fixture.detectChanges();
    await settle();

    // THEN: no run goes out again and the blocks never went back to loading
    http.expectNone(RUN_URL);
    expect(element().querySelectorAll('[aria-busy="true"]').length).toBe(0);
    expect(weeklyCards()[0]).toEqual(['Alumnos activos', '7', '+7 vs. la anterior']);
  });

  it('insights_settingsCouldNotBeRead_askWithTheDefaultLengthOnceTheReadIsOver', async () => {
    // GIVEN: the first read of the settings failed, so they are the defaults
    settingsStub().isLoaded.set(false);
    settingsStub().isLoading.set(false);

    // WHEN
    openCourse();

    // THEN: the blocks are not left waiting forever
    const { challenges, weekly } = openRuns();
    expect(bodyOf(challenges).config?.from).toBe('2026-10-12');
    challenges.flush(answerWith([]));
    weekly.flush(answerWith([]));
    await settle();
  });

  it('insights_platformZoneIsAheadOfTheBrowser_endTheRunsOnTheDayOfThePlatform', async () => {
    // GIVEN: SYS-02 is a zone where it is already Wednesday 11 November (05:00 at UTC+14) while
    // the fixed clock is Tuesday noon in Córdoba
    settingsStub().settings.update(current => ({ ...current, timeZone: 'Pacific/Kiritimati' }));

    // WHEN
    openCourse();

    // THEN: today is the day of the platform, never the one of the browser
    const { challenges, weekly } = openRuns();
    expect(bodyOf(challenges).config?.from).toBe('2026-10-13');
    expect(bodyOf(challenges).config?.to).toBe('2026-11-11');
    expect(bodyOf(weekly).config?.from).toBe('2026-08-24');
    expect(bodyOf(weekly).config?.to).toBe('2026-11-11');
    challenges.flush(answerWith([]));
    weekly.flush(answerWith([]));
    await settle();
  });

  it('insights_lengthOfThePeriodChanges_readBothBlocksAgainWithIt', async () => {
    // GIVEN: the runs went out with the 30 days known then
    await answerBoth(answerWith([]), answerWith([]));

    // WHEN: SYS-05 changes the default length of a report
    settingsStub().settings.update(current => ({
      ...current,
      reportLimits: { minDays: 7, defaultDays: 60, maxDays: 180 },
    }));
    fixture.detectChanges();

    // THEN: the plan is worked out again instead of keeping the old length
    const { challenges, weekly } = openRuns();
    expect(bodyOf(challenges).config?.from).toBe('2026-09-12');
    expect(bodyOf(weekly).config?.to).toBe('2026-11-10');
    challenges.flush(answerWith([]));
    weekly.flush(answerWith([]));
    await settle();
  });

  it('insights_anotherCourse_readsBothBlocksOnceForIt', async () => {
    // GIVEN
    await answerBoth(CHALLENGES, answerWith([]));
    await answerTitles();

    // WHEN
    openCourse('CURS-2');

    // THEN: the data of the course left behind is gone while the new one loads
    const second = openRuns();
    expect(bodyOf(second.challenges).config?.courseId).toBe('CURS-2');
    expect(bodyOf(second.weekly).config?.courseId).toBe('CURS-2');
    expect(challengesBlock().querySelector('table')).toBeNull();
    second.challenges.flush(answerWith([]));
    second.weekly.flush(answerWith([]));
    await settle();
  });
});
