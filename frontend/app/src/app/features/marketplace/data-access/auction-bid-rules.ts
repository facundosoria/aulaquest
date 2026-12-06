import { parseMarketDateTime } from './offer-publication';
import { StudentAuctionItem, StudentBidState } from './course-auctions-student.models';

/** What the student can see of the offers: all, none (blind), or none in the final blind phase. */
export type AuctionView = 'VISIBLE' | 'FINAL' | 'BLIND';

/** Whether a visible auction is inside its final blind phase at `now` (epoch ms). */
export function isFinalPhase(auction: StudentAuctionItem, now: number): boolean {
  if (auction.mode !== 'VISIBLE') return false;
  // Closing (even early, by the professor) ends the blind stretch: the standings show again.
  if (auction.status !== 'OPEN') return false;
  if (auction.inFinalPhase) return true;
  const finalMinutes = auction.finalPhaseMinutes ?? 0;
  if (finalMinutes <= 0 || !auction.endsAt) return false;
  // tpi-market sends zoneless UTC: `new Date` would read it in the browser's zone.
  const endsAt = parseMarketDateTime(auction.endsAt)?.getTime();
  if (endsAt === undefined) return false;
  const diffMs = endsAt - now;
  return diffMs > 0 && diffMs <= finalMinutes * 60_000;
}

export function auctionView(auction: StudentAuctionItem, now: number): AuctionView {
  if (auction.mode === 'BLIND') return 'BLIND';
  return isFinalPhase(auction, now) ? 'FINAL' : 'VISIBLE';
}

/** Where the student's own bid stands; only a visible auction outside its final phase tells. */
export function myBidState(
  auction: StudentAuctionItem,
  ownBid: number | undefined,
  now: number,
): StudentBidState {
  if (!ownBid) return 'NONE';
  if (auction.mode === 'BLIND' || isFinalPhase(auction, now)) return 'SENT';
  if (auction.bestBid != null && ownBid >= auction.bestBid) return 'LEADING';
  return 'OUTBID';
}

/** Smallest total the student may bid: the base offer, or the leader plus the increment. */
export function minBid(auction: StudentAuctionItem, ownBid: number | undefined): number {
  const aboveOwn = (ownBid ?? 0) + 1;
  const base = auction.baseAmount ?? 1;
  if (auction.mode === 'VISIBLE' && auction.bestBid != null) {
    return Math.max(aboveOwn, auction.bestBid + (auction.minIncrement ?? 1));
  }
  return Math.max(aboveOwn, base);
}

/**
 * The highest total the balance covers, or `null` while the balance is unknown (a 0 it does not
 * know would read as "not enough"; the server still refuses a bid the balance cannot hold).
 */
export function maxBid(balance: number | null, ownBid: number | undefined): number | null {
  return balance === null ? null : balance + (ownBid ?? 0);
}

/** A visible auction moves by its configured increment; a blind one has none, so by one coin. */
export function bidStep(auction: StudentAuctionItem): number {
  return auction.mode === 'VISIBLE' ? Math.max(1, auction.minIncrement ?? 1) : 1;
}
