import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import {
  AuctionRanking,
  AuctionRankingEntry,
  StudentAuctionItem,
} from '../../data-access/course-auctions-student.models';
import { AuctionRankingComponent, OwnBidSummary } from './auction-ranking.component';

const NOW = Date.parse('2026-11-05T12:00:00Z');
const HOUR = 3_600_000;

const visible: StudentAuctionItem = {
  id: 'a-1',
  status: 'OPEN',
  mode: 'VISIBLE',
  startsAt: new Date(NOW - HOUR).toISOString(),
  endsAt: new Date(NOW + 24 * HOUR).toISOString(),
  bestBid: 1000,
  inFinalPhase: false,
  baseAmount: 500,
  minIncrement: 50,
};

const mine = (amount: number): OwnBidSummary => ({
  amount,
  createdAt: '2026-11-05T11:00:00Z',
});

describe('AuctionRankingComponent', () => {
  let fixture: ComponentFixture<AuctionRankingComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const show = (auction: StudentAuctionItem, myBid: OwnBidSummary | null): void => {
    fixture.componentRef.setInput('auction', auction);
    fixture.componentRef.setInput('myBid', myBid);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AuctionRankingComponent],
      // SYS-02 and SYS-03 by default: America/Argentina/Cordoba (UTC-3) and dd/MM/yyyy HH:mm.
      providers: [
        provideFakeI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
      ],
    });
    fixture = TestBed.createComponent(AuctionRankingComponent);
    fixture.componentRef.setInput('now', NOW);
  });

  it('says a blind auction is private, and that there is no own bid yet', () => {
    show({ ...visible, mode: 'BLIND', bestBid: null }, null);

    expect(host().querySelector('generic-callout')?.textContent).toContain(
      'marketplace.studentAuctions.ranking.blindText',
    );
    expect(host().querySelector('.empty')?.textContent).toContain(
      'marketplace.studentAuctions.ranking.noBid',
    );
    expect(host().querySelector('.banner')).toBeNull();
    expect(host().querySelector('.is-leader')).toBeNull();
  });

  it('lists only the own bid of a blind auction', () => {
    show({ ...visible, mode: 'BLIND', bestBid: null }, mine(300));

    expect(host().querySelectorAll('.row').length).toBe(1);
    expect(host().querySelector('.is-me')?.textContent).toContain('300');
    expect(host().querySelector('.empty')).toBeNull();
  });

  it('tells how far the outbid student is from the lead, with the leading amount and the own row', () => {
    show(visible, mine(700));

    expect(host().querySelector('.banner')?.textContent).toContain(
      'marketplace.studentAuctions.ranking.banner.OUTBID',
    );
    expect(host().querySelector('.banner .detail')?.textContent).toContain(
      'marketplace.studentAuctions.ranking.missing',
    );
    expect(host().querySelector('.is-leader')?.textContent).toContain('1');
    expect(host().querySelector('.is-me')?.textContent).toContain('700');
  });

  it('tints the banner and the leading amount shown without the ranking when they change', () => {
    show(visible, mine(700));

    fixture.componentRef.setInput('flash', new Set(['standing', 'leader']));
    fixture.detectChanges();

    expect(host().querySelector('.banner')?.getAttribute('data-flash')).toBe('true');
    expect(host().querySelector('.is-leader')?.getAttribute('data-flash')).toBe('true');
    expect(host().querySelector('.is-me')?.getAttribute('data-flash')).toBeNull();
  });

  it('shows one row, not a made-up second one, when the student leads', () => {
    show(visible, mine(1000));

    expect(host().querySelector('.banner')?.textContent).toContain(
      'marketplace.studentAuctions.ranking.banner.LEADING',
    );
    expect(host().querySelector('.is-leader')).toBeNull();
    expect(host().querySelectorAll('.row').length).toBe(1);
  });

  it('shows the leading amount and a notice for the student with no bid in a visible auction', () => {
    show(visible, null);

    expect(host().querySelector('.banner')).toBeNull();
    expect(host().querySelector('.is-leader')).toBeTruthy();
    expect(host().querySelector('.empty')).toBeTruthy();
  });

  it('hides the amounts in the final phase of a visible auction', () => {
    show({ ...visible, inFinalPhase: true }, mine(700));

    expect(host().querySelector('generic-callout')?.textContent).toContain(
      'marketplace.studentAuctions.finalRule',
    );
    expect(host().querySelector('.is-leader')).toBeNull();
  });

  describe('once the auction is closed', () => {
    const closed: StudentAuctionItem = { ...visible, status: 'CLOSED' };
    const banner = (): string => host().querySelector('.banner')?.textContent ?? '';
    const serverRanking = (position: number): AuctionRanking => ({
      mode: 'VISIBLE',
      totalBidders: 2,
      myPosition: position,
      myAmount: 700,
      myPlacedAt: '2026-11-05T11:00:00',
      missingToLead: position === 1 ? null : 350,
      entries: [],
    });
    const showClosed = (
      auction: StudentAuctionItem,
      ranking: AuctionRanking | undefined,
      result: 'WON' | 'LOST' | null,
    ): void => {
      fixture.componentRef.setInput('ranking', ranking);
      fixture.componentRef.setInput('result', result);
      show(auction, mine(700));
    };

    it('tells the result of the bid: won, with why', () => {
      showClosed(closed, undefined, 'WON');

      expect(banner()).toContain('marketplace.studentAuctions.ranking.banner.WON');
      expect(banner()).toContain('marketplace.studentAuctions.ranking.wonDetail');
    });

    it('tells the result of the bid: lost, without what was missing to lead', () => {
      showClosed(closed, undefined, 'LOST');

      expect(banner()).toContain('marketplace.studentAuctions.ranking.banner.LOST');
      expect(host().querySelector('.banner .detail')).toBeNull();
    });

    it('does not infer a win from the leading amount while the result is unknown', () => {
      fixture.componentRef.setInput('result', null);
      show(closed, mine(1000));

      expect(host().querySelector('.banner')).toBeNull();
    });

    it('does not call the first place of a cancelled auction a win', () => {
      showClosed({ ...visible, status: 'CANCELLED' }, serverRanking(1), null);

      expect(banner()).toContain('marketplace.studentAuctions.ranking.banner.finalPosition');
      expect(banner()).not.toContain('banner.WON');
    });

    it('follows the bid over the place in the ranking', () => {
      showClosed({ ...visible, status: 'CANCELLED' }, serverRanking(1), 'LOST');

      expect(banner()).toContain('marketplace.studentAuctions.ranking.banner.LOST');
    });

    it('shows the final place without what was missing to lead', () => {
      showClosed(closed, serverRanking(2), null);

      expect(banner()).toContain('marketplace.studentAuctions.ranking.banner.finalPosition');
      expect(banner()).not.toContain('marketplace.studentAuctions.ranking.missing');
    });
  });

  describe('with the ranking of the server', () => {
    const entry = (position: number, amount: number, isMe = false): AuctionRankingEntry => ({
      position,
      displayName: isMe ? 'Ana P.' : `Bidder ${position}`,
      amount,
      placedAt: '2026-11-05T11:00:00',
      isMe,
    });
    const ranking = (
      entries: AuctionRankingEntry[],
      overrides: Partial<AuctionRanking> = {},
    ): AuctionRanking => {
      const me = entries.find(candidate => candidate.isMe);
      return {
        mode: 'VISIBLE',
        totalBidders: entries.length,
        myPosition: me?.position ?? null,
        myAmount: me?.amount ?? null,
        myPlacedAt: me?.placedAt ?? null,
        missingToLead: me && me.position !== 1 ? 31 : null,
        entries,
        ...overrides,
      };
    };
    const showRanking = (value: AuctionRanking, myBid: OwnBidSummary | null = null): void => {
      fixture.componentRef.setInput('auction', visible);
      fixture.componentRef.setInput('myBid', myBid);
      fixture.componentRef.setInput('ranking', value);
      fixture.detectChanges();
    };
    const lines = (): string[] =>
      Array.from(host().querySelectorAll('ol > li')).map(
        li => li.textContent?.replace(/\s+/g, ' ').trim() ?? '',
      );

    it('tints the standing banner and the top row when the page says they just changed', () => {
      showRanking(ranking([entry(1, 150), entry(2, 120, true)]), mine(120));
      const flashed = (): Element[] => Array.from(host().querySelectorAll('[data-flash="true"]'));
      expect(flashed()).toEqual([]);

      fixture.componentRef.setInput('flash', new Set(['standing', 'top']));
      fixture.detectChanges();

      expect(flashed().map(el => el.className)).toEqual(['banner', 'row']);
      expect(host().querySelector('ol > li:first-child')?.getAttribute('data-flash')).toBe('true');
      expect(host().querySelector('ol > li.is-me')?.getAttribute('data-flash')).toBeNull();
    });

    it('lists the bidders in an ordered list with the own row highlighted', () => {
      showRanking(ranking([entry(1, 150), entry(2, 120, true)]), mine(120));

      const list = host().querySelector('ol');
      expect(list?.getAttribute('aria-label')).toBe('marketplace.studentAuctions.ranking.title');
      expect(list?.querySelectorAll('li').length).toBe(2);
      expect(list?.querySelector('li:first-child')?.textContent).toContain('Bidder 1');
      expect(list?.querySelector('li.is-me')?.textContent).toContain(
        'marketplace.studentAuctions.leaderYou',
      );
      expect(list?.querySelector('li.is-me')?.textContent).toContain(
        'marketplace.studentAuctions.ranking.yourBid',
      );
    });

    it('puts a trophy on the first place and gold, silver and bronze tones on the first three', () => {
      showRanking(ranking([entry(1, 150), entry(2, 140), entry(3, 130), entry(4, 120)]));

      const tones = Array.from(host().querySelectorAll('ol > li')).map(li =>
        li.getAttribute('data-rank'),
      );
      expect(tones).toEqual(['gold', 'silver', 'bronze', null]);
      expect(host().querySelector('ol > li:first-child generic-icon')).toBeTruthy();
      expect(host().querySelector('ol > li:nth-child(2)')?.textContent).toContain('#2');
    });

    it('lets ties share a position', () => {
      showRanking(ranking([entry(1, 150), entry(1, 150), entry(3, 120)]));

      expect(lines().map(line => /#(\d)/.exec(line)?.[1] ?? 'trophy')).toEqual([
        'trophy',
        'trophy',
        '3',
      ]);
    });

    it('says the position of the student out of all the bidders, and what is missing to lead', () => {
      showRanking(ranking([entry(1, 150), entry(2, 120, true)], { totalBidders: 11 }), mine(120));

      const banner = host().querySelector('.banner');
      expect(banner?.textContent).toContain('marketplace.studentAuctions.ranking.banner.position');
      expect(banner?.querySelector('.detail')?.textContent).toContain(
        'marketplace.studentAuctions.ranking.missing',
      );
    });

    it('says the student leads, with no missing coins, from the first place', () => {
      showRanking(ranking([entry(1, 150, true), entry(2, 120)]), mine(150));

      expect(host().querySelector('.banner')?.textContent).toContain(
        'marketplace.studentAuctions.ranking.banner.LEADING',
      );
      expect(host().querySelector('.banner')?.textContent).not.toContain(
        'marketplace.studentAuctions.ranking.missing',
      );
    });

    it('cuts a long list to the top three, a gap and the own row with the three after it', () => {
      const entries = Array.from({ length: 11 }, (_, index) =>
        entry(index + 1, 1000 - index, index === 6),
      );
      showRanking(ranking(entries), mine(994));

      expect(lines().length).toBe(8);
      expect(host().querySelector('ol > li.gap')?.getAttribute('aria-hidden')).toBe('true');
      expect(lines()[3]).toBe('…');
      expect(lines()[4]).toContain('#7');
      expect(host().querySelector('ol > li.is-me')?.textContent).toContain('#7');
      expect(lines()[7]).toContain('#10');
    });

    it('adds the own place when the server cut the rows before it', () => {
      const entries = Array.from({ length: 6 }, (_, index) => entry(index + 1, 1000 - index));
      showRanking(
        ranking(entries, {
          totalBidders: 150,
          myPosition: 120,
          myAmount: 400,
          myPlacedAt: '2026-11-05T10:00:00',
          missingToLead: 601,
        }),
        mine(400),
      );

      expect(host().querySelector('ol > li.is-me')?.textContent).toContain('#120');
      expect(host().querySelector('ol > li.gap')).toBeTruthy();
    });

    it('shows only the own row beside the private notice when the server hides the positions', () => {
      fixture.componentRef.setInput('auction', { ...visible, mode: 'BLIND', bestBid: null });
      fixture.componentRef.setInput(
        'ranking',
        ranking([{ ...entry(1, 300, true), position: null }], {
          mode: 'BLIND',
          totalBidders: null,
          myPosition: null,
          missingToLead: null,
        }),
      );
      fixture.detectChanges();

      expect(host().querySelector('generic-callout')?.textContent).toContain(
        'marketplace.studentAuctions.ranking.blindText',
      );
      expect(lines().length).toBe(1);
      expect(host().querySelector('ol > li.is-me')?.textContent).toContain('300');
      expect(host().querySelector('.banner')).toBeNull();
    });

    it('says there is no bid yet when the student is not in the list', () => {
      showRanking(ranking([entry(1, 150), entry(2, 120)]));

      expect(host().querySelector('.empty')?.textContent).toContain(
        'marketplace.studentAuctions.ranking.noBid',
      );
      expect(host().querySelector('.banner')).toBeNull();
    });
  });

  describe('bid times', () => {
    const when = (selector: string): string | undefined =>
      host().querySelector(`${selector} .when`)?.textContent?.trim();
    const oneBidder = (placedAt: string): AuctionRanking => ({
      mode: 'VISIBLE',
      totalBidders: 1,
      myPosition: 1,
      myAmount: 7,
      myPlacedAt: placedAt,
      missingToLead: null,
      entries: [{ position: 1, displayName: 'Ana P.', amount: 7, placedAt, isMe: true }],
    });
    const showRanking = (value: AuctionRanking): void => {
      fixture.componentRef.setInput('auction', visible);
      fixture.componentRef.setInput('ranking', value);
      fixture.detectChanges();
    };

    it('reads the time of a ranking row, sent as UTC without offset, in the system zone', () => {
      // 00:34 UTC of the 16th is 21:34 of the 15th in Argentina.
      showRanking(oneBidder('2026-11-16T00:34:12.62159'));

      expect(when('ol > li')).toBe('15/11/2026 21:34');
    });

    it('reads the time of the own bid, sent as UTC without offset, in the system zone', () => {
      // Without the ranking the own row comes from the own bid query.
      show(visible, { amount: 700, createdAt: '2026-11-15T17:52:19.721848' });

      expect(when('.is-me')).toBe('15/11/2026 14:52');
    });

    it('honours a time that comes with its offset', () => {
      showRanking(oneBidder('2026-11-16T00:34:12Z'));

      expect(when('ol > li')).toBe('15/11/2026 21:34');
    });
  });
});
