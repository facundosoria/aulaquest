import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

/** Possible evaluation states for a stacked bar segment. */
export type StackedBarSegmentState = 'done' | 'pending' | 'failed';

/** One segment in a multi-evaluation stacked bar. */
export interface StackedBarSegment {
  /** Unique identifier for the segment. */
  id: string;
  /** Human-readable label (e.g. 'Tests', 'Patterns'). */
  label: string;
  /** Points or value allocated to this segment. */
  value: number;
  /** Optional semantic tone ('primary', 'secondary', 'success', 'danger', 'gold') or CSS token. */
  tone?: string;
  /** 1-based index in the categorical palette (1..8). Defaults to item order in segments. */
  colorIndex?: number;
  /** Evaluation state: 'done' (solid), 'pending' (striped), 'failed' (danger outline + stripes). */
  state?: StackedBarSegmentState;
}

/** Threshold marker (e.g. passing line) on the stacked bar. */
export interface StackedBarMarker {
  /** Numeric threshold value where the marker is positioned. */
  value: number;
  /** Descriptive label for the marker (e.g. 'Para aprobar: más de 60'). */
  label: string;
}

interface DisplaySegment extends StackedBarSegment {
  widthPercent: number;
  color: string;
  state: StackedBarSegmentState;
}

/**
 * Multi-segment horizontal stacked bar representing multiple evaluations or categories,
 * with optional threshold marker, states (done, pending, failed), and accessible summary.
 *
 * @example
 * ```html
 * <generic-stacked-bar
 *   [segments]="[
 *     { id: 'tests', label: 'Tests', value: 40, state: 'done' },
 *     { id: 'patterns', label: 'Patterns', value: 22.5, state: 'done' },
 *     { id: 'coverage', label: 'Coverage', value: 15, state: 'pending' }
 *   ]"
 *   [max]="100"
 *   [marker]="{ value: 60, label: 'Para aprobar: más de 60' }"
 *   (segmentClick)="onSelectSegment($event)"
 * />
 * ```
 */
@Component({
  selector: 'generic-stacked-bar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './stacked-bar.html',
  styleUrl: './stacked-bar.css',
})
export class GenericStackedBar {
  /** List of evaluation segments to display. */
  readonly segments = input<StackedBarSegment[]>([]);

  /** Maximum scale value (default 100). Clamped to at least 0.0001. */
  readonly max = input<number>(100);

  /** Optional threshold marker with value and label. */
  readonly marker = input<StackedBarMarker | null>(null);

  /** Explicit accessible name override. If omitted, an informative summary is computed. */
  readonly ariaLabel = input<string>('');

  /** Emitted when a segment is clicked or activated via keyboard. */
  readonly segmentClick = output<string>();

  /** Effective maximum value used for width calculations. */
  readonly effectiveMax = computed(() => {
    const m = this.max();
    return m > 0 ? m : 100;
  });

  /** Resolved segments with percentages and colors. */
  readonly displaySegments = computed<DisplaySegment[]>(() => {
    const list = this.segments();
    const maxVal = this.effectiveMax();
    return list.map((seg, index) => {
      const state = seg.state ?? 'done';
      const widthPercent = Math.max(0, (seg.value / maxVal) * 100);
      let color: string;

      if (seg.colorIndex && seg.colorIndex >= 1 && seg.colorIndex <= 8) {
        color = `var(--category-${seg.colorIndex})`;
      } else if (seg.tone) {
        if (seg.tone.startsWith('--')) {
          color = `var(${seg.tone})`;
        } else if (['primary', 'secondary', 'success', 'danger', 'gold'].includes(seg.tone)) {
          color = `var(--accent-${seg.tone}-fill)`;
        } else {
          color = seg.tone;
        }
      } else {
        color = `var(--category-${(index % 8) + 1})`;
      }

      return {
        ...seg,
        state,
        widthPercent,
        color,
      };
    });
  });

  /** Position percentage of the threshold marker. */
  readonly markerPercent = computed(() => {
    const m = this.marker();
    if (!m) return 0;
    return Math.min(100, Math.max(0, (m.value / this.effectiveMax()) * 100));
  });

  /** Accessible label describing all segments and threshold. */
  readonly computedAriaLabel = computed(() => {
    const explicit = this.ariaLabel();
    if (explicit) return explicit;

    const parts = this.segments().map(s => {
      const stateNote =
        s.state === 'pending' ? ' (pendiente)' : s.state === 'failed' ? ' (no alcanzó mínimo)' : '';
      return `${s.label}: ${s.value}${stateNote}`;
    });

    const m = this.marker();
    if (m) {
      parts.push(`Umbral ${m.label} (${m.value})`);
    }

    return parts.length > 0 ? parts.join(', ') : 'Barra de progreso acumulada';
  });

  /** Handles activation of a segment. */
  onSegmentClick(id: string): void {
    this.segmentClick.emit(id);
  }
}
