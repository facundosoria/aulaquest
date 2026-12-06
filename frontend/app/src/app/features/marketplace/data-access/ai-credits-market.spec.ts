import { englishI18n, portugueseI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { toCatalogOfferView } from '../ui/catalog-offer/catalog-offer-view';
import { toShopOffer } from '../ui/catalog-offer/shop-offer-view';
import { CourseCatalogManageOffer } from './catalog-manage.models';
import { mapOffer } from './catalog-manage.service';
import { itemIconOf } from './item-icon';
import {
  MarketplaceOffer,
  isAiCreditsPoolEmpty,
  isMarketplaceOfferAvailable,
} from './marketplace.models';
import { describeOfferEffect } from './offer-effect.text';
import { aiCreditsStock } from './ai-credits-stock.text';
import { OrderStatusEvent, isAwaitingAiCredits, isSettledOrder } from './order-status.models';
import { translateOrderStatus } from './order-status.text';
import { toOrderStatusEvent } from './student-orders.models';

const i18n = spanishI18n();

describe('AI credits quota translations', () => {
  it('resolves the availability text in Spanish, English, and Portuguese', () => {
    expect(aiCreditsStock(i18n, 2).text).toBe('Quedan 2 paquetes');
    expect(aiCreditsStock(i18n, 1).text).toBe('Queda 1 paquete');
    expect(aiCreditsStock(i18n, 0).text).toBe('Agotado');
    expect(aiCreditsStock(i18n, undefined).text).toBe('Cupo de paquetes sin informar');
    expect(aiCreditsStock(i18n, 1500).text).toBe('Quedan 1.500 paquetes');
    expect(aiCreditsStock(i18n, undefined).quotaUnknown).toBe(true);
    expect(aiCreditsStock(i18n, 2).quotaUnknown).toBe(false);

    const english = englishI18n();
    expect(aiCreditsStock(english, 2).text).toBe('2 packages left');
    expect(aiCreditsStock(english, 1).text).toBe('1 package left');
    expect(aiCreditsStock(english, 0).text).toBe('Sold out');
    expect(aiCreditsStock(english, undefined).text).toBe('Package count unknown');
    expect(aiCreditsStock(english, 1500).text).toBe('1,500 packages left');

    const portuguese = portugueseI18n();
    expect(aiCreditsStock(portuguese, 2).text).toBe('Restam 2 pacotes');
    expect(aiCreditsStock(portuguese, 1).text).toBe('Resta 1 pacote');
    expect(aiCreditsStock(portuguese, 0).text).toBe('Esgotado');
    expect(aiCreditsStock(portuguese, undefined).text).toBe('Quantidade de pacotes não informada');
    expect(aiCreditsStock(portuguese, 1500).text).toBe('Restam 1.500 pacotes');
  });
});

function aiOffer(overrides: Partial<MarketplaceOffer> = {}): MarketplaceOffer {
  return {
    id: 7,
    courseId: 'course-1',
    templateId: 'tpl-ai-credits',
    itemType: 'AI_CREDITS',
    name: 'Paquete de créditos',
    coinPrice: 250,
    limitedStock: false,
    configuration: { creditsQuantity: 50, packagesAvailable: 20 },
    ...overrides,
  };
}

function confirmed(overrides: Partial<OrderStatusEvent> = {}): OrderStatusEvent {
  return {
    orderId: '42',
    courseId: 'course-1',
    offerId: 7,
    status: 'CONFIRMED',
    createdAt: '2026-11-09',
    awaitsAiCredits: true,
    ...overrides,
  };
}

describe('AI credits in the Market (tpi-market B8)', () => {
  describe('storefront availability', () => {
    it('keeps an AI credits offer on sale while LLM has packages, or did not answer', () => {
      expect(isMarketplaceOfferAvailable(aiOffer())).toBe(true);
      expect(isMarketplaceOfferAvailable(aiOffer({ configuration: { creditsQuantity: 50 } }))).toBe(
        true,
      );
    });

    it('takes it off sale when the pool reports zero packages: "Agotado" and no buying', () => {
      const empty = aiOffer({ configuration: { creditsQuantity: 50, packagesAvailable: 0 } });

      expect(isAiCreditsPoolEmpty(empty)).toBe(true);
      expect(isMarketplaceOfferAvailable(empty)).toBe(false);
      const shop = toShopOffer(i18n, empty, 1000);
      expect(shop.soldOut).toBe(true);
      expect(shop.view.stock).toEqual({ text: 'Agotado', urgent: true });
    });

    it('tells "Quedan N paquetes" with the packages the pool holds', () => {
      const shop = toShopOffer(i18n, aiOffer(), 1000);

      expect(shop.soldOut).toBe(false);
      expect(shop.view.stock).toEqual({ text: 'Quedan 20 paquetes', urgent: false });
    });

    it('says the singular for the last package', () => {
      const last = aiOffer({ configuration: { creditsQuantity: 50, packagesAvailable: 1 } });

      expect(toShopOffer(i18n, last, 1000).view.stock.text).toBe('Queda 1 paquete');
    });

    it('says the quota is unavailable, without a number, and allows buying when the pool is unknown', () => {
      const unknown = aiOffer({ configuration: { creditsQuantity: 50 } });

      const shop = toShopOffer(i18n, unknown, 1000);

      expect(shop.view.stock).toEqual({ text: 'Cupo de paquetes sin informar', urgent: false });
      expect(shop.view.aiCreditsQuotaUnknown).toBe(true);
      expect(shop.soldOut).toBe(false);
      expect(shop.unavailable).toBe(false);
    });

    it('draws the kit AI token with its type name', () => {
      const shop = toShopOffer(i18n, aiOffer(), 1000);

      expect(shop.view.kind).toBe('ai-token');
      expect(shop.view.typeLabel).toBe('Créditos de IA');
      expect(itemIconOf('AI_CREDITS', { iconShape: 3 }).shape).toBe(1);
    });
  });

  describe('effect lines', () => {
    it('explains the package and what the credits are for', () => {
      const lines = describeOfferEffect(i18n, {
        itemType: 'AI_CREDITS',
        configuration: { creditsQuantity: 50 },
      });

      expect(lines.map(line => line.value)[0]).toBe('Un paquete de 50 créditos');
      expect(lines[1].label).toBe('Para qué sirven');
    });

    it('says nothing it does not know', () => {
      expect(describeOfferEffect(i18n, { itemType: 'AI_CREDITS', configuration: {} })).toEqual([]);
    });
  });

  describe('professor catalog', () => {
    const raw = {
      id: 9,
      courseId: 'course-1',
      templateId: 'tpl-ai-credits',
      itemType: 'AI_CREDITS' as const,
      name: 'Créditos x50',
      coinPrice: 250,
      unitsSold: 2,
      limitedStock: false,
      active: true,
      configuration: { effectSummary: 'Otorga 50 créditos' },
      creditsQuantity: 50,
      packagesAvailable: 3,
    };

    it('reads the package and the pool from the root of the answer', () => {
      const offer = mapOffer(raw);

      expect(offer.configuration).toEqual({ itemType: 'AI_CREDITS', creditsQuantity: 50 });
      expect(offer.packagesAvailable).toBe(3);
    });

    it('keeps an unknown pool unknown', () => {
      expect(mapOffer({ ...raw, packagesAvailable: null }).packagesAvailable).toBeUndefined();
    });

    it('tells the packages of the quota as the stock, whatever the offer holds as stock', () => {
      const offer: CourseCatalogManageOffer = mapOffer(raw);

      expect(toCatalogOfferView(i18n, offer, 'ACTIVE').stock.text).toBe('Quedan 3 paquetes');
      expect(toCatalogOfferView(i18n, { ...offer, packagesAvailable: 0 }, 'ACTIVE').stock).toEqual({
        text: 'Agotado',
        urgent: true,
      });
      expect(
        toCatalogOfferView(
          i18n,
          { ...offer, totalStock: 5, availableStock: 2, packagesAvailable: 40 },
          'ACTIVE',
        ).stock.text,
      ).toBe('Quedan 40 paquetes');
    });

    it('says the quota is unavailable without a number while LLM did not answer', () => {
      const offer: CourseCatalogManageOffer = mapOffer({ ...raw, packagesAvailable: null });

      expect(toCatalogOfferView(i18n, offer, 'ACTIVE').stock).toEqual({
        text: 'Cupo de paquetes sin informar',
        urgent: false,
      });
    });

    it('keeps the stock of the other types as it was', () => {
      const shield: CourseCatalogManageOffer = {
        ...mapOffer(raw),
        itemType: 'SHIELD',
        configuration: {
          itemType: 'SHIELD',
          charges: 1,
          applicableChallenges: 'ALL',
          usableInExams: true,
        },
        totalStock: 5,
        availableStock: 2,
        packagesAvailable: 99,
      };

      expect(toCatalogOfferView(i18n, shield, 'ACTIVE').stock.text).toBe('2 de 5 disponibles');
    });

    describe('a paused offer whose quota was never reserved', () => {
      it('says so and asks to finish publishing, when the backend reports no quota', () => {
        const offer = mapOffer({
          ...raw,
          active: false,
          packagesAvailable: null,
          capacityPoolId: null,
        });

        const view = toCatalogOfferView(i18n, offer, 'INACTIVE');

        expect(view.awaitingPool).toBe(true);
        expect(view.statusLabel).toBe('Pausada · falta reservar el cupo');
      });

      it('is not told for a backend that does not say, nor when the quota is linked or active', () => {
        const paused = { ...raw, active: false };

        expect(toCatalogOfferView(i18n, mapOffer(paused), 'INACTIVE').awaitingPool).toBe(false);
        expect(
          toCatalogOfferView(i18n, mapOffer({ ...paused, capacityPoolId: 'pool-1' }), 'INACTIVE')
            .awaitingPool,
        ).toBe(false);
        expect(
          toCatalogOfferView(i18n, mapOffer({ ...raw, capacityPoolId: null }), 'ACTIVE')
            .awaitingPool,
        ).toBe(false);
      });
    });
  });

  describe('order after the charge', () => {
    it('waits for LLM until the credits are delivered or given up', () => {
      expect(isAwaitingAiCredits(confirmed())).toBe(true);
      expect(isAwaitingAiCredits(confirmed({ aiCreditsDelivery: 'PENDING' }))).toBe(true);
      expect(isSettledOrder(confirmed({ aiCreditsDelivery: 'PENDING' }))).toBe(false);
      expect(isSettledOrder(confirmed({ aiCreditsDelivery: 'DELIVERED' }))).toBe(true);
      expect(isSettledOrder(confirmed({ aiCreditsDelivery: 'FAILED' }))).toBe(true);
      expect(isSettledOrder(confirmed({ awaitsAiCredits: false }))).toBe(true);
    });

    it('tells the student the credits are on their way', () => {
      const view = translateOrderStatus(i18n, confirmed({ aiCreditsDelivery: 'PENDING' }));

      expect(view?.busy).toBe(true);
      expect(view?.title).toBe('Estamos acreditando tus créditos');
    });

    it('never shows a technical state, only plain words, whatever the delivery says', () => {
      for (const aiCreditsDelivery of [
        'NOT_REQUESTED',
        'PENDING',
        'DELIVERED',
        'FAILED',
      ] as const) {
        const view = translateOrderStatus(i18n, confirmed({ aiCreditsDelivery }), true);
        const texts = [view?.label, view?.title, view?.detail].join(' ');

        expect(texts).not.toMatch(/delivery_blocked|BLOCKED|PENDING|FAILED/i);
      }
    });

    it('never promises a refund when the delivery failed', () => {
      const view = translateOrderStatus(i18n, confirmed({ aiCreditsDelivery: 'FAILED' }));

      expect(view?.calloutTone).toBe('danger');
      expect(view?.detail).toContain('quedó para revisión');
      expect(view?.detail).not.toContain('devolvimos');
    });

    it('says nothing more once delivered, and the history points to the credits', () => {
      const delivered = confirmed({ aiCreditsDelivery: 'DELIVERED' });

      expect(translateOrderStatus(i18n, delivered)).toBeNull();
      expect(translateOrderStatus(i18n, delivered, true)?.detail).toBe(
        'Los créditos ya están en Mis créditos de IA.',
      );
    });

    it('explains an order refused because the pool ran out', () => {
      const view = translateOrderStatus(i18n, {
        ...confirmed(),
        status: 'REJECTED',
        reason: 'AI_CREDITS_UNAVAILABLE',
      });

      expect(view?.detail).toBe('Se agotaron los paquetes de esta oferta. No se te cobró nada.');
    });

    it('reads the delivery from the order detail', () => {
      const event = toOrderStatusEvent(
        {
          orderId: 42,
          offerId: 7,
          itemType: 'AI_CREDITS',
          coinPrice: 250,
          status: 'CONFIRMED',
          createdAt: '2026-11-09',
          aiCredits: { creditsQuantity: 50, deliveryStatus: 'PENDING' },
        },
        'course-1',
      );

      expect(event.awaitsAiCredits).toBe(true);
      expect(event.aiCreditsDelivery).toBe('PENDING');
    });
  });
});
