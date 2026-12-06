import {
  MarketplaceOffer,
  isMarketplaceOfferAvailable,
  isMarketplaceOfferSoldOut,
  isMarketplaceOfferPublished,
} from './marketplace.models';

function createOffer(overrides: Partial<MarketplaceOffer> = {}): MarketplaceOffer {
  return {
    id: 1,
    courseId: 'course-1',
    templateId: 'shield-base',
    itemType: 'SHIELD',
    name: 'Escudo rúnico',
    coinPrice: 350,
    limitedStock: false,
    ...overrides,
  };
}

describe('isMarketplaceOfferAvailable', () => {
  it('keeps an active unlimited offer available', () => {
    expect(isMarketplaceOfferAvailable(createOffer())).toBe(true);
  });

  it('marks a limited offer without stock as unavailable', () => {
    const offer = createOffer({ limitedStock: true, availableStock: 0 });

    expect(isMarketplaceOfferAvailable(offer)).toBe(false);
  });

  it('marks an inactive offer as unavailable even when it has stock', () => {
    const offer = createOffer({ active: false, limitedStock: true, availableStock: 4 });

    expect(isMarketplaceOfferAvailable(offer)).toBe(false);
  });
});

describe('publication expiration', () => {
  const now = Date.parse('2026-10-06T12:00:00Z');
  it('rejects elapsed, exact-boundary and invalid expiry timestamps', () => {
    for (const publicationExpiresAt of [
      '2026-10-06T11:00:00Z',
      '2026-10-06T12:00:00Z',
      'invalid',
    ]) {
      expect(isMarketplaceOfferAvailable(createOffer({ publicationExpiresAt }), now)).toBe(false);
    }
  });
  it('accepts future and unlimited publications', () => {
    expect(
      isMarketplaceOfferAvailable(
        createOffer({ publicationExpiresAt: '2026-10-06T13:00:00Z' }),
        now,
      ),
    ).toBe(true);
    expect(isMarketplaceOfferAvailable(createOffer({ publicationExpiresAt: null }), now)).toBe(
      true,
    );
  });
});

describe('storefront publication visibility', () => {
  it('keeps sold-out active offers visible but unpurchasable', () => {
    const offer = createOffer({ limitedStock: true, availableStock: 0 });
    expect(isMarketplaceOfferPublished(offer)).toBe(true);
    expect(isMarketplaceOfferAvailable(offer)).toBe(false);
  });
  it('hides explicitly expired and inactive publications', () => {
    expect(isMarketplaceOfferPublished(createOffer({ status: 'EXPIRED' }))).toBe(false);
    expect(isMarketplaceOfferPublished(createOffer({ status: 'INACTIVE' }))).toBe(false);
  });
});

describe('isMarketplaceOfferSoldOut', () => {
  it('is true for a limited offer with no units left', () => {
    expect(isMarketplaceOfferSoldOut(createOffer({ limitedStock: true, availableStock: 0 }))).toBe(
      true,
    );
  });
  it('is false while units remain or stock is unlimited', () => {
    expect(isMarketplaceOfferSoldOut(createOffer({ limitedStock: true, availableStock: 2 }))).toBe(
      false,
    );
    expect(isMarketplaceOfferSoldOut(createOffer({ limitedStock: false }))).toBe(false);
  });
  it('is true for AI credits whose pool holds no package, even with unlimited stock', () => {
    const empty = createOffer({
      itemType: 'AI_CREDITS',
      limitedStock: false,
      configuration: { packagesAvailable: 0 },
    });
    expect(isMarketplaceOfferSoldOut(empty)).toBe(true);
  });
  it('is false for AI credits whose pool could not be asked', () => {
    expect(
      isMarketplaceOfferSoldOut(createOffer({ itemType: 'AI_CREDITS', limitedStock: false })),
    ).toBe(false);
  });
});
