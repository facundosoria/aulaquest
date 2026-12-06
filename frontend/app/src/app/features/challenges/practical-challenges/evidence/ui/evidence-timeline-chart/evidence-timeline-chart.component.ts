import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { ConfidenceLabel } from '../../evidence-panel.models';

/** A time mark on the chart axis; the first and last are pinned to the edges. */
export interface TimelineChartTick {
  readonly key: string;
  readonly position: number;
  readonly label: string;
  readonly edge: 'start' | 'end' | null;
}

/** The stretch of the chart one session covers (top lane). */
export interface TimelineChartSessionBand {
  readonly key: string;
  readonly label: string;
  readonly position: number;
  readonly width: number;
}

/** A time-anchored gap (second lane): a reconciled break or an unexplained hole. */
export interface TimelineChartGapBand {
  readonly key: string;
  readonly rowIndex: number;
  readonly label: string;
  readonly shortLabel: string;
  readonly ariaLabel: string;
  readonly unexplained: boolean;
  readonly position: number;
  readonly width: number;
}

/** One event (bottom lane); its mark carries the confidence. */
export interface TimelineChartDot {
  readonly key: string;
  readonly rowIndex: number;
  readonly position: number;
  readonly label: string;
  readonly confidence: ConfidenceLabel;
  readonly selected: boolean;
  readonly highlighted: boolean;
  readonly ariaLabel: string;
}

/**
 * The overview chart of the evidence timeline: session lane, gap lane and event dots over a
 * time axis. Clicking a gap or a dot asks the timeline to scroll its list to that row.
 * Marks and borders tell the kinds apart, never colour alone (DSH-009).
 */
