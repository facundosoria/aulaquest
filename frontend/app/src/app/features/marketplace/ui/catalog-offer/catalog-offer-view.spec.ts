import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseCatalogManageOffer } from '../../data-access/catalog-manage.models';
import { publicationState } from '../../data-access/offer-publication';
import { calendarDaysLeft, lackWords, toCatalogOfferView } from './catalog-offer-view';

function offer(overrides: Partial<CourseCatalogManageOffer> = {}): CourseCatalogManageOffer {
  return {
    id: 1,
    courseId: 'C1',
    templateId: 'shield',
    itemType: 'SHIELD',
    customName: 'Escudo Arcano',
    coinPrice: 350,
    unitsSold: 0,
    icon: { shape: 1, variant: 'default' },
    active: true,
    configuration: {
      itemType: 'SHIELD',
      charges: 2,
      applicableChallenges: 'ALL',
      usableInExams: true,
    },
    effectSummary: 'Absorbe un fallo.',
    ...overrides,
  };
}

/** Compares only the given fields of the view. */
function expectFields<T extends object>(actual: T, expected: Partial<T>): void {
  const picked: Partial<T> = {};
  for (const key of Object.keys(expected) as (keyof T)[]) {
    picked[key] = actual[key];
  }
  expect(picked).toEqual(expected);
}

const i18n = spanishI18n();

describe('toCatalogOfferView', () => {
  it("shows a boost's effect as tpi-market writes it, scope included", () => {
    const summary = 'Multiplica XP x1,5 (Válido por 2 intentos · Solo ejercicios prácticos)';
    const view = toCatalogOfferView(
      i18n,
      offer({
        itemType: 'BOOST_XP',
        configuration: {
          itemType: 'BOOST_XP',
          multiplier: 1.5,
          boostMode: 'PER_EXAM',
          attempts: 2,
          applicableChallenges: 'PRACTICAL_ONLY',
          usableInExams: true,
        },
        effectSummary: summary,
      }),
      'ACTIVE',
    );

    expect(view.effect).toBe(summary);
  });

  it('maps each item type to its label, tone and sprite kind', () => {
    const life = toCatalogOfferView(
      i18n,
      offer({
        itemType: 'LIFE',
        configuration: { itemType: 'LIFE', livesGranted: 2 },
      }),
      'ACTIVE',
    );
    expectFields(life, { typeLabel: 'Vida extra', tone: 'danger', kind: 'heart' });

    const xp = toCatalogOfferView(
      i18n,
      offer({
        itemType: 'BOOST_XP',
        configuration: { itemType: 'BOOST_XP', multiplier: 1.5, boostMode: 'TTL' },
      }),
      'ACTIVE',
    );
    expectFields(xp, { tone: 'secondary', kind: 'xp-boost' });

    const coins = toCatalogOfferView(
      i18n,
      offer({
        itemType: 'BOOST_COINS',
        configuration: { itemType: 'BOOST_COINS', multiplier: 2, boostMode: 'TTL' },
      }),
      'ACTIVE',
    );
    expectFields(coins, { tone: 'gold', kind: 'coins-boost' });
  });

  it('draws the stored icon, whatever the strength of the item', () => {
    const view = toCatalogOfferView(
      i18n,
      offer({
        configuration: {
          itemType: 'SHIELD',
          charges: 9,
          applicableChallenges: 'ALL',
          usableInExams: true,
        },
        icon: { shape: 2, variant: 'amber' },
      }),
      'ACTIVE',
    );

    expectFields(view, { tier: 2, variant: 'amber' });
  });

  it('labels the publication state and flags non-active offers as paused', () => {
    expectFields(toCatalogOfferView(i18n, offer(), 'ACTIVE'), {
      statusLabel: 'Activa',
      paused: false,
    });
    expectFields(toCatalogOfferView(i18n, offer({ active: false }), 'INACTIVE'), {
      statusLabel: 'Pausada',
      paused: true,
    });
    expectFields(toCatalogOfferView(i18n, offer(), 'EXPIRED'), {
      statusLabel: 'Vencida',
      paused: true,
    });
  });

  it('describes unlimited, limited and sold-out stock', () => {
    expect(toCatalogOfferView(i18n, offer(), 'ACTIVE').stock).toEqual({
      text: 'Stock ilimitado',
      urgent: false,
    });
    expect(
      toCatalogOfferView(i18n, offer({ totalStock: 10, availableStock: 4, unitsSold: 6 }), 'ACTIVE')
        .stock,
    ).toEqual({ text: '4 de 10 disponibles', urgent: false });
    expect(
      toCatalogOfferView(i18n, offer({ totalStock: 2, availableStock: 0, unitsSold: 2 }), 'ACTIVE')
        .stock,
    ).toEqual({ text: 'Agotada', urgent: true });
  });

  it('derives the available units from the sold ones when the backend omits them', () => {
    expect(
      toCatalogOfferView(i18n, offer({ totalStock: 10, unitsSold: 3 }), 'ACTIVE').stock.text,
    ).toBe('7 de 10 disponibles');
  });

  it('exposes stock and sold units without an item expiry', () => {
    const view = toCatalogOfferView(
      i18n,
      offer({ totalStock: 5, availableStock: 5, unitsSold: 0 }),
      'ACTIVE',
    );
    expect(view.sold).toBe('0 vendidas');
    expect(view.stock).toEqual({ text: '5 de 5 disponibles', urgent: false });
    expect(view.publicationExpiry).toBeNull();
  });

  it('writes the sold units in singular for one and plural otherwise', () => {
    const soldOf = (unitsSold: number): string =>
      toCatalogOfferView(
        i18n,
        offer({ totalStock: 10, availableStock: 10 - unitsSold, unitsSold }),
        'ACTIVE',
      ).sold;
    expect(soldOf(0)).toBe('0 vendidas');
    expect(soldOf(1)).toBe('1 vendida');
    expect(soldOf(2)).toBe('2 vendidas');
  });

  it('falls back to an empty effect when the backend sent no summary', () => {
    expect(toCatalogOfferView(i18n, offer({ effectSummary: undefined }), 'ACTIVE').effect).toBe('');
  });
});

