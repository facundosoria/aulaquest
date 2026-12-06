import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
} from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { Tone } from '../types';

/** Colour of the value on the right of a {@link GenericWidgetRow}. */
export type GenericWidgetRowTone = 'neutral' | 'success' | 'warning' | 'danger';

/** Visual treatment of the trailing value on a {@link GenericWidgetRow}. */
export type GenericWidgetRowValueAppearance = 'text' | 'badge';

const BADGE_TONE_BY_ROW_TONE: Readonly<Record<GenericWidgetRowTone, Tone>> = {
  neutral: 'neutral',
  success: 'success',
  warning: 'gold',
  danger: 'danger',
};

/**
 * One row of a dashboard widget list: a title and a subtitle on the left and a value on the
 * right (a grade, a date, a status).
 *
 * The layout is two fixed columns, so rows look the same whatever the text: the value never wraps
 * or drops under the title, and long texts end in an ellipsis. The title wraps up to the lines in
 * `--widget-row-title-lines` (default 1, or 2 inside Bento widgets).
 *
 * @example
 * ```html
 * <generic-widget-row
 *   title="Parcial de normalización"
 *   subtitle="BASE DE DATOS I · 5 nov"
 *   value="95 / 100"
 *   tone="success"
 *   valueAppearance="badge"
 * />
 * ```
 */
@Component({
  selector: 'generic-widget-row',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge],
  templateUrl: './widget-row.html',
  styleUrl: './widget-row.css',
  host: { '[class.is-interactive]': 'interactive()' },
})
export class GenericWidgetRow {
  /** Main text of the row. */
  readonly title = input.required<string>();
  /** Secondary line, e.g. the course and a date. */
  readonly subtitle = input('');
  /** Text shown on the right. Empty hides the column. */
  readonly value = input('');
  /**
   * Optional CSS colour of a small dot before the texts, e.g. `var(--category-1)` to tell courses
   * apart. Decorative (`aria-hidden`): the course must also be named in the subtitle.
   */
  readonly marker = input('');
  /**
   * Where the value goes: `end` is a column on the right (default); `below` puts it under the
   * subtitle, which leaves the whole width to the texts.
   */
  readonly valuePosition = input<'end' | 'below'>('end');
  /** Colour of the value. Never the only carrier of meaning: the value text must say it too. */
  readonly tone = input<GenericWidgetRowTone>('neutral');
  /** Renders the value as plain tabular text (default) or a soft pill badge. */
  readonly valueAppearance = input<GenericWidgetRowValueAppearance>('text');
  /** Applies a subtle hover surface tint when the host sits inside an interactive container. */
  readonly interactive = input(false, { transform: booleanAttribute });

  protected readonly badgeTone = computed(() => BADGE_TONE_BY_ROW_TONE[this.tone()]);
}
