import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { disclosureToggle, isDisclosureOpen } from '../../../../testing/disclosure.testing';
import { RoadmapXpTimeline } from '../../data-access/cohort-progress.models';
import { CohortXpTimelineComponent } from './cohort-xp-timeline.component';

const timeline = (overrides: Partial<RoadmapXpTimeline> = {}): RoadmapXpTimeline => ({
  courseId: 'cohort-1',
  generatedAt: '2026-10-25T18:00:00Z',
  granularity: 'week',
  from: '2026-10-12',
  to: '2026-10-25',
  status: 'AVAILABLE',
  points: [
    { period: '2026-W42', xpTotal: 900, activeStudents: 25 },
    { period: '2026-W43', xpTotal: 1200, activeStudents: 29 },
  ],
  ...overrides,
});

describe('CohortXpTimelineComponent', () => {
  let fixture: ComponentFixture<CohortXpTimelineComponent>;

  const el = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => el().textContent ?? '';

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortXpTimelineComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortXpTimelineComponent);
  });

  function show(inputs: {
    state: 'loading' | 'error' | 'ready';
    timeline?: RoadmapXpTimeline;
    forbidden?: boolean;
  }): void {
    fixture.componentRef.setInput('state', inputs.state);
    fixture.componentRef.setInput('timeline', inputs.timeline);
    fixture.componentRef.setInput('forbidden', inputs.forbidden ?? false);
    fixture.detectChanges();
  }

  /** The line under the title of the section while it is closed. */
  const summaryLine = (): string => (el().querySelector('.tpi-disc-sum')?.textContent ?? '').trim();

  /** Opens the section from its title button, as a person does. */
  async function openSection(): Promise<void> {
    disclosureToggle(el())!.click();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  it('loading_keepsTheTitleShowsASkeletonAndAnnouncesTheState', () => {
    // GIVEN / WHEN
    show({ state: 'loading' });

    // THEN
    expect(el().querySelector('h2 .title-text')?.textContent).toContain('XP generada por semana');
    expect(summaryLine()).toBe('Cargando…');
    expect(el().querySelector('generic-skeleton')).not.toBeNull();
    expect(el().querySelector('[role="status"]')?.textContent).toContain('Cargando la XP semanal');
    expect(el().querySelector('app-dashboard-accessible-chart')).toBeNull();
  });

  it('ready_startsClosedWithTheWeeksInItsSummaryLineAndNoChartYet', () => {
    // GIVEN / WHEN
    show({ state: 'ready', timeline: timeline() });

    // THEN: the chart is only drawn once the section is open, so it is measured on a visible box
    expect(isDisclosureOpen(el())).toBe(false);
    expect(summaryLine()).toBe('Últimas 2 semanas, hasta el 25 oct');
    expect(el().querySelector('app-dashboard-accessible-chart')).toBeNull();
  });

  it('ready_available_drawsTheChartOnceOpenWithItsPeriodAndNeverClaimsToFilterTheRest', async () => {
    // GIVEN
    show({ state: 'ready', timeline: timeline() });

    // WHEN
    await openSection();

    // THEN
    expect(isDisclosureOpen(el())).toBe(true);
    expect(el().querySelector('app-dashboard-accessible-chart')).not.toBeNull();
    expect(text()).toContain('Últimas 2 semanas, hasta el 25 oct.');
    expect(text()).toContain('Solo cambia la XP semanal y la asistencia del alumno elegido.');
    expect(text()).toContain('Datos de Roadmap al');
  });

  it('ready_available_namesTheChartAndItsTableWithThePeriod', async () => {
    // GIVEN
    show({ state: 'ready', timeline: timeline() });

    // WHEN
    await openSection();

    // THEN: the wrapper uses the caption as the accessible name of the chart and of the table
    const figure = el().querySelector('generic-chart, figure');
    expect(figure?.outerHTML ?? '').toContain('XP generada por semana en las últimas 2 semanas');
  });

  it('ready_available_givesTheTableTheWeekRangeTheXpAndTheActiveStudents', async () => {
    // GIVEN
    show({ state: 'ready', timeline: timeline() });
    await openSection();

    // WHEN: the person switches to the table
    const tableOption = Array.from(
      el().querySelectorAll<HTMLElement>('button, [role="radio"]'),
    ).find(option => /tabla/i.test(option.textContent ?? ''));
    tableOption?.click();
    fixture.detectChanges();

    // THEN
    const table = (el().querySelector('generic-table')?.textContent ?? '').replace(/\s+/g, ' ');
    expect(table).toContain('Semana 43 (19 oct – 25 oct)');
    expect(table).toContain('1.200');
    expect(table).toContain('Alumnos activos');
    expect(table).toContain('29');
  });

  it('ready_seriesOfOneStudent_namesTheStudentAndCountsNoActiveStudents', async () => {
    // GIVEN
    fixture.componentRef.setInput('student', 'Ada Lovelace');
    show({ state: 'ready', timeline: timeline() });
    await openSection();

    // WHEN
    const tableOption = Array.from(
      el().querySelectorAll<HTMLElement>('button, [role="radio"]'),
    ).find(option => /tabla/i.test(option.textContent ?? ''));
    tableOption?.click();
    fixture.detectChanges();

    // THEN
    expect(el().querySelector('h2 .title-text')?.textContent).toContain(
      'XP generada por semana: Ada Lovelace',
    );
    const table = (el().querySelector('generic-table')?.textContent ?? '').replace(/\s+/g, ' ');
    expect(table).toContain('1.200');
    expect(table).not.toContain('Alumnos activos');
  });

  it('ready_weekWithNegativeXp_isDrawnAtZeroAndTheTableAndCaptionKeepTheRealValue', async () => {
    // GIVEN: a correction took XP away from one student in week 42
    fixture.componentRef.setInput('student', 'Ada Lovelace');
    show({
      state: 'ready',
      timeline: timeline({
        points: [
          { period: '2026-W42', xpTotal: -20, activeStudents: null },
          { period: '2026-W43', xpTotal: 1200, activeStudents: null },
        ],
      }),
    });
    await openSection();

    // THEN: the chart never gets a negative value, the caption says where the real one is
    const chart = (
      fixture.componentInstance as unknown as { chartData: () => { value: number }[] }
    ).chartData();
    expect(chart.map(point => point.value)).toEqual([0, 1200]);
    expect(el().querySelector('generic-chart, figure')?.outerHTML ?? '').toContain(
      'el valor real está en la tabla',
    );

    // WHEN: the person switches to the table
    Array.from(el().querySelectorAll<HTMLElement>('button, [role="radio"]'))
      .find(option => /tabla/i.test(option.textContent ?? ''))
      ?.click();
    fixture.detectChanges();

    // THEN
    const table = (el().querySelector('generic-table')?.textContent ?? '').replace(/\s+/g, ' ');
    expect(table).toMatch(/-\s?20/);
  });

  it('ready_noNegativeWeek_leavesTheCaptionAsItWas', async () => {
    // GIVEN / WHEN
    show({ state: 'ready', timeline: timeline() });
    await openSection();

    // THEN
    expect(el().querySelector('generic-chart, figure')?.outerHTML ?? '').not.toContain(
      'valor real',
    );
  });

  it('ready_available_keepsTheChartAndItsSelectedTableViewWhenTheSectionCloses', async () => {
    show({ state: 'ready', timeline: timeline() });
    await openSection();

    const chart = el().querySelector('app-dashboard-accessible-chart');
    const tableOption = Array.from(
      el().querySelectorAll<HTMLElement>('button, [role="radio"]'),
    ).find(option => /tabla/i.test(option.textContent ?? ''));
    tableOption?.click();
    fixture.detectChanges();
    disclosureToggle(el())!.click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(isDisclosureOpen(el())).toBe(false);
    expect(el().querySelector('app-dashboard-accessible-chart')).toBe(chart);
    expect(el().querySelector('generic-table')).not.toBeNull();
  });

  it('ready_noData_saysThereIsNoXpInsteadOfDrawingZeros', () => {
    // GIVEN
    show({ state: 'ready', timeline: timeline({ status: 'NO_DATA', points: [] }) });

    // THEN: the summary line says it, and the section explains it once opened
    expect(summaryLine()).toBe('Todavía no hay XP en estas semanas');
    expect(text()).toContain('Cuando los alumnos empiecen a sumar XP');
    expect(text()).toContain('Datos de Roadmap al');
    expect(el().querySelector('app-dashboard-accessible-chart')).toBeNull();
  });

  it('ready_insufficientSample_explainsTheRuleAndDrawsNothing', () => {
    // GIVEN
    const hidden = timeline({
      status: 'INSUFFICIENT_SAMPLE',
      points: [{ period: '2026-W43', xpTotal: null, activeStudents: null }],
    });

    // WHEN
    show({ state: 'ready', timeline: hidden });

    // THEN
    expect(text()).toContain('Serie no disponible por la regla de muestra mínima');
    expect(el().querySelector('app-dashboard-accessible-chart')).toBeNull();
  });

  it('ready_unreadablePoints_saysSoInsteadOfDrawingThem', () => {
    // GIVEN
    const odd = timeline({ points: [{ period: 'semana-43', xpTotal: 5, activeStudents: 1 }] });

    // WHEN
    show({ state: 'ready', timeline: odd });

    // THEN
    expect(text()).toContain('No pudimos leer la serie');
    expect(el().querySelector('app-dashboard-accessible-chart')).toBeNull();
  });

  it('startOpen_opensTheSectionAndMountsTheChartWithoutAClick', async () => {
    // GIVEN
    fixture.componentRef.setInput('startOpen', true);

    // WHEN
    show({ state: 'ready', timeline: timeline() });
    await fixture.whenStable();
    fixture.detectChanges();

    // THEN
    expect(isDisclosureOpen(el())).toBe(true);
    expect(el().querySelector('app-dashboard-accessible-chart')).not.toBeNull();
  });

  it('startOpen_leavesTheReaderFreeToCloseTheSectionAndKeepsTheChart', async () => {
    // GIVEN
    fixture.componentRef.setInput('startOpen', true);
    show({ state: 'ready', timeline: timeline() });
    await fixture.whenStable();
    fixture.detectChanges();
    const chart = el().querySelector('app-dashboard-accessible-chart');

    // WHEN
    await openSection();

    // THEN
    expect(isDisclosureOpen(el())).toBe(false);
    expect(el().querySelector('app-dashboard-accessible-chart')).toBe(chart);
  });

  it('own_speaksToTheReaderInTheTitlePeriodAndCaption', async () => {
    // GIVEN: the page also passes the name; the own texts never use it
    fixture.componentRef.setInput('own', true);
    fixture.componentRef.setInput('student', 'Ada Lovelace');
    show({ state: 'ready', timeline: timeline() });

    // WHEN
    await openSection();

    // THEN
    expect(el().querySelector('h2 .title-text')?.textContent).toContain('Tu XP por semana');
    expect(text()).not.toContain('Ada Lovelace');
    expect(text()).toContain('Últimas 2 semanas, hasta el 25 oct.');
    expect(text()).not.toContain('alumno elegido');
    const figure = el().querySelector('generic-chart, figure')?.outerHTML ?? '';
    expect(figure).toContain('Tu XP por semana en las últimas 2 semanas');
    expect(figure).not.toContain('XP generada por semana');
  });

  it('showFilters_rendersUnitAndTargetSelects_andEmitsChanges', async () => {
    // GIVEN
    fixture.componentRef.setInput('showFilters', true);
    fixture.componentRef.setInput('own', true);
    show({ state: 'ready', timeline: timeline() });

    const emitted: { unit: string; target: string }[] = [];
    fixture.componentInstance.filterRangeChange.subscribe(e => emitted.push(e));

    // WHEN
    await openSection();

    // THEN: selects should be present in disclosureActions
    const unitSelect = el().querySelector('.xp-filter-unit');
    const targetSelect = el().querySelector('.xp-filter-target');
    expect(unitSelect).not.toBeNull();
    expect(targetSelect).not.toBeNull();

    // WHEN: changing unit to month
    (fixture.componentInstance as unknown as { onUnitChange: (u: string) => void }).onUnitChange(
      'month',
    );
    fixture.detectChanges();

    // THEN: should emit filterRangeChange with month unit
    expect(emitted.length).toBe(1);
    expect(emitted[0].unit).toBe('month');
    expect(fixture.componentInstance.periodUnit()).toBe('month');

    // WHEN: changing target range
    (
      fixture.componentInstance as unknown as { onTargetChange: (t: string) => void }
    ).onTargetChange('2');
    fixture.detectChanges();

    // THEN: should emit target change and caption should reflect the friendly label
    expect(emitted.length).toBe(2);
    expect(emitted[1]).toEqual({ unit: 'month', target: '2' });
    expect(fixture.componentInstance.selectedTarget()).toBe('2');
    const caption = (fixture.componentInstance as unknown as { caption: () => string }).caption();
    expect(caption).toContain('Últimos 2 meses');
  });

  it('showFilters_whenYearSelected_switchesActiveChartTypeToLine', async () => {
    // GIVEN
    fixture.componentRef.setInput('showFilters', true);
    fixture.componentRef.setInput('own', true);
    fixture.componentRef.setInput('chartType', 'bar-horizontal');
    show({ state: 'ready', timeline: timeline() });
    await openSection();

    const instance = fixture.componentInstance as unknown as {
      activeChartType: () => string;
      onUnitChange: (u: string) => void;
    };

    // Default with week is bar-horizontal
    expect(instance.activeChartType()).toBe('bar-horizontal');

    // WHEN: changing unit to year
    instance.onUnitChange('year');
    fixture.detectChanges();

    // THEN: activeChartType should switch to line
    expect(instance.activeChartType()).toBe('line');

    // WHEN: changing unit to month
    instance.onUnitChange('month');
    fixture.detectChanges();

    // THEN: activeChartType switches back to bar-horizontal
    expect(instance.activeChartType()).toBe('bar-horizontal');
  });

  it('showFilters_whenError_keepsFiltersVisibleInDisclosure', async () => {
    // GIVEN: filters enabled, but request failed
    fixture.componentRef.setInput('showFilters', true);
    fixture.componentRef.setInput('own', true);
    show({ state: 'error' });

    // WHEN
    await openSection();

    // THEN: disclosure is still mounted and filters remain visible alongside the error
    expect(el().querySelector('generic-disclosure')).not.toBeNull();
    expect(el().querySelector('.xp-filter-unit')).not.toBeNull();
    expect(el().querySelector('.xp-filter-target')).not.toBeNull();
    expect(el().querySelector('app-error-state')).not.toBeNull();
  });

  it('own_noData_explainsItToTheReader', () => {
    // GIVEN
    fixture.componentRef.setInput('own', true);

    // WHEN
    show({ state: 'ready', timeline: timeline({ status: 'NO_DATA', points: [] }) });

    // THEN
    expect(summaryLine()).toBe('Todavía no hay XP en estas semanas');
    expect(text()).toContain('Cuando sumes XP en el curso, la vas a ver acá semana a semana.');
    expect(text()).not.toContain('Cuando los alumnos empiecen a sumar XP');
  });

  it('own_insufficientSample_keepsTheSharedExplanation', () => {
    // GIVEN
    fixture.componentRef.setInput('own', true);

    // WHEN
    show({
      state: 'ready',
      timeline: timeline({
        status: 'INSUFFICIENT_SAMPLE',
        points: [{ period: '2026-W43', xpTotal: null, activeStudents: null }],
      }),
    });

    // THEN
    expect(text()).toContain('Con pocos alumnos no se muestra la XP por semana');
  });

  it('error_offersARetryThatAsksThePageToReadAgain', () => {
    // GIVEN
    show({ state: 'error' });
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);

    // WHEN
    el().querySelector<HTMLButtonElement>('app-error-state button')?.click();

    // THEN: the error takes the place of the section, so it is not behind a closed one
    expect(text()).toContain('No pudimos cargar la XP semanal');
    expect(el().querySelector('generic-disclosure')).toBeNull();
    expect(retries).toBe(1);
  });

  it('error_forbidden_saysItAndOffersNoRetry', () => {
    // GIVEN / WHEN
    show({ state: 'error', forbidden: true });

    // THEN
    expect(text()).toContain('No tenés acceso a la XP semanal');
    expect(el().querySelector('app-error-state button')).toBeNull();
  });
});