describe('toCatalogOfferView publication expiry', () => {
  // The stub shows its input, so the text assertions prove which value was formatted.
  const format = { date: (value: unknown): string => `[${String(value)}]` };
  // 21 Nov 2026 at 12:00 UTC: the same calendar day in every zone from UTC-12 to UTC+11.
  const now = new Date(Date.UTC(2026, 10, 21, 12, 0, 0));

  function expiryOf(
    publicationExpiresAt: string | undefined,
    state: 'ACTIVE' | 'INACTIVE' | 'EXPIRED' = 'ACTIVE',
  ): { text: string | null; days: number | null | undefined } {
    const view = toCatalogOfferView(i18n, offer({ publicationExpiresAt }), state, { format, now });
    return { text: view.publicationExpiry, days: view.publicationDaysLeft };
  }

  it('says the day it is available until, and the days left by calendar day', () => {
    expect(expiryOf('2026-11-30T23:59:59')).toEqual({
      text: 'Disponible hasta [2026-11-30T23:59:59]',
      days: 9,
    });
  });

  it('counts the next calendar day as 1, even a few hours away', () => {
    expect(expiryOf('2026-11-22T00:00:00').days).toBe(1);
  });

  it('counts a deadline later today as 0', () => {
    expect(expiryOf('2026-11-21T23:59:00').days).toBe(0);
  });

  it('has no days left once the deadline is in the past', () => {
    expect(expiryOf('2026-11-20T10:00:00').days).toBeNull();
  });

  it('agrees with the EXPIRED state: a deadline earlier today has no days, later today has 0', () => {
    for (const [deadline, days] of [
      ['2026-11-21T08:00:00', null],
      ['2026-11-21T12:00:00', null],
      ['2026-11-21T12:00:01', 0],
    ] as const) {
      const state = publicationState({ active: true, publicationExpiresAt: deadline }, now);

      // Asked as ACTIVE: the count alone must say no days once the state would be EXPIRED.
      expect(expiryOf(deadline, 'ACTIVE').days).toBe(days);
      expect(state === 'EXPIRED').toBe(days === null);
    }
  });

  it('has no days left for an expired offer, but keeps the date', () => {
    expect(expiryOf('2026-11-30T23:59:59', 'EXPIRED')).toEqual({
      text: 'Disponible hasta [2026-11-30T23:59:59]',
      days: null,
    });
  });

  it('shows nothing when the offer has no deadline', () => {
    expect(expiryOf(undefined)).toEqual({ text: null, days: null });
  });

  it('shows nothing when the caller passes no format or clock', () => {
    const view = toCatalogOfferView(
      i18n,
      offer({ publicationExpiresAt: '2026-11-30T23:59:59' }),
      'ACTIVE',
    );

    expect(view.publicationExpiry).toBeNull();
    expect(view.publicationDaysLeft ?? null).toBeNull();
  });
});

