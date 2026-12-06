import { DEFAULT_POLL_MS } from '../../../core/utils/poll-every';
import { AuctionStatus } from './auction-manage.models';
import { parseMarketDateTime } from './offer-publication';

/**
 * How often an auction detail (student or staff) reads the auction, its ranking and its bids
 * again, so a bid of someone else or a close by the professor shows up without reloading the page.
 */
export const AUCTION_DETAIL_POLL_MS = DEFAULT_POLL_MS;

/**
 * How often an auction detail reads data while the auction is closing or settling,
 * so the winner evaluation and prize crediting show up promptly.
 */
export const AUCTION_SETTLING_POLL_MS = 1_500;

/**
 * How long after `endsAt` an `OPEN` auction keeps the fast poll. The browser clock can run ahead
 * of the server or the backend can be slow to close, so the fast poll must not last forever.
 */
export const AUCTION_OVERDUE_FAST_POLL_WINDOW_MS = 60_000;

/**
 * How often an auction list reads the course auctions again. Slower than a detail: the staff list
 * reads its status and mode totals on every tick too, and a list only needs to notice auctions that
 * open, close or change their best bid.
 */
export const AUCTION_LIST_POLL_MS = 15_000;

/**
 * States an auction never leaves on its own: cancelled, deserted, closed and settled, or parked in
 * a failed settlement for an administrator. A detail in one of them stops reading it again. The
 * settlement steps (`EVALUATING_WINNER` to `RELEASING_LOSERS`) still move, so they keep polling.
 */
const SETTLED_AUCTION_STATUSES: ReadonlySet<AuctionStatus> = new Set<AuctionStatus>([
  'CANCELLED',
  'MARKED_DESERTED',
  'CLOSED',
  'FAILED_SETTLEMENT',
]);

/**
 * Settlement steps during which the backend is finalizing the auction.
 * While in one of these statuses, the detail refreshes every {@link AUCTION_SETTLING_POLL_MS}.
 */
const SETTLING_AUCTION_STATUSES: ReadonlySet<string> = new Set<AuctionStatus>([
  'EVALUATING_WINNER',
  'CREDITING_ITEM',
  'CONFIRMING_LEDGER',
  'RELEASING_LOSERS',
]);

/** Whether the auction is in a state that no longer changes by itself. */
export function auctionIsSettled(status: AuctionStatus | null | undefined): boolean {
  return !!status && SETTLED_AUCTION_STATUSES.has(status);
}

/** Whether the auction is currently in a closing or settlement status. */
export function auctionIsSettling(status: string | null | undefined): boolean {
  return !!status && SETTLING_AUCTION_STATUSES.has(status);
}

/**
 * Interval at which an auction detail should poll:
 * {@link AUCTION_SETTLING_POLL_MS} while settling or when an OPEN auction has passed its end time
 * (for {@link AUCTION_OVERDUE_FAST_POLL_WINDOW_MS} at most); {@link AUCTION_DETAIL_POLL_MS} otherwise.
 */
export function auctionDetailPollInterval(
  status: string | null | undefined,
  endsAt?: string | null,
  now?: number,
): number {
  if (auctionIsSettling(status)) {
    return AUCTION_SETTLING_POLL_MS;
  }
  if (status === 'OPEN' && endsAt && now !== undefined) {
    const end = parseMarketDateTime(endsAt)?.getTime() ?? Number.NaN;
    if (Number.isFinite(end) && end <= now && now < end + AUCTION_OVERDUE_FAST_POLL_WINDOW_MS) {
      return AUCTION_SETTLING_POLL_MS;
    }
  }
  return AUCTION_DETAIL_POLL_MS;
}
