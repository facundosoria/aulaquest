import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';

import { GenericInput, GenericSlider, GenericSliderTone } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  parseScore,
  ScoreZone,
  ZONE_HIGH_FROM,
  ZONE_MEDIUM_FROM,
  zoneOf,
} from '../../data-access/bundle-draft';

const TONE: Record<ScoreZone, GenericSliderTone> = {
  low: 'danger',
  medium: 'warning',
  high: 'success',
};

/**
 * A 0-100 score on a straight bar: drag it (or use the arrows) or type the exact number. The bar
 * takes the color of its zone (low red, medium amber, high green) and the zone is also written,
 * so color is never the only sign.
 *
 * TODO(ui-kit#326): zones, marks and aria-valuetext belong in GenericSlider; meanwhile this
 * composes the slider with a zone strip.
 */
@Component({
  selector: 'app-score-bar',
  imports: [GenericInput, GenericSlider, TPipe],
  templateUrl: './score-bar.component.html',
  styleUrl: './score-bar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ScoreBarComponent {
  /** Name of the bar for screen readers and above it ("Puntaje del nivel bajo"). */
  readonly label = input.required<string>();
  /** Name of the exact-number field. */
  readonly exactLabel = input.required<string>();
  /** The score, or null while it has none. */
  readonly value = input<number | null>(null);
  readonly disabled = input(false);
  /** Shows the percentage large beside the bar (the levels); the cases keep it compact. */
  readonly large = input(false, { transform: booleanAttribute });
  /** An error under the bar, already translated. */
  readonly error = input('');
  readonly valueChange = output<number>();

  protected readonly marks = [0, ZONE_MEDIUM_FROM, ZONE_HIGH_FROM, 100];
  protected readonly zone = computed<ScoreZone | null>(() => {
    const value = this.value();
    return value === null ? null : zoneOf(value);
  });
  protected readonly tone = computed<GenericSliderTone>(() => {
    const zone = this.zone();
    return zone ? TONE[zone] : 'neutral';
  });
  protected readonly text = computed(() => {
    const value = this.value();
    return value === null ? '' : String(value);
  });

  protected onSlide(value: number): void {
    this.valueChange.emit(Math.round(value));
  }

  protected onType(text: string): void {
    const value = parseScore(text);
    if (value !== null) this.valueChange.emit(value);
  }
}
