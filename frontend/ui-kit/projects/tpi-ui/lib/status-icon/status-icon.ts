import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** Feedback tone shared by callouts and toasts. */
export type GenericStatusTone = 'info' | 'success' | 'warning' | 'danger';
/** @deprecated Tone names used before 0.5.0 by callouts and toasts. */
export type LegacyStatusTone = 'cyan' | 'gold' | 'green' | 'red' | 'neutral';

/**
 * Glyph for a feedback tone, painted in that tone's colour: a line glyph, or a solid shape.
 * Internal building block so `generic-callout` and `generic-toast` always show the same icon.
 */
@Component({
  selector: 'generic-status-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './status-icon.html',
  styleUrl: './status-icon.css',
  host: {
    '[class]': '"tone-" + tone()',
    '[class.is-solid]': "appearance() === 'solid'",
    'aria-hidden': 'true',
  },
})
export class GenericStatusIcon {
  /** Tone that picks both the glyph and its colour. */
  readonly tone = input.required<GenericStatusTone | 'neutral'>();
  /** Rendered width and height in px. */
  readonly size = input(22);
  /**
   * `line` strokes the glyph in the tone colour; `solid` fills the circle or triangle with the
   * tone's fill colour and draws the glyph on top in its contrasting colour.
   */
  readonly appearance = input<'line' | 'solid'>('line');
}
