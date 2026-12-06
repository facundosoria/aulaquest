import { describe, expect, it } from 'vitest';
import {
  AUCTION_DETAIL_POLL_MS,
  AUCTION_OVERDUE_FAST_POLL_WINDOW_MS,
  AUCTION_SETTLING_POLL_MS,
  auctionDetailPollInterval,
  auctionIsSettled,
  auctionIsSettling,
} from './auction-live-refresh';
import { AuctionStatus } from './auction-manage.models';

describe('auction-live-refresh', () => {
  describe('auctionIsSettled', () => {
    it.each<AuctionStatus>(['CANCELLED', 'MARKED_DESERTED', 'CLOSED', 'FAILED_SETTLEMENT'])(
      'is true for terminal status %s',
      status => {
        expect(auctionIsSettled(status)).toBe(true);
      },
    );

    it.each<AuctionStatus>([
      'DRAFT',
      'SCHEDULED',
      'OPEN',
      'EVALUATING_WINNER',
      'CREDITING_ITEM',
      'CONFIRMING_LEDGER',
      'RELEASING_LOSERS',
    ])('is false for non-terminal status %s', status => {
      expect(auctionIsSettled(status)).toBe(false);
    });

    it('is false for nullish values', () => {
      expect(auctionIsSettled(null)).toBe(false);
      expect(auctionIsSettled(undefined)).toBe(false);
    });
  });

  describe('auctionIsSettling', () => {
    it.each<string>([
      'EVALUATING_WINNER',
      'CREDITING_ITEM',
      'CONFIRMING_LEDGER',
      'RELEASING_LOSERS',
    ])('is true for settling status %s', status => {
      expect(auctionIsSettling(status)).toBe(true);
    });

    it.each<string>([
      'CLOSING',
      'DRAFT',
      'SCHEDULED',
      'OPEN',
      'CLOSED',
      'CANCELLED',
      'MARKED_DESERTED',
      'FAILED_SETTLEMENT',
    ])('is false for non-settling status %s', status => {
      expect(auctionIsSettling(status)).toBe(false);
    });

    it('is false for nullish values', () => {
      expect(auctionIsSettling(null)).toBe(false);
      expect(auctionIsSettling(undefined)).toBe(false);
    });
  });

  describe('auctionDetailPollInterval', () => {
    it.each<string>([
      'EVALUATING_WINNER',
      'CREDITING_ITEM',
      'CONFIRMING_LEDGER',
      'RELEASING_LOSERS',
    ])('uses 1500 ms while in settlement status %s', status => {
      expect(auctionDetailPollInterval(status)).toBe(AUCTION_SETTLING_POLL_MS);
      expect(auctionDetailPollInterval(status)).toBe(1_500);
    });

    it('uses 1500 ms for an OPEN auction whose end time has passed', () => {
      const endsAt = '2026-11-18T10:00:00Z';
      const pastEnd = Date.parse('2026-11-18T10:00:01Z');
      const exactEnd = Date.parse('2026-11-18T10:00:00Z');

      expect(auctionDetailPollInterval('OPEN', endsAt, pastEnd)).toBe(AUCTION_SETTLING_POLL_MS);
      expect(auctionDetailPollInterval('OPEN', endsAt, exactEnd)).toBe(AUCTION_SETTLING_POLL_MS);
    });

    it('falls back to 5000 ms once an OPEN auction has been overdue for the grace window', () => {
      const endsAt = '2026-11-18T10:00:00Z';
      const justInside = Date.parse(endsAt) + AUCTION_OVERDUE_FAST_POLL_WINDOW_MS - 1;
      const outside = Date.parse(endsAt) + AUCTION_OVERDUE_FAST_POLL_WINDOW_MS;

      expect(auctionDetailPollInterval('OPEN', endsAt, justInside)).toBe(AUCTION_SETTLING_POLL_MS);
      expect(auctionDetailPollInterval('OPEN', endsAt, outside)).toBe(AUCTION_DETAIL_POLL_MS);
    });

    it('keeps 5000 ms for an OPEN auction whose end time is in the future', () => {
      const endsAt = '2026-11-18T10:00:00Z';
      const beforeEnd = Date.parse('2026-11-18T09:59:59Z');

      expect(auctionDetailPollInterval('OPEN', endsAt, beforeEnd)).toBe(AUCTION_DETAIL_POLL_MS);
    });

    it('keeps 5000 ms for an OPEN auction without an end time or clock', () => {
      expect(auctionDetailPollInterval('OPEN')).toBe(AUCTION_DETAIL_POLL_MS);
      expect(auctionDetailPollInterval('OPEN', null, Date.now())).toBe(AUCTION_DETAIL_POLL_MS);
    });

    it.each<string>([
      'CLOSING',
      'SCHEDULED',
      'DRAFT',
      'CLOSED',
      'CANCELLED',
      'MARKED_DESERTED',
      'FAILED_SETTLEMENT',
    ])('keeps 5000 ms for non-settling status %s even if end time is in the past', status => {
      const endsAt = '2026-11-18T10:00:00Z';
      const pastEnd = Date.parse('2026-11-18T10:00:01Z');

      expect(auctionDetailPollInterval(status, endsAt, pastEnd)).toBe(AUCTION_DETAIL_POLL_MS);
      expect(auctionDetailPollInterval(status)).toBe(AUCTION_DETAIL_POLL_MS);
    });

    it('defaults to 5000 ms for nullish values', () => {
      expect(auctionDetailPollInterval(null)).toBe(AUCTION_DETAIL_POLL_MS);
      expect(auctionDetailPollInterval(undefined)).toBe(AUCTION_DETAIL_POLL_MS);
    });
  });
});