describe('calendarDaysLeft', () => {
  const dayOf = (date: Date): number =>
    Date.UTC(date.getFullYear(), date.getMonth(), date.getDate());
  /** Days from `now`'s local date to the local date of an instant, computed independently. */
  const localDiff = (instant: Date, now: Date): number =>
    Math.round((dayOf(instant) - dayOf(now)) / 86_400_000);

  it('counts a zoned deadline by the local date of that instant', () => {
    const now = new Date(2026, 10, 21, 12, 0, 0);
    const instant = new Date(2026, 10, 30, 12, 0, 0);

    expect(calendarDaysLeft(instant.toISOString(), now)).toBe(localDiff(instant, now));
    expect(calendarDaysLeft(instant.toISOString(), now)).toBe(9);
  });

  it('reads an explicit offset as the instant it names', () => {
    const now = new Date(2026, 10, 21, 12, 0, 0);
    const instant = new Date('2026-11-30T12:00:00+02:00');

    expect(calendarDaysLeft('2026-11-30T12:00:00+02:00', now)).toBe(localDiff(instant, now));
  });

  it('tells 0 from 1 around local midnight', () => {
    const now = new Date(2026, 10, 21, 23, 50, 0);

    expect(calendarDaysLeft(new Date(2026, 10, 21, 23, 55, 0).toISOString(), now)).toBe(0);
    expect(calendarDaysLeft(new Date(2026, 10, 22, 0, 5, 0).toISOString(), now)).toBe(1);
  });

  it('is null for a zoned deadline that has already passed, even earlier today', () => {
    const now = new Date(2026, 10, 21, 12, 0, 0);

    expect(calendarDaysLeft(new Date(2026, 10, 21, 8, 0, 0).toISOString(), now)).toBeNull();
  });

  it('counts a date-only deadline by its own day', () => {
    expect(calendarDaysLeft('2026-11-30', new Date(2026, 10, 21, 12))).toBe(9);
    expect(calendarDaysLeft('2026-11-21', new Date(2026, 10, 21, 12))).toBe(0);
  });

  it('is null for missing or invalid input, with no calendar rollover', () => {
    const now = new Date(2026, 10, 21, 12);

    for (const bad of [
      undefined,
      null,
      '',
      'garbage',
      '2026-13-45',
      '2026-02-31',
      '2026-13-45T10:00:00Z',
    ]) {
      expect(calendarDaysLeft(bad, now)).toBeNull();
    }
  });
});

describe('lackWords', () => {
  it('is singular for exactly one coin', () => {
    expect(lackWords(i18n, 1)).toEqual({ verb: 'Te falta', unit: 'moneda' });
  });

  it('is plural otherwise', () => {
    expect(lackWords(i18n, 2)).toEqual({ verb: 'Te faltan', unit: 'monedas' });
    expect(lackWords(i18n, 300)).toEqual({ verb: 'Te faltan', unit: 'monedas' });
  });
});
