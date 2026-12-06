import '@angular/compiler';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import {
  GenericChart,
  GenericChartPoint,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { DefaultChartType, SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import {
  FakeI18nPort,
  englishI18n,
  portugueseI18n,
  spanishI18n,
} from '../../../../core/i18n/i18n-testing';
import { I18nParams, LangCode } from '../../../../core/i18n/i18n.models';
import { I18nPort } from '../../../../core/i18n/i18n.port';
import { DashboardAccessibleChartComponent } from './dashboard-accessible-chart.component';

/**
 * Port whose `t()` reads no signal, like the production adapter: a label built with `t()` alone
 * would not follow a language change here, so the specs below fail if the component stops using
 * the reactive `translate()`.
 */
class PlainFieldPort extends FakeI18nPort {
  private readonly dictionaries: Record<LangCode, FakeI18nPort> = {
    es: spanishI18n(),
    en: englishI18n(),
    pt: portugueseI18n(),
  };
  private active: LangCode = 'es';

  override t(key: string, params?: I18nParams): string {
    return this.dictionaries[this.active].t(key, params);
  }

  override async setLang(lang: LangCode): Promise<void> {
    this.active = lang;
    await super.setLang(lang);
  }
}

const POINTS: GenericChartPoint[] = [
  { label: 'Week 1', value: 100 },
  { label: 'Week 2', value: 250 },
  { label: 'Week 3', value: 450 },
];

const pointsOf = (count: number): GenericChartPoint[] =>
  Array.from({ length: count }, (_, index) => ({ label: `Week ${index + 1}`, value: index + 1 }));

/** Host that projects a button after the heading, as a page does with its help. */
@Component({
  imports: [DashboardAccessibleChartComponent],
  template: `
    <app-dashboard-accessible-chart
      chartType="donut"
      caption="Risk"
      heading="Risk of the students"
      [chartData]="points"
    >
      <button headingEnd type="button" class="projected-help">i</button>
    </app-dashboard-accessible-chart>
  `,
})
class HeadingEndHostComponent {
  readonly points: GenericChartPoint[] = [{ label: 'High', value: 2 }];
}

describe('DashboardAccessibleChartComponent', () => {
  let fixture: ComponentFixture<DashboardAccessibleChartComponent>;
  let i18n: I18nPort;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  function render(inputs: Record<string, unknown> = {}): void {
    fixture.componentRef.setInput('chartType', 'line');
    fixture.componentRef.setInput('caption', 'XP earned by week');
    fixture.componentRef.setInput('chartData', POINTS);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  const segmentedButtons = (): HTMLButtonElement[] =>
    Array.from(root().querySelectorAll<HTMLButtonElement>('generic-segmented button'));

  const findButton = (predicate: (label: string) => boolean): HTMLButtonElement => {
    const btn = segmentedButtons().find(b => predicate(b.textContent?.trim() ?? ''));
    if (!btn) {
      throw new Error('Button not found');
    }
    return btn;
  };

  function showTable(): void {
    findButton(l => l.includes('Tabla') || l.includes('Table')).click();
    fixture.detectChanges();
  }

  const cells = (selector: string): string[] =>
    Array.from(root().querySelectorAll(selector)).map(cell => cell.textContent?.trim() ?? '');

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [DashboardAccessibleChartComponent],
      providers: [{ provide: I18nPort, useValue: new PlainFieldPort() }],
    });
    fixture = TestBed.createComponent(DashboardAccessibleChartComponent);
    i18n = TestBed.inject(I18nPort);
  });

  afterEach(() => {
    fixture.destroy();
    TestBed.resetTestingModule();
  });

  describe('without data', () => {
    it('shows only the empty state, with no chart, table or view toggle', () => {
      // GIVEN an empty chart dataset
      // WHEN the component is rendered
      render({ chartData: [] });

      // THEN only the empty state is displayed and visualization elements are absent
      expect(root().querySelector('generic-empty-state')).not.toBeNull();
      expect(root().textContent).toContain(i18n.t('dashboards.common.empty'));
      expect(root().querySelector('generic-chart')).toBeNull();
      expect(root().querySelector('generic-table')).toBeNull();
      expect(root().querySelector('generic-segmented')).toBeNull();
    });

    it('shows the empty state even when custom table data is given', () => {
      // GIVEN empty chart points but custom table data
      // WHEN the component is rendered
      render({
        chartData: [],
        tableData: {
          columns: [{ key: 'label', header: 'Week' }],
          rows: [{ label: 'Week 1' }],
        },
      });

      // THEN empty state remains active because chartData has no elements
      expect(root().querySelector('generic-empty-state')).not.toBeNull();
      expect(root().querySelector('generic-table')).toBeNull();
    });
  });

  describe('chart view', () => {
    it('opens on the chart, with the caption in its figure and every point in its name', () => {
      // GIVEN standard chart points
      // WHEN the component is rendered in its default view
      render();

      // THEN chart view is displayed with the caption as figcaption and the points as aria-label
      expect(root().querySelector('generic-chart')).not.toBeNull();
      expect(root().querySelector('generic-table')).toBeNull();
      expect(root().querySelector('figcaption')?.textContent).toContain('XP earned by week');
      const name = root().querySelector('generic-chart svg')?.getAttribute('aria-label') ?? '';
      expect(name).toContain('Week 1');
      expect(name).toContain('450');
    });

    it('points a screen reader user to the table view', () => {
      // GIVEN standard chart points
      // WHEN the component is rendered
      render();

      // THEN an accessibility helper notice for screen readers is rendered
      expect(root().querySelector('p.tpi-sr-only')?.textContent).toContain(
        i18n.t('dashboards.a11y.chartDescriptionNotice'),
      );
    });

    it('passes the chart type and the height to the kit chart', () => {
      // GIVEN a bar chart with a fixed height
      // WHEN the component is rendered
      render({ chartType: 'bar', height: 300 });

      // THEN the kit chart receives both inputs
      const chart = fixture.debugElement.query(By.directive(GenericChart))
        .componentInstance as GenericChart;
      expect(chart.type()).toBe('bar');
      expect(chart.height()).toBe(300);
    });

    it('lets the kit keep its aspect ratio when no height is given', () => {
      // GIVEN no height input
      // WHEN the component is rendered
      render();

      // THEN the kit chart gets no fixed height
      const chart = fixture.debugElement.query(By.directive(GenericChart))
        .componentInstance as GenericChart;
      expect(chart.height()).toBeUndefined();
    });

    it('formats the values in the name of the chart, as it does in the table', () => {
      // GIVEN a value format
      // WHEN the component is rendered in chart view
      render({ valueFormat: (value: number) => `${value} XP` });

      // THEN the accessible name of the kit chart carries the formatted values
      const name = root().querySelector('generic-chart svg')?.getAttribute('aria-label') ?? '';
      expect(name).toContain('100 XP');
      expect(name).toContain('450 XP');
    });

    it('marks the active view button as the pressed one', () => {
      // GIVEN standard chart points
      // WHEN the component is rendered in its default view
      render();

      // THEN segmented buttons reflect chart view active state
      const buttons = segmentedButtons();
      expect(buttons[0].getAttribute('aria-pressed')).toBe('true');
      expect(buttons[buttons.length - 1].getAttribute('aria-pressed')).toBe('false');
    });
  });

  describe('view switching', () => {
    it('switches between donut, bar, horizontal-bar, and table views', () => {
      render({ chartType: 'donut' });

      // Starts as donut
      let chart = fixture.debugElement.query(By.directive(GenericChart))?.componentInstance as
        GenericChart | undefined;
      expect(chart?.type()).toBe('donut');

      // Switch to vertical bar
      findButton(l => l === 'Barras' || l === 'Vertical').click();
      fixture.detectChanges();
      chart = fixture.debugElement.query(By.directive(GenericChart))
        .componentInstance as GenericChart;
      expect(chart.type()).toBe('bar');

      // Switch to horizontal bar
      findButton(l => l === 'Horizontal').click();
      fixture.detectChanges();
      expect(root().querySelector('generic-chart')).toBeNull();
      expect(root().querySelector('.dashboard-horizontal-chart')).not.toBeNull();
      expect(root().querySelectorAll('.horizontal-bar-item').length).toBe(POINTS.length);

      // Switch to table
      showTable();
      expect(root().querySelector('.dashboard-horizontal-chart')).toBeNull();
      expect(root().querySelector('generic-table')).not.toBeNull();
    });
  });

  describe('value axis', () => {
    const kitChart = (): GenericChart =>
      fixture.debugElement.query(By.directive(GenericChart)).componentInstance as GenericChart;

    it('keeps the kit default, so charts that do not ask for the axis do not change', () => {
      render();

      expect(kitChart().valueAxis()).toBe(false);
    });

    it('passes valueAxis to the kit chart, also when it is a line', () => {
      render({ chartType: 'line', valueAxis: true });

      expect(kitChart().type()).toBe('line');
      expect(kitChart().valueAxis()).toBe(true);
    });

    it('keeps the kit default for the labels, so charts that do not ask for more do not change', () => {
      render();

      expect(kitChart().labelMode()).toBe('auto');
    });

    it('passes labelMode to the kit chart', () => {
      render({ chartType: 'line', labelMode: 'rotate' });

      expect(kitChart().labelMode()).toBe('rotate');
    });
  });

  describe('accessible table view', () => {
    it('switches to the table with the real toggle button and back to the chart', () => {
      // GIVEN a rendered component in chart view
      render();

      // WHEN switching to table view and back
      showTable();

      // THEN table is visible and toggle states update
      expect(root().querySelector('generic-chart')).toBeNull();
      expect(root().querySelector('generic-table')).not.toBeNull();
      const tableBtn = findButton(l => l.includes('Tabla') || l.includes('Table'));
      const chartBtn = segmentedButtons()[0];
      expect(tableBtn.getAttribute('aria-pressed')).toBe('true');
      expect(chartBtn.getAttribute('aria-pressed')).toBe('false');

      // WHEN switching back to chart view
      chartBtn.click();
      fixture.detectChanges();

      // THEN chart is visible again
      expect(root().querySelector('generic-chart')).not.toBeNull();
      expect(root().querySelector('generic-table')).toBeNull();
    });

    it('shows the table as tall as its rows when the chart has no fixed height', () => {
      // GIVEN twelve points and no height
      render({ chartData: pointsOf(12) });

      // WHEN switching to table view
      showTable();

      // THEN every row is there and the table does not scroll
      expect(root().querySelectorAll('tbody tr')).toHaveLength(12);
      expect(root().querySelector('.tpi-table-wrap')?.getAttribute('tabindex')).toBeNull();
    });

    it('keeps the table to the height of the chart and scrolls inside it', () => {
      // GIVEN twelve points and a fixed height of the view
      render({ chartData: pointsOf(12), viewHeight: 240 });

      // WHEN switching to table view
      showTable();

      // THEN the table box is capped at that height and reachable from the keyboard
      const box = root().querySelector<HTMLElement>('.tpi-table-wrap');
      expect(box?.style.maxHeight).toBe('240px');
      expect(box?.getAttribute('tabindex')).toBe('0');
      expect(root().querySelectorAll('tbody tr')).toHaveLength(12);
    });

    it('keeps the horizontal bars to the height of the chart and scrolls inside it', () => {
      // GIVEN twelve points and a fixed height of the view
      render({ chartData: pointsOf(12), viewHeight: 240 });

      // WHEN switching to the horizontal bars
      findButton(l => l.includes('Horizontal')).click();
      fixture.detectChanges();

      // THEN the bars sit in a box of that height that the keyboard can scroll
      const box = root().querySelector<HTMLElement>('.dashboard-horizontal-chart');
      expect(box?.style.blockSize).toBe('240px');
      expect(box?.getAttribute('tabindex')).toBe('0');
    });

    it('lets a height given for the drawing win over the one of the view', () => {
      // GIVEN both a height for the drawing and one for the view
      render({ height: 200, viewHeight: 300 });

      // THEN the drawing keeps the height it was given
      const svg = root().querySelector<SVGElement>('generic-chart svg');
      expect(svg?.style.height).toBe('200px');
    });

    it('draws the chart smaller than the height of the view, to leave room for its caption', () => {
      // GIVEN a fixed height of the view
      render({ viewHeight: 300 });

      // THEN the drawing is the height less the room of the card and of a caption of two lines
      const svg = root().querySelector<SVGElement>('generic-chart svg');
      expect(svg?.style.height).toBe('226px');
    });

    it('names each horizontal bar for a screen reader without repeating its label on screen', () => {
      // GIVEN the horizontal bars
      render();
      findButton(l => l.includes('Horizontal')).click();
      fixture.detectChanges();

      // THEN the row already shows the label and the value, so the bar has no visible text of its own
      const bar = root().querySelector('generic-progress');
      expect(bar?.querySelector('.label')).toBeNull();
      expect(bar?.querySelector('[role="progressbar"]')?.getAttribute('aria-label')).toBe(
        'Week 1: 100',
      );
    });

    it('leaves the horizontal bars as tall as their content without a fixed height', () => {
      // GIVEN twelve points and no height
      render({ chartData: pointsOf(12) });

      // WHEN switching to the horizontal bars
      findButton(l => l.includes('Horizontal')).click();
      fixture.detectChanges();

      // THEN nothing caps them
      const box = root().querySelector<HTMLElement>('.dashboard-horizontal-chart');
      expect(box?.style.blockSize).toBe('');
      expect(box?.getAttribute('tabindex')).toBeNull();
    });

    it('names the table with the same caption as the chart', () => {
      // GIVEN a rendered component
      render();

      // WHEN navigating to table view
      showTable();

      // THEN table caption matches chart caption
      expect(root().querySelector('caption')?.textContent?.trim()).toBe('XP earned by week');
    });

    it('lists the same labels and values as the chart, under translated headers', () => {
      // GIVEN default chart points
      render();

      // WHEN switching to table view
      showTable();

      // THEN headers and cell values match expected translated columns and row points
      expect(cells('th')).toEqual([
        i18n.t('dashboards.common.labelColumn'),
        i18n.t('dashboards.common.valueColumn'),
      ]);
      expect(cells('tbody td')).toEqual(['Week 1', '100', 'Week 2', '250', 'Week 3', '450']);
    });

    it('prints the formatted values in the table, as the chart does', () => {
      // GIVEN a custom value formatting function
      // WHEN the component renders in table view
      render({ valueFormat: (value: number) => `${value} XP` });
      showTable();

      // THEN table cells display values formatted accordingly
      expect(cells('tbody td')).toEqual([
        'Week 1',
        '100 XP',
        'Week 2',
        '250 XP',
        'Week 3',
        '450 XP',
      ]);
    });

    it('uses the consumer table definition as one atomic override', () => {
      // GIVEN custom columns and rows
      const columns: GenericTableColumn[] = [
        { key: 'week', header: 'Week' },
        { key: 'xp', header: 'XP' },
        { key: 'streak', header: 'Streak' },
      ];
      const rows: GenericTableRow[] = [{ week: 'Week 1', xp: 100, streak: 3 }];

      // WHEN component renders with custom table definitions
      render({ tableData: { columns, rows } });
      showTable();

      // THEN custom table columns and rows are rendered instead of defaults
      expect(cells('th')).toEqual(['Week', 'XP', 'Streak']);
      expect(cells('tbody td')).toEqual(['Week 1', '100', '3']);
    });

    it('shows every row on one page by default, without the Spanish-only pagination', () => {
      // GIVEN a dataset of 12 points
      // WHEN rendered without a pagination override
      render({ chartData: pointsOf(12) });
      showTable();

      // THEN all 12 rows are rendered and pagination component is absent
      expect(root().querySelectorAll('tbody tr').length).toBe(12);
      expect(root().querySelector('generic-pagination')).toBeNull();
    });

    it('drops the screen reader notice about the table once the table is shown', () => {
      // GIVEN the chart view, which carries the notice
      render();
      expect(root().querySelector('p.tpi-sr-only')).not.toBeNull();

      // WHEN switching to the table
      showTable();

      // THEN the notice is gone, because the user is already in the table
      expect(root().querySelector('p.tpi-sr-only')).toBeNull();
    });

    it('translates the empty message of the table when the consumer gives no rows', async () => {
      // GIVEN points in the chart but an empty list of custom rows
      render({ tableData: { columns: [{ key: 'label', header: 'Week' }], rows: [] } });

      // WHEN switching to the table
      showTable();

      // THEN the table says so with the dictionary text, not with the kit's Spanish default
      expect(root().textContent).toContain('Sin datos registrados para este período.');
      expect(root().textContent).not.toContain('Sin resultados');

      // AND it follows a language change
      await i18n.setLang('en');
      fixture.detectChanges();
      expect(root().textContent).toContain('No data recorded for this period.');
      expect(root().textContent).not.toContain('Sin datos registrados');
    });
  });

  describe('stable height across views', () => {
    const regionStyle = (selector: string): CSSStyleDeclaration | undefined =>
      root().querySelector<HTMLElement>(selector)?.style;

    it('reserves the whole height of the view for a table of a few rows', () => {
      // GIVEN three points, far fewer rows than the height holds, and a fixed height of the view
      render({ viewHeight: 240 });

      // WHEN switching to the table
      showTable();

      // THEN the table sits in a region of exactly that height, not one as short as its rows
      expect(root().querySelectorAll('tbody tr')).toHaveLength(3);
      expect(regionStyle('.table-view')?.blockSize).toBe('240px');
      expect(root().querySelector('.table-view generic-table')).not.toBeNull();
    });

    it('leaves the table region as tall as its rows without a fixed height', () => {
      // GIVEN three points and no fixed height
      render();

      // WHEN switching to the table
      showTable();

      // THEN nothing is reserved
      expect(regionStyle('.table-view')?.blockSize).toBe('');
    });

    it('keeps the chart view at least the height of the view, card included', () => {
      // GIVEN three points and a fixed height of the view
      render({ viewHeight: 240 });

      // THEN the chart sits in a region of that height that its card fills
      const region = root().querySelector<HTMLElement>('.chart-view');
      expect(region?.style.minBlockSize).toBe('240px');
      expect(region?.classList.contains('is-fixed-height')).toBe(true);
      expect(region?.querySelector('generic-chart')).not.toBeNull();
    });

    it('leaves the chart view as tall as the kit draws it without a fixed height', () => {
      // GIVEN three points and no fixed height
      render();

      // THEN nothing is reserved
      const region = root().querySelector<HTMLElement>('.chart-view');
      expect(region?.style.minBlockSize).toBe('');
      expect(region?.classList.contains('is-fixed-height')).toBe(false);
    });

    it('keeps the horizontal bars of a few points to the height of the view', () => {
      // GIVEN three points and a fixed height of the view
      render({ viewHeight: 240 });

      // WHEN switching to the horizontal bars
      findButton(l => l.includes('Horizontal')).click();
      fixture.detectChanges();

      // THEN their box is exactly that height too
      expect(root().querySelectorAll('.horizontal-bar-item')).toHaveLength(3);
      expect(regionStyle('.dashboard-horizontal-chart')?.blockSize).toBe('240px');
    });
  });

  describe('heading', () => {
    it('renders the heading of the block at the requested level', () => {
      // GIVEN heading and headingLevel inputs
      // WHEN component renders
      render({ heading: 'XP over time', headingLevel: 2 });

      // THEN title element is rendered with matching content and aria-level
      const heading = root().querySelector('[role="heading"]');
      expect(heading?.textContent?.trim()).toBe('XP over time');
      expect(heading?.getAttribute('aria-level')).toBe('2');
    });

    it('renders the heading at level 3 unless told otherwise', () => {
      // GIVEN a heading without a level
      // WHEN component renders
      render({ heading: 'XP over time' });

      // THEN the heading sits at the default level
      expect(root().querySelector('[role="heading"]')?.getAttribute('aria-level')).toBe('3');
    });

    it('renders no heading when the page already names the chart', () => {
      // GIVEN no heading input
      // WHEN component renders
      render();

      // THEN generic-title is omitted
      expect(root().querySelector('generic-title')).toBeNull();
    });
    it('projects what is marked headingEnd right after the heading', () => {
      // GIVEN a page that puts a help button after the heading (the fixture above gets its inputs
      // too: with no zone, every fixture is checked when this one is)
      render();
      const hostFixture = TestBed.createComponent(HeadingEndHostComponent);
      hostFixture.detectChanges();

      // THEN the button sits in the heading group, next to the title and not in the selector
      const group = (hostFixture.nativeElement as HTMLElement).querySelector('.chart-heading');
      expect(group?.querySelector('[role="heading"]')?.textContent?.trim()).toBe(
        'Risk of the students',
      );
      expect(group?.querySelector('.projected-help')).not.toBeNull();
    });
  });

  describe('language', () => {
    const segmentedTexts = (): string[] => segmentedButtons().map(b => b.textContent?.trim() ?? '');

    it('translates the segmented view options and follows a language change', async () => {
      // GIVEN component rendered in Spanish
      render();
      expect(segmentedTexts()).toEqual([
        'Línea',
        'Torta',
        'Barras',
        'Horizontal',
        'Tabla accesible',
      ]);

      // WHEN language is changed to English
      await i18n.setLang('en');
      fixture.detectChanges();

      // THEN segmented options update to English
      expect(segmentedTexts()).toEqual([
        'Line',
        'Pie',
        'Vertical',
        'Horizontal',
        'Accessible table',
      ]);
    });

    it('labels the toggle group and points to the table in the active language', async () => {
      // GIVEN component rendered in Spanish
      render();
      const groupLabel = (): string =>
        root().querySelector('generic-segmented [role="group"]')?.getAttribute('aria-label') ?? '';
      const notice = (): string => root().querySelector('p.tpi-sr-only')?.textContent?.trim() ?? '';
      expect(groupLabel()).toBe('Seleccionar visualización de datos');
      expect(notice()).toBe(
        'Estos datos también están disponibles en una tabla accesible: usá el selector de vista.',
      );

      // WHEN switching language to English
      await i18n.setLang('en');
      fixture.detectChanges();

      // THEN the group name and the screen reader notice update to English
      expect(groupLabel()).toBe('Select data visualization');
      expect(notice()).toBe(
        'The same data is also available as an accessible table: use the view selector.',
      );
    });

    it('follows a language change in the empty state', async () => {
      // GIVEN component rendered with empty data in Spanish
      render({ chartData: [] });
      expect(root().textContent).toContain('Sin datos registrados para este período.');

      // WHEN switching language to English
      await i18n.setLang('en');
      fixture.detectChanges();

      // THEN empty state message updates to English
      expect(root().textContent).toContain('No data recorded for this period.');
      expect(root().textContent).not.toContain('Sin datos registrados');
    });

    it('follows a language change in the table headers', async () => {
      // GIVEN component rendered in Spanish table view
      render();
      showTable();
      expect(cells('th')).toEqual(['Categoría', 'Valor']);

      // WHEN switching language to English
      await i18n.setLang('en');
      fixture.detectChanges();

      // THEN table headers update to English
      expect(cells('th')).toEqual(['Category', 'Value']);
    });

    it('announces a chart with many points in the active language', async () => {
      // GIVEN component rendered with 30 points in Spanish
      render({ chartData: pointsOf(30) });
      const name = (): string =>
        root().querySelector('generic-chart svg')?.getAttribute('aria-label') ?? '';
      expect(name()).toContain('valores, máximo');

      // WHEN switching language to English
      await i18n.setLang('en');
      fixture.detectChanges();

      // THEN svg aria-label announcement updates to English
      expect(name()).toContain('values, maximum');
      expect(name()).not.toContain('valores');
    });
  });

  describe('system settings defaultChartType (SYS-09)', () => {
    it('initializes with the configured defaultChartType when SystemSettingsService is loaded', () => {
      TestBed.resetTestingModule();
      const settings = createSystemSettingsStub({ defaultChartType: 'bar-horizontal' });
      TestBed.configureTestingModule({
        imports: [DashboardAccessibleChartComponent],
        providers: [
          { provide: I18nPort, useValue: new PlainFieldPort() },
          { provide: SystemSettingsService, useValue: settings },
        ],
      });
      fixture = TestBed.createComponent(DashboardAccessibleChartComponent);

      render({ chartType: 'donut' });

      expect(root().querySelector('.dashboard-horizontal-chart')).not.toBeNull();
      expect(root().querySelector('generic-chart')).toBeNull();
    });

    it('initializes directly in accessible table view when defaultChartType is table', () => {
      TestBed.resetTestingModule();
      const settings = createSystemSettingsStub({ defaultChartType: 'table' });
      TestBed.configureTestingModule({
        imports: [DashboardAccessibleChartComponent],
        providers: [
          { provide: I18nPort, useValue: new PlainFieldPort() },
          { provide: SystemSettingsService, useValue: settings },
        ],
      });
      fixture = TestBed.createComponent(DashboardAccessibleChartComponent);

      render({ chartType: 'donut' });

      expect(root().querySelector('generic-table')).not.toBeNull();
      expect(root().querySelector('generic-chart')).toBeNull();
      expect(root().querySelector('.dashboard-horizontal-chart')).toBeNull();
    });

    it('falls back to chartType when SystemSettingsService is loaded with an unsupported view', () => {
      TestBed.resetTestingModule();
      const settings = createSystemSettingsStub({
        defaultChartType: 'line' as unknown as DefaultChartType,
      });
      TestBed.configureTestingModule({
        imports: [DashboardAccessibleChartComponent],
        providers: [
          { provide: I18nPort, useValue: new PlainFieldPort() },
          { provide: SystemSettingsService, useValue: settings },
        ],
      });
      fixture = TestBed.createComponent(DashboardAccessibleChartComponent);

      render({ chartType: 'donut' });

      const chart = fixture.debugElement.query(By.directive(GenericChart))
        .componentInstance as GenericChart;
      expect(chart.type()).toBe('donut');
    });

    it('falls back to chartType input while SystemSettingsService is not loaded and adopts defaultChartType once loaded', () => {
      TestBed.resetTestingModule();
      const settings = createSystemSettingsStub({ defaultChartType: 'table' });
      settings.isLoaded.set(false);
      TestBed.configureTestingModule({
        imports: [DashboardAccessibleChartComponent],
        providers: [
          { provide: I18nPort, useValue: new PlainFieldPort() },
          { provide: SystemSettingsService, useValue: settings },
        ],
      });
      fixture = TestBed.createComponent(DashboardAccessibleChartComponent);

      render({ chartType: 'bar' });

      const chart = fixture.debugElement.query(By.directive(GenericChart))
        .componentInstance as GenericChart;
      expect(chart.type()).toBe('bar');
      expect(root().querySelector('generic-table')).toBeNull();

      settings.isLoaded.set(true);
      fixture.detectChanges();

      expect(root().querySelector('generic-table')).not.toBeNull();
      expect(root().querySelector('generic-chart')).toBeNull();
    });

    it('allows manual view switching locally without modifying global system settings and preserves it across language or settings updates', async () => {
      TestBed.resetTestingModule();
      const settings = createSystemSettingsStub({ defaultChartType: 'donut' });
      const port = new PlainFieldPort();
      TestBed.configureTestingModule({
        imports: [DashboardAccessibleChartComponent],
        providers: [
          { provide: I18nPort, useValue: port },
          { provide: SystemSettingsService, useValue: settings },
        ],
      });
      fixture = TestBed.createComponent(DashboardAccessibleChartComponent);

      render({ chartType: 'donut' });
      showTable();

      expect(root().querySelector('generic-table')).not.toBeNull();
      expect(settings.settings().defaultChartType).toBe('donut');

      await port.setLang('en');
      settings.settings.update(current => ({ ...current, timeZone: 'UTC' }));
      fixture.detectChanges();

      expect(root().querySelector('generic-table')).not.toBeNull();
      expect(root().querySelector('generic-chart')).toBeNull();
    });

    it('starts a line marked ignoreDefaultView as a line, with the default donut loaded', () => {
      // GIVEN the platform default view (a donut) loaded
      TestBed.resetTestingModule();
      const settings = createSystemSettingsStub();
      TestBed.configureTestingModule({
        imports: [DashboardAccessibleChartComponent],
        providers: [
          { provide: I18nPort, useValue: new PlainFieldPort() },
          { provide: SystemSettingsService, useValue: settings },
        ],
      });
      fixture = TestBed.createComponent(DashboardAccessibleChartComponent);
      expect(settings.isLoaded()).toBe(true);
      expect(settings.settings().defaultChartType).toBe('donut');

      // WHEN a time series opts out of the default view
      render({ chartType: 'line', ignoreDefaultView: true });

      // THEN the kit draws a line, and the selector says so
      const chart = fixture.debugElement.query(By.directive(GenericChart))
        .componentInstance as GenericChart;
      expect(chart.type()).toBe('line');
      expect(segmentedButtons()[0].getAttribute('aria-pressed')).toBe('true');
    });

    it('still lets the person pick another view on a chart that ignores the default view', () => {
      // GIVEN a line that ignores the default donut
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        imports: [DashboardAccessibleChartComponent],
        providers: [
          { provide: I18nPort, useValue: new PlainFieldPort() },
          { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        ],
      });
      fixture = TestBed.createComponent(DashboardAccessibleChartComponent);
      render({ chartType: 'line', ignoreDefaultView: true });

      // WHEN the person picks the table
      showTable();

      // THEN the table is shown
      expect(root().querySelector('generic-table')).not.toBeNull();
      expect(root().querySelector('generic-chart')).toBeNull();
    });

    it('keeps following the default view on a line that does not opt out', () => {
      // GIVEN the platform default view (a donut) loaded
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        imports: [DashboardAccessibleChartComponent],
        providers: [
          { provide: I18nPort, useValue: new PlainFieldPort() },
          { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        ],
      });
      fixture = TestBed.createComponent(DashboardAccessibleChartComponent);

      // WHEN a line is rendered without the opt-out, as the other dashboards do
      render({ chartType: 'line' });

      // THEN it starts in the default view, as before
      const chart = fixture.debugElement.query(By.directive(GenericChart))
        .componentInstance as GenericChart;
      expect(chart.type()).toBe('donut');
    });

    it('preserves manual view selection even if SystemSettingsService finishes loading afterwards', () => {
      TestBed.resetTestingModule();
      const settings = createSystemSettingsStub({ defaultChartType: 'donut' });
      settings.isLoaded.set(false);
      TestBed.configureTestingModule({
        imports: [DashboardAccessibleChartComponent],
        providers: [
          { provide: I18nPort, useValue: new PlainFieldPort() },
          { provide: SystemSettingsService, useValue: settings },
        ],
      });
      fixture = TestBed.createComponent(DashboardAccessibleChartComponent);

      render({ chartType: 'bar' });
      showTable();
      expect(root().querySelector('generic-table')).not.toBeNull();

      settings.isLoaded.set(true);
      fixture.detectChanges();

      expect(root().querySelector('generic-table')).not.toBeNull();
      expect(root().querySelector('generic-chart')).toBeNull();
    });
  });
});
