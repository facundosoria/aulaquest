import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { disclosureToggle, isDisclosureOpen } from '../../../../testing/disclosure.testing';
import { RoadmapCohortProgress } from '../../data-access/cohort-progress.models';
import { CohortProgressSummaryComponent } from './cohort-progress-summary.component';

const progress = (overrides: Partial<RoadmapCohortProgress> = {}): RoadmapCohortProgress => ({
  courseId: 'cohort-1',
  roadmapId: 'roadmap-1',
  generatedAt: '2026-10-25T18:00:00Z',
  status: 'AVAILABLE',
  totalEnrolled: 38,
  activeLast7Days: 29,
  xp: { total: 31160, average: 820.5, median: 790, p10: 200, p90: 1500 },
  nodes: { completedPctAverage: 46.3, byStatus: { completed: 120, enabled: null, blocked: null } },
  period: null,
  ...overrides,
});

const PERIOD = { from: '2026-08-03', to: '2026-10-25' };

describe('CohortProgressSummaryComponent', () => {
  let fixture: ComponentFixture<CohortProgressSummaryComponent>;

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  /** Text of the stat whose label is `label`, whatever order the kit prints label and value. */
  const statNamed = (label: string): string =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('generic-stat'))
      .map(stat => (stat.textContent ?? '').replace(/\s+/g, ' ').trim())
      .find(content => content.includes(label)) ?? '';

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortProgressSummaryComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortProgressSummaryComponent);
  });

  function show(inputs: {
    state: 'loading' | 'error' | 'ready';
    progress?: RoadmapCohortProgress;
    forbidden?: boolean;
  }): void {
    fixture.componentRef.setInput('state', inputs.state);
    fixture.componentRef.setInput('progress', inputs.progress);
    fixture.componentRef.setInput('forbidden', inputs.forbidden ?? false);
    fixture.detectChanges();
  }

  /** The line under the title of the section while it is closed. */
  const summaryLine = (): string =>
    (
      (fixture.nativeElement as HTMLElement).querySelector('.tpi-disc-sum')?.textContent ?? ''
    ).trim();

  it('loading_keepsTheTitleShowsSkeletonsAndAnnouncesTheState', () => {
    // GIVEN / WHEN
    show({ state: 'loading' });

    // THEN
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('h2 .title-text')?.textContent).toContain('Avance y actividad');
    expect(summaryLine()).toBe('Cargando…');
    expect(el.querySelectorAll('generic-skeleton').length).toBe(3);
    expect(el.querySelector('[role="status"]')?.textContent).toContain('Cargando el avance');
    expect(el.querySelector('generic-stat')).toBeNull();
  });

  it('ready_startsClosedWithTheHeadlineNumbersInItsSummaryLine', () => {
    // GIVEN / WHEN
    show({ state: 'ready', progress: progress() });

    // THEN
    expect(isDisclosureOpen(fixture.nativeElement as HTMLElement)).toBe(false);
    expect(summaryLine()).toBe('Avance promedio: 46,3% · Activos en 7 días: 29');
  });

  it('ready_opensFromItsTitleButton', async () => {
    // GIVEN
    show({ state: 'ready', progress: progress() });
    const el = fixture.nativeElement as HTMLElement;

    // WHEN
    disclosureToggle(el)!.click();
    await fixture.whenStable();
    fixture.detectChanges();

    // THEN
    expect(isDisclosureOpen(el)).toBe(true);
  });

  it('ready_hiddenNumbers_neverWriteZeroInTheSummaryLine', () => {
    // GIVEN
    const noData = progress({ status: 'NO_DATA', activeLast7Days: null, xp: null, nodes: null });

    // WHEN
    show({ state: 'ready', progress: noData });

    // THEN
    expect(summaryLine()).toBe('Avance promedio: No disponible · Activos en 7 días: No disponible');
  });

  it('ready_available_showsEachNumberAsRoadmapSentIt', () => {
    // GIVEN / WHEN
    show({ state: 'ready', progress: progress() });

    // THEN
    expect(statNamed('Avance promedio')).toContain('46,3');
    expect(statNamed('XP promedio')).toContain('820,5');
    expect(statNamed('Activos en los últimos 7 días')).toContain('29');
    expect(statNamed('Activos en los últimos 7 días')).toContain('De 38 alumnos del roadmap');
    expect(text()).toContain('Datos de Roadmap al');
  });

  it('ready_realZeros_areDrawnAsZeroNotAsMissing', () => {
    // GIVEN: Roadmap calculated and the numbers are zero
    const zeros = progress({
      activeLast7Days: 0,
      xp: { total: 0, average: 0, median: 0, p10: 0, p90: 0 },
      nodes: { completedPctAverage: 0, byStatus: { completed: 0, enabled: null, blocked: null } },
    });

    // WHEN
    show({ state: 'ready', progress: zeros });

    // THEN
    expect(statNamed('Activos en los últimos 7 días')).toMatch(/\b0\b/);
    expect(statNamed('XP promedio')).toMatch(/\b0\b/);
    expect(text()).not.toContain('No disponible');
  });

  it('ready_noData_saysNotAvailableOnEachNumberAndGivesOneReason', () => {
    // GIVEN
    const noData = progress({ status: 'NO_DATA', activeLast7Days: null, xp: null, nodes: null });

    // WHEN
    show({ state: 'ready', progress: noData });

    // THEN
    expect(statNamed('Avance promedio')).toContain('No disponible');
    expect(statNamed('XP promedio')).toContain('No disponible');
    expect(statNamed('Activos en los últimos 7 días')).toContain('No disponible');
    const reasons = text().split('Todavía no hay actividad ni nodos completados').length - 1;
    expect(reasons).toBe(1);
  });

  it('ready_insufficientSample_explainsTheRuleAndShowsNoNumber', () => {
    // GIVEN
    const small = progress({
      status: 'INSUFFICIENT_SAMPLE',
      totalEnrolled: 3,
      activeLast7Days: null,
      xp: null,
      nodes: {
        completedPctAverage: null,
        byStatus: { completed: 7, enabled: null, blocked: null },
      },
    });

    // WHEN
    show({ state: 'ready', progress: small });

    // THEN
    expect(text()).toContain('Estadísticas no disponibles por la regla de muestra mínima.');
    expect(statNamed('XP promedio')).toContain('No disponible');
    expect(statNamed('XP promedio')).not.toMatch(/\b0\b/);
  });

  it('ready_availableButOneNumberMissing_explainsOnlyThatNumber', () => {
    // GIVEN: nobody sees nodes, so the average progress cannot be calculated
    const noNodes = progress({
      nodes: {
        completedPctAverage: null,
        byStatus: { completed: 0, enabled: null, blocked: null },
      },
    });

    // WHEN
    show({ state: 'ready', progress: noNodes });

    // THEN
    expect(statNamed('Avance promedio')).toContain('No disponible');
    expect(statNamed('Avance promedio')).toContain('El servicio no informó este dato.');
    expect(statNamed('XP promedio')).toContain('820,5');
  });

  it('ready_withPeriod_saysWhichNumbersAreOfThePeriodAndWhichAreCurrent', () => {
    // GIVEN / WHEN: Roadmap answered with the period it applied
    show({ state: 'ready', progress: progress({ period: PERIOD }) });

    // THEN
    expect(text()).toContain(
      'XP promedio del 03/08/2026 al 25/10/2026. ' +
        'Avance promedio y activos en 7 días son del momento.',
    );
    expect(statNamed('XP promedio')).toContain('XP neta ganada en el período');
    expect(statNamed('Avance promedio')).not.toContain('período');
  });

  it('ready_withPeriod_negativeNetXpIsDrawnAsItCame', () => {
    // GIVEN: a correction of a challenge passed before the period falls inside it
    const corrected = progress({
      period: PERIOD,
      xp: { total: -120, average: -4, median: 0, p10: -10, p90: 0 },
    });

    // WHEN
    show({ state: 'ready', progress: corrected });

    // THEN
    expect(statNamed('XP promedio')).toMatch(/-4\b/);
  });

  it('ready_withoutPeriod_saysTheXpIsCumulative', () => {
    // GIVEN / WHEN: Roadmap answered without a period
    show({ state: 'ready', progress: progress({ period: null }) });

    // THEN: the screen tells what Roadmap applied, not what was asked
    expect(text()).toContain(
      'XP promedio acumulada. Avance promedio y activos en 7 días son del momento.',
    );
    expect(statNamed('XP promedio')).not.toContain('período');
  });

  it('error_offersARetryThatAsksThePageToReadAgain', () => {
    // GIVEN
    show({ state: 'error' });
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);

    // WHEN
    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('app-error-state button')
      ?.click();

    // THEN: the error takes the place of the section, so it is not behind a closed one
    expect(text()).toContain('No pudimos cargar el avance');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-disclosure')).toBeNull();
    expect(retries).toBe(1);
  });

  it('error_forbidden_saysItAndOffersNoRetry', () => {
    // GIVEN / WHEN
    show({ state: 'error', forbidden: true });

    // THEN
    expect(text()).toContain('No tenés acceso a este avance');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-error-state button'),
    ).toBeNull();
  });
});
