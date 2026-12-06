import { BackendAccountState } from '../../accounting/data-access/accounting-http/backend-accounting.dto';

/** The bits of an offer that decide how many lives it grants. */
interface LifeOffer {
  readonly itemType: string;
  readonly configuration?: { readonly livesGranted?: number | null } | null;
}

/**
 * How a LIFE offer fits the student's lives cap in its course. Mercado rejects the whole purchase
 * when its lives do not all fit (422 `MARKET_LIFE_CAP_REACHED`, nothing charged), so both cases
 * block it.
 */
export interface LivesCap {
  /** The student already has the maximum lives, so the offer cannot be bought. */
  readonly maxReached: boolean;
  /** Lives left to the maximum when the offer grants more than that, else `null`. */
  readonly room: number | null;
}

const NO_CAP: LivesCap = { maxReached: false, room: null };

/**
 * Compares a LIFE offer with the course account; other offers and a missing account are never
 * capped. Informative only: Mercado also counts the lives of orders still in flight and keeps the
 * last word.
 */
export function livesCapOf(
  offer: LifeOffer | undefined,
  account: Pick<BackendAccountState, 'currentLives' | 'maxLives'> | undefined,
): LivesCap {
  if (offer?.itemType !== 'LIFE' || !account) return NO_CAP;
  const { currentLives, maxLives } = account;
  if (currentLives >= maxLives) return { maxReached: true, room: null };
  const livesGranted = offer.configuration?.livesGranted ?? 1;
  return {
    maxReached: false,
    room: currentLives + livesGranted > maxLives ? maxLives - currentLives : null,
  };
}

/** Whether the lives cap blocks the purchase: the maximum is reached or the offer does not fit. */
export function isLivesCapBlocked(cap: LivesCap): boolean {
  return cap.maxReached || cap.room !== null;
}
