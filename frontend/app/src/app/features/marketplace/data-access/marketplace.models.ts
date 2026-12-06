import type { ItemType } from './catalog-manage.models';
import type { StoredItemIcon } from './item-icon';

export type MarketplaceItemType = ItemType;

export type MarketplaceBoostMode = 'TTL' | 'PER_EXAM';

export type MarketplaceConsumptionRule = 'ALWAYS_CONSUME' | 'CONSUME_ON_PASS_ONLY';

export type MarketplaceChallengeApplicability = 'ALL' | 'THEORETICAL_ONLY' | 'PRACTICAL_ONLY';

/** Mechanical effect returned by Mercado for a student-facing offer. */
export interface MarketplaceOfferConfiguration {
  readonly charges?: number | null;
  readonly applicableChallenges?: MarketplaceChallengeApplicability | null;
  readonly usableInExams?: boolean | null;
  readonly multiplier?: number | null;
  readonly boostMode?: MarketplaceBoostMode | null;
  readonly durationMinutes?: number | null;
  readonly attempts?: number | null;
  readonly consumptionRule?: MarketplaceConsumptionRule | null;
  readonly livesGranted?: number | null;
  /** AI credits in one package (AI_CREDITS). */
  readonly creditsQuantity?: number | null;
  /** AI_CREDITS: packages LLM can still sell; absent when LLM could not be asked. */
  readonly packagesAvailable?: number | null;
  readonly effectSummary?: string | null;
}

/** Public storefront contract exposed to enrolled students; its icon fields come with DEC-046. */
export interface MarketplaceOffer extends StoredItemIcon {
  readonly id: number;
  readonly courseId: string;
  readonly templateId: string;
  readonly itemType: MarketplaceItemType;
  /** ROBOT_SKIN only: which skin the offer sells (`ROBOT_SKIN_RED|SILVER|GOLD`). */
  readonly robotSkinId?: string | null;
  readonly name: string;
  readonly description?: string | null;
  readonly coinPrice: number;
  readonly totalStock?: number | null;
  readonly availableStock?: number | null;
  readonly limitedStock: boolean;
  readonly active?: boolean | null;
  readonly status?: string | null;
  /** Deprecated by tpi-market: a fixed text per type. The icon is `iconShape` + `iconVariant`. */
  readonly icon?: string | null;
  readonly badgeLabel?: string | null;
  readonly configuration?: MarketplaceOfferConfiguration | null;
  readonly publicationExpiresAt?: string | null;
  readonly updatedAt?: string | null;
}

export const MARKETPLACE_ITEM_TYPES: readonly MarketplaceItemType[] = [
  'SHIELD',
  'BOOST_XP',
  'BOOST_COINS',
  'LIFE',
  'AI_CREDITS',
  'ROBOT_SKIN',
];

/** Sold-out publications remain visible so stock is explicit, but cannot be bought. */
export function isMarketplaceOfferPublished(offer: MarketplaceOffer, now = Date.now()): boolean {
  const expiry = offer.publicationExpiresAt;
  const valid = !expiry || (Number.isFinite(Date.parse(expiry)) && Date.parse(expiry) > now);
  return (
    offer.active !== false && offer.status !== 'INACTIVE' && offer.status !== 'EXPIRED' && valid
  );
}

/**
 * Whether LLM has no AI credits package left for the offer. Unknown (LLM could not be asked) is not
 * empty: tpi-market still checks the pool when the order is placed.
 * @param offer the storefront offer
 * @returns true only for an AI credits offer whose pool reported zero packages
 */
export function isAiCreditsPoolEmpty(
  offer: Pick<MarketplaceOffer, 'itemType' | 'configuration'>,
): boolean {
  return offer.itemType === 'AI_CREDITS' && offer.configuration?.packagesAvailable === 0;
}

/**
 * Whether the offer has nothing left to sell: its own stock ran out or, for AI credits, LLM holds
 * no package. The featured slot and the shop card share this rule.
 * @param offer the storefront offer
 * @returns true when it cannot be bought for lack of units
 */
export function isMarketplaceOfferSoldOut(
  offer: Pick<MarketplaceOffer, 'itemType' | 'configuration' | 'limitedStock' | 'availableStock'>,
): boolean {
  return (offer.limitedStock && (offer.availableStock ?? 0) <= 0) || isAiCreditsPoolEmpty(offer);
}

export function isMarketplaceOfferAvailable(offer: MarketplaceOffer, now = Date.now()): boolean {
  return (
    isMarketplaceOfferPublished(offer, now) &&
    (!offer.limitedStock || (offer.availableStock ?? 0) > 0) &&
    !isAiCreditsPoolEmpty(offer)
  );
}
