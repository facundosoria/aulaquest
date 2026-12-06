import { afterEach, beforeEach, expect, vi } from 'vitest';

import {
  AuctionFormValue,
  auctionFormErrors,
  auctionOfferOptions,
  durationOf,
  emptyAuctionForm,
  formFromAuction,
  localDateTimeValue,
  toAuctionPatch,
  toLaunchRequest,
} from './auction-form';
import { ManageCatalogPage } from './catalog-manage.service';
import { toLocalDateTimeInput, toMarketDateTime } from './goal-closes-at';

// Every duration is measured from this local "now": 2026-10-20 12:00.
const NOW = new Date(2026, 9, 20, 12, 0);
/** The close field `minutes` after NOW. */
const closesIn = (minutes: number): string =>
  localDateTimeValue(new Date(NOW.getTime() + minutes * 60000));

const shield: AuctionFormValue = {
  ...emptyAuctionForm(),
  templateId: 'shield',
  itemType: 'SHIELD',
  name: 'Escudo del final',
  charges: '2',
  applies: 'THEORETICAL_ONLY',
  mode: 'VISIBLE',
  closes: closesIn(4320),
  base: '120',
  increment: '10',
  finalPhase: '30',
};

describe('auction-form', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(NOW);
  });
  afterEach(() => vi.useRealTimers());

  it('builds the swagger launch body of a visible shield auction', () => {
    expect(toLaunchRequest(shield)).toEqual({
      mode: 'VISIBLE',
      durationMinutes: 4320,
      finalPhaseMinutes: 30,
      minIncrement: 10,
      baseAmount: 120,
      lot: {
        templateId: 'shield',
        name: 'Escudo del final',
        configuration: {
          charges: 2,
          applicableChallenges: 'THEORETICAL_ONLY',
          usableInExams: true,
        },
      },
    });
  });

  it('leaves the lot icon out of the request until tpi-market stores it, and reads a stored one', () => {
    // tpi-market rejects icon fields in a lot (400), so they are not sent: LOT_ICON_CHOICE_AVAILABLE.
    const picked: AuctionFormValue = { ...shield, iconShape: 3, iconVariant: 'emerald' };
    expect(toLaunchRequest(picked).lot).not.toHaveProperty('iconShape');
    expect(toLaunchRequest(picked).lot).not.toHaveProperty('iconVariant');
    expect(toAuctionPatch(picked, 1, false).lot).not.toHaveProperty('iconShape');
    const form = formFromAuction({
      id: 'a1',
      status: 'DRAFT',
      mode: 'VISIBLE',
      version: 1,
      lot: {
        templateId: 'shield',
        itemType: 'SHIELD',
        iconShape: 3,
        iconVariant: 'emerald',
        configuration: { charges: 1 },
      },
    });
    expect(form).toMatchObject({ iconShape: 3, iconVariant: 'emerald' });
  });

  it('sends the chosen exam eligibility for a shield auction', () => {
    expect(toLaunchRequest({ ...shield, usableInExams: false }).lot.configuration).toEqual({
      charges: 2,
      applicableChallenges: 'THEORETICAL_ONLY',
      usableInExams: false,
    });
  });

  it('drops the visible-only rules and the empty optional fields of a blind booster', () => {
    expect(
      toLaunchRequest({
        ...emptyAuctionForm(),
        templateId: 'boost_xp',
        itemType: 'BOOST_XP',
        multiplier: '1,5',
        boostMode: 'PER_EXAM',
        attempts: '1',
        consumption: 'CONSUME_ON_PASS_ONLY',
        mode: 'BLIND',
        closes: closesIn(120),
        increment: '10',
        finalPhase: '30',
      }),
    ).toEqual({
      mode: 'BLIND',
      durationMinutes: 120,
      lot: {
        templateId: 'boost_xp',
        configuration: {
          multiplier: 1.5,
          boostMode: 'PER_EXAM',
          attempts: 1,
          consumptionRule: 'CONSUME_ON_PASS_ONLY',
          applicableChallenges: 'ALL',
          usableInExams: true,
        },
      },
    });
  });

  it('sends where a booster applies and whether it works in exams', () => {
    expect(
      toLaunchRequest({
        ...emptyAuctionForm(),
        templateId: 'boost_coins',
        itemType: 'BOOST_COINS',
        multiplier: '2',
        boostMode: 'TTL',
        boostDuration: '60',
        applies: 'PRACTICAL_ONLY',
        usableInExams: false,
        closes: closesIn(120),
      }).lot.configuration,
    ).toEqual({
      multiplier: 2,
      boostMode: 'TTL',
      durationMinutes: 60,
      applicableChallenges: 'PRACTICAL_ONLY',
      usableInExams: false,
    });
  });

  it('reads back where a saved booster lot applies and its exam flag', () => {
    const form = formFromAuction({
      id: 'a2',
      status: 'DRAFT',
      mode: 'VISIBLE',
      durationMinutes: 1440,
      lot: {
        templateId: 'boost_xp',
        itemType: 'BOOST_XP',
        configuration: {
          multiplier: 1.5,
          boostMode: 'PER_EXAM',
          attempts: 2,
          consumptionRule: 'ALWAYS_CONSUME',
          applicableChallenges: 'THEORETICAL_ONLY',
          usableInExams: false,
        },
      },
    });

    expect(form.applies).toBe('THEORETICAL_ONLY');
    expect(form.usableInExams).toBe(false);
  });

  it('checks the credits of an AI credits lot with the offer rules and sends only the package', () => {
    const credits: AuctionFormValue = {
      ...shield,
      templateId: 'tpl-ai-credits',
      itemType: 'AI_CREDITS',
      credits: '50',
    };

    expect(auctionFormErrors({ ...credits, credits: '' }, 1)).toEqual({
      credits: 'aiCreditsRequired',
    });
    for (const value of ['15', '0', '10010', '2,5']) {
      expect(auctionFormErrors({ ...credits, credits: value }, 1)).toEqual({
        credits: 'aiCreditsInvalid',
      });
    }
    expect(auctionFormErrors(credits, 1)).toEqual({});
    expect(toLaunchRequest(credits).lot.configuration).toEqual({ creditsQuantity: 50 });
    expect(
      formFromAuction({
        id: 'a1',
        status: 'DRAFT',
        mode: 'VISIBLE',
        lot: {
          templateId: 'tpl-ai-credits',
          itemType: 'AI_CREDITS',
          configuration: { creditsQuantity: 80 },
        },
      }).credits,
    ).toBe('80');
  });

  it('checks each step: template, mechanics, rules and opening', () => {
    expect(auctionFormErrors(emptyAuctionForm(), 0)).toEqual({ templateId: 'template' });
    expect(auctionFormErrors({ ...shield, charges: '0' }, 1)).toEqual({ charges: 'charges' });
    expect(
      auctionFormErrors(
        {
          ...shield,
          itemType: 'BOOST_COINS',
          multiplier: '1',
          boostMode: 'TTL',
          boostDuration: '',
        },
        1,
      ),
    ).toEqual({ multiplier: 'multiplier', boostDuration: 'boostDuration' });
    expect(auctionFormErrors({ ...shield, closes: closesIn(15 * 1440) }, 2)).toEqual({
      duration: 'duration',
    });
    expect(auctionFormErrors({ ...shield, closes: closesIn(59) }, 2)).toEqual({
      duration: 'duration',
    });
    // The final phase is required for a visible auction and shorter than the duration.
    expect(auctionFormErrors({ ...shield, finalPhase: '' }, 2)).toEqual({
      finalPhase: 'finalPhase',
    });
    expect(auctionFormErrors({ ...shield, closes: closesIn(60), finalPhase: '60' }, 2)).toEqual({
      finalPhase: 'finalPhase',
    });
    expect(auctionFormErrors({ ...shield, mode: 'BLIND', finalPhase: '' }, 2)).toEqual({});
    expect(auctionFormErrors({ ...shield, launch: 'SCHEDULED', start: '' }, 3)).toEqual({
      start: 'start',
    });
    expect(auctionFormErrors({ ...shield, launch: 'DRAFT' }, 3)).toEqual({});
    // A later opening can leave the close picked in the rules step less than an hour away.
    expect(auctionFormErrors({ ...shield, launch: 'SCHEDULED', start: closesIn(4300) }, 3)).toEqual(
      { start: 'startClose' },
    );
    expect(auctionFormErrors({ ...shield, launch: 'SCHEDULED', start: closesIn(1440) }, 3)).toEqual(
      {},
    );
  });

  it('keeps the backend draft duration unchanged when reopened days later', () => {
    const saved = { id: 'draft', status: 'DRAFT', mode: 'VISIBLE', durationMinutes: 4320 } as const;
    const first = formFromAuction(saved);
    expect(toLaunchRequest(first).durationMinutes).toBe(4320);
    vi.setSystemTime(new Date(NOW.getTime() + 2 * 1440 * 60000));
    const reopened = formFromAuction(saved);
    expect(toLaunchRequest(reopened).durationMinutes).toBe(4320);
    expect(reopened.closes).not.toBe(first.closes);
  });

  it('fills the form from a saved draft', () => {
    const form = formFromAuction({
      id: 'a1',
      status: 'SCHEDULED',
      mode: 'VISIBLE',
      version: 2,
      lot: {
        templateId: 'shield',
        itemType: 'SHIELD',
        name: 'Escudo',
        configuration: { charges: 3, applicableChallenges: 'ALL', usableInExams: false },
      },
      durationMinutes: 1500,
      finalPhaseMinutes: 30,
      baseAmount: null,
      scheduledStartAt: '2026-10-28T09:00:00',
    });
    expect(form).toEqual(
      expect.objectContaining({
        templateId: 'shield',
        name: 'Escudo',
        charges: '3',
        applies: 'ALL',
        usableInExams: false,
        // The close is the scheduled opening plus the stored duration.
        closes: localDateTimeValue(
          new Date(new Date(toLocalDateTimeInput('2026-10-28T09:00:00')).getTime() + 1500 * 60000),
        ),
        base: '',
        finalPhase: '30',
        launch: 'SCHEDULED',
        // tpi-market sends UTC: the form shows that instant in the browser's local time.
        start: toLocalDateTimeInput('2026-10-28T09:00:00'),
      }),
    );
    expect(toMarketDateTime(form.start)).toBe('2026-10-28T09:00:00');
  });

  it('patches a draft with the version and clears the emptied optional fields', () => {
    expect(toAuctionPatch({ ...shield, base: '', increment: '' }, 7, false)).toEqual({
      version: 7,
      mode: 'VISIBLE',
      durationMinutes: 4320,
      finalPhaseMinutes: 30,
      minIncrement: null,
      baseAmount: null,
      allowRebidAfterWithdrawal: false,
      lot: {
        templateId: 'shield',
        sourceOfferId: null,
        name: 'Escudo del final',
        description: null,
        configuration: {
          charges: 2,
          applicableChallenges: 'THEORETICAL_ONLY',
          usableInExams: true,
        },
      },
      sourceOfferId: null,
    });
    expect(
      toAuctionPatch({ ...shield, launch: 'SCHEDULED', start: '2026-10-28T09:00' }, 7, true)
        .scheduledStartAt,
    ).toBe(toMarketDateTime('2026-10-28T09:00'));
  });

  describe('re-bid after withdrawal', () => {
    const blind: AuctionFormValue = { ...shield, mode: 'BLIND' };

    it('starts switched off', () => {
      expect(emptyAuctionForm().allowRebidAfterWithdrawal).toBe(false);
    });

    it('sends it on launch only for a blind auction that turned it on', () => {
      expect(
        toLaunchRequest({ ...blind, allowRebidAfterWithdrawal: true }).allowRebidAfterWithdrawal,
      ).toBe(true);
      expect(toLaunchRequest({ ...blind, allowRebidAfterWithdrawal: false })).not.toHaveProperty(
        'allowRebidAfterWithdrawal',
      );
      expect(
        toLaunchRequest({ ...shield, mode: 'VISIBLE', allowRebidAfterWithdrawal: true }),
      ).not.toHaveProperty('allowRebidAfterWithdrawal');
    });

    it('always patches the effective value so a switch to visible never leaves a stale true', () => {
      expect(
        toAuctionPatch({ ...blind, allowRebidAfterWithdrawal: true }, 3, false)
          .allowRebidAfterWithdrawal,
      ).toBe(true);
      expect(
        toAuctionPatch({ ...shield, mode: 'VISIBLE', allowRebidAfterWithdrawal: true }, 3, false)
          .allowRebidAfterWithdrawal,
      ).toBe(false);
      expect(
        toAuctionPatch({ ...blind, allowRebidAfterWithdrawal: false }, 3, false)
          .allowRebidAfterWithdrawal,
      ).toBe(false);
    });

    it('reads the saved flag and defaults to false', () => {
      const saved = { id: 'a1', status: 'DRAFT', mode: 'BLIND' } as const;
      expect(formFromAuction({ ...saved, allowRebidAfterWithdrawal: true })).toEqual(
        expect.objectContaining({ allowRebidAfterWithdrawal: true }),
      );
      expect(formFromAuction(saved).allowRebidAfterWithdrawal).toBe(false);
    });
  });

  it('sends null for a cleared lot name and description, and keeps the typed ones', () => {
    const cleared = toAuctionPatch({ ...shield, name: '  ', description: '' }, 7, false);
    expect(cleared.lot).toEqual(
      expect.objectContaining({ templateId: 'shield', name: null, description: null }),
    );

    const typed = toAuctionPatch(
      { ...shield, name: ' Escudo ', description: 'Para el final' },
      7,
      false,
    );
    expect(typed.lot).toEqual(
      expect.objectContaining({ name: 'Escudo', description: 'Para el final' }),
    );
  });

  it('measures the duration from the opening to the close, and needs a close', () => {
    expect(durationOf({ ...shield, closes: closesIn(90) })).toBe(90);
    expect(
      durationOf({ ...shield, launch: 'SCHEDULED', start: closesIn(60), closes: closesIn(90) }),
    ).toBe(30);
    expect(auctionFormErrors({ ...shield, closes: '' }, 2)).toEqual({ duration: 'duration' });
    expect(auctionFormErrors({ ...shield, closes: closesIn(-60) }, 2)).toEqual({
      duration: 'duration',
    });
    expect(auctionFormErrors({ ...shield, closes: closesIn(14 * 1440) }, 2)).toEqual({});
  });

  it('rejects a booster duration that is not a whole number', () => {
    expect(
      auctionFormErrors(
        { ...shield, itemType: 'BOOST_XP', boostMode: 'TTL', boostDuration: '90,5' },
        1,
      ),
    ).toEqual({ boostDuration: 'boostDuration' });
  });

  it('rejects charges, attempts, increment and final phase with a decimal part', () => {
    expect(auctionFormErrors({ ...shield, charges: '2.5' }, 1)).toEqual({ charges: 'charges' });
    expect(
      auctionFormErrors(
        { ...shield, itemType: 'BOOST_XP', boostMode: 'PER_EXAM', attempts: '2,5' },
        1,
      ),
    ).toEqual({ attempts: 'attempts' });
    expect(auctionFormErrors({ ...shield, increment: '10.5' }, 2)).toEqual({
      increment: 'increment',
    });
    expect(auctionFormErrors({ ...shield, finalPhase: '30,5' }, 2)).toEqual({
      finalPhase: 'finalPhase',
    });
  });

  it('rejects mechanics and coin amounts above the caps of the form', () => {
    const boost: AuctionFormValue = { ...shield, itemType: 'BOOST_XP', boostMode: 'TTL' };
    expect(auctionFormErrors({ ...shield, charges: '99' }, 1)).toEqual({});
    expect(auctionFormErrors({ ...shield, charges: '100' }, 1)).toEqual({ charges: 'charges' });
    expect(auctionFormErrors({ ...boost, multiplier: '10' }, 1)).toEqual({});
    expect(auctionFormErrors({ ...boost, multiplier: '10,01' }, 1)).toEqual({
      multiplier: 'multiplier',
    });
    expect(auctionFormErrors({ ...boost, multiplier: '1,555' }, 1)).toEqual({
      multiplier: 'multiplier',
    });
    expect(auctionFormErrors({ ...boost, boostDuration: '20161' }, 1)).toEqual({
      boostDuration: 'boostDuration',
    });
    expect(auctionFormErrors({ ...boost, boostMode: 'PER_EXAM', attempts: '100' }, 1)).toEqual({
      attempts: 'attempts',
    });
    expect(auctionFormErrors({ ...shield, base: '999999', increment: '999999' }, 2)).toEqual({});
    expect(auctionFormErrors({ ...shield, base: '1000000' }, 2)).toEqual({ base: 'base' });
    expect(auctionFormErrors({ ...shield, base: '10.5' }, 2)).toEqual({ base: 'base' });
    expect(auctionFormErrors({ ...shield, increment: '1000000' }, 2)).toEqual({
      increment: 'increment',
    });
  });

  it('writes the minimum opening in local time, not in UTC', () => {
    // 23:30 local on the 22nd is already the 23rd in UTC for any zone west of it; the field must
    // keep the local wall clock.
    expect(localDateTimeValue(new Date(2026, 9, 22, 23, 30, 45))).toBe('2026-10-22T23:30');
    expect(localDateTimeValue(new Date(2026, 0, 5, 0, 7))).toBe('2026-01-05T00:07');
  });

  it('rejects negatives, decimals, and scientific notation everywhere (R4, R6)', () => {
    // 0 is "no base", as before.
    expect(auctionFormErrors({ ...shield, base: '0' }, 2)).toEqual({});
    expect(auctionFormErrors({ ...shield, base: '-10' }, 2)).toEqual({ base: 'base' });
    expect(auctionFormErrors({ ...shield, base: '10,5' }, 2)).toEqual({ base: 'base' });
    expect(auctionFormErrors({ ...shield, base: '1e2' }, 2)).toEqual({ base: 'base' });
    expect(auctionFormErrors({ ...shield, increment: '0' }, 2)).toEqual({ increment: 'increment' });
    expect(auctionFormErrors({ ...shield, increment: '-5' }, 2)).toEqual({
      increment: 'increment',
    });
    expect(auctionFormErrors({ ...shield, charges: '1e1' }, 1)).toEqual({ charges: 'charges' });
    expect(auctionFormErrors({ ...shield, finalPhase: '0' }, 2)).toEqual({
      finalPhase: 'finalPhase',
    });
    expect(auctionFormErrors({ ...shield, closes: '', finalPhase: '999999' }, 2)).toEqual({
      duration: 'duration',
      finalPhase: 'finalPhase',
    });
  });

  it('emits empty configuration before a template is chosen and omits invalid numeric fields (P10, R5)', () => {
    expect(toLaunchRequest(emptyAuctionForm()).lot.configuration).toEqual({});
    expect(JSON.stringify(toLaunchRequest({ ...shield, charges: '-1' }).lot)).not.toContain(
      'charges',
    );
    expect(toLaunchRequest({ ...shield, base: '-1' }).baseAmount).toBeUndefined();
    expect(toLaunchRequest({ ...shield, base: '0' }).baseAmount).toBe(0);
  });

  it('sends one charge for a shield whose charges field is empty (drafts skip validation)', () => {
    expect(toLaunchRequest({ ...shield, charges: '' }).lot.configuration).toMatchObject({
      charges: 1,
    });
    expect(JSON.stringify(toLaunchRequest({ ...shield, charges: '2,5' }).lot)).not.toContain(
      'charges',
    );
  });

  describe('lot from a shop offer', () => {
    const fromOffer: AuctionFormValue = {
      ...shield,
      source: 'OFFER',
      offerId: 120,
      templateId: '',
      itemType: 'BOOST_COINS',
      name: '',
      description: '',
    };

    it('asks for an offer instead of a template', () => {
      expect(auctionFormErrors({ ...fromOffer, offerId: null }, 0)).toEqual({ offerId: 'offer' });
      expect(auctionFormErrors(fromOffer, 0)).toEqual({});
    });

    it('does not check mechanics it does not send', () => {
      expect(auctionFormErrors({ ...fromOffer, multiplier: 'x', attempts: '0' }, 1)).toEqual({});
    });

    it('sends only the offer and the typed name and description, never a template or mechanics', () => {
      expect(toLaunchRequest(fromOffer).lot).toEqual({ sourceOfferId: 120 });
      expect(
        toLaunchRequest({ ...fromOffer, name: ' Imán final ', description: 'Para el TP' }).lot,
      ).toEqual({ sourceOfferId: 120, name: 'Imán final', description: 'Para el TP' });
    });

    it('patches a draft to the offer and clears the template, its mechanics and its icon', () => {
      expect(toAuctionPatch(fromOffer, 4, false)).toMatchObject({
        version: 4,
        lot: {
          sourceOfferId: 120,
          templateId: null,
          configuration: null,
          iconShape: null,
          iconVariant: null,
          name: null,
          description: null,
        },
        sourceOfferId: null,
      });
    });

    it('patches a draft back to a template and clears the offer it pointed at', () => {
      const patch = toAuctionPatch(shield, 4, false);
      expect(patch.lot).toMatchObject({ templateId: 'shield', sourceOfferId: null });
      expect(patch.sourceOfferId).toBeNull();
    });

    it('reopens a draft made from an offer with that offer picked', () => {
      const form = formFromAuction({
        id: 'a2',
        status: 'DRAFT',
        mode: 'VISIBLE',
        version: 1,
        sourceCatalogOfferId: 120,
        lot: {
          templateId: 'tpl-boost-coins',
          itemType: 'BOOST_COINS',
          name: 'Monedas',
          configuration: { multiplier: 2, boostMode: 'PER_EXAM', attempts: 3 },
        },
        durationMinutes: 4320,
      });
      expect(form).toMatchObject({ source: 'OFFER', offerId: 120, itemType: 'BOOST_COINS' });
      expect(
        formFromAuction({ id: 'a3', status: 'DRAFT', mode: 'VISIBLE', version: 1 }).source,
      ).toBe('TEMPLATE');
    });

    it('lists the shields and boosts of the shop, the ones on sale first', () => {
      const row = (
        id: number,
        name: string,
        itemType: string,
        extra: Record<string, unknown> = {},
      ): ManageCatalogPage['content'][number] =>
        ({
          id,
          courseId: 'c1',
          templateId: 'tpl',
          itemType,
          name,
          coinPrice: 10,
          unitsSold: 0,
          active: true,
          configuration: { charges: 1, applicableChallenges: 'ALL', usableInExams: true },
          ...extra,
        }) as unknown as ManageCatalogPage['content'][number];
      const options = auctionOfferOptions(
        [
          row(1, 'Vida', 'LIFE'),
          row(2, 'Skin', 'ROBOT_SKIN'),
          row(3, 'Créditos', 'AI_CREDITS'),
          row(4, 'Zeta pausada', 'SHIELD', { active: false }),
          row(5, 'Beta', 'BOOST_XP', {
            configuration: { multiplier: 1.5, boostMode: 'TTL', durationMinutes: 120 },
          }),
          row(6, 'Alfa', 'SHIELD'),
        ],
        NOW,
      );
      expect(options.map(option => [option.name, option.state])).toEqual([
        ['Alfa', 'ACTIVE'],
        ['Beta', 'ACTIVE'],
        ['Zeta pausada', 'INACTIVE'],
      ]);
      expect(options[1].configuration).toMatchObject({
        multiplier: 1.5,
        boostMode: 'TTL',
        durationMinutes: 120,
      });
    });
  });
});
