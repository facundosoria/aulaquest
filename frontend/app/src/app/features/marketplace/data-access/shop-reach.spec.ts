import { MarketplaceOffer } from './marketplace.models';
import { shopReach } from './shop-reach';

function offer(overrides: Partial<MarketplaceOffer> = {}): MarketplaceOffer {
  return {
    id: 1,
    courseId: 'c-1',
    templateId: 't-1',
    itemType: 'SHIELD',
    name: 'Escudo',
    coinPrice: 50,
    limitedStock: false,
    ...overrides,
  };
}

describe('shopReach', () => {
  it('is pending while the catalog or the balance is still loading', () => {
    expect(shopReach(undefined, 100)).toEqual({ kind: 'pending' });
    expect(shopReach([offer()], undefined)).toEqual({ kind: 'pending' });
  });

  it('is unavailable only when the catalog failed', () => {
    expect(shopReach(null, 100)).toEqual({ kind: 'unavailable' });
    expect(shopReach(null, null)).toEqual({ kind: 'unavailable' });
  });

  it('still counts the available offers when the balance is unknown', () => {
    const offers = [offer({ id: 1 }), offer({ id: 2 }), offer({ id: 3, active: false })];
    expect(shopReach(offers, null)).toEqual({ kind: 'offers', total: 2 });
  });

  it('is empty when no offer is active and in stock, whatever the balance', () => {
    expect(shopReach([], 100)).toEqual({ kind: 'empty' });
    expect(shopReach([], null)).toEqual({ kind: 'empty' });
    expect(
      shopReach([offer({ active: false }), offer({ limitedStock: true, availableStock: 0 })], 99),
    ).toEqual({ kind: 'empty' });
  });

  it('counts the available offers the balance covers, the price boundary included', () => {
    const offers = [
      offer({ id: 1, coinPrice: 50 }),
      offer({ id: 2, coinPrice: 100 }),
      offer({ id: 3, coinPrice: 101 }),
      offer({ id: 4, coinPrice: 10, active: false }),
    ];
    expect(shopReach(offers, 100)).toEqual({ kind: 'affordable', affordable: 2, total: 3 });
  });

  it('gives the cheapest price when none is affordable', () => {
    const offers = [offer({ coinPrice: 80 }), offer({ id: 2, coinPrice: 60 })];
    expect(shopReach(offers, 10)).toEqual({ kind: 'cheapest', price: 60 });
  });
});
