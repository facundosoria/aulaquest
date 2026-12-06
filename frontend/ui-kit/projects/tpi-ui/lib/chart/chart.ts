import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  booleanAttribute,
  computed,
  inject,
  input,
  model,
  signal,
} from '@angular/core';
import { GenericSegmented } from '../segmented/segmented';
import { GenericSegmentedOption } from '../segmented/segmented.models';

/** Which representation of the data a chart shows. */
export type GenericChartView = 'chart' | 'table' | 'both';

/** Visible wording of the view selector and the data table. */
export interface GenericChartViewLabels {
  /** Accessible name of the selector group. */
  group: string;
  chart: string;
  table: string;
  both: string;
  /** Column header of the point labels. */
  labelHeader: string;
  /** Column header of the point values. */
  valueHeader: string;
}

export interface GenericChartPoint {
  label: string;
  value: number;
  /** Optional fill. Bars and the line use the accent colour unless this is set; donut slices fall back to a palette. */
  color?: string;
  /** Bar tone. `'muted'` draws a lighter bar, for example a period that is still open. */
  tone?: 'default' | 'muted';
  /** Second line under the category label (for example «en curso»). Read with the label. */
  sublabel?: string;
}

/** Which bars show their value: all, none, the ones that fit, or a list of labels or indexes. */
export type GenericChartShowValues = boolean | 'auto' | readonly (string | number)[];

const PALETTE = [
  'var(--accent-primary-fill)',
  'var(--accent-secondary-fill)',
  'var(--accent-gold-semantic-fill)',
  'var(--accent-success-fill)',
  'var(--accent-danger-fill)',
  'var(--text-muted)',
];

/** Drawing area, same as the mock (viewBox 300x160). */
const W = 300;
const H = 160;
const PAD = 24;
const RADIUS = 56;
const CIRCUMFERENCE = 2 * Math.PI * RADIUS;
/**
 * Donut legend: widest and tightest distance between entries, swatch size and the free space kept
 * above and below. Entries draw closer before the viewBox grows, so up to eight fit in 160.
 */
const LEGEND_STEP = 28;
const LEGEND_MIN_STEP = 16;
const LEGEND_SWATCH = 12;
const LEGEND_MARGIN = 12;
/** Average width of one character of the 11px chart text, in viewBox units. */
const CHAR_W = 6;
/** Intervals of the value axis: 0, 25 %, 50 %, 75 % and 100 % of the scale. */
const TICK_INTERVALS = 4;
/** Widest the tick labels may push the plot area in from the left edge. */
const MAX_AXIS_MARGIN = 90;
/** Most points whose values are read out one by one; a longer chart is announced as a summary. */
const MAX_LISTED_POINTS = 24;
/** Distance from the baseline to the text baseline of the category labels. */
const LABEL_OFFSET = 18;
/** Height of the second label line (`sublabel`) under the category label. */
const SUBLABEL_LINE = 14;
/** Free space kept right of the last column in pixel mode with a fixed `barGap`. */
const PIXEL_RIGHT_PAD = 8;

@Component({
  selector: 'generic-chart',
  imports: [GenericSegmented],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './chart.html',
  styleUrl: './chart.css',
})
export class GenericChart {
  readonly type = input<'bar' | 'line' | 'donut'>('bar');
  readonly data = input<GenericChartPoint[]>([]);
  readonly caption = input('');
  /** Optional fixed height in px. By default the chart keeps the aspect ratio of its viewBox. */
  readonly height = input<number | undefined>(undefined);
  /** Formats a value for the value labels, the axis, the titles and the accessible name. */
  readonly valueFormat = input<((value: number) => string) | null>(null);
  /**
   * Show the value above each bar: `'auto'` hides them when they would overlap, `true`/`false`
   * force them, and a list of labels or indexes shows only those bars.
   */
  readonly showValues = input<GenericChartShowValues>('auto');
  /**
   * Bar width in px. Turns on pixel mode for `type="bar"`: the drawing is laid out in real px at
   * the width of the container, so bars and text keep their size instead of scaling with it.
   */
  readonly barWidth = input<number | undefined>(undefined);
  /**
   * Space between bars in px (pixel mode only). With it (0 or more), every column measures
   * `barWidth + barGap`, the chart takes just that width and scrolls sideways when it is wider
   * than its card. Without it (or with a negative or non-finite value) the columns share the
   * width of the container and each bar is centred in its column. A `barWidth` that is not a
   * positive number leaves pixel mode off.
   */
  readonly barGap = input<number | undefined>(undefined);
  /** Category labels: show all, every n-th one when they would overlap, or rotate them. */
  readonly labelMode = input<'all' | 'auto' | 'rotate'>('auto');
  /** Draws a value axis with a few ticks, formatted with `valueFormat`. */
  readonly valueAxis = input(false, { transform: booleanAttribute });
  /** Fixed top of the scale, so paged or compared charts share it. Ignored unless positive. */
  readonly max = input<number | undefined>(undefined);
  /**
   * Wording of the accessible name for a chart with more than 24 points, which is announced
   * as a summary instead of reading every value. Receives the number of points and the largest
   * value, already formatted. The caption, if any, goes in front.
   */
  readonly summaryText = input<(count: number, max: string) => string>(
    (count, max) => `${count} valores, máximo ${max}`,
  );

