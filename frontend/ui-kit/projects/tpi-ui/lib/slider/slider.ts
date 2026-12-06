import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  model,
  output,
} from '@angular/core';
import { focusLeft } from '../forms/field-state';

/** Semantic visual tone for a slider track and thumb. */
export type GenericSliderTone = 'success' | 'warning' | 'danger' | 'neutral';

/** A semantic segment of the slider range. */
export interface GenericSliderZone {
  readonly to: number;
  readonly tone: GenericSliderTone;
  readonly label?: string;
}

/**
 * Native range control with a styled track and accessible label.
 * The `value` model emits `valueChange` whenever it is set, by the user or programmatically.
 */
@Component({
  selector: 'generic-slider',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './slider.html',
  styleUrl: './slider.css',
  host: {
    '[class]': '"tone-" + activeTone()',
    '[class.is-disabled]': 'disabled()',
    '(focusout)': 'onFocusOut($event)',
  },
})
export class GenericSlider {
  /** Visible accessible name for the range control. */
  readonly label = input.required<string>();
  /** Range bounds; `undefined` (a field without a `min`/`max` rule) falls back to 0 and 100. */
  readonly min = input<number | undefined>(0);
  readonly max = input<number | undefined>(100);
  readonly step = input(1);
  readonly value = model(0);
  readonly disabled = input(false);
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();
  readonly tone = input<GenericSliderTone>('neutral');
  readonly zones = input<readonly GenericSliderZone[]>([]);
  readonly marks = input<readonly number[]>([]);
  readonly valueText = input<string | null>(null);
  readonly showValue = input(false, { transform: booleanAttribute });
  readonly toneFromZones = input(false, { transform: booleanAttribute });

  private readonly minValue = computed(() => this.min() ?? 0);
  private readonly maxValue = computed(() => this.max() ?? 100);

  /** Effective range values, kept valid for the native input and percentage calculation. */
  readonly effectiveMin = computed(() => Math.min(this.minValue(), this.maxValue()));
  readonly effectiveMax = computed(() => Math.max(this.minValue(), this.maxValue()));
  readonly clampedValue = computed(() =>
    Math.min(Math.max(this.value(), this.effectiveMin()), this.effectiveMax()),
  );
  readonly fillPercent = computed(() => {
    const range = this.effectiveMax() - this.effectiveMin();
    return range === 0 ? 0 : ((this.clampedValue() - this.effectiveMin()) / range) * 100;
  });
  readonly activeTone = computed<GenericSliderTone>(() => {
    if (!this.toneFromZones()) return this.tone();
    return this.zones().find(zone => this.clampedValue() <= zone.to)?.tone ?? this.tone();
  });
  readonly renderedZones = computed(() => {
    const range = this.effectiveMax() - this.effectiveMin();
    if (range === 0) return [];
    let start = this.effectiveMin();
    return this.zones()
      .map(zone => {
        const end = Math.min(Math.max(zone.to, start), this.effectiveMax());
        const result = {
          ...zone,
          startPercent: ((start - this.effectiveMin()) / range) * 100,
          widthPercent: ((end - start) / range) * 100,
        };
        start = end;
        return result;
      })
      .filter(zone => zone.widthPercent > 0);
  });
  readonly labeledZones = computed(() => this.renderedZones().filter(zone => zone.label));

  markPercent(mark: number): number {
    const range = this.effectiveMax() - this.effectiveMin();
    return range === 0
      ? 0
      : ((Math.min(Math.max(mark, this.effectiveMin()), this.effectiveMax()) -
          this.effectiveMin()) /
          range) *
          100;
  }

  onInput(event: Event): void {
    this.value.set(Number((event.target as HTMLInputElement).value));
  }

  /** Emits `touch` once focus has left the whole control. */
  onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }
}
