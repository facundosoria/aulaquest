import { errorStatus } from '../../../core/http/user-error-message';
import { creditEconomyAccess } from './credit-economy-presentation';

/**
 * Market B8 capacity pools of a cohort, as the credit screens show them (read-only).
 *
 * The rows are the front's own view model. They are filled from the teacher read of llm-service
 * (`GET /v2/credits/courses/{course}/market/pools`, credit-economy 0.9.0, tpi-llm#506), still a
 * PROPOSED contract: the adapter below checks its shape, and an answer that does not match leaves
 * the detail pending instead of showing wrong figures.
 */

/** Lifecycle of a pool in llm-service (`OPEN`, `CLOSING`, `CLOSED`); open to future values. */
export type CreditMarketPoolState = string;

/** One pool of a Market offer: exact CREDITS_V1 integers as text, each a distinct state. */
export interface CreditMarketPoolRow {
  /** `capacity_pool_id`: identifies the pool, never shown as such. */
  readonly poolId: string;
  /** Market offer id in canonical decimal; the commercial name is Market's, not known here. */
  readonly offerId: string;
  /** `DIRECT` sale or `AUCTION`; open to future values. */
  readonly kind: string;
  readonly state: CreditMarketPoolState;
  /** Credits of one package of the offer; null for a historical pool without a package. */
  readonly packageCredits: string | null;
  /** Whole packages that can be sold now. */
  readonly packagesAvailable: string;
  /** Free and actively backed: can back a purchase now (0 when not OPEN). */
  readonly available: string;
  /** Held for purchases in progress: not sold yet, not available either. */
  readonly reserved: string;
  /** Committed on a frozen or reviewed backing: neither sellable nor delivered. */
  readonly restricted: string;
  /** Delivered by completed purchases: history, already out of the pool, not another balance. */
  readonly delivered: string;
  /** Capacity the pool still commits (free + reserved + restricted); delivered is out of it. */
  readonly allocated: string;
  /** Configuration version a replenishment must send as `expected_version`. */
  readonly version: number;
  /** Whether llm-service says the pool admits a replenishment (DIRECT, OPEN and with a package). */
  readonly replenishable: boolean;
}

/**
 * What the screen has for the per-pool detail.
 *
 * - `pending`: no teacher read of the pools here (not deployed, Market flag or V2 off, a cohort
 *   without economy, or an answer whose shape is not the expected one): the cohort totals still
 *   show and the detail is said to be pending.
 * - `loading`: the first page is on its way.
 * - `forbidden` / `unauthenticated`: said in place, without a retry that would not help.
 * - `failed`: may pass, so it offers a retry.
 * - `ready`: one page of the pools of this cohort, possibly none.
 */
export type CreditMarketPoolDetail =
  | { readonly kind: 'pending' }
  | { readonly kind: 'loading' }
  | { readonly kind: 'forbidden' }
  | { readonly kind: 'unauthenticated' }
  | { readonly kind: 'failed' }
  | {
      readonly kind: 'ready';
      readonly pools: readonly CreditMarketPoolRow[];
      /** Pools of the cohort in all pages. */
      readonly total: number;
      readonly offset: number;
      readonly limit: number;
    };

/** One pool as llm-service answers it, after the global camelCase interceptor. */
export interface MarketPoolWire {
  capacityPoolId: string;
  offerId: string;
  kind: string;
  state: string;
  version: number;
  creditsPolicy: string;
  packageCredits: number | null;
  allocatedCredits: number;
  availableCredits: number;
  reservedCredits: number;
  restrictedCredits: number;
  deliveredCredits: number;
  packagesAvailable: number;
  replenishable: boolean;
}

/** One page of the pools of a cohort (`MarketPoolPage`). */
export interface MarketPoolPageWire {
  items: MarketPoolWire[];
  total: number;
  limit: number;
  offset: number;
}

/**
 * The pool `POST /market/pools` answers when it reserves the quota of a Market offer (`MarketPool`).
 * Repeating the call with the same key and terms answers the same pool.
 */
export interface ProvisionedMarketPool {
  readonly capacityPoolId: string;
  /** Market offer id in canonical decimal. */
  readonly offerId: string;
  readonly state: string;
  readonly packageCredits: number;
  /** Estimate of the whole packages that can be reserved now. */
  readonly packagesAvailable: number;
}

/**
 * The answer of `POST /market/pools/{pool}/replenishments` (`MarketPoolReplenished`): the same pool
 * with `addedPackages × packageCredits` more credits and a version one higher. A replay with the
 * same key and body answers the same replenishment.
 */
export interface MarketPoolReplenished {
  readonly replenishmentId: string;
  readonly capacityPoolId: string;
  readonly offerId: string;
  readonly addedPackages: number;
  readonly addedCredits: number;
  readonly packageCredits: number;
  readonly resultingVersion: number;
  readonly pool: MarketPoolWire;
}

/** Most pools one read of `GET /market/pools` returns (the contract maximum). */
export const MARKET_POOLS_MAX_LIMIT = 200;

