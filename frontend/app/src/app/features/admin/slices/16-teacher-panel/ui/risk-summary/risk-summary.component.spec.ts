import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericChart, GenericStat, GenericTooltip } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import {
  provideSpanishI18n,
  provideSwitchableI18n,
} from '../../../../../../core/i18n/i18n-testing';
import { RiskLevel } from '../../../../data-access/reports.models';
import { TeacherPanelRiskSummaryComponent } from './risk-summary.component';

/** One line of text as it is read: its words with single spaces. */
const oneLine = (node: Element | null | undefined): string =>
  (node?.textContent ?? '').replace(/\s+/g, ' ').trim();

/** Moves the keyboard focus into a help button, which is what opens its tooltip. */
function focusHelp(button: HTMLButtonElement, fixture: ComponentFixture<unknown>): void {
  button.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
  fixture.detectChanges();
}

/** Entries of the open help of the donut, one per line of its tooltip. */
const openRiskHelp = (): string[] =>
  Array.from(document.querySelectorAll('[role="tooltip"] .risk-help-entry')).map(oneLine);

describe('TeacherPanelRiskSummaryComponent', () => {
  let fixture: ComponentFixture<TeacherPanelRiskSummaryComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TeacherPanelRiskSummaryComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(TeacherPanelRiskSummaryComponent);
  });

  interface SummaryInputs {
    distribution: Partial<Record<RiskLevel, number>>;
    total: number;
    approvalRate: number | null;
    worsened?: number;
    improved?: number;
  }

  /** Sets only the inputs given, so the optional ones keep their default when left out. */
  function show(inputs: Partial<SummaryInputs> = {}): void {
    const all: SummaryInputs = {
      distribution: { RED: 4, YELLOW: 8, GREEN: 20 },
      total: 32,
      approvalRate: 46.67,
      ...inputs,
    };
    for (const [name, value] of Object.entries(all)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** The items of the summary: the donut first, then the three cards. */
  const items = (): HTMLElement[] => Array.from(element().querySelectorAll<HTMLElement>('li'));

  /** The cards beside the donut, in the order they are on screen. */
  const cards = (): HTMLElement[] => items().slice(1);

  const chart = (): GenericChart =>
    fixture.debugElement.query(By.directive(GenericChart)).componentInstance as GenericChart;

  /** The donut as a screen reader announces it: every slice with its count. */
  const chartName = (): string =>
    element().querySelector('generic-chart svg[role="img"]')?.getAttribute('aria-label') ?? '';

  /** The number in the centre of the donut (`.tpi-chart-total` of GenericChart). */
  const chartTotal = (): string => oneLine(element().querySelector('.tpi-chart-total'));

  /** The legend of the donut (`.tpi-chart-label` of GenericChart), in the order it is drawn. */
  const chartLegend = (): string[] =>
    Array.from(element().querySelectorAll('generic-chart .tpi-chart-label')).map(oneLine);

  /** The stats of the kit, in the order the cards are on screen. */
  const stats = (): GenericStat[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericStat))
      .map(stat => stat.componentInstance as GenericStat);

  /** Every card as one line of text, as it is read: its label and its value. */
  const cardTexts = (): string[] =>
    cards().map(card => oneLine(card.querySelector('generic-stat')));

  /** Value of a card (`.tpi-v` is the value line of GenericStat); 0 is the approval rate. */
  const valueOf = (position: number): string => oneLine(cards()[position].querySelector('.tpi-v'));

  /**
   * The help button of the donut and of each card, in the order they are on screen. The donut also
   * has the buttons of its view selector, which are not help.
   */
  const helpButtons = (): HTMLButtonElement[][] =>
    items().map(item => Array.from(item.querySelectorAll<HTMLButtonElement>('button.trigger')));

  /** The tooltip of each help, as the kit was given it, in the order they are on screen. */
  const helpTooltips = (): GenericTooltip[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericTooltip))
      .map(tooltip => tooltip.componentInstance as GenericTooltip);

  it('should be a named list of the donut and three cards, so a screen reader announces what the figures are about', () => {
    show();

    const list = element().querySelector('ul');
    expect(list?.getAttribute('aria-label')).toBe('Resumen del curso');
    expect(items().length).toBe(4);
    expect(items()[0].querySelector('generic-chart')).not.toBeNull();
    expect(cards().every(card => card.querySelector('generic-stat') !== null)).toBe(true);
  });

  it('should draw the levels in a donut, from the most severe, with the students in its centre', () => {
    show();

    expect(chart().type()).toBe('donut');
    expect(chartName()).toBe('Riesgo alto 4, Riesgo medio 8, Riesgo bajo 20');
    expect(chartTotal()).toBe('32');
    expect(oneLine(element().querySelector('generic-chart figcaption'))).toBe(
      'Alumnos por nivel de riesgo.',
    );
  });

  it('riskChart_title_namesTheDonutAndCarriesItsHelpBesideIt', () => {
    // GIVEN / WHEN
    show();

    // THEN: the heading of the block, with the help of the levels right after it
    const group = element().querySelector('.chart-heading');
    expect(oneLine(group?.querySelector('[role="heading"]') ?? null)).toBe('Riesgo de los alumnos');
    expect(group?.querySelector('button.trigger')).not.toBeNull();
  });

  it('riskChart_viewSelector_offersTheDonutTheBarsAndTheAccessibleTable', () => {
    // GIVEN / WHEN
    show();

    // THEN
    const views = Array.from(element().querySelectorAll('generic-segmented button')).map(oneLine);
    expect(views).toEqual(['Torta', 'Barras', 'Horizontal', 'Tabla accesible']);
  });

  it('riskChart_accessibleTable_listsEveryLevelWithItsStudents', () => {
    // GIVEN
    show();
    const table = Array.from(
      element().querySelectorAll<HTMLButtonElement>('generic-segmented button'),
    ).find(button => oneLine(button) === 'Tabla accesible');

    // WHEN
    table?.click();
    fixture.detectChanges();

    // THEN: the same data as the donut, as a table, and the donut is gone
    const rows = Array.from(element().querySelectorAll('tbody tr')).map(row =>
      Array.from(row.querySelectorAll('td')).map(oneLine),
    );
    expect(rows).toEqual([
      ['Riesgo alto', '4'],
      ['Riesgo medio', '8'],
      ['Riesgo bajo', '20'],
    ]);
    expect(element().querySelector('generic-chart')).toBeNull();
  });

  it('riskChart_everyView_keepsToTheSameHeightSoTheBlocksUnderItDoNotJump', () => {
    // GIVEN
    show();

    // THEN: the donut is drawn at 240 px, which with its card and a caption of up to two lines
    // makes the 314 px of the block, all of it taken by the view
    expect(chart().height()).toBe(240);
    expect(element().querySelector<HTMLElement>('.chart-view')?.style.minBlockSize).toBe('314px');

    // WHEN the horizontal bars and the table take its place
    const pick = (label: string): void => {
      Array.from(element().querySelectorAll<HTMLButtonElement>('generic-segmented button'))
        .find(button => oneLine(button) === label)
        ?.click();
      fixture.detectChanges();
    };
    pick('Horizontal');

    // THEN: each keeps to that same height and scrolls inside it
    expect(
      element().querySelector<HTMLElement>('.dashboard-horizontal-chart')?.style.blockSize,
    ).toBe('314px');
    pick('Tabla accesible');
    expect(element().querySelector<HTMLElement>('.tpi-table-wrap')?.style.maxHeight).toBe('314px');
  });

  it('riskChart_tableOfThreeLevels_reservesTheWholeHeightOfTheBlock', () => {
    // GIVEN: the three levels, far fewer rows than the height of the block holds
    show();

    // WHEN the table takes the place of the donut
    Array.from(element().querySelectorAll<HTMLButtonElement>('generic-segmented button'))
      .find(button => oneLine(button) === 'Tabla accesible')
      ?.click();
    fixture.detectChanges();

    // THEN: its region is as tall as the block, not as short as its three rows
    expect(element().querySelectorAll('tbody tr').length).toBe(3);
    expect(element().querySelector<HTMLElement>('.table-view')?.style.blockSize).toBe('314px');
  });

  it('riskChart_everyLevel_isNamedInWordsInTheLegendSoColorIsNotTheOnlyChannel', () => {
    // GIVEN / WHEN
    show();

    // THEN
    expect(chartLegend()).toEqual(['Riesgo alto · 4', 'Riesgo medio · 8', 'Riesgo bajo · 20']);
  });

  it('should give each level the tone of its severity, danger to who got worse and success to who got better', () => {
    show();

    expect(
      chart()
        .data()
        .map(slice => slice.color),
    ).toEqual([
      'var(--accent-danger-fill)',
      'var(--accent-gold-semantic-fill)',
      'var(--accent-success-fill)',
    ]);
    expect(stats().map(stat => stat.tone())).toEqual(['primary', 'danger', 'success']);
  });

  it('should list beside the donut the approval and the evolution, and no card per level', () => {
    show({ worsened: 3, improved: 5 });

    expect(cardTexts()).toEqual(['Tasa de aprobación 46,67 %', 'Empeoraron 3', 'Mejoraron 5']);
  });

  it('should count nobody as worse or better when it is not told', () => {
    show();

    expect(valueOf(1)).toBe('0');
    expect(valueOf(2)).toBe('0');
  });

  it('should count as zero a level the backend aggregate does not carry', () => {
    show({ distribution: { YELLOW: 2 }, total: 2 });

    expect(chartName()).toBe('Riesgo alto 0, Riesgo medio 2, Riesgo bajo 0');
    expect(chartLegend()).toEqual(['Riesgo alto · 0', 'Riesgo medio · 2', 'Riesgo bajo · 0']);
    expect(chartTotal()).toBe('2');
  });

  it('should show every level at zero for a course without students', () => {
    show({ distribution: {}, total: 0, approvalRate: null });

    expect(chartName()).toBe('Riesgo alto 0, Riesgo medio 0, Riesgo bajo 0');
    expect(chartLegend()).toEqual(['Riesgo alto · 0', 'Riesgo medio · 0', 'Riesgo bajo · 0']);
    expect(chartTotal()).toBe('0');
    expect(cardTexts()).toEqual(['Tasa de aprobación Sin datos', 'Empeoraron 0', 'Mejoraron 0']);
    expect(helpButtons().map(buttons => buttons.length)).toEqual([1, 1, 1, 1]);
  });

  it('should show the total it is given, not the sum of the levels', () => {
    // GIVEN: a student whose risk is not computed yet is in the course but in no level
    show({ distribution: { RED: 1, GREEN: 1 }, total: 3 });

    // THEN: that student has a slice of its own, named in words and in no tone of severity
    expect(chartTotal()).toBe('3');
    expect(chartName()).toBe('Riesgo alto 1, Riesgo medio 0, Riesgo bajo 1, Sin calcular 1');
    expect(chartLegend()[3]).toBe('Sin calcular · 1');
    expect(chart().data()[3].color).toBe('var(--text-muted)');
  });

  it('riskChart_everyStudentHasALevel_hasNoSliceForTheNotComputed', () => {
    // GIVEN / WHEN
    show({ distribution: { RED: 2, GREEN: 1 }, total: 3 });

    // THEN
    expect(chartName()).toBe('Riesgo alto 2, Riesgo medio 0, Riesgo bajo 1');
    expect(chart().data().length).toBe(3);
  });

  it('riskChart_aggregateAboveTheStudentsListed_neverDrawsANegativeSlice', () => {
    // GIVEN: an aggregate that counts more students than the list carries
    show({ distribution: { RED: 7, YELLOW: 2 }, total: 3 });

    // THEN: the levels stay as the backend aggregated them
    expect(chartName()).toBe('Riesgo alto 7, Riesgo medio 2, Riesgo bajo 0');
    expect(
      chart()
        .data()
        .every(slice => slice.value >= 0),
    ).toBe(true);
  });

  it('riskHelp_aggregateAboveTheStudentsListed_saysWhatTheCentreCountsAndHowManyAreListed', () => {
    // GIVEN: the aggregate counts nine students and the panel lists three
    show({ distribution: { RED: 7, YELLOW: 2 }, total: 3 });

    // WHEN
    focusHelp(helpButtons()[0][0], fixture);

    // THEN: the centre is the sum of its slices, and its help never calls it the students listed
    expect(chartTotal()).toBe('9');
    expect(openRiskHelp()[0]).toBe(
      'Alumnos que cuenta el último cálculo de riesgo del curso: 9. Este panel lista 3.',
    );
  });

  it('riskHelp_aggregateThatMatchesTheList_callsTheCentreTheStudentsListed', () => {
    // GIVEN: one student without a level yet, in a slice of its own
    show({ distribution: { RED: 1, GREEN: 1 }, total: 3 });

    // WHEN
    focusHelp(helpButtons()[0][0], fixture);

    // THEN
    expect(chartTotal()).toBe('3');
    expect(openRiskHelp()[0]).toBe('Alumnos listados en este panel.');
  });

  it('summary_theDonutAndEachCard_haveOneHelpButtonThatSaysWhatItExplains', () => {
    // GIVEN / WHEN
    show();

    // THEN
    const names = helpButtons().map(buttons =>
      buttons.map(button => button.getAttribute('aria-label')),
    );
    expect(names).toEqual([
      ['Qué significa cada nivel de riesgo'],
      ['Qué muestra la tarjeta Tasa de aprobación'],
      ['Qué muestra la tarjeta Empeoraron'],
      ['Qué muestra la tarjeta Mejoraron'],
    ]);
    expect(helpButtons().every(([button]) => button.type === 'button')).toBe(true);
  });

  it('summary_everyHelp_drawsTheInfoIconOfTheKitHiddenFromScreenReaders', () => {
    // GIVEN / WHEN
    show();

    // THEN: the "i" is the info icon of the kit, with no text of its own (the name is the label)
    for (const [button] of helpButtons()) {
      const icon = button.querySelector('generic-status-icon svg');
      expect(icon).not.toBeNull();
      expect(icon?.closest('[aria-hidden="true"]')).not.toBeNull();
      expect(oneLine(button)).toBe('');
    }
  });

  it('summary_everyHelp_sitsBesideWhatItExplainsNeverInsideIt', () => {
    // GIVEN / WHEN
    show();

    // THEN: the chart and the stats keep their own name; the help is their sibling in the item
    for (const [button] of helpButtons()) {
      expect(button.closest('generic-stat, generic-chart')).toBeNull();
      expect(button.closest('li')?.querySelector('generic-stat, generic-chart')).not.toBeNull();
    }
  });

  it('summary_everyHelp_opensAboveItsButton', () => {
    // GIVEN / WHEN
    show();

    // THEN
    expect(helpTooltips().map(tooltip => tooltip.position())).toEqual(['top', 'top', 'top', 'top']);
  });

  it('cardHelp_tooltips_sayWhatEachFigureMeansInOneSentence', () => {
    // GIVEN / WHEN
    show();

    // THEN
    expect(
      helpTooltips()
        .slice(1)
        .map(tooltip => tooltip.text()),
    ).toEqual([
      'Desafíos aprobados sobre los que el curso ya resolvió.',
      'Alumnos cuyo riesgo subió desde la medición anterior.',
      'Alumnos cuyo riesgo bajó desde la medición anterior.',
    ]);
  });

  it('riskHelp_focused_saysWhatTheCentreCountsAndWhatEachLevelMeansByItsName', () => {
    // GIVEN
    show();
    const [button] = helpButtons()[0];

    // WHEN
    focusHelp(button, fixture);

    // THEN: nothing the level cards used to explain is lost, and the days and rates of the risk
    // rules are named as defaults
    expect(openRiskHelp()).toEqual([
      'Alumnos listados en este panel.',
      'Riesgo alto Por defecto: más de 10 días sin actividad o más del 60 % de desafíos reprobados.',
      'Riesgo medio Por defecto: entre 5 y 10 días sin actividad o entre 40 % y 60 % de desafíos reprobados.',
      'Riesgo bajo Alumnos sin señales de riesgo en la última medición.',
    ]);
    expect(
      Array.from(document.querySelectorAll('[role="tooltip"] .risk-help-name')).map(oneLine),
    ).toEqual(['Riesgo alto', 'Riesgo medio', 'Riesgo bajo']);
  });

  it('riskHelp_focused_describesItsButtonForAScreenReader', () => {
    // GIVEN
    show();
    const [button] = helpButtons()[0];

    // WHEN
    focusHelp(button, fixture);

    // THEN
    const tooltipId = document.querySelector('[role="tooltip"]')?.id ?? null;
    expect(tooltipId).toBeTruthy();
    expect(button.getAttribute('aria-describedby')).toBe(tooltipId);
  });

  it('riskHelp_notFocused_keepsItsTextOutOfThePage', () => {
    // GIVEN / WHEN
    show();

    // THEN: the explanations take no room until they are asked for
    expect(document.querySelector('[role="tooltip"]')).toBeNull();
    expect(element().textContent).not.toContain('Por defecto');
  });

  it('summary_noCard_showsAFixedHintLineUnderItsFigure', () => {
    // GIVEN / WHEN
    show();

    // THEN: what a figure means is in its help, so every card is as short as the others
    expect(stats().map(stat => stat.hint())).toEqual(['', '', '']);
    expect(element().querySelector('.tpi-sub')).toBeNull();
  });

  it('should say there is no approval data when the rate cannot be computed', () => {
    show({ approvalRate: null });

    expect(valueOf(0)).toBe('Sin datos');
  });

  it('should show an approval rate of zero as a rate, not as missing data', () => {
    show({ approvalRate: 0 });

    expect(valueOf(0)).toBe('0 %');
  });

  it('should follow the panel when it is read again', () => {
    show();

    show({ distribution: { RED: 9 }, total: 9, approvalRate: 100, worsened: 2, improved: 1 });

    expect(chartName()).toBe('Riesgo alto 9, Riesgo medio 0, Riesgo bajo 0');
    expect(chartTotal()).toBe('9');
    expect(cardTexts()).toEqual(['Tasa de aprobación 100 %', 'Empeoraron 2', 'Mejoraron 1']);
  });
});

