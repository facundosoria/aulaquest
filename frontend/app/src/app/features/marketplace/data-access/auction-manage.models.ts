import {
  ApplicableChallenges,
  BoostMode,
  ConsumptionRule,
  ItemType,
} from './catalog-manage.models';
import { PageMetadata } from './course-goals-manage.models';
import type { StoredItemIcon } from './item-icon';

/*
 * Professor side of the tpi-market auctions (`/api/market/courses/{courseId}/auctions`), as in
 * `docs/api_doc/swagger.json` of tpi-market. The wire is snake_case; the global case-converter
 * interceptor turns it into the camelCase below (`best_bid` → `bestBid`), so every name here is
 * the swagger name in camelCase. tpi-market answers these endpoints without the
 * `ApiResponse`/`PaginatedResponse` envelopes: a list is a bare array and a page is its own
 * `PageResponseDto` (`content` + `page`), mirrored as they are.
 */

/** `AuctionResponseDto.status`: the whole lifecycle, settlement steps included. */
export type AuctionStatus =
  | 'DRAFT'
  | 'SCHEDULED'
  | 'OPEN'
  | 'CANCELLED'
  | 'MARKED_DESERTED'
  | 'EVALUATING_WINNER'
  | 'CREDITING_ITEM'
  | 'CONFIRMING_LEDGER'
  | 'RELEASING_LOSERS'
  | 'CLOSED'
  | 'FAILED_SETTLEMENT';

/** `mode`: everyone sees the best bid (with a final blind phase), or nobody does until the end. */
export type AuctionMode = 'VISIBLE' | 'BLIND';

/** `GET /auctions/manage?sort=`: next to open or close first (default), last edited, newest first. */
export type AuctionDraftSort = 'schedule' | 'updated_desc' | 'created_desc';

/** Swagger `Configuration`: the mechanics of the lot, by item type. */
export interface AuctionLotConfiguration {
  readonly charges?: number | null;
  readonly multiplier?: number | null;
  readonly attempts?: number | null;
  readonly applicableChallenges?: ApplicableChallenges | null;
  readonly usableInExams?: boolean | null;
  readonly boostMode?: BoostMode | null;
  readonly durationMinutes?: number | null;
  readonly consumptionRule?: ConsumptionRule | null;
  readonly livesGranted?: number | null;
  /** AI credits in the package of an `AI_CREDITS` lot. */
  readonly creditsQuantity?: number | null;
}

/** Swagger `Lot`: the unit lot auctioned, frozen from a base template. */
export interface AuctionLot extends StoredItemIcon {
  readonly templateId?: string;
  readonly itemType?: ItemType;
  readonly name?: string | null;
  readonly description?: string | null;
  readonly configuration?: AuctionLotConfiguration | null;
}

/** Swagger `AuctionResponseDto`: an auction in any state, as staff reads and edits it. */
export interface AuctionResponse {
  readonly id: string;
  readonly status: AuctionStatus;
  readonly mode: AuctionMode;
  readonly lot?: AuctionLot | null;
  /** Optimistic lock: edit, schedule and cancel must send the version last read. */
  readonly version?: number;
  readonly courseId?: string;
  readonly createdBy?: string;
  /** ISO-8601 local date-time; null until the auction opens. */
  readonly startsAt?: string | null;
  readonly endsAt?: string | null;
  readonly finalPhaseMinutes?: number | null;
  readonly minIncrement?: number | null;
  readonly baseAmount?: number | null;
  readonly sourceCatalogOfferId?: number | null;
  readonly snapshotFrozen?: boolean;
  readonly durationMinutes?: number | null;
  readonly scheduledStartAt?: string | null;
  /** Blind auctions only: a student who withdrew can bid again once the coins are released. */
  readonly allowRebidAfterWithdrawal?: boolean;
}

/** Swagger `AuctionListItemDto`: the open list adds the best confirmed bid and the phase. */
export interface AuctionListItem extends AuctionResponse {
  /** Best confirmed bid; `null` with no bid yet. Staff always receives it, never identities. */
  readonly bestBid?: number | null;
  /** Visible auction in its final blind phase; `null` for a blind auction. */
  readonly inFinalPhase?: boolean | null;
}

/**
 * Swagger `AuctionResultDto` as staff read it: only the fields the screens use. `finalAmount` is the
 * winning amount of a settled auction.
 */
export interface AuctionResult {
  readonly state?: string;
  readonly finalAmount?: number | null;
}

/** Swagger `AuctionDetailDto`: the list item plus the closing result; `null` while in preparation. */
export interface AuctionDetail extends AuctionListItem {
  readonly result?: AuctionResult | null;
}

/** Swagger `PageResponseDto` of `GET /auctions/manage`: an open auction carries its best bid. */
export interface AuctionListPage {
  readonly content: readonly AuctionListItem[];
  readonly page: PageMetadata;
}

/** State of one bid amount in the staff history: winning, current, raised since, or withdrawn. */
export type AuctionBidStatus = 'WINNING' | 'ACTIVE' | 'REPLACED' | 'WITHDRAWN';

/** One bid of an auction as staff read it (`GET /auctions/{id}/bids`), amounts always visible. */
export interface AuctionBidHistoryItem {
  /** Id of this confirmed amount: every raise of a student is its own row. */
  readonly bidId: number;
  readonly studentId: string;
  /** Name from the cohort roster; `null` when the roster cannot resolve it. */
  readonly displayName?: string | null;
  readonly amount: number;
  readonly placedAt: string;
  readonly status: AuctionBidStatus;
}

/** Every bid of an auction, newest first. */
export interface AuctionBidHistoryPage {
  readonly content: readonly AuctionBidHistoryItem[];
  readonly page: PageMetadata;
}

