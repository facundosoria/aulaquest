import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GenericIcon } from '../icon/icon';
import { Tone } from '../types';

/** A fact line of an offer card. Use the object form to flag urgent facts (e.g. "Agotada"). */
export type GenericOfferFact = string | { text: string; urgent?: boolean };

/** Presentation data for a discounted price; the consumer formats its deadline. */
export interface GenericOfferDiscount {
  /** Original price, strictly greater than the current price. */
  was: number;
  /** Localized remaining-time text; no ticking or business time calculation is performed. */
  endsLabel?: string;
}

/**
 * Shop offer: art column, type badge, name, effect, price and facts.
 * Actions are projected so the same card serves the teacher's catalog and the student's shop.
 *
 * With `showArt` off the art column is dropped; `[heading]` puts a compact icon beside the name,
 * `[notes]` adds content under the effect and `[overlay]` takes a button that covers the whole
 * card (first in keyboard order, the focus ring is drawn on the card). Projected `[actions]` stay
 * above the overlay. A `null` price, or an empty name, shows `pendingLabel` (e.g. a draft preview).
 */
@Component({
  selector: 'generic-offer-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './offer-card.html',
  styleUrl: './offer-card.css',
  imports: [GenericIcon],
  host: { '[class.tpi-offer-list-container]': "view() === 'list'" },
})
export class GenericOfferCard {
  readonly name = input.required<string | null | undefined>();
  readonly typeLabel = input.required<string>();
  readonly effect = input('');
  /** Price, or an explicit `null` while it is not set yet (renders `pendingLabel`). */
  readonly price = input.required<number | null>();
  /** Whether the art column is rendered. Off, the card is a single column. */
  readonly showArt = input(true);
  /** Text shown in place of a missing name or price. */
  readonly pendingLabel = input('Pendiente');
  /** Spacing and art size, without truncating text or projected actions. */
  readonly density = input<'comfortable' | 'compact'>('comfortable');
  /** Stacked card or responsive row presentation. */
  readonly view = input<'cards' | 'list'>('cards');
  /** Optional message. Its line stays reserved when empty, except in `compact` or `list`. */
  readonly hint = input('');
  /** Optional original price and already localized deadline. */
  readonly discount = input<GenericOfferDiscount | null>(null);
  /** Visible deal badge text. */
  readonly dealLabel = input('Oferta');
  /** Accessible term introducing the original price. */
  readonly wasTerm = input('Precio anterior');
  /** Accessible term introducing the discount percentage. */
  readonly discountTerm = input('Descuento');
  /** A validated discount percentage; invalid or non-discounted prices render normally. */
  readonly discountPercent = computed(() => {
    const was = this.discount()?.was;
    const price = this.price();
    const percent =
      was !== undefined &&
      price !== null &&
      Number.isFinite(was) &&
      Number.isFinite(price) &&
      price >= 0 &&
      was > price
        ? Math.round((1 - price / was) * 100)
        : null;
    return percent !== null && percent >= 1 ? percent : null;
  });
  /**
   * Short facts under the price, e.g. "10 de 10 disponibles", "Vence a los 7 días".
   * Pass `{ text, urgent: true }` to render a fact in the urgent (danger) colour.
   */
  readonly facts = input<GenericOfferFact[]>([]);
  /**
   * Colours the art tint and the type badge. `neutral` has no `tpi-badge-neutral` rule, so its badge keeps
   * the base badge look and its art gets a muted tint.
   */
  readonly tone = input<Tone>('primary');
  /** Paused offers grey out their art. */
  readonly paused = input(false);
  /** Optional status text, e.g. "Activa" / "Pausada". */
  readonly status = input('');
  /** Screen-reader term that introduces the price. */
  readonly priceTerm = input('Precio');
  /** Screen-reader term that introduces each fact. */
  readonly factTerm = input('Dato');

  /** Name without surrounding spaces. Tolerates the null an untyped draft form may bind. */
  protected readonly trimmedName = computed(() => this.name()?.trim() ?? '');

  /** Text of a fact, whatever its form. */
  factText(fact: GenericOfferFact): string {
    return typeof fact === 'string' ? fact : fact.text;
  }

  /** Whether a fact is flagged as urgent. */
  isUrgent(fact: GenericOfferFact): boolean {
    return typeof fact !== 'string' && !!fact.urgent;
  }
}