@Component({
  selector: 'app-evidence-timeline-chart',
  standalone: true,
  imports: [GenericButtonStyle],
  template: `
    <div class="timeline__chart-scroll">
      <div class="timeline__chart" [style.width.px]="trackWidth()">
        @for (tick of ticks(); track tick.key) {
          <span
            class="timeline__tick"
            [class.timeline__tick--start]="tick.edge === 'start'"
            [class.timeline__tick--end]="tick.edge === 'end'"
            [style.left.%]="tick.position"
            aria-hidden="true"
          >
            <b>{{ tick.label }}</b>
          </span>
        }
        @for (band of sessionBands(); track band.key) {
          <span
            class="timeline__band"
            [style.left.%]="band.position"
            [style.width.%]="band.width"
            [title]="band.label"
          >
            {{ band.label }}
          </span>
        }
        @for (band of gapBands(); track band.key) {
          <button
            genericButton
            variant="quiet"
            type="button"
            class="timeline__gap-band"
            [class.timeline__gap-band--unexplained]="band.unexplained"
            [style.left.%]="band.position"
            [style.width.%]="band.width"
            [attr.aria-label]="band.ariaLabel"
            [title]="band.ariaLabel"
            (click)="rowRequested.emit(band.rowIndex)"
          >
            @if (band.unexplained) {
              <span class="timeline__gap-band-label">{{ band.label }}</span>
              <span class="timeline__gap-band-label timeline__gap-band-label--short">
                {{ band.shortLabel }}
              </span>
            } @else {
              <span class="timeline__gap-band-label">{{ band.label }}</span>
            }
          </button>
        }
        <div class="timeline__axis" aria-hidden="true"></div>
        @for (dot of dots(); track dot.key) {
          <button
            genericButton
            variant="quiet"
            type="button"
            class="timeline__dot"
            [class.timeline__dot--selected]="dot.selected"
            [class.timeline__dot--highlighted]="dot.highlighted"
            [style.left.%]="dot.position"
            [attr.aria-label]="dot.ariaLabel"
            [attr.aria-current]="dot.selected ? 'true' : null"
            [title]="dot.ariaLabel"
            (click)="rowRequested.emit(dot.rowIndex)"
          >
            <i
              class="timeline__dot-mark"
              [class.timeline__dot-mark--attested]="dot.confidence === 'ATTESTED'"
              [class.timeline__dot-mark--corroborated]="dot.confidence === 'CORROBORATED'"
              aria-hidden="true"
            ></i>
            <i class="timeline__dot-seq" aria-hidden="true">{{ dot.label }}</i>
          </button>
        }
      </div>
    </div>
  `,
  styles: [
    `
      :host {
        display: block;
      }

      /* A long history slides side to side inside the box. The strip under the
         chart is reserved for the horizontal scrollbar, so showing it never makes
         the card taller: the total height is the chart plus that strip, whether or
         not the bar is there. */
      .timeline__chart-scroll {
        --timeline-chart-height: 9.5rem;
        --timeline-scrollbar-strip: 0.75rem;

        height: calc(var(--timeline-chart-height) + var(--timeline-scrollbar-strip));
        overflow: auto hidden;
        overscroll-behavior-inline: contain;
        scrollbar-width: thin;
      }

      /* Four lanes, as the mock: sessions on top, gaps under them, the time axis,
         and the event dots below it. */
      .timeline__chart {
        position: relative;
        min-width: 42rem;
        height: var(--timeline-chart-height, 9.5rem);
        margin-inline: 1.25rem;
      }

      .timeline__tick {
        position: absolute;
        top: 0;
        bottom: 1.5rem;
        width: 1px;
        background: var(--tpi-border);
      }

      .timeline__tick b {
        position: absolute;
        bottom: -1.375rem;
        left: 0;
        transform: translateX(-50%);
        font-family: var(--tpi-font-mono, monospace);
        font-size: var(--fs-micro);
        font-weight: 400;
        color: var(--tpi-text-secondary);
        white-space: nowrap;
      }

      /* The first and last tick labels would be clipped by the track edges. */
      .timeline__tick--start b {
        transform: none;
      }

      .timeline__tick--end b {
        transform: translateX(-100%);
      }

      .timeline__band {
        position: absolute;
        top: 0;
        height: 1.625rem;
        padding: 0 0.5rem;
        overflow: hidden;
        border: 1px solid var(--tpi-border);
        border-radius: 0.375rem;
        background: var(--bg-surface-alt);
        color: var(--tpi-text-secondary);
        font-family: var(--tpi-font-mono, monospace);
        font-size: var(--fs-micro);
        line-height: 1.5rem;
        text-overflow: ellipsis;
        white-space: nowrap;
      }

      /* A break is information, not a problem: light blue, dashed. An unexplained
         silence is the one to look at: light amber, solid. Both keep a pale fill so
         the label on top stays readable (WCAG 1.4.3). */
      .timeline__gap-band {
        position: absolute;
        top: 2.375rem;
        height: 1.75rem;
        padding: 0 0.5rem;
        overflow: hidden;
        border: 1px dashed var(--tpi-primary);
        border-radius: 0.375rem;
        background: color-mix(in srgb, var(--tpi-primary) 12%, var(--tpi-surface));
        color: var(--tpi-primary);
        container-type: inline-size;
        font-family: var(--tpi-font-mono, monospace);
        font-size: var(--fs-micro);
        font-weight: 600;
        line-height: 1.625rem;
        text-align: center;
        white-space: nowrap;
        cursor: pointer;
        display: block;
      }

      /* The name stays centered in the band; a band too narrow for the full
         "Sin explicación" swaps to the short "Hueco", so it never truncates. */
      .timeline__gap-band-label {
        display: inline-block;
        max-width: 100%;
        overflow: hidden;
        text-overflow: ellipsis;
      }

      .timeline__gap-band-label--short {
        display: none;
      }

      @container (max-width: 9rem) {
        .timeline__gap-band-label--short {
          display: inline-block;
        }

        .timeline__gap-band-label:not(.timeline__gap-band-label--short) {
          display: none;
        }
      }

      .timeline__gap-band--unexplained {
        border-style: solid;
        border-color: var(--tpi-warning);
        background: color-mix(in srgb, var(--tpi-warning) 16%, var(--tpi-surface));
        color: var(--tpi-text);
      }

      .timeline__gap-band:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
      }

      .timeline__axis {
        position: absolute;
        top: 5.875rem;
        right: 0;
        left: 0;
        height: 1px;
        background: var(--border-highlight);
      }

      .timeline__dot {
        position: absolute;
        top: 5.125rem;
        display: flex;
        width: 1.875rem;
        margin-left: -0.9375rem;
        padding: 0;
        flex-direction: column;
        align-items: center;
        gap: 0.3125rem;
        border: 0;
        background: transparent;
        cursor: pointer;
        justify-content: flex-start;
        height: auto;
        font: inherit;
      }

      .timeline__dot-mark {
        width: 1.125rem;
        height: 1.125rem;
        border: 2.5px solid var(--tpi-primary);
        border-radius: 50%;
        background: transparent;
      }

      .timeline__dot-mark--attested {
        background: var(--tpi-primary);
      }

      .timeline__dot-mark--corroborated {
        background: linear-gradient(90deg, var(--tpi-primary) 50%, transparent 50%);
      }

      .timeline__dot-seq {
        font-family: var(--tpi-font-mono, monospace);
        font-size: var(--fs-micro);
        font-style: normal;
        color: var(--tpi-text-secondary);
      }

      .timeline__dot--selected .timeline__dot-mark {
        box-shadow:
          0 0 0 3px var(--tpi-surface),
          0 0 0 5px var(--tpi-primary);
      }

      .timeline__dot--selected .timeline__dot-seq {
        color: var(--tpi-text);
        font-weight: 500;
      }

      /* Dashed ring: the shape, not only the warning color, tells it apart from the selection. */
      .timeline__dot--highlighted .timeline__dot-mark {
        outline: 2px dashed var(--tpi-warning);
        outline-offset: 3px;
      }

      .timeline__dot:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceTimelineChartComponent {
  readonly ticks = input.required<readonly TimelineChartTick[]>();
  readonly sessionBands = input.required<readonly TimelineChartSessionBand[]>();
  readonly gapBands = input.required<readonly TimelineChartGapBand[]>();
  readonly dots = input.required<readonly TimelineChartDot[]>();
  /** Chart width in px: wide enough for every dot, scrolled sideways when longer. */
  readonly trackWidth = input.required<number>();

  /** A gap band or a dot was clicked: the row of the list it stands for. */
  readonly rowRequested = output<number>();
}