/** Swagger `AuctionLaunchShieldConfiguration`. */
export interface AuctionShieldConfiguration {
  readonly charges?: number;
  readonly applicableChallenges?: ApplicableChallenges;
  readonly usableInExams?: boolean;
}

/** Swagger `AuctionLaunchBoostTtlConfiguration`. */
export interface AuctionBoostTtlConfiguration {
  readonly multiplier?: number;
  readonly boostMode?: 'TTL';
  readonly durationMinutes?: number;
  /** Absent: tpi-market takes the template's. */
  readonly applicableChallenges?: ApplicableChallenges;
  /** Absent: tpi-market takes the template's. */
  readonly usableInExams?: boolean;
}

/** Swagger `AuctionLaunchBoostPerExamConfiguration`. */
export interface AuctionBoostPerExamConfiguration {
  readonly multiplier?: number;
  readonly attempts?: number;
  readonly boostMode?: 'PER_EXAM';
  readonly consumptionRule?: ConsumptionRule;
  /** Absent: tpi-market takes the template's. */
  readonly applicableChallenges?: ApplicableChallenges;
  /** Absent: tpi-market takes the template's. */
  readonly usableInExams?: boolean;
}

/**
 * Package of an AI credits lot. Only the mock builds it: tpi-market takes no AI credits lot
 * until `market.ai-credits.auctions.enabled` is on.
 */
export interface AuctionAiCreditsConfiguration {
  readonly creditsQuantity?: number;
}

/**
 * Swagger `AuctionLaunchLot`: a base template plus a strict override for this auction only, or a
 * course offer (`sourceOfferId`) whose item tpi-market copies as it is: only the name and the
 * description of such a lot can change, and it takes no template, mechanics or icon.
 */
export interface AuctionLaunchLot {
  readonly templateId?: string;
  /** Course catalog offer the lot copies (`lot.source_offer_id`); never with `templateId`. */
  readonly sourceOfferId?: number;
  /** Up to 150 characters. */
  readonly name?: string;
  /** Up to 500 characters. */
  readonly description?: string;
  /** Icon picked for a template lot; a lot from an offer keeps the offer's. */
  readonly iconShape?: number;
  readonly iconVariant?: string;
  readonly configuration?:
    | AuctionShieldConfiguration
    | AuctionBoostTtlConfiguration
    | AuctionBoostPerExamConfiguration
    | AuctionAiCreditsConfiguration;
}

/**
 * Swagger `AuctionLaunchDto`: body of `POST /auctions` (opens now) and `POST /drafts`. A draft
 * only needs `mode` and `lot.templateId` or `lot.sourceOfferId`; the direct launch needs `durationMinutes` too
 * (60 to 20160). `finalPhaseMinutes` and `minIncrement` only apply to a visible auction.
 */
export interface AuctionLaunchRequest {
  readonly lot: AuctionLaunchLot;
  readonly mode: AuctionMode;
  readonly durationMinutes?: number;
  readonly finalPhaseMinutes?: number;
  readonly minIncrement?: number;
  readonly baseAmount?: number;
  /** Only valid for a blind auction; absent means `false`. */
  readonly allowRebidAfterWithdrawal?: boolean;
}

/**
 * The lot of a merge patch: `null` clears a field, absent keeps it. Switching the source of the
 * lot clears the other one (`templateId` and its mechanics and icon, or `sourceOfferId`).
 */
export interface AuctionPatchLot extends Omit<
  AuctionLaunchLot,
  | 'name'
  | 'description'
  | 'templateId'
  | 'sourceOfferId'
  | 'configuration'
  | 'iconShape'
  | 'iconVariant'
> {
  readonly name?: string | null;
  readonly description?: string | null;
  readonly templateId?: string | null;
  readonly sourceOfferId?: number | null;
  readonly configuration?: AuctionLaunchLot['configuration'] | null;
  readonly iconShape?: number | null;
  readonly iconVariant?: string | null;
}

/**
 * `PATCH /{auctionId}` (JSON Merge Patch): an absent field stays, `null` clears it. The swagger
 * points this body at `AuctionLaunchDto`, but the endpoint requires the `version` last read and
 * also takes `scheduled_start_at` while the auction is scheduled.
 */
export interface AuctionPatchRequest {
  readonly version: number;
  readonly lot?: AuctionPatchLot;
  /**
   * Top-level copy of the lot's source offer that tpi-market keeps in the draft. Sent as `null`
   * so a lot switched to a template does not keep pointing at the old offer; tpi-market reads the
   * offer of the lot first.
   */
  readonly sourceOfferId?: number | null;
  readonly mode?: AuctionMode;
  readonly durationMinutes?: number | null;
  readonly finalPhaseMinutes?: number | null;
  readonly minIncrement?: number | null;
  readonly baseAmount?: number | null;
  readonly scheduledStartAt?: string | null;
  /** `null` resets it to `false`. */
  readonly allowRebidAfterWithdrawal?: boolean | null;
}

/** Swagger `AuctionScheduleRequestDto`: opening strictly in the future, local date-time. */
export interface AuctionScheduleRequest {
  readonly scheduledStartAt: string;
  readonly version: number;
}

/** Swagger `AuctionCancelRequestDto`. */
export interface AuctionCancelRequest {
  readonly version: number;
}

/** Body of `POST /auctions/{id}/close`: same lock as cancel. */
export interface AuctionCloseRequest {
  readonly version: number;
}

/** Body of `POST /auctions/{id}/open`: same lock as cancel. */
export interface AuctionOpenRequest {
  readonly version: number;
}
