import { ComponentFixture, TestBed } from '@angular/core/testing';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { disclosureToggle, isDisclosureOpen } from '../../../../testing/disclosure.testing';
import { CohortPracticalSummary } from '../../data-access/cohort-practical-summary.models';
import { CohortPracticalSummaryComponent } from './cohort-practical-summary.component';

const summary = (overrides: Partial<CohortPracticalSummary> = {}): CohortPracticalSummary => ({
  courseId: 'cohort-1',
  generatedAt: '2026-10-31T12:00:00Z',
  status: 'AVAILABLE',
  attempts: { total: 120, submitted: 96, inProgress: 18, late: 9, pendingReview: 14 },
  timeToSubmitMinutes: { average: 142, median: 130 },
  tutor: { studentsUsing: 31, interactionsTotal: 540, averagePerAttempt: 4.5 },
  challenges: [
    { challengeId: 'ch-1', title: null, submitted: 30, late: 3, averageScore: 72.1 },
    { challengeId: 'ch-2', title: 'Refactor', submitted: 12, late: 0, averageScore: null },
  ],
  ...overrides,
});

describe('CohortPracticalSummaryComponent', () => {
  let fixture: ComponentFixture<CohortPracticalSummaryComponent>;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  /** Text of the stat whose label is `label`, whatever order the kit prints label and value. */
  const statNamed = (label: string): string =>
    Array.from(root().querySelectorAll('generic-stat'))
      .map(stat => (stat.textContent ?? '').replace(/\s+/g, ' ').trim())
      .find(content => content.includes(label)) ?? '';

  const summaryLine = (): string =>
    (root().querySelector('.tpi-disc-sum')?.textContent ?? '').trim();

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortPracticalSummaryComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortPracticalSummaryComponent);
  });

  function show(inputs: {
    state: 'loading' | 'error' | 'ready';
    summary?: CohortPracticalSummary;
    forbidden?: boolean;
    titles?: Record<string, string>;
  }): void {
    fixture.componentRef.setInput('state', inputs.state);
    fixture.componentRef.setInput('summary', inputs.summary);
    fixture.componentRef.setInput('forbidden', inputs.forbidden ?? false);
    fixture.componentRef.setInput('titles', inputs.titles ?? {});
    fixture.detectChanges();
  }

  it('loading_keepsTheTitleShowsSkeletonsAndAnnouncesTheState', () => {
    show({ state: 'loading' });

    expect(root().querySelector('h2 .title-text')?.textContent).toContain('Prácticos');
    expect(summaryLine()).toBe('Cargando…');
    expect(root().querySelectorAll('generic-skeleton').length).toBeGreaterThan(0);
    expect(root().querySelector('[role="status"]')?.textContent).toContain(
      'Cargando los prácticos',
    );
    expect(root().querySelector('generic-stat')).toBeNull();
  });

  it('ready_startsClosedWithSubmittedAndLateInItsSummaryLine', () => {
    show({ state: 'ready', summary: summary() });

    expect(isDisclosureOpen(root())).toBe(false);
    expect(summaryLine()).toBe('Entregados: 96 de 120 · Tardías: 9');
  });

  it('ready_opensFromItsTitleButton', () => {
    show({ state: 'ready', summary: summary() });

    disclosureToggle(root())?.click();
    fixture.detectChanges();

    expect(isDisclosureOpen(root())).toBe(true);
  });

  it('ready_showsTheAttemptCounts', () => {
    show({ state: 'ready', summary: summary() });

    expect(statNamed('Entregados')).toContain('96');
    expect(statNamed('En curso')).toContain('18');
    expect(statNamed('Tardías')).toContain('9');
    expect(statNamed('A revisar')).toContain('14');
  });

  it('ready_namesTheSourceOfTheLateCountSoItIsNotMixedWithAnotherRule', () => {
    show({ state: 'ready', summary: summary() });

    expect(statNamed('Tardías')).toContain('Prácticos');
  });

  it('ready_showsTheTimeToSubmitInHoursAndMinutes', () => {
    show({ state: 'ready', summary: summary() });

    expect(statNamed('Tiempo de entrega, promedio')).toContain('2 h 22 min');
    expect(statNamed('Tiempo de entrega, mediana')).toContain('2 h 10 min');
  });

  it('ready_underAnHourShowsOnlyMinutesAndWithoutSubmissionsSaysSo', () => {
    show({
      state: 'ready',
      summary: summary({ timeToSubmitMinutes: { average: 45.4, median: null } }),
    });

    expect(statNamed('Tiempo de entrega, promedio')).toContain('45 min');
    expect(statNamed('Tiempo de entrega, mediana')).toContain('Sin entregas');
  });

  it('ready_aWholeNumberOfHoursDropsTheZeroMinutes', () => {
    show({
      state: 'ready',
      summary: summary({ timeToSubmitMinutes: { average: 120, median: 60 } }),
    });

    expect(statNamed('Tiempo de entrega, promedio')).toContain('2 h');
    expect(statNamed('Tiempo de entrega, promedio')).not.toContain('0 min');
    expect(statNamed('Tiempo de entrega, mediana')).toContain('1 h');
  });

  it('ready_showsTutorUsageByCountNeverByContent', () => {
    show({ state: 'ready', summary: summary() });

    expect(statNamed('Alumnos que usaron el tutor')).toContain('31');
    expect(statNamed('Consultas al tutor')).toContain('540');
    expect(statNamed('Consultas por intento')).toContain('4,5');
  });

  it('ready_aFigureThePracticalServiceDidNotSendIsNotAvailableNeverZero', () => {
    const base = summary();
    show({
      state: 'ready',
      summary: summary({ attempts: { ...base.attempts, late: null } }),
    });

    expect(statNamed('Tardías')).toContain('No disponible');
    expect(summaryLine()).toContain('Tardías: No disponible');
  });

  it('challenges_listEachOneWithItsTitleOrTheOneOfTheGradebook', () => {
    show({ state: 'ready', summary: summary(), titles: { 'ch-1': 'API REST' } });

    const rows = Array.from(root().querySelectorAll('tbody tr')).map(tr =>
      (tr.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
    expect(rows[0]).toContain('API REST');
    expect(rows[0]).toContain('72,1');
    // The service sends the title of the second one itself.
    expect(rows[1]).toContain('Refactor');
    expect(rows[1]).toContain('Sin datos');
  });

  it('challenges_showTenPerPageSoTheSectionKeepsItsHeight', () => {
    const challenges = Array.from({ length: 23 }, (_, index) => ({
      challengeId: `ch-${index + 1}`,
      title: `Practical ${index + 1}`,
      submitted: 1,
      late: 0,
      averageScore: 50,
    }));
    show({ state: 'ready', summary: summary({ challenges }) });

    const table = root().querySelector('generic-table');
    const rows = Array.from(table?.querySelectorAll('tbody tr') ?? []);
    expect(rows.length).toBe(10);
    expect(rows[0].textContent).toContain('Practical 1');
    expect(table?.querySelector('generic-pagination, nav')).not.toBeNull();
  });

  it('challenges_nobodyNamedThem_areNumberedNeverShownAsRawIds', () => {
    show({ state: 'ready', summary: summary() });

    const first = root().querySelector('tbody tr')?.textContent ?? '';
    expect(first).toContain('Práctico 1');
    expect(first).not.toContain('ch-1');
  });

  it('shows the pending AI counters of the course', () => {
    show({
      state: 'ready',
      summary: summary({
        challenges: [
          {
            challengeId: 'ch-1',
            title: 'API REST',
            submitted: 30,
            late: 3,
            averageScore: 72.1,
            aiPending: 4,
            aiReviewRequired: 2,
            teacherKeyFallbacks: 5,
          },
          { challengeId: 'ch-2', title: 'Refactor', submitted: 12, late: 0, averageScore: null },
        ],
      }),
    });

    const rows = Array.from(root().querySelectorAll('tbody tr')).map(tr =>
      (tr.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
    expect(rows[0]).toContain('4 con IA pendiente');
    expect(rows[0]).toContain('2 esperan tu revisión');
    expect(rows[0]).toContain('Tu key falló 5 veces');
    expect(rows[1]).not.toContain('con IA pendiente');
  });

  it('noData_explainsThereAreNoAttemptsYetAndDrawsNoNumbers', () => {
    show({ state: 'ready', summary: summary({ status: 'NO_DATA' }) });

    expect(root().querySelector('generic-empty-state')).not.toBeNull();
    expect(root().querySelector('generic-stat')).toBeNull();
    expect(summaryLine()).toBe('Sin entregas todavía');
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

    expect(root().querySelector('app-error-state button')).toBeNull();
    expect(root().textContent).toContain('No tenés acceso');
  });
});
