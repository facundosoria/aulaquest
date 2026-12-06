import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';

import { of, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import {
  CohortRetestEntry,
  CohortRetestOverview,
} from '../../../challenges/practical-challenges/retest/data-access/challenge-retest.models';
import { ChallengeRetestService } from '../../../challenges/practical-challenges/retest/data-access/challenge-retest.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { GradebookColumn } from '../../data-access/cohort-grades.models';
import {
  CourseGradesSummaryView,
  GradesSummaryChallenge,
} from '../../data-access/cohort-grades-summary.models';
import {
  CohortGradesSummaryService,
  CohortSubmissionsData,
} from '../../data-access/cohort-grades-summary.service';
import type {
  PracticalIntegritySummary,
  TheorySubmissionsSummary,
} from '../../data-access/submissions-summary.models';
import { CohortSubmissionsPageComponent } from './cohort-submissions-page.component';

const retestEntry = (over: Partial<CohortRetestEntry> = {}): CohortRetestEntry => ({
  challengeId: 'c1',
  publishedRevision: 2,
  outdated: 0,
  openBatchId: null,
  openBatchPhase: null,
  done: 0,
  total: 0,
  ...over,
});

const challengeFigures = (
  challengeId: string,
  title: string,
  over: Partial<GradesSummaryChallenge> = {},
): GradesSummaryChallenge => ({
  challengeId,
  title,
  mandatory: true,
  approvalRatePct: null,
  averageAttempts: null,
  avgResolutionSeconds: null,
  lateSubmissions: null,
  pendingCorrection: 0,
  submitted: 0,
  passed: 0,
  failed: 0,
  annulledAttempts: null,
  ...over,
});

const column = (
  challengeId: string,
  title: string,
  contentType: 'PRACTICAL' | 'THEORETICAL',
): GradebookColumn => ({
  challengeId,
  title,
  sectionId: 's1',
  sectionName: 'Unit 1',
  mandatory: true,
  approvalThreshold: null,
  contentType,
});

const summaryOf = (challenges: GradesSummaryChallenge[]): CourseGradesSummaryView => ({
  courseId: 'cohort-1',
  generatedAt: null,
  status: 'AVAILABLE',
  source: 'engine',
  rule: 'AVERAGE_MANDATORY',
  approvalThreshold: 60,
  students: {
    total: 2,
    approved: 0,
    failed: 0,
    inProgress: 1,
    notStarted: 1,
    pendingCorrectionAttempts: 1,
  },
  finalScore: {
    average: null,
    median: null,
    distribution: { '0-19': 0, '20-39': 0, '40-59': 0, '60-79': 0, '80-100': 0 },
  },
  challenges,
});

/** The summary of the course as the page reads it: the theory quiz has one attempt to correct. */
const snapshot = (): CohortSubmissionsData => ({
  columns: [column('c1', 'Loops TP', 'PRACTICAL'), column('c2', 'Theory quiz', 'THEORETICAL')],
  summary: summaryOf([
    challengeFigures('c1', 'Loops TP'),
    challengeFigures('c2', 'Theory quiz', { submitted: 1, pendingCorrection: 1 }),
  ]),
});

/** What the retest column holds when the challenge has nothing to say. */
const noRetest = { retest: '', retestKind: null, retestBatch: null };

describe('CohortSubmissionsPageComponent', () => {
  let fixture: ComponentFixture<CohortSubmissionsPageComponent>;
  const value = signal<CohortSubmissionsData | undefined>(undefined);
  const status = signal<'loading' | 'resolved' | 'error'>('loading');
  const reload = vi.fn();
  let granted = new Set<string>();
  const overview = signal<CohortRetestOverview>({ challenges: [] });
  const cohortOverview = vi.fn((_cohortId: string) => of(overview()));

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const heading = (): string =>
    (
      (fixture.nativeElement as HTMLElement).querySelector('app-page generic-title')?.textContent ??
      ''
    ).trim();

  beforeEach(async () => {
    value.set(undefined);
    status.set('loading');
    reload.mockReset();
    granted = new Set([
      'readTheoreticalChallenges',
      'correctTheoreticalAnswers',
      'viewAttemptEvidence',
      'retestAttempts',
    ]);
    overview.set({ challenges: [] });
    cohortOverview.mockClear();
    await TestBed.configureTestingModule({
      imports: [CohortSubmissionsPageComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: CohortContextFacade, useValue: { cohort: signal({ id: 'cohort-1' }) } },
        { provide: ChallengeRetestService, useValue: { cohortOverview } },
        {
          provide: PermissionsService,
          useValue: { can: (capability: string): boolean => granted.has(capability) },
        },
        {
          provide: CohortGradesSummaryService,
          useValue: {
            submissionsResource: (): object => ({
              hasValue: (): boolean => value() !== undefined,
              value,
              status,
              reload,
            }),
          },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortSubmissionsPageComponent);
  });

  it('lists every challenge with its counts, the one with pending corrections first', () => {
    value.set(snapshot());
    status.set('resolved');
    fixture.detectChanges();

    const rows = fixture.componentInstance.tableRows();
    expect(rows.map(row => row['id'])).toEqual(['c2', 'c1']);
    expect(rows).toEqual([
      {
        id: 'c2',
        challenge: 'Theory quiz',
        type: 'Teórico',
        contentType: 'THEORETICAL',
        submitted: 1,
        passed: 0,
        pending: 1,
        ...noRetest,
      },
      {
        id: 'c1',
        challenge: 'Loops TP',
        type: 'Práctico',
        contentType: 'PRACTICAL',
        submitted: 0,
        passed: 0,
        pending: 0,
        ...noRetest,
      },
    ]);
    expect(text()).toContain('Entregas');
    expect(text()).toContain('Loops TP');
  });

  const http = (): HttpTestingController => TestBed.inject(HttpTestingController);

  const theory = (over: Partial<TheorySubmissionsSummary> = {}): TheorySubmissionsSummary => ({
    courseCohortId: 'cohort-1',
    generatedAt: '2026-11-22T10:00:00Z',
    totals: { openAppeals: 1, openAlerts: 2 },
    challenges: {
      content: [{ challengeId: 'c2', openAppeals: 1, openAlerts: 2 }],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    },
    ...over,
  });

  const practical = (over: Partial<PracticalIntegritySummary> = {}): PracticalIntegritySummary => ({
    courseId: 'cohort-1',
    generatedAt: '2026-11-22T10:00:00Z',
    totals: { attemptsWithSimilarityAlert: 1 },
    nextCursor: null,
    challenges: [{ challengeId: 'c1', attemptsWithSimilarityAlert: 1 }],
    ...over,
  });

  const THEORY_URL = '/theoretical-challenge/courses/cohort-1/submissions-summary';
  const PRACTICAL_URL = '/practical-challenge/courses/cohort-1/attempts/integrity/summary';

  /** Answers the summaries waiting to be read: a body, an error, or nothing for one not expected. */
  const answer = async (bodies: {
    theory?: TheorySubmissionsSummary | 'error';
    practical?: PracticalIntegritySummary | 'error';
  }): Promise<void> => {
    fixture.detectChanges();
    TestBed.tick();
    for (const [url, body] of [
      [THEORY_URL, bodies.theory],
      [PRACTICAL_URL, bodies.practical],
    ] as const) {
      if (body === undefined) continue;
      const request = http().expectOne(item => item.url.endsWith(url));
      if (body === 'error') {
        request.flush({}, { status: 503, statusText: 'Unavailable' });
      } else {
        request.flush(body);
      }
    }
    await fixture.whenStable();
    fixture.detectChanges();
  };

  const button = (label: string): HTMLButtonElement | undefined =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find(item =>
      item.textContent?.includes(label),
    );

  /** Presses a button that narrows the table: it reads the summaries again, answered here. */
  const press = async (label: string, bodies: Parameters<typeof answer>[0]): Promise<void> => {
    button(label)?.click();
    await answer(bodies);
  };

  it('counts the challenges each filter lists, joining both backends for alerts', async () => {
    value.set(snapshot());
    status.set('resolved');
    await answer({ theory: theory(), practical: practical() });

    const request = http().match(() => true);
    expect(request).toEqual([]);
    expect(text()).toContain('Ver desafíos con apelaciones (1)');
    expect(text()).toContain('Ver desafíos con alertas (2)');
    // The pending corrections are a column now, not a button.
    expect(text()).not.toContain('Ver pendientes de corrección');
  });

  it('reads one page of each summary as wide as the backends allow', () => {
    value.set(snapshot());
    status.set('resolved');
    fixture.detectChanges();
    TestBed.tick();

    expect(
      http()
        .expectOne(item => item.url.endsWith(THEORY_URL))
        .request.params.get('size'),
    ).toBe('100');
    expect(
      http()
        .expectOne(item => item.url.endsWith(PRACTICAL_URL))
        .request.params.get('limit'),
    ).toBe('100');
  });

  it('narrows the challenges table to those with appeals, and back, without leaving the page', async () => {
    value.set(snapshot());
    status.set('resolved');
    await answer({ theory: theory(), practical: practical() });

    // Appeals are theoretical only: pressing it reads the theoretical summary again, nothing else.
    await press('Ver desafíos con apelaciones', { theory: theory() });
    expect(http().match(() => true)).toEqual([]);
    expect(fixture.componentInstance.view()).toBe('appeals');
    expect(fixture.componentInstance.tableRows().map(row => row['id'])).toEqual(['c2']);
    expect(text()).toContain('Theory quiz');
    expect(text()).not.toContain('Loops TP');
    expect(heading()).toBe('Desafíos con apelaciones');

    button('Ver todos los desafíos')?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.view()).toBe('challenges');
    expect(text()).toContain('Loops TP');
    expect(heading()).toBe('Entregas');
  });

  it('opens already narrowed to the appeals from ?show=appeals, as the professor home links it', async () => {
    fixture.componentRef.setInput('show', 'appeals');
    value.set(snapshot());
    status.set('resolved');
    await answer({ theory: theory(), practical: practical() });

    expect(fixture.componentInstance.view()).toBe('appeals');
    expect(fixture.componentInstance.tableRows().map(row => row['id'])).toEqual(['c2']);
    expect(text()).not.toContain('Loops TP');
    expect(heading()).toBe('Desafíos con apelaciones');
  });

  it('lists every challenge for a view the page does not know', () => {
    fixture.componentRef.setInput('show', 'everything');
    fixture.detectChanges();

    expect(fixture.componentInstance.view()).toBe('challenges');
  });

  it('keeps the filter in the URL, so a reload opens the same list', async () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    value.set(snapshot());
    status.set('resolved');
    await answer({ theory: theory(), practical: practical() });

    await press('Ver desafíos con apelaciones', { theory: theory() });
    const narrowed = navigate.mock.lastCall?.[1];
    expect(narrowed?.queryParams).toEqual({ show: 'appeals' });
    expect(narrowed?.replaceUrl).toBe(true);

    button('Ver todos los desafíos')?.click();
    expect(navigate.mock.lastCall?.[1]?.queryParams).toEqual({ show: null });
  });

  it('says how many appeals are of challenges the table does not list, and leads to the queue', async () => {
    fixture.componentRef.setInput('show', 'appeals');
    value.set(snapshot());
    status.set('resolved');
    const gone = theory({
      totals: { openAppeals: 3, openAlerts: 0 },
      challenges: {
        content: [
          { challengeId: 'c2', openAppeals: 1, openAlerts: 0 },
          { challengeId: 'left-the-roadmap', openAppeals: 2, openAlerts: 0 },
        ],
        page: 0,
        size: 100,
        totalElements: 2,
        totalPages: 1,
      },
    });
    await answer({ theory: gone, practical: practical() });

    expect(fixture.componentInstance.tableRows().map(row => row['id'])).toEqual(['c2']);
    expect(text()).toContain('2 apelaciones son de desafíos que ya no están en el curso');
    const queue = (fixture.nativeElement as HTMLElement).querySelector('generic-callout a');
    expect(queue?.getAttribute('href')).toContain('/courses/cohort-1/grades/appeals');
    // The button counts the challenge outside the table too.
    fixture.componentInstance.view.set('challenges');
    fixture.detectChanges();
    expect(button('Ver desafíos con apelaciones (2)')?.disabled).toBe(false);
  });

  it('only informs, with no link, an account that may not answer appeals', async () => {
    granted = new Set(['readTheoreticalChallenges']);
    fixture.componentRef.setInput('show', 'appeals');
    value.set(snapshot());
    status.set('resolved');
    const gone = theory({
      challenges: {
        content: [{ challengeId: 'left-the-roadmap', openAppeals: 1, openAlerts: 0 }],
        page: 0,
        size: 100,
        totalElements: 1,
        totalPages: 1,
      },
    });
    await answer({ theory: gone });

    expect(text()).toContain('1 apelación es de un desafío que ya no está en el curso');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout a')).toBeNull();
  });

  it('still says it when no challenge of the course is in the table', async () => {
    fixture.componentRef.setInput('show', 'appeals');
    value.set({ ...snapshot(), columns: [], summary: summaryOf([]) });
    status.set('resolved');
    await answer({ theory: theory(), practical: practical() });

    expect(text()).toContain('1 apelación es de un desafío que ya no está en el curso');
  });

  it('says nothing about other appeals when the table lists every appealed challenge', async () => {
    fixture.componentRef.setInput('show', 'appeals');
    value.set(snapshot());
    status.set('resolved');
    await answer({ theory: theory(), practical: practical() });

    expect(fixture.componentInstance.appealsOutside()).toBe(0);
    expect(text()).not.toContain('ya no están en el curso');
  });

  it('keeps every challenge when an appealed quiz is linked to no challenge', async () => {
    value.set(snapshot());
    status.set('resolved');
    const unlinked = theory({
      challenges: {
        content: [{ challengeId: null, openAppeals: 1, openAlerts: 0 }],
        page: 0,
        size: 100,
        totalElements: 1,
        totalPages: 1,
      },
    });
    await answer({ theory: unlinked, practical: practical() });

    await press('Ver desafíos con apelaciones', { theory: unlinked });

    expect(fixture.componentInstance.tableRows().map(row => row['id'])).toEqual(['c2', 'c1']);
  });

  it('narrows the same challenges table to those with alerts in either backend', async () => {
    value.set(snapshot());
    status.set('resolved');
    await answer({ theory: theory(), practical: practical() });

    await press('Ver desafíos con alertas', { theory: theory(), practical: practical() });

    expect(fixture.componentInstance.columns().map(column => column.key)).toEqual([
      'challenge',
      'type',
      'submitted',
      'passed',
      'pending',
      'retest',
    ]);
    expect(fixture.componentInstance.tableRows().map(row => row['id'])).toEqual(['c2', 'c1']);
    expect(heading()).toBe('Desafíos con alertas');
    expect(text()).toContain('Una alerta no prueba una falta');
  });

  it('counts only the alerts a backend may show: null is not available, never zero', async () => {
    value.set(snapshot());
    status.set('resolved');
    const noIntegrity = theory({
      totals: { openAppeals: 1, openAlerts: null },
      challenges: {
        content: [{ challengeId: 'c2', openAppeals: 1, openAlerts: null }],
        page: 0,
        size: 100,
        totalElements: 1,
        totalPages: 1,
      },
    });
    await answer({ theory: noIntegrity, practical: practical() });

    expect(text()).toContain('Ver desafíos con alertas (1)');
    await press('Ver desafíos con alertas', { theory: noIntegrity, practical: practical() });
    expect(fixture.componentInstance.tableRows().map(row => row['id'])).toEqual(['c1']);
  });

  it('offers no alerts button when the account may not see alerts in any backend', async () => {
    // Without the practical evidence capability that summary is never read.
    granted = new Set(['readTheoreticalChallenges']);
    value.set(snapshot());
    status.set('resolved');
    await answer({ theory: theory({ totals: { openAppeals: 1, openAlerts: null } }) });

    expect(text()).toContain('Ver desafíos con apelaciones (1)');
    expect(text()).not.toContain('Ver desafíos con alertas');
    http().verify();
  });

  it('does not let a backend that fails hold the other one', async () => {
    value.set(snapshot());
    status.set('resolved');
    await answer({ theory: theory(), practical: 'error' });

    expect(text()).toContain('Ver desafíos con alertas (1)');
    await press('Ver desafíos con alertas', { theory: theory(), practical: 'error' });
    expect(fixture.componentInstance.narrowWait()).toBeNull();
    expect(fixture.componentInstance.tableRows().map(row => row['id'])).toEqual(['c2']);
  });

  it('offers a retry in place of the table when every summary it narrows by failed', async () => {
    value.set(snapshot());
    status.set('resolved');
    await answer({ theory: theory(), practical: practical() });

    await press('Ver desafíos con apelaciones', { theory: 'error' });

    expect(fixture.componentInstance.narrowWait()?.failed).toBe(true);
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();
  });

  it('offers neither list without the capability its screen asks for, and reads neither', () => {
    granted = new Set();
    value.set(snapshot());
    status.set('resolved');
    fixture.detectChanges();
    TestBed.tick();

    expect(text()).not.toContain('Ver desafíos con apelaciones');
    expect(text()).not.toContain('Ver desafíos con alertas');
    http().verify();
  });

  it('has no back link: it is a course tab of its own', () => {
    value.set(snapshot());
    status.set('resolved');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('app-back-link')).toBeNull();
  });

  it('renders the table in the page body, not in the header actions slot', () => {
    value.set(snapshot());
    status.set('resolved');
    fixture.detectChanges();

    // app-page projects anything matching [actions] into its header; the table binds [actions].
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-table')).not.toBeNull();
    expect(host.querySelector('header generic-table')).toBeNull();
  });

  it('has one search, the page one: the table does not add its own', () => {
    value.set(snapshot());
    status.set('resolved');
    fixture.detectChanges();

    // The kit table searches by default, and only within the page it shows.
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelectorAll('generic-search-field').length).toBe(1);
    expect(host.querySelector('generic-table input')).toBeNull();
  });

  it('opens the tracking of a challenge in this course', () => {
    value.set(snapshot());
    status.set('resolved');
    fixture.detectChanges();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    fixture.componentInstance.open({ id: 'c1' });

    expect(navigate).toHaveBeenCalledWith(['/challenges', 'c1', 'tracking'], {
      queryParams: { cohortId: 'cohort-1' },
    });
  });

  it('opens the integrity review of a theoretical challenge under its alerts', async () => {
    value.set(snapshot());
    status.set('resolved');
    await answer({ theory: theory(), practical: practical() });
    await press('Ver desafíos con alertas', { theory: theory(), practical: practical() });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const rows = fixture.componentInstance.tableRows();

    fixture.componentInstance.open(rows.find(row => row['id'] === 'c2')!);
    expect(navigate.mock.lastCall).toEqual([
      ['/challenges/theoretical/integrity'],
      { queryParams: { cohortId: 'cohort-1', challengeId: 'c2' } },
    ]);

    // A practical challenge has no review of its own: its tracking shows the evidence.
    fixture.componentInstance.open(rows.find(row => row['id'] === 'c1')!);
    expect(navigate.mock.lastCall).toEqual([
      ['/challenges', 'c1', 'tracking'],
      { queryParams: { cohortId: 'cohort-1' } },
    ]);
  });

  it('opens the tracking when a row is clicked, and names the button "Ver seguimiento"', () => {
    value.set(snapshot());
    status.set('resolved');
    fixture.detectChanges();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    expect(fixture.componentInstance.actions()[0].label).toBe('Ver seguimiento');
    const firstCell = (fixture.nativeElement as HTMLElement).querySelector('tbody tr td');
    (firstCell as HTMLElement).click();

    expect(navigate).toHaveBeenCalledWith(['/challenges', 'c2', 'tracking'], {
      queryParams: { cohortId: 'cohort-1' },
    });
  });

  it('shows the counts as badges, the pending ones in their own column sorted first', () => {
    value.set(snapshot());
    status.set('resolved');
    fixture.detectChanges();

    const rows = (fixture.nativeElement as HTMLElement).querySelectorAll('tbody tr');
    const badges = (row: Element): string[] =>
      Array.from(row.querySelectorAll('generic-badge'), badge => badge.textContent?.trim() ?? '');
    // The cell template receives the whole row: each badge shows its own count, never the row object.
    expect(badges(rows[0])).toEqual(['1', '0', '1']);
    expect(badges(rows[1])).toEqual(['0', '0', '0']);
    expect(text()).toContain('Pendientes de corregir');
    // The header shows the order the table opens with: the most pending first.
    expect(fixture.componentInstance.sortKey()).toBe('pending');
    expect(fixture.componentInstance.sortDir()).toBe('desc');
  });

  it('pages the challenges twenty at a time', () => {
    const ids = Array.from({ length: 24 }, (_, i) => 'c' + i);
    value.set({
      columns: ids.map(id => column(id, 'Challenge ' + id, 'PRACTICAL')),
      summary: summaryOf(ids.map(id => challengeFigures(id, 'Challenge ' + id))),
    });
    status.set('resolved');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelectorAll('tbody tr').length).toBe(20);
  });

  it('says so when the course has no challenges', () => {
    value.set({ columns: [], summary: summaryOf([]) });
    status.set('resolved');
    fixture.detectChanges();

    expect(text()).toContain('Este curso todavía no tiene desafíos');
  });

  describe('the retest of each challenge', () => {
    const retestOf = (id: string): Record<string, unknown> | undefined =>
      fixture.componentInstance.tableRows().find(row => row['id'] === id);

    function show(...entries: CohortRetestEntry[]): void {
      overview.set({ challenges: entries });
      value.set(snapshot());
      status.set('resolved');
      fixture.detectChanges();
    }

    it('reads the overview of the course once, with the cohort of the page', () => {
      show(retestEntry());

      expect(cohortOverview).toHaveBeenCalledTimes(1);
      expect(cohortOverview).toHaveBeenCalledWith('cohort-1');
    });

    it('says how many attempts have a version before and leads to the retest', () => {
      show(retestEntry({ outdated: 4 }));

      expect(retestOf('c1')).toMatchObject({
        retest: '4 con versión anterior · Recorregir',
        retestKind: 'outdated',
      });
      const link = (fixture.nativeElement as HTMLElement).querySelector(
        'a[href="/challenges/practical/retest/c1"]',
      );
      expect(link?.textContent).toContain('Recorregir');
    });

    it('says how far a running batch is', () => {
      show(retestEntry({ openBatchId: 'b1', openBatchPhase: 'RUNNING', done: 3, total: 10 }));

      expect(retestOf('c1')).toMatchObject({
        retest: 'Recorrigiendo 3/10',
        retestKind: 'running',
        retestBatch: 'b1',
      });
    });

    it('says the AI is scoring, with no action to take', () => {
      show(retestEntry({ openBatchId: 'b1', openBatchPhase: 'AWAITING_AI', outdated: 2 }));

      expect(retestOf('c1')).toMatchObject({
        retest: 'La IA está por puntuar',
        retestKind: 'awaitingAi',
      });
      expect(
        (fixture.nativeElement as HTMLElement).querySelector(
          'a[href^="/challenges/practical/retest/c1"]',
        ),
      ).toBeNull();
    });

    it('says a batch is ready to confirm and opens it', () => {
      show(retestEntry({ openBatchId: 'b1', openBatchPhase: 'READY', outdated: 2 }));

      expect(retestOf('c1')).toMatchObject({
        retest: 'Listo para confirmar',
        retestKind: 'ready',
        retestBatch: 'b1',
      });
      expect(
        (fixture.nativeElement as HTMLElement).querySelector(
          'a[href="/challenges/practical/retest/c1?batch=b1"]',
        ),
      ).not.toBeNull();
    });

    it('shows no label when there is nothing to say or the overview cannot be read', () => {
      cohortOverview.mockReturnValueOnce(throwError(() => new Error('404')));
      show(retestEntry({ outdated: 4 }));

      expect(retestOf('c1')).toMatchObject(noRetest);
      expect(retestOf('c2')).toMatchObject(noRetest);
    });

    describe('while a batch runs', () => {
      afterEach(() => vi.useRealTimers());

      async function refreshAfter5Seconds(entry: CohortRetestEntry): Promise<void> {
        // The page the suite already built would read the overview too: only the one under the fake clock counts.
        fixture.destroy();
        vi.useFakeTimers();
        fixture = TestBed.createComponent(CohortSubmissionsPageComponent);
        show(entry);
        await vi.advanceTimersByTimeAsync(5_000);
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(0);
      }

      it('reads the overview again every five seconds', async () => {
        await refreshAfter5Seconds(
          retestEntry({ openBatchId: 'b1', openBatchPhase: 'RUNNING', done: 1, total: 4 }),
        );

        expect(cohortOverview).toHaveBeenCalledTimes(2);
      });

      it('does not read it again when no batch is running', async () => {
        await refreshAfter5Seconds(retestEntry({ outdated: 3 }));

        expect(cohortOverview).toHaveBeenCalledTimes(1);
      });

      it('stops reading it when the page is destroyed', async () => {
        await refreshAfter5Seconds(retestEntry({ openBatchId: 'b1', openBatchPhase: 'RUNNING' }));
        fixture.destroy();
        cohortOverview.mockClear();

        await vi.advanceTimersByTimeAsync(20_000);

        expect(cohortOverview).not.toHaveBeenCalled();
      });
    });
  });

  it('offers a retry when the summary cannot be read', () => {
    status.set('error');
    fixture.detectChanges();

    const alert = (fixture.nativeElement as HTMLElement).querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('No se pudieron cargar las entregas');
  });

  it('reads the summary again when the retry is pressed', () => {
    status.set('error');
    fixture.detectChanges();

    fixture.debugElement.query(By.css('app-error-state')).triggerEventHandler('retry');

    expect(reload).toHaveBeenCalledTimes(1);
  });
});
