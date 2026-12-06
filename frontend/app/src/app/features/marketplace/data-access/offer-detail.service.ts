import { Injectable, inject } from '@angular/core';
import { HttpResourceRef } from '@angular/common/http';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { StorefrontOffer } from './offer-detail.models';

/**
 * Reads the detail of a Marketplace offer for the student (US-98), through
 * tpi-market's `GET /api/market/offers/{id}`.
 *
 * The backend answers 403 when the offer belongs to another course and 404 when it
 * does not exist or has been deactivated.
 */
@Injectable({ providedIn: 'root' })
export class OfferDetailService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Reactive query of one offer. It re-fetches when `offerId()` changes and does not
   * request anything while there is no id. Quiet on failure: the page shows its own
   * "unavailable", "no access" or "could not load" state.
   */
  detail(offerId: () => string | undefined): HttpResourceRef<StorefrontOffer | undefined> {
    return this.httpService.resource<StorefrontOffer>(() => {
      const id = offerId();
      return id
        ? { url: `/market/offers/${encodeURIComponent(id)}`, context: skipErrorToast() }
        : undefined;
    });
  }
}
