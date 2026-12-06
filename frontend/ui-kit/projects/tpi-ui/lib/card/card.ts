import { booleanAttribute, ChangeDetectionStrategy, Component, input } from '@angular/core';
import { ArcadeTone, Tone } from '../types';
import { normalizeCssColor } from '../theme/accent-color';

/** Theme accent a card outline or top accent can use; resolves to `--accent-<name>-fill`. */
export type GenericCardAccent = Exclude<Tone, 'neutral'>;

/** Surface container with the mock's border, radius, shadow and arcade corner studs. */
@Component({
  selector: 'generic-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './card.html',
  styleUrl: './card.css',
  host: { '[class.is-fill]': 'fill()' },
})
export class GenericCard {
  /** @deprecated No longer has any effect; the card is always neutral. */
  readonly tone = input<ArcadeTone | 'default'>('default');
  /**
   * Visual weight of the card border.
   *
   * `'danger'` draws an attention border for destructive areas (sign out, unlink an
   * account, delete data). The border is decorative only: the risk must also be stated
   * by the card title and its destructive button, so no extra ARIA is added.
   */
  readonly emphasis = input<'none' | 'danger'>('none');
  readonly padding = input<'none' | 'sm' | 'md'>('md');
  /**
   * Stretches the drawn card to the height of the grid or flex cell it sits in, so cards side by
   * side line up. Off by default: the card keeps its content height.
   */
  readonly fill = input(false, { transform: booleanAttribute });
  /**
   * Lays the content out as a flex column, so a child can take the height that is left, e.g. a
   * `generic-empty-state` with `appearance="plain"` inside a card with `fill`. Off by default: it
   * changes how the content flows (inline content stops running on a line and vertical margins stop
   * collapsing).
   */
  readonly stack = input(false, { transform: booleanAttribute });
  /**
   * Colours the card border with a theme accent (e.g. a cohort colour). Decorative only: it never
   * carries meaning on its own, so state the same information in text. `emphasis="danger"` wins.
   */
  readonly outlineColor = input<GenericCardAccent | null>(null);
  /**
   * Draws a thick accent strip along the top edge in a theme accent. Decorative (`aria-hidden`),
   * so the card keeps its content as its accessible name.
   */
  readonly topAccent = input<GenericCardAccent | null>(null);
  /** Optional custom colour for only the decorative top accent. */
  readonly customTopAccentColor = input<string | null, string | null>(null, {
    transform: value => normalizeCssColor(value),
  });
}
