import { ChestPrizeOfferSource, toChestOfferOption } from './chest-prize-offers';

const NOW = new Date(Date.UTC(2026, 9, 27, 12, 0, 0));

function offer(overrides: Partial<ChestPrizeOfferSource> = {}): ChestPrizeOfferSource {
  return {
    id: 1,
    itemType: 'SHIELD',
    name: 'Escudo',
    coinPrice: 50,
    availableStock: null,
    active: true,
    ...overrides,
  };
}

describe('toChestOfferOption', () => {
  it('maps the state and the stock of the offer', () => {
    expect(toChestOfferOption(offer({ id: 7, availableStock: 0 }), NOW)).toEqual({
      id: 7,
      name: 'Escudo',
      coinPrice: 50,
      itemType: 'SHIELD',
      state: 'ACTIVE',
      soldOut: true,
    });
  });

  it('reads expiry from the deadline as UTC and from the final marker', () => {
    const states = [
      offer({ id: 1, publicationExpiresAt: '2026-10-27T11:59:59' }),
      offer({ id: 2, publicationExpiresAt: '2026-10-27T12:00:01' }),
      offer({ id: 3, publicationExpiredAt: '2026-10-20T00:00:00' }),
      offer({ id: 4, active: false }),
    ].map(source => toChestOfferOption(source, NOW).state);

    expect(states).toEqual(['EXPIRED', 'ACTIVE', 'EXPIRED', 'INACTIVE']);
  });

  it('treats only a stock of zero or less as sold out; null means unlimited', () => {
    const soldOut = [null, 3, -1].map(
      availableStock => toChestOfferOption(offer({ availableStock }), NOW).soldOut,
    );

    expect(soldOut).toEqual([false, false, true]);
  });

  it('keeps any item type the server sends, such as AI credits', () => {
    expect(toChestOfferOption(offer({ itemType: 'AI_CREDITS' }), NOW).itemType).toBe('AI_CREDITS');
  });
});
