import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarketplaceOffer } from '../../data-access/marketplace.models';
import { toShopOffer } from './shop-offer-view';

function offer(overrides: Partial<MarketplaceOffer> = {}): MarketplaceOffer {
  return {
    id: 1,
    courseId: 'c-1',
    templateId: 'shield',
    itemType: 'SHIELD',
    name: 'Escudo Arcano',
    coinPrice: 350,
    limitedStock: false,
    configuration: { charges: 2, effectSummary: 'Absorbe hasta 2 fallos.' },
    ...overrides,
  };
}

const i18n = spanishI18n();
const format = { date: (): string => '30/11/2026' };

describe('toShopOffer', () => {
  it('describes the offer with the shared type label, tone, art and one effect sentence', () => {
    const { view } = toShopOffer(i18n, offer(), 1000);

    expect([view.id, view.name, view.typeLabel, view.tone, view.kind, view.tier]).toEqual([
      1,
      'Escudo Arcano',
      'Escudo',
      'primary',
      'shield',
      2,
    ]);
    expect([view.effect, view.price]).toEqual(['Absorbe hasta 2 fallos.', 350]);
  });

  it('draws the stored icon shape and colour', () => {
    const { view } = toShopOffer(i18n, offer({ iconShape: 4, iconVariant: 'emerald' }), 0);

    expect([view.tier, view.variant]).toEqual([4, 'emerald']);
  });

  it('falls back to the shape of the item strength and the classic colour without an icon', () => {
    const { view } = toShopOffer(i18n, offer({ configuration: { charges: 3 } }), 0);

    expect([view.tier, view.variant]).toEqual([3, 'default']);
  });

  it('uses the same labels as the professor catalog for every type', () => {
    const labels = (['SHIELD', 'BOOST_XP', 'BOOST_COINS', 'LIFE'] as const).map(
      itemType => toShopOffer(i18n, offer({ itemType, configuration: null }), 0).view.typeLabel,
    );

    expect(labels).toEqual(['Escudo', 'Potenciador de XP', 'Potenciador de monedas', 'Vida extra']);
  });

  it('has no effect text when the backend sends none', () => {
    expect(toShopOffer(i18n, offer({ configuration: null }), 0).view.effect).toBe('');
  });

  it('says the stock in plain words and keeps no professor facts', () => {
    expect(toShopOffer(i18n, offer(), 0).view.sold).toBe('');
    expect(toShopOffer(i18n, offer(), 0).view.stock).toEqual({
      text: 'Stock ilimitado',
      urgent: false,
    });
    expect(
      toShopOffer(i18n, offer({ limitedStock: true, totalStock: 10, availableStock: 4 }), 0).view
        .stock,
    ).toEqual({ text: '4 de 10 disponibles', urgent: false });
    expect(
      toShopOffer(i18n, offer({ limitedStock: true, availableStock: 4, totalStock: null }), 0).view
        .stock,
    ).toEqual({ text: '4 disponibles', urgent: false });
  });

  it('flags a sold-out offer as urgent and unbuyable', () => {
    const shop = toShopOffer(
      i18n,
      offer({ limitedStock: true, totalStock: 10, availableStock: 0 }),
      999,
    );

    expect(shop.soldOut).toBe(true);
    expect(shop.view.stock).toEqual({ text: 'Agotada', urgent: true });
  });

  it('counts the coins missing, never below zero', () => {
    expect(toShopOffer(i18n, offer({ coinPrice: 350 }), 100).lack).toBe(250);
    expect(toShopOffer(i18n, offer({ coinPrice: 350 }), 350).lack).toBe(0);
    expect(toShopOffer(i18n, offer({ coinPrice: 350 }), 900).lack).toBe(0);
  });

  it('assumes nothing is missing while the balance is unknown', () => {
    expect(toShopOffer(i18n, offer(), undefined).lack).toBe(0);
    expect(toShopOffer(i18n, offer(), null).lack).toBe(0);
  });

  it('keeps the offer for the purchase', () => {
    const source = offer();

    expect(toShopOffer(i18n, source, 0).offer).toBe(source);
  });

  it('keeps an inactive offer with stock out of the buyable ones, as the summary does', () => {
    const inactive = toShopOffer(i18n, offer({ active: false }), 10);

    expect(inactive.soldOut).toBe(false);
    expect(inactive.unavailable).toBe(true);
    expect(inactive.lack).toBe(0);
    expect(toShopOffer(i18n, offer({ status: 'INACTIVE' }), 10).unavailable).toBe(true);
  });

  it('is not "unavailable" when it is buyable or sold out', () => {
    expect(toShopOffer(i18n, offer(), 10).unavailable).toBe(false);
    const soldOut = toShopOffer(i18n, offer({ limitedStock: true, availableStock: 0 }), 10);
    expect([soldOut.soldOut, soldOut.unavailable]).toEqual([true, false]);
  });

  it('formats publication expiration into validity when present', () => {
    const expiredShop = toShopOffer(
      i18n,
      offer({ publicationExpiresAt: '2026-11-30T23:59:59Z' }),
      1000,
      format,
    );
    expect(expiredShop.view.publicationExpiry).toBe('Disponible hasta 30/11/2026');
    expect(expiredShop.view.stock).toEqual({ text: 'Stock ilimitado', urgent: false });
  });

  it('leaves validity null when publicationExpiresAt is absent', () => {
    const shop = toShopOffer(i18n, offer({ publicationExpiresAt: null }), 1000);
    expect(shop.view.publicationExpiry).toBeNull();
    expect(shop.view.stock).toEqual({ text: 'Stock ilimitado', urgent: false });
  });
});
