import {
  afterEveryRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';

/** One figure of the detail of a period, already formatted and translated. */
export interface TimeseriesBarDetail {
  readonly term: string;
  readonly value: string;
}

/** State of a period: how much of it the amount counts. Each one has its own color. */
export type TimeseriesState = 'closed' | 'partial' | 'clipped' | 'upcoming';

/** One column of the chart: a period with its cost and, on demand, its exact figures. */
export interface TimeseriesBar {
  /** Stable identity of the period (its start date), to remember which one is selected. */
  readonly key: string;
  /** Period label, with "(parcial)" or "(recortado)" already appended when it is incomplete. */
  readonly label: string;
  /** Period label as it goes under its column: short, with no state suffix. */
  readonly shortLabel: string;
  /** Cost as a number, only to size the column. */
  readonly value: number;
  /** Cost formatted for display, rounded to the cent. */
  readonly amount: string;
  /**
   * The period does not count all its days: it is still running, or the range cuts it. The tone
   * of the column and the legend say it; the label of the period says it in words.
   */
  readonly isIncomplete: boolean;
  /** Its state, which picks the color of its column. */
  readonly state: TimeseriesState;
  /** Exact figures of the period, shown under the chart when the admin picks its column. */
  readonly details: readonly TimeseriesBarDetail[];
}

/** One entry of the legend: a state of the periods and its color. */
export interface TimeseriesLegendItem {
  /** Stable identity of the state: also the one that picks its color. */
  readonly key: string;
  /** Name of the state, the same word the label of a period carries, e.g. "Recortado". */
  readonly label: string;
  /** What the state means for the amount of the period; the page puts it in its help. */
  readonly description: string;
  /** Drawn with the tone of an incomplete period (gold) instead of the closed one. */
  readonly isIncomplete: boolean;
}

/** Free space kept under the chart, so it never touches the edge of the window. */
const BOTTOM_GAP = 40;
/** The columns never get shorter than this, whatever the window. */
const MIN_TRACK = 64;
const MAX_TRACK = 360;

/** Counter that makes the ids of each chart instance unique. */
let nextChartId = 0;

/**
 * Column chart of the cost per period: time runs from left to right, so the oldest period is on
 * the left and the newest on the right, as in any evolution chart. Each column is as tall as its
 * cost against `scale`, with the amount over it and the period under it. Picking a column (a real
 * button, reachable with the keyboard) opens the exact figures of that period under the chart, one
 * at a time. Incomplete periods are gold; the legend names the colors, and the page explains what
 * each state means in its help. The heading lives in the page and names the chart through
 * `labelledBy`; every column reads as "period, amount".
 *
 * Built by hand on purpose, not with GenericChart: its bars draw every label and value at a fixed
 * size in a 300×160 viewBox, so they overlap from about eight bars on, and its accessible name
 * reads every point in one go (ui-kit#84).
 */
@Component({
  selector: 'app-timeseries-chart',
  standalone: true,
  template: `
    <div class="chart">
      @if (legend().length) {
        <ul class="legend" role="list" [attr.aria-label]="legendLabel() || null">
          @for (item of legend(); track item.key) {
            <li class="legend-item">
              <span
                class="legend-swatch"
                [class]="'legend-swatch tone-' + item.key"
                aria-hidden="true"
              ></span>
              {{ item.label }}
            </li>
          }
        </ul>
      }
      <!-- role="list": Safari/VoiceOver drops the list semantics of a list without bullets. -->
      <ul class="cols" role="list" [attr.aria-labelledby]="labelledBy() || null">
        @for (bar of bars(); track bar.key) {
          @let isOpen = selectedKey() === bar.key;
          <li
            class="col"
            [class]="'col tone-' + bar.state"
            [class.is-incomplete]="bar.isIncomplete"
            [class.is-selected]="isOpen"
          >
            <!-- ui-kit#84: custom column trigger; GenericChart bars cannot select a period. -->
            <button
              type="button"
              class="col-button"
              [attr.aria-label]="bar.label + ', ' + bar.amount"
              [attr.aria-pressed]="isOpen"
              [attr.aria-controls]="isOpen ? detailId() : null"
              (click)="toggle(bar.key)"
            >
              <span class="col-amount">{{ bar.amount }}</span>
              <span class="col-track" aria-hidden="true">
                <span class="col-bar" [style.block-size.%]="percent(bar)"></span>
              </span>
              <span class="col-label">{{ bar.shortLabel }}</span>
            </button>
          </li>
        }
      </ul>
      <!-- The figures have their place reserved: opening them never moves the chart. -->
      <div class="detail-slot">
        @if (selected(); as bar) {
          <section class="detail" [id]="detailId()" [attr.aria-label]="bar.label">
            <h3 class="detail-title">{{ bar.label }}</h3>
            <dl class="detail-list">
              @for (detail of bar.details; track detail.term) {
                <div class="detail-item">
                  <dt>{{ detail.term }}</dt>
                  <dd>{{ detail.value }}</dd>
                </div>
              }
            </dl>
          </section>
        }
      </div>
    </div>
  `,
  styleUrl: './timeseries-chart.component.css',
  host: {
    '[style.--track-height.px]': 'trackHeight()',
    '(window:resize)': 'onWindowResize()',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TimeseriesChartComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /**
   * Height of the columns, in px: what is left of the window under the chart once its labels and
   * the reserved room for the figures are counted, so the chart always fills the screen and never
   * scrolls it. `null` (not measured yet) leaves the CSS default.
   */
  protected readonly trackHeight = signal<number | null>(null);

  constructor() {
    // After every render, so the columns follow the periods that come in (another page, filters).
    afterEveryRender(() => this.fitToWindow());
  }

  /** The window changed size: the columns take the new room. */
  protected onWindowResize(): void {
    this.fitToWindow();
  }

  private fitToWindow(): void {
    const track = this.host.nativeElement.querySelector<HTMLElement>('.col-track');
    if (!track || !window.innerHeight) {
      return;
    }
    const { top, height } = track.getBoundingClientRect();
    // What sits from the top of the columns to the end of the chart that is not column.
    const rest = this.host.nativeElement.getBoundingClientRect().bottom - top - height;
    const free = window.innerHeight - BOTTOM_GAP - top - rest;
    this.trackHeight.set(Math.round(Math.min(MAX_TRACK, Math.max(MIN_TRACK, free))));
  }

  /** One column per period on screen, oldest first. */
  readonly bars = input.required<TimeseriesBar[]>();

  /** Id of the heading that names the chart, e.g. the page's "Costo por semana". */
  readonly labelledBy = input('');

  /** States of the periods in the data, with their color; empty draws no legend. */
  readonly legend = input<readonly TimeseriesLegendItem[]>([]);

  /** Accessible name of the legend, e.g. "Referencias del gráfico". */
  readonly legendLabel = input('');

  /**
   * Value of a full column. A paged chart passes the most expensive period of the whole range, so
   * a column keeps its height from page to page; by default it is the tallest column shown.
   */
  readonly scale = input<number | undefined>(undefined);

  /** Period whose figures are open; it closes when other periods come in (another page or filters). */
  protected readonly selectedKey = linkedSignal<string, string | null>({
    source: () =>
      this.bars()
        .map(bar => bar.key)
        .join('|'),
    computation: () => null,
  });

  protected readonly selected = computed(
    () => this.bars().find(bar => bar.key === this.selectedKey()) ?? null,
  );

  /** Value of a full column. Never zero, so every column has a valid scale. */
  protected readonly max = computed(
    () => (this.scale() ?? Math.max(0, ...this.bars().map(bar => bar.value))) || 1,
  );

  /** Id of the open figures, for the `aria-controls` of the column; unique per chart. */
  private readonly idPrefix = `timeseries-detail-${++nextChartId}`;

  protected detailId(): string {
    return this.idPrefix;
  }

  /** Height of a column as a share of the chart, 0 to 100. */
  protected percent(bar: TimeseriesBar): number {
    return Math.min(100, (bar.value / this.max()) * 100);
  }

  /** Picks a period, or closes it when it is the one already open. */
  protected toggle(key: string): void {
    this.selectedKey.update(current => (current === key ? null : key));
  }
}
