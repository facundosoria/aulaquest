import { I18nPort } from '../../../../core/i18n';
import type { RegionalFormatService } from '../../../../core/format';
import { aiCreditsStock, type AiCreditsStock } from '../../data-access/ai-credits-stock.text';
import {
  MarketplaceOffer,
  isMarketplaceOfferSoldOut,
  isMarketplaceOfferAvailable,
} from '../../data-access/marketplace.models';
import { itemIconOf } from '../../data-access/item-icon';
import { CatalogOfferView, TYPE_KINDS, TYPE_TONES, robotSkinOf } from './catalog-offer-view';
import { formatPublicationExpiry } from '../../data-access/offer-detail.models';
import { describeItemType } from '../../data-access/offer-effect.text';

/** An offer of the student's shop with what its card needs to decide how to be bought. */
export interface ShopOffer {
  readonly offer: MarketplaceOffer;
  readonly view: CatalogOfferView;
  readonly soldOut: boolean;
  /** In stock but not on sale (inactive): same predicate as the shop summary. */
  readonly unavailable: boolean;
  /** ROBOT_SKIN only: the student already owns this skin, so it cannot be bought again. */
  readonly owned: boolean;
  /** Coins the student still needs for it; 0 when affordable or when the balance is unknown. */
  readonly lack: number;
}

function stockOf(i18n: I18nPort, offer: MarketplaceOffer, soldOut: boolean): AiCreditsStock {
  if (offer.itemType === 'AI_CREDITS') {
    // Stock is unlimited in Mercado: the packages LLM still holds are what the student can buy.
    return aiCreditsStock(i18n, offer.configuration?.packagesAvailable);
  }
  if (soldOut) {
    return { text: i18n.t('marketplace.shop.soldOut'), urgent: true, quotaUnknown: false };
  }
  if (!offer.limitedStock) {
    return { text: i18n.t('marketplace.shop.stockUnlimited'), urgent: false, quotaUnknown: false };
  }
  const available = offer.availableStock ?? 0;
  return {
    text:
      offer.totalStock == null
        ? i18n.t('marketplace.shop.stockAvailable', { available })
        : i18n.t('marketplace.shop.stockAvailableOf', { available, total: offer.totalStock }),
    urgent: false,
    quotaUnknown: false,
  };
}

/**
 * Resolves a storefront offer for the shop card. The student's contract carries
 * no sales, so the card shows the stock and, when it has one, the publication expiry. `balance` is the
 * student's coins in the course: `undefined` or `null` when unknown. `ownedSkin` tells whether the
 * student already owns the skin the offer sells (false when unknown).
 * @param i18n translation port, read in the active language
 * @param offer the storefront offer
 * @param balance the student's coins, when known
 * @param format regional format, for the publication expiry
 * @param ownedSkin whether the student already owns the skin of a ROBOT_SKIN offer
 * @returns the offer with the view its card draws
 */
export function toShopOffer(
  i18n: I18nPort,
  offer: MarketplaceOffer,
  balance: number | null | undefined,
  format?: Pick<RegionalFormatService, 'date'>,
  ownedSkin = false,
): ShopOffer {
  // An AI credits offer also runs out when LLM has no package left in its pool.
  const soldOut = isMarketplaceOfferSoldOut(offer);
  const unavailable = !soldOut && !isMarketplaceOfferAvailable(offer);
  const stock = stockOf(i18n, offer, soldOut);
  const expiry = format ? formatPublicationExpiry(i18n, format, offer.publicationExpiresAt) : null;
  const icon = itemIconOf(offer.itemType, offer, offer.configuration);
  return {
    offer,
    soldOut,
    unavailable,
    owned: offer.itemType === 'ROBOT_SKIN' && ownedSkin,
    lack: typeof balance === 'number' && !unavailable ? Math.max(0, offer.coinPrice - balance) : 0,
    view: {
      id: offer.id,
      name: offer.name,
      typeLabel: describeItemType(i18n, offer.itemType),
      effect: offer.configuration?.effectSummary ?? '',
      price: offer.coinPrice,
      tone: TYPE_TONES[offer.itemType],
      kind: TYPE_KINDS[offer.itemType],
      tier: icon.shape,
      variant: icon.variant,
      robotSkinId: robotSkinOf(offer.itemType, offer.robotSkinId),
      state: 'ACTIVE',
      statusLabel: '',
      paused: false,
      stock: { text: stock.text, urgent: stock.urgent },
      sold: '',
      publicationExpiry: expiry,
      aiCreditsQuotaUnknown: stock.quotaUnknown,
    },
  };
}
