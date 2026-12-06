import { describe, expect, it } from 'vitest';

import {
  auctionView,
  bidStep,
  isFinalPhase,
  maxBid,
  minBid,
  myBidState,
} from './auction-bid-rules';
import { StudentAuctionItem } from './course-auctions-student.models';

const NOW = Date.parse('2026-11-05T12:00:00Z');
const MINUTE = 60_000;

const visible: StudentAuctionItem = {
  id: 'a',
  status: 'OPEN',
  mode: 'VISIBLE',
  endsAt: new Date(NOW + 60 * MINUTE).toISOString(),
  bestBid: 1000,
  baseAmount: 500,
  minIncrement: 50,
  finalPhaseMinutes: 15,
};
const blind: StudentAuctionItem = { ...visible, mode: 'BLIND', bestBid: null, minIncrement: null };

describe('auction bid rules', () => {
  it('enters the final phase by the flag or by the minutes left, in visible auctions only', () => {
    expect(isFinalPhase(visible, NOW)).toBe(false);
    expect(isFinalPhase({ ...visible, inFinalPhase: true }, NOW)).toBe(true);
    expect(isFinalPhase(visible, NOW + 50 * MINUTE)).toBe(true);
    expect(isFinalPhase({ ...visible, endsAt: new Date(NOW - MINUTE).toISOString() }, NOW)).toBe(
      false,
    );
    expect(isFinalPhase({ ...blind, inFinalPhase: true }, NOW)).toBe(false);
  });

  it('leaves the final phase once the auction closes, even before its planned end', () => {
    const closed = { ...visible, status: 'CLOSED' as const };

    expect(isFinalPhase({ ...closed, inFinalPhase: true }, NOW)).toBe(false);
    expect(isFinalPhase(closed, NOW + 50 * MINUTE)).toBe(false);
    expect(auctionView({ ...closed, inFinalPhase: true }, NOW)).toBe('VISIBLE');
  });

  it('hides the offers of a blind auction and of the final phase', () => {
    expect(auctionView(visible, NOW)).toBe('VISIBLE');
    expect(auctionView(blind, NOW)).toBe('BLIND');
    expect(auctionView({ ...visible, inFinalPhase: true }, NOW)).toBe('FINAL');
  });

  it('tells the own bid state only where the offers are visible', () => {
    expect(myBidState(visible, undefined, NOW)).toBe('NONE');
    expect(myBidState(visible, 1000, NOW)).toBe('LEADING');
    expect(myBidState(visible, 700, NOW)).toBe('OUTBID');
    expect(myBidState(blind, 700, NOW)).toBe('SENT');
  });

  it('asks the leader plus the increment, or the base offer, and always over the own bid', () => {
    expect(minBid(visible, undefined)).toBe(1050);
    expect(minBid({ ...visible, bestBid: null }, undefined)).toBe(500);
    expect(minBid(blind, undefined)).toBe(500);
    expect(minBid(blind, 800)).toBe(801);
  });

  it('adds the own held bid to what the balance covers, and knows nothing without a balance', () => {
    expect(maxBid(200, 45)).toBe(245);
    expect(maxBid(200, undefined)).toBe(200);
    expect(maxBid(null, 45)).toBeNull();
  });

  it('moves by the increment in a visible auction and by one coin in a blind one', () => {
    expect(bidStep(visible)).toBe(50);
    expect(bidStep(blind)).toBe(1);
  });
});

describe('auction deadlines without an offset', () => {
  // tpi-market sends `ends_at` as UTC without offset. 22:27Z is 19:27 in Argentina.
  const now = Date.parse('2026-11-06T22:27:00Z');
  const zoneless: StudentAuctionItem = {
    ...visible,
    endsAt: '2026-11-07T02:42:26.764754',
    finalPhaseMinutes: 15,
  };

  it('reads the deadline as UTC to find the final phase', () => {
    // 10 minutes before 02:42Z. Read as local time (UTC-3) it would still be 3 h away.
    expect(isFinalPhase(zoneless, Date.parse('2026-11-07T02:32:26Z'))).toBe(true);
    expect(isFinalPhase(zoneless, now)).toBe(false);
  });

  it('is not in the final phase once the UTC deadline has passed', () => {
    expect(isFinalPhase(zoneless, Date.parse('2026-11-07T02:43:00Z'))).toBe(false);
  });

  it('gives the same answer with an explicit offset', () => {
    const withZ = { ...zoneless, endsAt: '2026-11-07T02:42:26Z' };
    expect(isFinalPhase(withZ, Date.parse('2026-11-07T02:32:26Z'))).toBe(true);
    expect(isFinalPhase(withZ, now)).toBe(false);
  });
});
