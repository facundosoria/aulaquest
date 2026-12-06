import { CatalogOfferUpdateRequest, CourseCatalogManageOffer } from './catalog-manage.models';
import { isLegacyOfferPrice } from './offer-price';

/**
 * What the PATCH needs to flip `active` and leave everything else of the offer as it is.
 * The stock is left out: an omitted stock is kept by the backend, so a legacy offer above
 * the 500 cap can still be paused or resumed.
 */
export function togglePayload(
  offer: CourseCatalogManageOffer,
  active: boolean,
): CatalogOfferUpdateRequest {
  return {
    customName: offer.customName,
    customDescription: offer.customDescription,
    ...(isLegacyOfferPrice(offer.coinPrice) ? {} : { coinPrice: offer.coinPrice }),
    active,
  };
}
