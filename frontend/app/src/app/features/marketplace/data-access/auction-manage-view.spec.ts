import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed } from '@angular/core/testing';
import { beforeAll, beforeEach } from 'vitest';

import { SystemSettingsService } from '../../../core/config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../core/format';
import { I18nPort } from '../../../core/i18n';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { AuctionDetail, AuctionListItem } from './auction-manage.models';
import {
  AUCTION_OPEN_NOW_AVAILABLE,
  auctionActionsFor,
  auctionIsOver,
  auctionLotName,
  auctionLotSummary,
  auctionMenuItems,
  auctionStatusFamily,
  auctionStatusGroup,
  compareAuctionsBySchedule,
  formatAuctionDateTime,
  formatAuctionDuration,
  partsFromMinutes,
  toAuctionCardView,
} from './auction-manage-view';

let settings: SystemSettingsStub;
let format: RegionalFormatService;

beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

/** Real formatter over controlled system settings (SYS-02..04). */
function configure(): void {
  settings = createSystemSettingsStub();
  TestBed.configureTestingModule({
    providers: [provideSpanishI18n(), { provide: SystemSettingsService, useValue: settings }],
  });
  format = TestBed.inject(RegionalFormatService);
}
function auction(partial: Partial<AuctionListItem>): AuctionListItem {
  return { id: 'a', status: 'DRAFT', mode: 'VISIBLE', ...partial };
}

