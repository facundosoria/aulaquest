import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { disclosureToggle, isDisclosureOpen } from '../../../../testing/disclosure.testing';
import { DashboardAccessibleChartComponent } from '../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import { CourseGradesSummaryView } from '../../data-access/cohort-grades-summary.models';
import { CohortGradesSummaryComponent } from './cohort-grades-summary.component';

const summary = (overrides: Partial<CourseGradesSummaryView> = {}): CourseGradesSummaryView => ({
  courseId: 'cohort-1',
  generatedAt: '2026-10-31T12:00:00Z',
  status: 'AVAILABLE',
  source: 'engine',
  rule: 'AVERAGE_MANDATORY',
  approvalThreshold: 60,
  students: {
    total: 40,
    approved: 22,
    failed: 6,
    inProgress: 8,
    notStarted: 4,
    pendingCorrectionAttempts: 7,
  },
  finalScore: {
    average: 68.4,
    median: 70,
    distribution: { '0-19': 1, '20-39': 3, '40-59': 6, '60-79': 18, '80-100': 12 },
  },
  challenges: [],
  ...overrides,
});

describe('CohortGradesSummaryComponent', () => {
  let fixture: ComponentFixture<CohortGradesSummaryComponent>;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  /** Text of the stat whose label is `label`, whatever order the kit prints label and value. */
  const statNamed = (label: string): string =>
    Array.from(root().querySelectorAll('generic-stat'))
      .map(stat => (stat.textContent ?? '').replace(/\s+/g, ' ').trim())
      .find(content => content.includes(label)) ?? '';

  /** The line under the title of the section while it is closed. */
  const summaryLine = (): string =>
    (root().querySelector('.tpi-disc-sum')?.textContent ?? '').trim();

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortGradesSummaryComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortGradesSummaryComponent);
  });

  function show(inputs: {
    state: 'loading' | 'error' | 'ready';
    summary?: CourseGradesSummaryView;
    forbidden?: boolean;
  }): void {
    fixture.componentRef.setInput('state', inputs.state);
    fixture.componentRef.setInput('summary', inputs.summary);
    fixture.componentRef.setInput('forbidden', inputs.forbidden ?? false);
    fixture.detectChanges();
  }

  it('loading_keepsTheTitleShowsSkeletonsAndAnnouncesTheState', () => {
    show({ state: 'loading' });

    expect(root().querySelector('h2 .title-text')?.textContent).toContain('Notas y aprobación');
    expect(summaryLine()).toBe('Cargando…');
    expect(root().querySelectorAll('generic-skeleton').length).toBeGreaterThan(0);
    expect(root().querySelector('[role="status"]')?.textContent).toContain('Cargando las notas');
    expect(root().querySelector('generic-stat')).toBeNull();
  });

  it('ready_startsClosedWithApprovedAndPendingInItsSummaryLine', () => {
    show({ state: 'ready', summary: summary() });

    expect(isDisclosureOpen(root())).toBe(false);
    expect(summaryLine()).toBe('Aprobados: 22 de 40 · A corregir: 7');
  });

  it('ready_opensFromItsTitleButton', () => {
    show({ state: 'ready', summary: summary() });

    disclosureToggle(root())?.click();
    fixture.detectChanges();

    expect(isDisclosureOpen(root())).toBe(true);
  });

  it('ready_showsEachCourseStatusWithItsCount', () => {
    show({ state: 'ready', summary: summary() });

    expect(statNamed('Aprobados')).toContain('22');
    expect(statNamed('Desaprobados')).toContain('6');
    expect(statNamed('En curso')).toContain('8');
    expect(statNamed('Sin empezar')).toContain('4');
    expect(statNamed('Intentos a corregir')).toContain('7');
  });

  it('ready_explainsTheApprovedShareOfTheCohort', () => {
    show({ state: 'ready', summary: summary() });

    expect(statNamed('Aprobados')).toContain('55');
    expect(statNamed('Aprobados')).toContain('40');
  });

  it('ready_showsAverageAndMedianOfTheFinalScore', () => {
    show({ state: 'ready', summary: summary() });

    expect(statNamed('Promedio')).toContain('68,4');
    expect(statNamed('Mediana')).toContain('70');
  });

  it('ready_withoutAnyFinalScoreSaysSoInsteadOfDrawingZero', () => {
    const empty = summary().finalScore;
    show({
      state: 'ready',
      summary: summary({
        finalScore: {
          ...empty,
          average: null,
          median: null,
          distribution: { '0-19': 0, '20-39': 0, '40-59': 0, '60-79': 0, '80-100': 0 },
        },
      }),
    });

    expect(statNamed('Promedio')).toContain('Sin notas');
    expect(statNamed('Mediana')).toContain('Sin notas');
    expect(statNamed('Promedio')).not.toMatch(/\b0\b/);
  });

  it('ready_drawsTheDistributionWithItsTextAlternative', () => {
    show({ state: 'ready', summary: summary() });

    const chart = fixture.debugElement.query(By.directive(DashboardAccessibleChartComponent))
      .componentInstance as DashboardAccessibleChartComponent;
    expect(chart.chartData()).toEqual([
      { label: '0-19', value: 1 },
      { label: '20-39', value: 3 },
      { label: '40-59', value: 6 },
      { label: '60-79', value: 18 },
      { label: '80-100', value: 12 },
    ]);
    expect(chart.caption()).toContain('Distribución');
  });

  it('noData_explainsThereIsNothingToGradeYetAndDrawsNoNumbers', () => {
    show({ state: 'ready', summary: summary({ status: 'NO_DATA' }) });

    expect(root().querySelector('generic-empty-state')).not.toBeNull();
    expect(root().querySelector('generic-stat')).toBeNull();
    expect(summaryLine()).toBe('Sin notas todavía');
  });

  it('ready_namesTheEngineAsTheSource', () => {
    show({ state: 'ready', summary: summary({ source: 'engine' }) });

    // Motor adds the cohort up, so nothing says the browser did it nor warns about a large cohort.
    expect(root().textContent).not.toContain('Calculado en el navegador');
    expect(root().querySelector('generic-callout')).toBeNull();
    expect(root().textContent).toContain('Datos al');
  });

  it('challenges_listEachOneInRoadmapOrderWithTheirFigures', () => {
    show({
      state: 'ready',
      summary: summary({
        challenges: [
          {
            challengeId: 'c2',
            title: 'Quiz 2',
            mandatory: false,
            approvalRatePct: 66.7,
            averageAttempts: 1.5,
            avgResolutionSeconds: null,
            lateSubmissions: null,
            pendingCorrection: 2,
            annulledAttempts: null,
            submitted: 0,
            passed: 0,
            failed: 0,
          },
          {
            challengeId: 'c1',
            title: 'Quiz 1',
            mandatory: true,
            approvalRatePct: null,
            averageAttempts: null,
            avgResolutionSeconds: null,
            lateSubmissions: null,
            pendingCorrection: 0,
            annulledAttempts: null,
            submitted: 0,
            passed: 0,
            failed: 0,
          },
        ],
      }),
    });

    const rows = Array.from(root().querySelectorAll('tbody tr')).map(tr =>
      (tr.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
    expect(rows[0]).toContain('Quiz 2');
    expect(rows[0]).toContain('66,7');
    expect(rows[0]).toContain('1,5');
    expect(rows[1]).toContain('Quiz 1');
    // Nobody has a verdict on Quiz 1: it says so, it does not draw 0 %.
    expect(rows[1]).toContain('Sin datos');
  });

  it('challenges_showTenPerPageSoTheSectionKeepsItsHeight', () => {
    const challenges = Array.from({ length: 23 }, (_, index) => ({
      challengeId: `c${index + 1}`,
      title: `Challenge ${index + 1}`,
      mandatory: false,
      approvalRatePct: 50,
      averageAttempts: 1,
      avgResolutionSeconds: null,
      lateSubmissions: null,
      pendingCorrection: 0,
      annulledAttempts: null,
      submitted: 0,
      passed: 0,
      failed: 0,
    }));
    show({ state: 'ready', summary: summary({ challenges }) });

    const table = root().querySelector('.challenges');
    const rows = Array.from(table?.querySelectorAll('tbody tr') ?? []);
    expect(rows.length).toBe(10);
    expect(rows[0].textContent).toContain('Challenge 1');
    expect(table?.querySelector('generic-pagination, nav')).not.toBeNull();
  });

  it('challenges_withoutAnyChallenge_drawsNoDifficultyTable', () => {
    show({ state: 'ready', summary: summary({ challenges: [] }) });

    expect(root().querySelector('tbody tr')).toBeNull();
  });

  it('heatmap_isDrawnOnlyWhenThePageGivesTheGradebook', () => {
    show({ state: 'ready', summary: summary() });
    expect(root().querySelector('app-cohort-grades-heatmap')).toBeNull();

    fixture.componentRef.setInput('gradebook', { columns: [], rows: [] });
    fixture.detectChanges();
    expect(root().querySelector('app-cohort-grades-heatmap')).not.toBeNull();
  });

  it('error_replacesTheSectionWithARetryableError', () => {
    let retried = 0;
    fixture.componentInstance.retry.subscribe(() => retried++);
    show({ state: 'error' });

    expect(root().querySelector('app-cohort-summary-section')).toBeNull();
    const button = root().querySelector<HTMLButtonElement>('app-error-state button');
    expect(button).not.toBeNull();
    button?.click();
    expect(retried).toBe(1);
  });

  it('forbidden_explainsTheMissingAccessWithoutOfferingARetry', () => {
    show({ state: 'error', forbidden: true });

    expect(root().querySelector('app-error-state')).not.toBeNull();
    expect(root().querySelector('app-error-state button')).toBeNull();
    expect(root().textContent).toContain('No tenés acceso');
  });
});
