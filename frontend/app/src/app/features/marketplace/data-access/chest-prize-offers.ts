import { ItemType } from './catalog-manage.models';
import { OfferPublicationState, publicationState } from './offer-publication';

/*
 * Which course offers can be a chest prize is decided by tpi-market (`purpose=CHEST_PRIZE`,
 * tpi-market#353), so the browser keeps no copy of that rule: timed boosts included.
 */

/** What the prize picker reads from a course offer of the manage listing. */
export interface ChestPrizeOfferSource {
  readonly id: number;
  readonly itemType: ItemType;
  readonly name: string;
  readonly coinPrice: number;
  /** `null` or absent means unlimited stock. */
  readonly availableStock?: number | null;
  readonly active: boolean;
  readonly publicationExpiresAt?: string | null;
  readonly publicationExpiredAt?: string | null;
}

/** A course offer as the prize picker lists it. */
export interface ChestOfferOption {
  readonly id: number;
  readonly name: string;
  readonly coinPrice: number;
  readonly itemType: ItemType;
  /** A paused or expired offer can still be a prize: the chest keeps its own copy. */
  readonly state: OfferPublicationState;
  /** The chest keeps delivering a sold-out offer without taking stock (`OFFER_SOLD_OUT`). */
  readonly soldOut: boolean;
}

/**
 * One course offer of the prize picker, as the server sent it with `purpose=CHEST_PRIZE`: every
 * offer it answers can be a prize, in its order (active offers first).
 * @param offer the offer of the manage listing
 * @param now when the publication state is judged
 * @returns the option
 */
export function toChestOfferOption(
  offer: ChestPrizeOfferSource,
  now: Date = new Date(),
): ChestOfferOption {
  return {
    id: offer.id,
    name: offer.name,
    coinPrice: offer.coinPrice,
    itemType: offer.itemType,
    state: publicationState(
      {
        active: offer.active,
        publicationExpiresAt: offer.publicationExpiresAt ?? undefined,
        publicationExpiredAt: offer.publicationExpiredAt ?? undefined,
      },
      now,
    ),
    soldOut: offer.availableStock != null && offer.availableStock <= 0,
  };
}