describe('auction-manage-view', () => {
  it('counts the ended and the cancelled auctions as over', () => {
    expect(auctionIsOver('ENDED')).toBe(true);
    expect(auctionIsOver('CANCELLED')).toBe(true);
    expect(auctionIsOver('DRAFT')).toBe(false);
    expect(auctionIsOver('SCHEDULED')).toBe(false);
    expect(auctionIsOver('OPEN')).toBe(false);
  });

  it('groups the settlement steps with the closed and deserted auctions as ended', () => {
    expect(auctionStatusGroup('DRAFT')).toBe('DRAFT');
    expect(auctionStatusGroup('SCHEDULED')).toBe('SCHEDULED');
    expect(auctionStatusGroup('OPEN')).toBe('OPEN');
    expect(auctionStatusGroup('CANCELLED')).toBe('CANCELLED');
    for (const status of [
      'EVALUATING_WINNER',
      'CREDITING_ITEM',
      'CONFIRMING_LEDGER',
      'RELEASING_LOSERS',
      'CLOSED',
      'MARKED_DESERTED',
      'FAILED_SETTLEMENT',
    ] as const) {
      expect(auctionStatusGroup(status)).toBe('ENDED');
    }
  });

  it('maps every status to one shared status family', () => {
    expect(auctionStatusFamily('OPEN')).toBe('running');
    expect(auctionStatusFamily('CLOSED')).toBe('done');
    expect(auctionStatusFamily('EVALUATING_WINNER')).toBe('attention');
    expect(auctionStatusFamily('CANCELLED')).toBe('failed');
    expect(auctionStatusFamily('FAILED_SETTLEMENT')).toBe('failed');
    expect(auctionStatusFamily('DRAFT')).toBe('idle');
    expect(auctionStatusFamily('SCHEDULED')).toBe('idle');
    expect(auctionStatusFamily('MARKED_DESERTED')).toBe('idle');
  });

  it('puts the auctions next to open or close first, then drafts, then the ended ones', () => {
    const list = [
      auction({ id: 'draft', status: 'DRAFT' }),
      auction({ id: 'ended', status: 'CLOSED', endsAt: '2026-10-15T18:00:00' }),
      auction({ id: 'scheduled', status: 'SCHEDULED', scheduledStartAt: '2026-10-28T09:00:00' }),
      auction({ id: 'open-late', status: 'OPEN', endsAt: '2026-10-22T20:00:00' }),
      auction({ id: 'open-soon', status: 'OPEN', endsAt: '2026-10-21T16:00:00' }),
      auction({ id: 'ended-last', status: 'CANCELLED', endsAt: '2026-10-20T10:00:00' }),
    ];
    expect([...list].sort(compareAuctionsBySchedule).map(item => item.id)).toEqual([
      'open-soon',
      'open-late',
      'scheduled',
      'draft',
      'ended-last',
      'ended',
    ]);
  });

  it('splits a duration in days and hours', () => {
    expect(partsFromMinutes(4320)).toEqual({ days: 3, hours: 0 });
    expect(partsFromMinutes(1500)).toEqual({ days: 1, hours: 1 });
  });

  describe('lot summary', () => {
    let i18n: I18nPort;

    beforeEach(() => {
      configure();
      i18n = TestBed.inject(I18nPort);
    });

    it('says the charges and where a shield applies', () => {
      expect(
        auctionLotSummary(i18n, {
          itemType: 'SHIELD',
          configuration: {
            charges: 2,
            applicableChallenges: 'THEORETICAL_ONLY',
            usableInExams: false,
          },
        }),
      ).toBe('Cargas: 2 · Solo teóricos · No se permite en exámenes');
    });

    it('says how many AI credits the package gives and what they are for', () => {
      expect(
        auctionLotSummary(i18n, { itemType: 'AI_CREDITS', configuration: { creditsQuantity: 50 } }),
      ).toBe('50 créditos de IA para consultar a los tutores');
      expect(auctionLotSummary(i18n, { itemType: 'AI_CREDITS', configuration: {} })).toBe('');
    });

    it('does not claim exam eligibility when the shield carries no flag', () => {
      expect(
        auctionLotSummary(i18n, {
          itemType: 'SHIELD',
          configuration: { charges: 2, applicableChallenges: 'ALL', usableInExams: null },
        }),
      ).toBe('Cargas: 2 · Todos los desafíos');
    });

    it('says the multiplier and how a booster is delivered', () => {
      expect(
        auctionLotSummary(i18n, {
          itemType: 'BOOST_COINS',
          configuration: { multiplier: 1.5, boostMode: 'TTL', durationMinutes: 120 },
        }),
      ).toBe('x1,5 · Por tiempo: 120 min');
      expect(
        auctionLotSummary(i18n, {
          itemType: 'BOOST_XP',
          configuration: {
            multiplier: 2,
            boostMode: 'PER_EXAM',
            attempts: 1,
            consumptionRule: 'CONSUME_ON_PASS_ONLY',
          },
        }),
      ).toBe('x2 · Por intento: 1 · Solo si aprueba');
    });

    it('says where a booster applies and whether it works in exams', () => {
      expect(
        auctionLotSummary(i18n, {
          itemType: 'BOOST_XP',
          configuration: {
            multiplier: 1.5,
            boostMode: 'TTL',
            durationMinutes: 60,
            applicableChallenges: 'PRACTICAL_ONLY',
            usableInExams: false,
          },
        }),
      ).toBe(
        [
          'x1,5',
          'Por tiempo: 60 min',
          i18n.t('marketplace.professor.auctions.lot.applies.PRACTICAL_ONLY'),
          i18n.t('marketplace.effect.usableInExams.no'),
        ].join(' · '),
      );
    });

    it('says the lives granted for a life item', () => {
      expect(
        auctionLotSummary(i18n, {
          itemType: 'LIFE',
          configuration: { livesGranted: 1 },
        }),
      ).toBe('Te da 1 vida extra');
      expect(
        auctionLotSummary(i18n, {
          itemType: 'LIFE',
          configuration: { livesGranted: 3 },
        }),
      ).toBe('Te da 3 vidas extra');
    });

    it('says nothing for a lot without configuration', () => {
      expect(auctionLotSummary(i18n, undefined)).toBe('');
    });
  });
  describe('formatAuctionDateTime', () => {
    beforeEach(() => configure());

    it('shows a tpi-market UTC date-time in the SYS-02 zone with the SYS-03 pattern', () => {
      // Cordoba is UTC-3 all year: 12:00 UTC is 09:00 there.
      expect(formatAuctionDateTime('2026-10-28T12:00:00', format)).toBe('28/10/2026 09:00');
      expect(formatAuctionDateTime('2026-12-31T23:30:00Z', format)).toBe('31/12/2026 20:30');
      expect(formatAuctionDateTime('2026-10-28T02:00:00', format)).toBe('27/10/2026 23:00');
    });

    it('follows a positive zone and a 12h pattern', () => {
      settings.settings.update(current => ({
        ...current,
        timeZone: 'Asia/Tokyo',
        dateTimeFormat: 'yyyy-MM-dd hh:mm a',
      }));

      expect(formatAuctionDateTime('2026-10-28T12:00:00', format)).toBe(
        '2026-10-28 09:00 p.\u202fm.',
      );
    });

    it('is empty for a missing or malformed value', () => {
      expect(formatAuctionDateTime('not a date', format)).toBe('');
      expect(formatAuctionDateTime(null, format)).toBe('');
    });
  });
  describe('with Spanish copy', () => {
    let i18n: I18nPort;

    beforeEach(() => {
      configure();
      i18n = TestBed.inject(I18nPort);
    });

    it('draws the icon frozen in the lot, or the shape of its strength without one', () => {
      const stored = toAuctionCardView(
        i18n,
        format,
        auction({ lot: { itemType: 'SHIELD', iconShape: 4, iconVariant: 'amber' } }),
      );
      const legacy = toAuctionCardView(
        i18n,
        format,
        auction({ lot: { itemType: 'SHIELD', configuration: { charges: 2 } } }),
      );

      expect(stored.itemIcon).toEqual({ shape: 4, variant: 'amber' });
      expect(legacy.itemIcon).toEqual({ shape: 2, variant: 'default' });
    });

    it('says a duration in days and hours', () => {
      expect(formatAuctionDuration(i18n, 1440)).toBe('1 día');
      expect(formatAuctionDuration(i18n, 4320)).toBe('3 días');
      expect(formatAuctionDuration(i18n, 300)).toBe('5 h');
      expect(formatAuctionDuration(i18n, 1680)).toBe('1 día y 4 h');
      expect(formatAuctionDuration(i18n, null)).toBe('');
    });

    it('offers only the actions each state allows', () => {
      const actions = (status: AuctionListItem['status']): string[] => {
        const view = toAuctionCardView(i18n, format, auction({ status }));
        return (
          ['canOpenNow', 'canSchedule', 'canEdit', 'canDiscard', 'canCancel'] as const
        ).filter(action => view[action]);
      };
      // tpi-market opens a draft right away (`POST /{id}/open`), so a draft offers it.
      expect(AUCTION_OPEN_NOW_AVAILABLE).toBe(true);
      expect(actions('DRAFT')).toEqual(['canOpenNow', 'canSchedule', 'canEdit', 'canDiscard']);
      expect(actions('SCHEDULED')).toEqual(['canEdit', 'canCancel']);
      expect(actions('OPEN')).toEqual(['canCancel']);
      expect(actions('CLOSED')).toEqual([]);
      expect(actions('CANCELLED')).toEqual([]);
    });

    it('gives the card and the row the same buttons and menu for each state', () => {
      const of = (status: AuctionListItem['status'], readOnly = false): object =>
        auctionActionsFor(toAuctionCardView(i18n, format, auction({ status })), readOnly);

      // "Abrir ahora" comes first, before "Programar".
      expect(of('DRAFT')).toEqual({ buttons: ['openNow', 'schedule'], menu: ['edit', 'discard'] });
      expect(of('SCHEDULED')).toEqual({ buttons: ['detail', 'cancel'], menu: [] });
      expect(of('OPEN')).toEqual({ buttons: ['detail', 'cancel'], menu: [] });
      expect(of('CLOSED')).toEqual({ buttons: ['detail'], menu: [] });
      expect(of('CANCELLED')).toEqual({ buttons: ['detail'], menu: [] });
      // A read-only professor only opens the detail, even of a draft.
      expect(of('DRAFT', true)).toEqual({ buttons: ['detail'], menu: [] });
      // A draft that cannot open now (the flag off) keeps only "Programar".
      expect(
        auctionActionsFor({ canOpenNow: false, canSchedule: true, canCancel: false }, false),
      ).toEqual({ buttons: ['schedule'], menu: ['edit', 'discard'] });
    });

    it('names the menu entries, the discard one as destructive', () => {
      expect(auctionMenuItems(i18n, ['edit', 'discard'])).toEqual([
        { id: 'edit', label: 'Editar' },
        { id: 'discard', label: 'Descartar borrador', danger: true },
      ]);
      expect(auctionMenuItems(i18n, [])).toEqual([]);
    });

    it('hides the bids of a blind auction until it ends', () => {
      const open = toAuctionCardView(
        i18n,
        format,
        auction({ status: 'OPEN', mode: 'BLIND', bestBid: 300, endsAt: '2026-10-30T18:00:00' }),
      );
      expect(open.bidAmount).toBeNull();
      expect(open.bidText).toBe('Oculta hasta el cierre');
      // The countdown gets the instant with its zone, so it does not read the UTC digits as local.
      expect(open.endsAt).toBe('2026-10-30T18:00:00.000Z');

      const visible = toAuctionCardView(
        i18n,
        format,
        auction({ status: 'OPEN', mode: 'VISIBLE', bestBid: 300, inFinalPhase: true }),
      );
      expect(visible.bidAmount).toBe(300);
      expect(visible.bidLabel).toBe('Última oferta visible');
      expect(visible.inFinalPhase).toBe(true);

      // Once it has ended, staff get the winning bid of a blind auction too.
      const ended = toAuctionCardView(
        i18n,
        format,
        auction({ status: 'CLOSED', mode: 'BLIND', bestBid: 300, endsAt: '2026-10-30T18:00:00' }),
      );
      expect(ended.bidHidden).toBe(false);
      expect(ended.bidAmount).toBe(300);
      expect(ended.bidLabel).toBe('Oferta ganadora');
      const settling = toAuctionCardView(
        i18n,
        format,
        auction({ status: 'EVALUATING_WINNER', mode: 'BLIND', bestBid: 300 }),
      );
      expect(settling.bidAmount).toBe(300);
      const deserted = toAuctionCardView(
        i18n,
        format,
        auction({ status: 'MARKED_DESERTED', mode: 'BLIND' }),
      );
      expect(deserted.bidAmount).toBeNull();
      expect(deserted.bidText).toBe('Nadie ofertó');
      expect(open.bidHidden).toBe(true);
    });

    it('says an auction closed before its time instead of a closing date still ahead', () => {
      const plannedEnd = '2026-11-22T03:59:00';
      const before = Date.parse('2026-11-20T12:00:00Z');
      const early = toAuctionCardView(
        i18n,
        format,
        auction({ status: 'CLOSED', endsAt: plannedEnd }),
        before,
      );
      expect(early.timeText).toBe('Cerrada antes de tiempo');

      const after = Date.parse('2026-11-23T12:00:00Z');
      const onTime = toAuctionCardView(
        i18n,
        format,
        auction({ status: 'CLOSED', endsAt: plannedEnd }),
        after,
      );
      expect(onTime.timeText).toContain('Cerró el');
    });

    it('labels the winning bid of a closed auction and an auction nobody bid on', () => {
      const closed = toAuctionCardView(
        i18n,
        format,
        auction({ status: 'CLOSED', bestBid: 500, endsAt: '2026-10-15T18:00:00' }),
      );
      expect(closed.bidLabel).toBe('Oferta ganadora');
      expect(closed.bidAmount).toBe(500);
      expect(closed.timeText).toBe('Cerró el 15/10/2026 15:00');
      expect(closed.endsAt).toBeNull();

      expect(toAuctionCardView(i18n, format, auction({ status: 'MARKED_DESERTED' })).bidText).toBe(
        'Nadie ofertó',
      );
    });

    it('takes the winning amount of a closed auction from its result when the best bid is missing', () => {
      const detail = (partial: Partial<AuctionDetail>): AuctionDetail => ({
        ...auction({}),
        ...partial,
      });

      const closed = toAuctionCardView(
        i18n,
        format,
        detail({ status: 'CLOSED', result: { state: 'COMPLETE', finalAmount: 32 } }),
      );
      expect(closed.bidLabel).toBe('Oferta ganadora');
      expect(closed.bidAmount).toBe(32);

      // The best bid, when the server sends it, still wins over the result.
      const withBest = toAuctionCardView(
        i18n,
        format,
        detail({ status: 'CLOSED', bestBid: 40, result: { state: 'COMPLETE', finalAmount: 32 } }),
      );
      expect(withBest.bidAmount).toBe(40);

      // A result outside a closed auction is not a winning amount.
      const open = toAuctionCardView(
        i18n,
        format,
        detail({ status: 'OPEN', result: { state: 'OPEN', finalAmount: 32 } }),
      );
      expect(open.bidAmount).toBeNull();
      expect(open.bidText).toBe('Todavía sin ofertas');
    });

    it('does not say a closed auction has no bids when the list gives no amount', () => {
      const closed = toAuctionCardView(i18n, format, auction({ status: 'CLOSED' }));
      expect(closed.bidAmount).toBeNull();
      expect(closed.bidText).toBe('Ver el resultado en el detalle');

      // Every other state keeps its own text.
      expect(toAuctionCardView(i18n, format, auction({ status: 'OPEN' })).bidText).toBe(
        'Todavía sin ofertas',
      );
      expect(toAuctionCardView(i18n, format, auction({ status: 'MARKED_DESERTED' })).bidText).toBe(
        'Nadie ofertó',
      );
      expect(toAuctionCardView(i18n, format, auction({ status: 'CANCELLED' })).bidText).toBe(
        'Todavía sin ofertas',
      );
    });

    it('says when an auction that is not running opens, or that it has no date', () => {
      expect(
        toAuctionCardView(
          i18n,
          format,
          auction({ status: 'SCHEDULED', scheduledStartAt: '2026-10-28T09:00:00' }),
        ).timeText,
      ).toBe('Abre el 28/10/2026 06:00');
      expect(toAuctionCardView(i18n, format, auction({ status: 'DRAFT' })).timeText).toBe(
        'Sin programar',
      );
    });

    it('names the lot, then its type, then a generic name', () => {
      const named = (lot: AuctionListItem['lot']): string =>
        toAuctionCardView(i18n, format, auction({ lot })).name;
      expect(named({ templateId: 't', itemType: 'SHIELD', name: 'Escudo del final' })).toBe(
        'Escudo del final',
      );
      expect(named({ templateId: 't', itemType: 'SHIELD', name: '  ' })).toBe('Escudo');
      expect(named(undefined)).toBe('Lote sin nombre');
    });

    it('populates lot description from auction lot', () => {
      const view = toAuctionCardView(
        i18n,
        format,
        auction({
          lot: {
            templateId: 't',
            itemType: 'SHIELD',
            name: 'Escudo',
            description: 'Protege contra fallas',
          },
        }),
      );
      expect(view.description).toBe('Protege contra fallas');
    });

    it('never falls back to the internal template id for the lot name', () => {
      expect(auctionLotName(i18n, { templateId: 'tpl-123', name: '  ' })).toBe('Lote sin nombre');
      expect(auctionLotName(i18n, { templateId: 'tpl-123', itemType: 'SHIELD', name: '' })).toBe(
        'Escudo',
      );
      expect(auctionLotName(i18n, { templateId: 'tpl-123', name: 'Escudo del final' })).toBe(
        'Escudo del final',
      );
    });

    it('shows the base and the minimum raise only when they apply', () => {
      const visible = toAuctionCardView(
        i18n,
        format,
        auction({ mode: 'VISIBLE', baseAmount: 1200, minIncrement: 50 }),
      );
      expect(visible.baseAmount).toBe(1200);
      expect(visible.minIncrement).toBe(50);
      expect(visible.baseText).toBe('Base: 1.200');
      expect(visible.incrementText).toBe('+50 por puja');

      const blind = toAuctionCardView(i18n, format, auction({ mode: 'BLIND', minIncrement: 50 }));
      expect(blind.baseAmount).toBeNull();
      expect(blind.minIncrement).toBeNull();
      expect(blind.baseText).toBe('Sin base');
      expect(blind.incrementText).toBe('');
    });

    it('tells the re-bid after withdrawal rule of a blind auction only', () => {
      const rebid = toAuctionCardView(
        i18n,
        format,
        auction({ mode: 'BLIND', allowRebidAfterWithdrawal: true }),
      );
      expect(rebid.rebidText).toBe('Se puede volver a ofertar tras retirar');

      const final = toAuctionCardView(i18n, format, auction({ mode: 'BLIND' }));
      expect(final.rebidText).toBe('Retirar la oferta es definitivo');

      const visible = toAuctionCardView(
        i18n,
        format,
        auction({ mode: 'VISIBLE', allowRebidAfterWithdrawal: true }),
      );
      expect(visible.rebidText).toBe('');
    });
  });
});
