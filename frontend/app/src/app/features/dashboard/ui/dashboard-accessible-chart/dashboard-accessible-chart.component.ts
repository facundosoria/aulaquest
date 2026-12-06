import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  computed,
  inject,
  input,
  linkedSignal,
} from '@angular/core';

import {
  GenericChart,
  GenericChartPoint,
  GenericEmptyState,
  GenericProgress,
  GenericSegmented,
  GenericSegmentedOption,
  GenericTable,
  GenericTableColumn,
  GenericTableRow,
  GenericTitle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { RegionalFormatService, formatPlatformNumber } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';

/**
 * Chart for the dashboards that always comes with its text alternative: a required `caption`
 * (the accessible name of the chart and of the table) and a table with the same data, reachable
 * with the view selector and with the keyboard. A chart alone is not enough for a screen reader
 * user, and the series must not rely on color alone.
 *
 * Supports switching between Donut, Vertical Bar, Horizontal Bar, and Accessible Table views.
 *
 * Content marked `headingEnd` is projected right after the heading (for example a help button),
 * so it never competes with the view selector for the corner of the block.
 */
export interface DashboardAccessibleChartTableData {
  readonly columns: GenericTableColumn[];
  readonly rows: GenericTableRow[];
}

export type DashboardChartView = 'donut' | 'bar' | 'bar-horizontal' | 'line' | 'table';

/**
 * Pixels the kit chart takes around its drawing for a caption of one line: the padding and the
 * border of its card, the space above the caption and one line of it.
 */
const CHART_CAPTION_ROOM = 53;

/**
 * Pixels of one more line of the caption (13 px text at the 1.6 line height of the page). With a
 * fixed height the drawing leaves room for it, so a caption that wraps on a narrow screen still
 * fits in the height of the view instead of making the chart taller than the other views.
 */
const CHART_CAPTION_EXTRA_LINE = 21;

/** Least height of the drawing, so a small fixed height never leaves a chart nobody can read. */
const MIN_DRAWING_HEIGHT = 120;

@Component({
  selector: 'app-dashboard-accessible-chart',
  imports: [
    GenericChart,
    GenericEmptyState,
    GenericProgress,
    GenericSegmented,
    GenericTable,
    GenericTitle,
    TPipe,
  ],
  templateUrl: './dashboard-accessible-chart.component.html',
  styleUrl: './dashboard-accessible-chart.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardAccessibleChartComponent {
  /** Chart type drawn by the kit as initial default. */
  readonly chartType = input.required<'bar' | 'line' | 'donut' | 'bar-horizontal'>();

  /** Accessible name of the chart and of its table: what the data is and for which period. */
  readonly caption = input.required<string>();

  /** Points drawn in the chart, and the source of the default table. */
  readonly chartData = input.required<GenericChartPoint[]>();

  /** Heading of the block; omit it when the page already names the chart. */
  readonly heading = input<string>();

  /** Level of the heading, so it fits the outline of the page. */
  readonly headingLevel = input<1 | 2 | 3>(3);

  /** Formats the values of the chart and of the default table. */
  readonly valueFormat = input<((value: number) => string) | null>(null);

  /** Fixed chart height in pixels; the kit keeps its aspect ratio when omitted. */
  readonly height = input<number | undefined>(undefined);

  /**
   * Fixed height in pixels of the whole view under the heading, whichever view is shown, so
   * changing the view does not move what is under the chart. Every view takes exactly that height,
   * even with little to show: the chart is drawn smaller to leave room for a caption of up to two
   * lines and its card fills the rest, and the horizontal bars and the table keep to it and scroll
   * inside it when they hold more. Only a caption of three lines or more makes the chart taller
   * (it is never cut). Without it every view is as tall as its content. A `height` given too
   * still sets the drawing of the chart.
   */
  readonly viewHeight = input<number | undefined>(undefined);

  /**
   * Starts in `chartType` whatever the platform default view says (SYS-09). For a time series:
   * the default is a categorical view (a donut, bars or the table) and a line drawn as a donut adds
   * up its weeks as if they were parts of a whole. The person can still pick any view.
   */
  readonly ignoreDefaultView = input(false, { transform: booleanAttribute });

  /**
   * Draws a value axis with a few ticks, formatted like the values. Same default as the kit chart.
   * Use it on a line: the kit draws the value labels only on bars, so the axis is what shows the
   * values of a line.
   */
  readonly valueAxis = input(false, { transform: booleanAttribute });

  /**
   * Fixed top of the scale of a bar or a line, as in the kit chart. With a value axis, a top the
   * ticks divide into whole numbers keeps every tick a whole count. Without it the scale ends at
   * the largest value.
   */
  readonly max = input<number | undefined>(undefined);

  /**
   * How the labels under the points of a bar or a line are laid out, as in the kit chart: `auto`
   * drops some when they do not fit, `all` keeps every one and `rotate` keeps every one tilted.
   */
  readonly labelMode = input<'auto' | 'all' | 'rotate'>('auto');

  /** Optional table alternative with matching columns and rows. */
  readonly tableData = input<DashboardAccessibleChartTableData | null>(null);

  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService, { optional: true });
  private readonly systemSettings = inject(SystemSettingsService, { optional: true });

  // `translate()` is the reactive API: these follow the language, `t()` alone would not.
  protected readonly toggleLabel = this.i18n.translate('dashboards.common.toggleViewLabel');
  protected readonly emptyTitle = this.i18n.translate('dashboards.common.empty');
  private readonly labelHeader = this.i18n.translate('dashboards.common.labelColumn');
  private readonly valueHeader = this.i18n.translate('dashboards.common.valueColumn');

  protected readonly viewOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const isLine = this.chartType() === 'line';
    const chartOptions: GenericSegmentedOption[] = isLine
      ? [
          { value: 'line', label: this.i18n.t('dashboards.common.views.line') },
          { value: 'donut', label: this.i18n.t('dashboards.common.views.donut') },
          { value: 'bar', label: this.i18n.t('dashboards.common.views.barVertical') },
          { value: 'bar-horizontal', label: this.i18n.t('dashboards.common.views.barHorizontal') },
        ]
      : [
          { value: 'donut', label: this.i18n.t('dashboards.common.views.donut') },
          { value: 'bar', label: this.i18n.t('dashboards.common.views.barVertical') },
          { value: 'bar-horizontal', label: this.i18n.t('dashboards.common.views.barHorizontal') },
        ];

    return [
      ...chartOptions,
      { value: 'table', label: this.i18n.t('dashboards.common.views.table') },
    ];
  });

  /** Manual view chosen by the user on this chart; resets only if the chartType input changes. */
  private readonly manualView = linkedSignal<
    'bar' | 'line' | 'donut' | 'bar-horizontal',
    DashboardChartView | null
  >({
    source: () => this.chartType(),
    computation: () => null,
  });

  /** Active view mode: donut, bar, bar-horizontal, line, or table. */
  protected readonly activeView = computed<DashboardChartView>(() => {
    const manual = this.manualView();
    if (manual !== null) {
      return manual;
    }
    const fallback = this.chartType();
    if (this.ignoreDefaultView() || !this.systemSettings?.isLoaded()) {
      return fallback;
    }
    const configured = this.systemSettings.settings().defaultChartType;
    const isSupported = this.viewOptions().some(option => option.value === configured);
    return isSupported ? configured : fallback;
  });

  protected readonly isTableView = computed<boolean>(() => this.activeView() === 'table');
  protected readonly isHorizontalBarView = computed<boolean>(
    () => this.activeView() === 'bar-horizontal',
  );

  /** Backward-compatible viewMode indicator. */
  protected readonly viewMode = computed<ViewMode>(() =>
    this.activeView() === 'table' ? 'list' : 'cards',
  );

  protected readonly hasData = computed<boolean>(() => this.chartData().length > 0);

  protected readonly currentKitChartType = computed<'bar' | 'line' | 'donut'>(() => {
    const view = this.activeView();
    if (view === 'donut' || view === 'line' || view === 'bar') {
      return view;
    }
    return 'bar';
  });

  protected readonly formattedValue = computed<(value: number) => string>(() => {
    const format = this.valueFormat();
    return (value: number): string =>
      format
        ? format(value)
        : this.regionalFormat
          ? this.regionalFormat.number(value)
          : formatPlatformNumber(value);
  });

  protected readonly scaleMax = computed<number>(() => {
    const data = this.chartData();
    if (data.length === 0) {
      return 1;
    }
    return Math.max(1, ...data.map(d => d.value));
  });

  protected readonly horizontalChartAriaLabel = computed<string>(() => {
    const data = this.chartData();
    const format = this.formattedValue();
    const pointsStr = data.map(d => `${d.label} ${format(d.value)}`).join(', ');
    const caption = this.caption();
    return caption ? `${caption}, ${pointsStr}` : pointsStr;
  });

  /** Wording of the kit's accessible name for a chart with more than 24 points. */
  protected readonly summaryText = computed<(count: number, max: string) => string>(() => {
    this.i18n.lang();
    return (count: number, max: string): string =>
      this.i18n.t('dashboards.common.chartSummary', { count, max });
  });

  protected readonly resolvedColumns = computed<GenericTableColumn[]>(
    () =>
      this.tableData()?.columns ?? [
        { key: 'label', header: this.labelHeader() },
        { key: 'value', header: this.valueHeader(), align: 'right' },
      ],
  );

  protected readonly resolvedRows = computed<GenericTableRow[]>(() => {
    const custom = this.tableData()?.rows;
    if (custom) {
      return custom;
    }
    const format = this.formattedValue();
    return this.chartData().map(point => ({
      label: point.label,
      value: format(point.value),
    }));
  });

  /**
   * Height of the drawing of the kit chart: the `height` given, or the height of the view less
   * the room of its card and of a caption of two lines.
   */
  protected readonly drawingHeight = computed<number | undefined>(() => {
    const height = this.height();
    const view = this.viewHeight();
    if (height !== undefined || view === undefined) {
      return height;
    }
    return Math.max(view - CHART_CAPTION_ROOM - CHART_CAPTION_EXTRA_LINE, MIN_DRAWING_HEIGHT);
  });

  /** CSS max height of the table, empty when the view has no fixed height. */
  protected readonly tableMaxHeight = computed<string>(() => {
    const view = this.viewHeight();
    return view === undefined ? '' : `${view}px`;
  });

  protected readonly effectivePageSize = computed<number>(() => {
    return Math.max(this.resolvedRows().length, 1);
  });

  protected setActiveView(view: string): void {
    this.manualView.set(view as DashboardChartView);
  }

  protected setViewMode(mode: ViewMode): void {
    if (mode === 'list') {
      this.manualView.set('table');
    } else {
      this.manualView.set(this.chartType());
    }
  }
}
