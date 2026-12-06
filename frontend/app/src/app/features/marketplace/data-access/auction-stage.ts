import { parseMarketDateTime } from './offer-publication';

/** How far along an auction is: from its start (green) to the last stretch before it closes. */
export type AuctionStage = 'green' | 'yellow' | 'red' | 'bordo' | 'closed';

/** What the stage reads of an auction, a goal or anything else with a closing time. */
export interface StageClock {
  readonly status?: string | null;
  readonly startsAt?: string | null;
  readonly endsAt?: string | null;
}

/** Tone and look of the badge that names each stage. */
export const STAGE_BADGES: Readonly<
  Record<
    AuctionStage,
    {
      readonly tone: 'success' | 'gold' | 'danger' | 'neutral';
      readonly appearance: 'solid' | 'soft';
    }
  >
> = {
  green: { tone: 'success', appearance: 'solid' },
  yellow: { tone: 'gold', appearance: 'solid' },
  red: { tone: 'danger', appearance: 'soft' },
  bordo: { tone: 'danger', appearance: 'solid' },
  closed: { tone: 'neutral', appearance: 'soft' },
};

export interface AuctionStageInfo {
  readonly stage: AuctionStage;
  /** Share of the auction time already elapsed, 0-100 (100 once closed). */
  readonly pct: number;
}

/** Elapsed-time fraction below which each open stage applies; past the last one is `bordo`. */
const STAGE_LIMITS: readonly { readonly stage: AuctionStage; readonly upTo: number }[] = [
  { stage: 'green', upTo: 0.5 },
  { stage: 'yellow', upTo: 0.75 },
  { stage: 'red', upTo: 0.9 },
];

/** Length assumed for an auction without a start date. */
const FALLBACK_DURATION_MS = 7 * 24 * 3_600_000;

/**
 * Stage of an auction at `now` (epoch ms), by the share of its time already elapsed. An auction that
 * is not OPEN, has no end, or whose end has passed is `closed`.
 */
export function auctionStage(auction: StageClock, now: number): AuctionStageInfo {
  // tpi-market sends zoneless UTC: `Date.parse` would read it in the browser's zone.
  const end = parseMarketDateTime(auction.endsAt)?.getTime() ?? NaN;
  if ((auction.status && auction.status !== 'OPEN') || !Number.isFinite(end) || end <= now) {
    return { stage: 'closed', pct: 100 };
  }
  const parsedStart = parseMarketDateTime(auction.startsAt)?.getTime() ?? NaN;
  const start = Number.isFinite(parsedStart) ? parsedStart : end - FALLBACK_DURATION_MS;
  const span = end - start;
  const elapsed = span > 0 ? Math.min(1, Math.max(0, (now - start) / span)) : 1;
  const limit = STAGE_LIMITS.find(l => elapsed < l.upTo);
  return { stage: limit?.stage ?? 'bordo', pct: Math.round(elapsed * 100) };
}
