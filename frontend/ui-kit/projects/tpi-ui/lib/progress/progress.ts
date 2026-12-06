import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { ArcadeSize, ArcadeTone, Tone, toColorTone, toTone } from '../types';

/** One level of a stacked progress bar. */
export interface GenericProgressStackItem {
  /** Amount this level contributes; its width is proportional to the sum of all levels. */
  readonly value: number;
  readonly tone: ArcadeTone;
  /** Name of the level, said in the text alternative (e.g. "Fácil"). */
  readonly label: string;
}

/**
 * Progress indicator. Renders as a continuous bar, as discrete segments, as a row of
 * hearts for the arcade lives display, or as one stacked bar with a segment per level.
 */
@Component({
  selector: 'generic-progress',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './progress.html',
  styleUrl: './progress.css',
  host: {
    '[class.hearts-mode]': 'hearts()',
  },
})
export class GenericProgress {
  /** Current amount of progress, clamped to `[0, max]`. */
  readonly value = input(0);
  /** Amount that counts as complete. */
  readonly max = input(100);
  readonly tone = input<Exclude<Tone, 'neutral'>, Exclude<ArcadeTone, 'neutral'>>('gold', {
    transform: toColorTone,
  });
  readonly size = input<ArcadeSize>('md');
  /** Accessible name of the indicator. */
  readonly label = input('');
  /** Accessible name override for the progress bar without rendering a visible label. */
  readonly ariaLabel = input('');
  /**
   * Text announced instead of the number (`aria-valuetext`), e.g. the real percentage once the
   * measurement passes `max`. `null` leaves the attribute out.
   */
  readonly valueText = input<string | null>(null);
  /** Shows the raw `value / max` text. */
  readonly showValue = input(false);
  /** Shows the rounded percentage. */
  readonly showPercent = input(false);
  /** Size of the value aligned beside a continuous progress bar. */
  readonly valueSize = input<'normal' | 'large'>('normal');
  /** Draws `max` discrete segments instead of a continuous bar. */
  readonly segmented = input(false);
  /**
   * Draws one bar split into a segment per level, as long as its `value`. Replaces the single
   * `value` and `tone`: the bar is announced as an image listing each level and its value.
   */
  readonly stack = input<readonly GenericProgressStackItem[]>([]);
  /** Draws hearts instead of a bar, for lives. */
  readonly hearts = input(false);
  /**
   * Maximum number of hearts to draw before collapsing into the compact layout
   * (one heart plus the `value/max` count). Values below 1, non-integers, or `NaN`
   * are coerced to an integer >= 1; `Infinity` means no cap.
   */
  readonly maxDrawnHearts = input(10, { transform: toHeartCap });

  /** Progress as a percentage of `max`. */
  readonly percent = computed(() => {
    const max = this.max() > 0 ? this.max() : 1;
    const clamped = Math.min(Math.max(this.value(), 0), max);
    return (clamped / max) * 100;
  });

  /** Indices of the discrete segments, used by the segmented layout. */
  readonly segments = computed(() =>
    Array.from({ length: Math.max(1, Math.round(this.max())) }, (_, i) => i),
  );

  /** Stacked levels with their width in percent, tone class and drawable flag. */
  readonly stackParts = computed(() => {
    const items = this.stack().filter(item => item.value > 0);
    const total = items.reduce((sum, item) => sum + item.value, 0);
    return items.map(item => ({
      ...item,
      tone: toTone(item.tone),
      width: total > 0 ? (item.value / total) * 100 : 0,
    }));
  });

  /** Text alternative of the stacked bar, listing each level and its value. */
  readonly stackText = computed(() =>
    this.stack()
      .map(item => `${item.label}: ${item.value}`)
      .join(', '),
  );

  /**
   * Whether the hearts display should collapse into a single heart with count
   * when `round(max)` exceeds `maxDrawnHearts`.
   */
  readonly compactHearts = computed(
    () => this.hearts() && Math.round(this.max()) > this.maxDrawnHearts(),
  );

  /** Count shown beside the compact heart and announced as its default `aria-valuetext`. */
  protected readonly heartsText = computed(() => `${this.value()}/${this.max()}`);

  /** One entry per heart: `true` when filled. */
  readonly heartSlots = computed(() => {
    if (this.compactHearts()) {
      // Rounded like the normal layout, so both agree on whether any life is left.
      return [Math.round(this.value()) > 0];
    }
    const max = Math.max(0, Math.round(this.max()));
    const filled = Math.min(Math.max(Math.round(this.value()), 0), max);
    return Array.from({ length: max }, (_, i) => i < filled);
  });

  /** Heart sprite size in px, derived from `size`. */
  readonly heartPx = computed(() => {
    if (this.size() === 'sm') return 16;
    if (this.size() === 'lg') return 28;
    return 22;
  });

  /** Percentage rounded to the nearest integer, for display. */
  readonly roundedPercent = computed(() => Math.round(this.percent()));
}

/** Coerces the hearts cap to an integer >= 1; `NaN` becomes 1 and `Infinity` means no cap. */
function toHeartCap(value: number): number {
  return Number.isNaN(value) ? 1 : Math.max(1, Math.floor(value));
}