  /**
   * What is shown: the drawing, a data table derived from `data`, or both. Two-way, so the
   * built-in selector and the host stay in sync. Defaults to the drawing alone.
   */
  readonly view = model<GenericChartView>('chart');
  /** Shows the built-in chart/table/both selector above the chart. */
  readonly viewSelector = input(false, { transform: booleanAttribute });
  /** Wording of the selector and of the table headers. */
  readonly viewLabels = input<GenericChartViewLabels>({
    group: 'Vista de los datos',
    chart: 'Gráfico',
    table: 'Tabla',
    both: 'Ambos',
    labelHeader: 'Categoría',
    valueHeader: 'Valor',
  });

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  /** Measured content width of the figure in px; 0 until measured (or where nothing is laid out). */
  private readonly drawingWidth = signal(0);
  /** Whether the first measurement ran; until then a responsive pixel chart stays hidden. */
  protected readonly measured = signal(false);

  constructor() {
    const destroyRef = inject(DestroyRef);
    afterNextRender(() => {
      // The figure is always rendered (the svg is not, in table view). Its content box, inside the
      // padding, is the width the svg takes, so measuring it keeps 1 unit = 1 px in every view.
      const figure = this.host.nativeElement.querySelector('figure');
      if (!figure) return;
      const measure = () => {
        const style = getComputedStyle(figure);
        const padding =
          (parseFloat(style.paddingLeft) || 0) + (parseFloat(style.paddingRight) || 0);
        this.drawingWidth.set(Math.max(0, Math.floor(figure.clientWidth - padding)));
        this.measured.set(true);
      };
      measure();
      if (typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(measure);
      observer.observe(figure);
      destroyRef.onDestroy(() => observer.disconnect());
    });
  }

  /** `barWidth` as a usable number: positive and finite, otherwise `null`. */
  private readonly validBarWidth = computed(() => {
    const width = this.barWidth();
    return width !== undefined && Number.isFinite(width) && width > 0 ? width : null;
  });

  /** Pixel mode: a bar chart with a valid `barWidth` is drawn 1 unit = 1 px. */
  readonly pixelMode = computed(() => this.type() === 'bar' && this.validBarWidth() !== null);

  /** Fixed column pitch in pixel mode when `barGap` is a number of 0 or more, otherwise `null`. */
  private readonly fixedPitch = computed(() => {
    const gap = this.barGap();
    const width = this.validBarWidth();
    if (!this.pixelMode() || width === null || gap === undefined) return null;
    if (!Number.isFinite(gap) || gap < 0) return null;
    return width + gap;
  });

  /** Responsive pixel mode (no fixed pitch) waits for the first measurement before showing. */
  protected readonly hiddenUntilMeasured = computed(
    () => this.pixelMode() && this.fixedPitch() === null && !this.measured(),
  );

  /** A fixed `barGap` can make the chart wider than its card; it then scrolls sideways. */
  protected readonly scrollable = computed(() => this.fixedPitch() !== null);

  /** Whether any point carries a second label line. */
  private readonly hasSublabels = computed(() => this.data().some(point => !!point.sublabel));

  /** Height of the drawing area of bars and lines: `height` in pixel mode, 160 otherwise. */
  private readonly plotHeight = computed(() => {
    const height = this.height();
    return this.pixelMode() && height !== undefined && height > 0 ? height : H;
  });

  /** Width of the viewBox: 300, or real px in pixel mode. */
  protected readonly viewWidth = computed(() => {
    if (!this.pixelMode()) return W;
    const count = Math.max(1, this.data().length);
    const pitch = this.fixedPitch();
    if (pitch !== null) return this.axisFrom() + count * pitch + this.rightPad();
    const measured = this.drawingWidth();
    if (measured > 0) return measured;
    // Nothing laid out (no measurement possible): give every column twice the bar width.
    return this.axisFrom() + count * 2 * (this.validBarWidth() ?? 0) + this.rightPad();
  });

  /** Rendered width of the svg: the exact chart width with a fixed `barGap`, the CSS width otherwise. */
  protected readonly svgWidth = computed(() =>
    this.fixedPitch() !== null ? this.viewWidth() : null,
  );

  /** Rendered height of the svg: the viewBox height in pixel mode, so 1 unit is 1 px. */
  protected readonly svgHeight = computed(() =>
    this.pixelMode() ? this.viewHeight() : (this.height() ?? null),
  );

  protected readonly viewOptions = computed<GenericSegmentedOption[]>(() => {
    const labels = this.viewLabels();
    return [
      { value: 'chart', label: labels.chart },
      { value: 'table', label: labels.table },
      { value: 'both', label: labels.both },
    ];
  });

  protected readonly showChart = computed(() => this.view() !== 'table');
  protected readonly showTable = computed(() => this.view() !== 'chart');

  /** Selector bridge: the segmented control speaks strings. */
  protected setView(value: string): void {
    if (value === 'chart' || value === 'table' || value === 'both') this.view.set(value);
  }

  /** Rows of the data table: the same points and formatted values the drawing uses. */
  protected readonly tableRows = computed(() => {
    const format = this.format();
    return this.data().map(point => ({ label: this.fullLabel(point), text: format(point.value) }));
  });

  /** Height of the viewBox; a donut grows it when its legend would not fit in the default 160. */
  protected readonly viewHeight = computed(() => {
    if (this.type() !== 'donut') return this.plotHeight();
    return Math.max(H, this.legendHeight() + 2 * LEGEND_MARGIN);
  });

  /** Vertical centre of the donut and its legend. */
  protected readonly donutCy = computed(() => this.viewHeight() / 2);

  /** Distance between legend entries: as wide as the default 160 allows, never below the minimum. */
  private readonly legendStep = computed(() => {
    const gaps = this.data().length - 1;
    const fit = (H - 2 * LEGEND_MARGIN - LEGEND_SWATCH) / Math.max(1, gaps);
    return Math.max(LEGEND_MIN_STEP, Math.min(LEGEND_STEP, fit));
  });

  private readonly legendHeight = computed(
    () => Math.max(0, this.data().length - 1) * this.legendStep() + LEGEND_SWATCH,
  );

  /** Top of the scale: the fixed `max`, or the largest value (at least 1). */
  readonly scaleMax = computed(() => {
    const fixed = this.max();
    return fixed !== undefined && fixed > 0 ? fixed : Math.max(1, ...this.data().map(d => d.value));
  });

  /** Formats a value with `valueFormat`, or prints it as is. */
  readonly format = computed(() => {
    const format = this.valueFormat();
    return (value: number): string => (format ? format(value) : String(value));
  });

  /** Accessible name: every point up to 24, a summary (count and maximum) from 25 on. */
  readonly ariaLabel = computed(() => {
    const data = this.data();
    const format = this.format();
    if (data.length <= MAX_LISTED_POINTS) {
      return data.map(d => `${this.fullLabel(d)} ${format(d.value)}`).join(', ');
    }
    const summary = this.summaryText()(data.length, format(Math.max(...data.map(d => d.value))));
    return this.caption() ? `${this.caption()}, ${summary}` : summary;
  });

  /** Whether the category labels are drawn tilted. */
  readonly rotated = computed(() => this.labelMode() === 'rotate');

  private readonly widestLabel = computed(
    () => Math.max(0, ...this.data().map(d => d.label.length)) * CHAR_W,
  );

  /** Ticks of the value axis, from 0 up to the top of the scale. */
  readonly ticks = computed(() => {
    if (!this.valueAxis()) return [];
    const format = this.format();
    return Array.from({ length: TICK_INTERVALS + 1 }, (_, i) => {
      const value = (this.scaleMax() * i) / TICK_INTERVALS;
      return { value, text: format(value), y: this.yFor(value) };
    });
  });

  /** Left edge of the plot area; moves in when the axis needs room for its labels. */
  protected readonly axisFrom = computed(() => {
    if (!this.valueAxis()) return PAD;
    const widest = Math.max(...this.ticks().map(tick => tick.text.length)) * CHAR_W;
    return Math.min(MAX_AXIS_MARGIN, Math.max(PAD, widest + 8));
  });

  /** Free space right of the last column; grows when tilted labels reach past it. */
  private readonly rightPad = computed(() => {
    const reach = this.rotated() ? Math.ceil(this.widestLabel() * 0.71) + 4 : 0;
    const min = this.fixedPitch() !== null ? PIXEL_RIGHT_PAD : PAD;
    return Math.min(70, Math.max(min, reach));
  });

  /** Right edge of the plot area; moves in when tilted labels reach past the last column. */
  protected readonly axisTo = computed(() => this.viewWidth() - this.rightPad());

  /** Baseline of the bars; moves up when tilted labels or a second label line need room below it. */
  protected readonly axisY = computed(() => {
    const band = this.rotated()
      ? Math.min(70, Math.ceil(this.widestLabel() * 0.71) + LABEL_OFFSET)
      : PAD + (this.hasSublabels() ? SUBLABEL_LINE : 0);
    return this.plotHeight() - Math.max(PAD, band);
  });

  /** Text baseline of the category labels and of the second label line. */
  protected readonly labelY = computed(() => this.axisY() + LABEL_OFFSET);
  protected readonly sublabelY = computed(() => this.labelY() + SUBLABEL_LINE);

  /** Width of one column of the plot area. */
  private readonly columnWidth = computed(
    // At least 1: a card narrower than the axis margins must not give bars a negative width.
    () =>
      this.fixedPitch() ??
      Math.max(1, (this.axisTo() - this.axisFrom()) / Math.max(1, this.data().length)),
  );

  /**
   * Whether the value labels fit above the bars (always, when `showValues` is forced). A list in
   * `showValues` is resolved per bar by `valueShownFor`.
   */
  readonly valuesVisible = computed(() => {
    const mode = this.showValues();
    if (typeof mode === 'boolean') return mode;
    if (mode !== 'auto') return false;
    const format = this.format();
    const widest = Math.max(0, ...this.data().map(d => format(d.value).length)) * CHAR_W;
    return this.columnWidth() >= widest + 2;
  });

  /** Whether the value of one bar is drawn, honouring a list of labels or indexes. */
  private valueShownFor(point: GenericChartPoint, index: number): boolean {
    const mode = this.showValues();
    if (Array.isArray(mode)) return mode.includes(index) || mode.includes(point.label);
    return this.valuesVisible();
  }

  /** Label and sublabel together, as they are read out: «S12 (en curso)». */
  private fullLabel(point: GenericChartPoint): string {
    return point.sublabel ? `${point.label} (${point.sublabel})` : point.label;
  }

  /** Draw one category label out of every `labelStep`. */
  private readonly labelStep = computed(() => {
    const mode = this.labelMode();
    if (mode === 'all') return 1;
    const needed = mode === 'rotate' ? 10 : this.widestLabel() + 4;
    return Math.max(1, Math.ceil(needed / this.columnWidth()));
  });

  /** Column geometry shared by bars, line points and axis labels. */
  readonly columns = computed(() => {
    const items = this.data();
    const bw = this.columnWidth();
    const from = this.axisFrom();
    const step = this.labelStep();
    const width = this.validBarWidth();
    // A bar wider than its column shrinks to the column, so it never covers the next one.
    const fixedBar = this.pixelMode() && width !== null ? Math.min(width, bw) : null;
    return items.map((point, i) => {
      const y = this.yFor(point.value);
      const cx = from + bw * i + bw / 2;
      const w = fixedBar ?? bw * 0.64;
      return {
        ...point,
        text: this.format()(point.value),
        name: this.fullLabel(point),
        cx,
        y,
        x: cx - w / 2,
        w,
        h: this.axisY() - y,
        muted: point.tone === 'muted',
        showLabel: i % step === 0,
        showValue: this.valueShownFor(point, i),
      };
    });
  });

  readonly linePoints = computed(() =>
    this.columns()
      .map(col => `${col.cx},${col.y}`)
      .join(' '),
  );

  readonly total = computed(() => this.data().reduce((sum, point) => sum + point.value, 0));

  readonly donut = computed(() => {
    const total = this.total() || 1;
    const format = this.format();
    const legendTop = this.donutCy() - this.legendHeight() / 2;
    const step = this.legendStep();
    let offset = 0;
    return this.data().map((point, i) => {
      const len = (point.value / total) * CIRCUMFERENCE;
      const item = {
        ...point,
        text: format(point.value),
        color: point.color ?? PALETTE[i % PALETTE.length],
        dash: `${len} ${CIRCUMFERENCE - len}`,
        offset: -offset,
        legendY: legendTop + i * step,
      };
      offset += len;
      return item;
    });
  });

  /**
   * Vertical position of a value between the baseline and the top padding. A value above the
   * top of the scale (a fixed `max` lower than the data) is drawn at the top, not off the chart.
   */
  private yFor(value: number): number {
    const baseline = this.axisY();
    return baseline - (Math.min(value, this.scaleMax()) / this.scaleMax()) * (baseline - PAD);
  }
}