describe('TeacherPanelRiskSummaryComponent language formatting', () => {
  let fixture: ComponentFixture<TeacherPanelRiskSummaryComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TeacherPanelRiskSummaryComponent],
      providers: [provideSwitchableI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(TeacherPanelRiskSummaryComponent);
    fixture.componentRef.setInput('distribution', { GREEN: 58 });
    fixture.componentRef.setInput('total', 80);
    fixture.componentRef.setInput('approvalRate', 72.5);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
  });

  it('approvalRate_languageChanges_updatesTheRenderedDecimalSeparator', async () => {
    // GIVEN
    expect(host.textContent).toContain('72,5 %');

    // WHEN
    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    // THEN
    expect(host.textContent).toContain('72.5 %');
    expect(host.textContent).not.toContain('72,5 %');
  });

  it('help_languageChanges_namesAndExplainsTheDonutAndTheCardsInTheNewLanguage', async () => {
    // GIVEN
    const buttons = (): HTMLButtonElement[] =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('button.trigger'));
    const approvalHelp = (): string =>
      (
        fixture.debugElement.queryAll(By.directive(GenericTooltip))[1]
          .componentInstance as GenericTooltip
      ).text();
    expect(buttons().map(button => button.getAttribute('aria-label'))).toEqual([
      'Qué significa cada nivel de riesgo',
      'Qué muestra la tarjeta Tasa de aprobación',
      'Qué muestra la tarjeta Empeoraron',
      'Qué muestra la tarjeta Mejoraron',
    ]);

    // WHEN
    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();
    focusHelp(buttons()[0], fixture);

    // THEN
    expect(buttons().map(button => button.getAttribute('aria-label'))).toEqual([
      'What each risk level means',
      'What the Pass rate card shows',
      'What the Got worse card shows',
      'What the Improved card shows',
    ]);
    expect(approvalHelp()).toBe('Challenges passed out of those the course has already settled.');
    expect(openRiskHelp()[0]).toBe('Students listed in this panel.');
    expect(openRiskHelp()[1]).toContain(
      'By default: more than 10 days without activity or more than 60% of challenges failed.',
    );
    expect(host.querySelector('generic-chart figcaption')?.textContent?.trim()).toBe(
      'Students by risk level.',
    );
  });
});