/** Pools per page the credit screen asks for; the service caps a page at 200. */
export const MARKET_POOLS_PAGE_SIZE = 10;

const KNOWN_POOL_STATES: readonly string[] = ['OPEN', 'CLOSING', 'CLOSED'];
const KNOWN_POOL_KINDS: readonly string[] = ['DIRECT', 'AUCTION'];

/** Translation key of a pool state; an unknown one gets a safe generic label. */
export function creditMarketPoolStateKey(state: CreditMarketPoolState): string {
  return `aiCredits.economy.marketPools.state.${KNOWN_POOL_STATES.includes(state) ? state : 'unknown'}`;
}

/** Translation key of a pool kind; an unknown one gets a safe generic label. */
export function creditMarketPoolKindKey(kind: string): string {
  return `aiCredits.economy.marketPools.kind.${KNOWN_POOL_KINDS.includes(kind) ? kind : 'unknown'}`;
}

/**
 * The identifiable reference of the offer of a pool while its commercial name is not integrated:
 * the Market offer id as llm-service sent it, never an invented name.
 *
 * @param offerId offer id in canonical decimal.
 * @returns the id itself, trimmed; an empty one reads as unknown upstream.
 */
export function marketOfferReference(offerId: string): string {
  return offerId.trim();
}

/** A whole number of credits or packages the service may send: safe and never negative. */
function isCount(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0;
}

function isPoolWire(value: unknown): value is MarketPoolWire {
  if (typeof value !== 'object' || value === null) return false;
  const pool = value as Record<string, unknown>;
  return (
    typeof pool['capacityPoolId'] === 'string' &&
    typeof pool['offerId'] === 'string' &&
    typeof pool['kind'] === 'string' &&
    typeof pool['state'] === 'string' &&
    isCount(pool['version']) &&
    (pool['packageCredits'] === null || isCount(pool['packageCredits'])) &&
    [
      'allocatedCredits',
      'availableCredits',
      'reservedCredits',
      'restrictedCredits',
      'deliveredCredits',
      'packagesAvailable',
    ].every(key => isCount(pool[key])) &&
    typeof pool['replenishable'] === 'boolean'
  );
}

/**
 * Whether an answer is a page of pools with the shape the screen reads. Anything else (an older
 * or changed contract) is not shown: the detail stays pending.
 *
 * @param value the parsed body.
 * @returns whether it can be read as a page.
 */
export function isMarketPoolPage(value: unknown): value is MarketPoolPageWire {
  if (typeof value !== 'object' || value === null) return false;
  const page = value as Record<string, unknown>;
  return (
    Array.isArray(page['items']) &&
    page['items'].every(isPoolWire) &&
    isCount(page['total']) &&
    isCount(page['limit']) &&
    isCount(page['offset'])
  );
}

/** A pool of the service as a row: every figure as sent, only turned into text. */
export function toCreditMarketPoolRow(pool: MarketPoolWire): CreditMarketPoolRow {
  return {
    poolId: pool.capacityPoolId,
    offerId: pool.offerId,
    kind: pool.kind,
    state: pool.state,
    packageCredits: pool.packageCredits === null ? null : String(pool.packageCredits),
    packagesAvailable: String(pool.packagesAvailable),
    available: String(pool.availableCredits),
    reserved: String(pool.reservedCredits),
    restricted: String(pool.restrictedCredits),
    delivered: String(pool.deliveredCredits),
    allocated: String(pool.allocatedCredits),
    version: pool.version,
    replenishable: pool.replenishable,
  };
}

/**
 * The detail the screen shows from the state of the pools read.
 *
 * A 404 (`ROUTE_NOT_FOUND`: Market flag or V2 off; `credit_resource_not_found`: a cohort without
 * economy), a 405 (a deployed llm-service that only knows the provisioning POST) or a 501 leave
 * the detail pending. An unexpected response shape is a failure that can be retried.
 *
 * @param read value, error and loading of the read; undefined when nothing is read.
 * @returns the detail to show.
 */
export function creditMarketPoolDetailOf(
  read: { value: unknown; error: unknown; loading: boolean } | undefined,
): CreditMarketPoolDetail {
  if (!read) return { kind: 'pending' };
  if (read.error) {
    if (errorStatus(read.error) === 405) return { kind: 'pending' };
    switch (creditEconomyAccess(read.error)) {
      case 'forbidden':
        return { kind: 'forbidden' };
      case 'unauthenticated':
        return { kind: 'unauthenticated' };
      case 'failed':
        return { kind: 'failed' };
      default:
        return { kind: 'pending' };
    }
  }
  if (read.value === undefined) return read.loading ? { kind: 'loading' } : { kind: 'pending' };
  if (!isMarketPoolPage(read.value)) return { kind: 'failed' };
  return {
    kind: 'ready',
    pools: read.value.items.map(toCreditMarketPoolRow),
    total: read.value.total,
    offset: read.value.offset,
    limit: read.value.limit,
  };
}
