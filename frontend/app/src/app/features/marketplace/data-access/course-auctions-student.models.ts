import { AuctionLot, AuctionMode, AuctionStatus } from './auction-manage.models';

/**
 * States of a student's auction bid (DEC-038).
 */
export type AuctionBidStatus =
  'HOLD_REQUESTED' | 'ACTIVE' | 'OUTBID' | 'WITHDRAWN' | 'WINNING' | 'RELEASED' | 'REJECTED';

/**
 * Status of an idempotent auction bid attempt.
 */
export type AuctionBidAttemptStatus = 'PENDING' | 'CONFIRMED' | 'REJECTED';

/**
 * Response of one student's own bid query (`GET .../bids/mine`).
 */
export interface AuctionOwnBidResponse {
  readonly bidId: number;
  readonly auctionId: string;
  readonly status: AuctionBidStatus;
  readonly amount: number;
  readonly holdId?: string | null;
  readonly holdExpiresAt?: string | null;
  readonly createdAt: string;
  readonly withdrawnAt?: string | null;
}

/**
 * Student's view of an open auction item from `GET /api/market/courses/{courseId}/auctions`.
 */
export interface StudentAuctionItem {
  readonly id: string;
  readonly courseId?: string;
  readonly createdBy?: string;
  readonly status: AuctionStatus;
  readonly mode: AuctionMode;
  readonly lot?: AuctionLot | null;
  readonly startsAt?: string | null;
  readonly endsAt?: string | null;
  readonly finalPhaseMinutes?: number | null;
  readonly minIncrement?: number | null;
  readonly baseAmount?: number | null;
  /** Best confirmed bid. `null` with no bids; `undefined` when the phase/mode hides it. */
  readonly bestBid?: number | null;
  /** True when a visible auction is inside its final blind phase; null for blind. */
  readonly inFinalPhase?: boolean | null;
  readonly durationMinutes?: number | null;
  /** Blind auctions only: a student who withdrew can bid again once the coins are released. */
  readonly allowRebidAfterWithdrawal?: boolean;
}

/**
 * `GET .../auctions/{auctionId}/detail` for an enrolled student, closed auctions included: the list
 * item plus the closing `result` (reserved by tpi-market, always null for now).
 */
export interface StudentAuctionDetail extends StudentAuctionItem {
  readonly result?: Readonly<Record<string, unknown>> | null;
}

/** One row of the ranking of an auction. */
export interface AuctionRankingEntry {
  /** Place of the row; ties share it (1, 1, 3). `null` in the private view of the caller's own row. */
  readonly position: number | null;
  readonly displayName?: string | null;
  readonly amount: number;
  readonly placedAt: string;
  readonly isMe: boolean;
}

/**
 * `GET .../auctions/{auctionId}/ranking`: what a student may know of the bids. A visible auction
 * outside its final phase lists up to 100 rows (`totalBidders` counts all). A blind one, or a visible
 * one in its final blind phase, only has the caller's own row, and `totalBidders`, `myPosition` and
 * `missingToLead` are `null`.
 */
export interface AuctionRanking {
  readonly mode: AuctionMode;
  readonly totalBidders: number | null;
  readonly myPosition: number | null;
  readonly myAmount: number | null;
  readonly myPlacedAt: string | null;
  /** Coins the caller still needs to take the lead; `null` when leading or not bidding. */
  readonly missingToLead: number | null;
  readonly entries: readonly AuctionRankingEntry[];
}

/**
 * Body of `POST /api/market/courses/{courseId}/auctions/{auctionId}/bids`.
 */
export interface AuctionBidRequest {
  readonly amount: number;
  readonly idempotencyKey: string;
}

/**
 * 202 Accepted response of an auction bid attempt.
 */
export interface AuctionBidResponse {
  readonly attemptId: number;
  readonly auctionId: string;
  readonly status: AuctionBidAttemptStatus;
  readonly requestedTotalAmount: number;
  readonly sealedPhase: boolean;
  readonly createdAt: string;
}

/**
 * 200 response of a voluntary bid withdrawal in a blind auction.
 */
export interface AuctionBidWithdrawalResponse {
  readonly bidId: number;
  readonly auctionId: string;
  readonly status: AuctionBidStatus;
  readonly amount: number;
  readonly refundPending: boolean;
  readonly withdrawnAt: string;
}

/**
 * UI State of the student's own bid relative to the auction.
 */
export type StudentBidState = 'NONE' | 'LEADING' | 'OUTBID' | 'SENT';
