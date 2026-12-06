import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { StorefrontOffer } from './offer-detail.models';
import {
  describeItemType,
  describeOfferEffect,
  describePrice,
  describeStock,
} from './offer-effect.text';

function offer(overrides: Partial<StorefrontOffer>): StorefrontOffer {
  return {
    id: 1,
    courseId: 'COURSE_PROG4_2026',
    templateId: 'tpl-shield-base',
    itemType: 'SHIELD',
    name: 'Escudo Rúnico de Laboratorio',
    coinPrice: 350,
    totalStock: 10,
    availableStock: 8,
    limitedStock: true,
    active: true,
    configuration: {},
    ...overrides,
  };
}

function values(target: StorefrontOffer): string[] {
  return describeOfferEffect(i18n, target).map(line => line.value);
}

const i18n = spanishI18n();

describe('offer effect texts', () => {
  describe('describeItemType', () => {
    it('names every item type in Spanish', () => {
      expect(describeItemType(i18n, 'SHIELD')).toBe('Escudo');
      expect(describeItemType(i18n, 'BOOST_XP')).toBe('Potenciador de XP');
      expect(describeItemType(i18n, 'BOOST_COINS')).toBe('Potenciador de monedas');
      expect(describeItemType(i18n, 'LIFE')).toBe('Vida extra');
    });
  });

  describe('SHIELD', () => {
    it('explains the protections and where the shield works', () => {
      const shield = offer({ configuration: { charges: 2, applicableChallenges: 'ALL' } });

      expect(values(shield)).toEqual(['2 protecciones', 'Sirve para todos los desafíos']);
    });

    it('uses the singular for a single protection', () => {
      const shield = offer({ configuration: { charges: 1, applicableChallenges: 'ALL' } });

      expect(values(shield)[0]).toBe('1 protección');
    });

    it('explains every kind of applicable challenges', () => {
      const textFor = (
        applicableChallenges: 'THEORETICAL_ONLY' | 'PRACTICAL_ONLY' | 'ALL',
      ): string[] => values(offer({ configuration: { applicableChallenges } }));

      expect(textFor('THEORETICAL_ONLY')).toEqual(['Sirve solo en cuestionarios teóricos']);
      expect(textFor('PRACTICAL_ONLY')).toEqual([
        'Sirve solo en ejercicios prácticos de programación',
      ]);
    });

    it('explains whether the shield can be used in exams', () => {
      expect(
        values(
          offer({
            configuration: {
              charges: 2,
              applicableChallenges: 'ALL',
              usableInExams: false,
            },
          }),
        ),
      ).toEqual(['2 protecciones', 'Sirve para todos los desafíos', 'No se permite en exámenes']);
      expect(values(offer({ configuration: { usableInExams: true } }))).toEqual([
        'También se permite en exámenes',
      ]);
    });
  });

  describe('BOOST_XP and BOOST_COINS', () => {
    it('explains a time-bound XP boost', () => {
      const boost = offer({
        itemType: 'BOOST_XP',
        configuration: { multiplier: 2, boostMode: 'TTL', durationMinutes: 60 },
      });

      expect(values(boost)).toEqual([
        'Multiplica por 2 la XP que ganás',
        'Durante 60 minutos desde que lo equipás',
      ]);
    });

    it('uses the singular for a single minute', () => {
      const boost = offer({
        itemType: 'BOOST_XP',
        configuration: { boostMode: 'TTL', durationMinutes: 1 },
      });

      expect(values(boost)).toEqual(['Durante 1 minuto desde que lo equipás']);
    });

    it('explains an attempt-bound coins boost with a decimal multiplier', () => {
      const boost = offer({
        itemType: 'BOOST_COINS',
        configuration: { multiplier: 1.5, boostMode: 'PER_EXAM', attempts: 3 },
      });

      expect(values(boost)).toEqual([
        'Multiplica por 1,5 las monedas que ganás',
        'En tus próximos 3 intentos',
      ]);
    });

    it('uses the singular for a single attempt', () => {
      const boost = offer({
        itemType: 'BOOST_COINS',
        configuration: { boostMode: 'PER_EXAM', attempts: 1 },
      });

      expect(values(boost)).toEqual(['En tu próximo intento']);
    });

    it('explains when the boost is consumed', () => {
      const consumption = (consumptionRule: 'ALWAYS_CONSUME' | 'CONSUME_ON_PASS_ONLY'): string[] =>
        values(offer({ itemType: 'BOOST_XP', configuration: { consumptionRule } }));

      expect(consumption('ALWAYS_CONSUME')).toEqual(['Se gasta en cada intento, apruebes o no']);
      expect(consumption('CONSUME_ON_PASS_ONLY')).toEqual(['Solo se gasta si aprobás']);
    });

    it('labels every line so it can be shown as a definition list', () => {
      const boost = offer({
        itemType: 'BOOST_XP',
        configuration: {
          multiplier: 2,
          boostMode: 'TTL',
          durationMinutes: 60,
          consumptionRule: 'ALWAYS_CONSUME',
        },
      });

      expect(describeOfferEffect(i18n, boost).map(line => line.label)).toEqual([
        'Efecto',
        'Cuándo aplica',
        'Consumo',
      ]);
    });

    it('uses the same "when it applies" label for minutes and for exam attempts', () => {
      const labelOf = (configuration: StorefrontOffer['configuration']): string | undefined =>
        describeOfferEffect(i18n, offer({ itemType: 'BOOST_XP', configuration }))[0]?.label;

      expect(labelOf({ boostMode: 'TTL', durationMinutes: 60 })).toBe('Cuándo aplica');
      expect(labelOf({ boostMode: 'PER_EXAM', attempts: 3 })).toBe('Cuándo aplica');
    });

    it('explains where the boost works and whether it is allowed in exams, like a shield', () => {
      const boost = offer({
        itemType: 'BOOST_COINS',
        configuration: {
          multiplier: 2,
          boostMode: 'PER_EXAM',
          attempts: 2,
          applicableChallenges: 'PRACTICAL_ONLY',
          usableInExams: false,
        },
      });

      expect(describeOfferEffect(i18n, boost).slice(-2)).toEqual([
        { label: 'Dónde sirve', value: 'Sirve solo en ejercicios prácticos de programación' },
        { label: 'Uso en exámenes', value: 'No se permite en exámenes' },
      ]);
    });
  });

  describe('LIFE', () => {
    it('explains the granted lives in singular and plural', () => {
      expect(values(offer({ itemType: 'LIFE', configuration: { livesGranted: 1 } }))).toEqual([
        'Te da 1 vida extra',
      ]);
      expect(values(offer({ itemType: 'LIFE', configuration: { livesGranted: 3 } }))).toEqual([
        'Te da 3 vidas extra',
      ]);
    });
  });

  describe('missing parameters', () => {
    it('does not produce lines when the configuration is empty', () => {
      expect(describeOfferEffect(i18n, offer({ itemType: 'SHIELD' }))).toEqual([]);
      expect(describeOfferEffect(i18n, offer({ itemType: 'BOOST_XP' }))).toEqual([]);
      expect(describeOfferEffect(i18n, offer({ itemType: 'BOOST_COINS' }))).toEqual([]);
      expect(describeOfferEffect(i18n, offer({ itemType: 'LIFE' }))).toEqual([]);
    });

    it('ignores null parameters instead of writing empty lines', () => {
      const shield = offer({ configuration: { charges: null, applicableChallenges: null } });
      const boost = offer({
        itemType: 'BOOST_XP',
        configuration: {
          multiplier: null,
          boostMode: 'TTL',
          durationMinutes: null,
          consumptionRule: null,
        },
      });
      const life = offer({ itemType: 'LIFE', configuration: { livesGranted: null } });

      expect(describeOfferEffect(i18n, shield)).toEqual([]);
      expect(describeOfferEffect(i18n, boost)).toEqual([]);
      expect(describeOfferEffect(i18n, life)).toEqual([]);
    });

    it('does not explain parameters that belong to another item type', () => {
      const life = offer({
        itemType: 'LIFE',
        configuration: { livesGranted: 2, charges: 5, multiplier: 2 },
      });

      expect(values(life)).toEqual(['Te da 2 vidas extra']);
    });
  });

  describe('describeStock', () => {
    it('shows the remaining units when the stock is limited', () => {
      expect(describeStock(i18n, offer({}))).toBe('Quedan 8 de 10');
    });

    it('states that there is no limit when the stock is unlimited', () => {
      const unlimited = offer({ limitedStock: false, totalStock: null, availableStock: null });

      expect(describeStock(i18n, unlimited)).toBe('Sin límite de unidades');
    });

    it('shows only the remaining units when the total is unknown', () => {
      expect(describeStock(i18n, offer({ totalStock: null, availableStock: 8 }))).toBe('Quedan 8');
    });

    it('uses the singular when a single unit is left', () => {
      expect(describeStock(i18n, offer({ totalStock: 5, availableStock: 1 }))).toBe('Queda 1 de 5');
      expect(describeStock(i18n, offer({ totalStock: null, availableStock: 1 }))).toBe('Queda 1');
    });

    it('keeps the plural when no unit is left', () => {
      expect(describeStock(i18n, offer({ totalStock: 5, availableStock: 0 }))).toBe(
        'Quedan 0 de 5',
      );
    });

    it('uses the LLM package quota for AI credits instead of Mercado stock', () => {
      const credits = (packagesAvailable: number | null | undefined) =>
        offer({
          itemType: 'AI_CREDITS',
          limitedStock: true,
          totalStock: 1,
          availableStock: 0,
          configuration: { creditsQuantity: 50, packagesAvailable },
        });

      expect(describeStock(i18n, credits(5))).toBe('Quedan 5 paquetes');
      expect(describeStock(i18n, credits(1500))).toBe('Quedan 1.500 paquetes');
      expect(describeStock(i18n, credits(1))).toBe('Queda 1 paquete');
      expect(describeStock(i18n, credits(0))).toBe('Agotado');
      expect(describeStock(i18n, credits(undefined))).toBe('Cupo de paquetes sin informar');
      expect(describeStock(i18n, credits(null))).toBe('Cupo de paquetes sin informar');
    });
  });

  describe('describePrice', () => {
    it('writes the price in coins with singular and thousands separator', () => {
      expect(describePrice(i18n, 350)).toBe('350 monedas');
      expect(describePrice(i18n, 1)).toBe('1 moneda');
      expect(describePrice(i18n, 1500)).toBe('1.500 monedas');
    });
  });
});
