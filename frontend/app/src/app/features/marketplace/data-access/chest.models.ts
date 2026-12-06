import {
  ApplicableChallenges,
  BaseTemplateDefaultConfiguration,
  BoostMode,
  ConsumptionRule,
  ItemType,
} from './catalog-manage.models';
import { PageMetadata } from './course-goals-manage.models';
import { OrderStatus, OrderStatusEvent } from './order-status.models';

/*
 * TypeScript models (camelCase, readonly) for course chests (cofres) in tpi-market
 * (US-12002, US-12003, US-12004, DEC-031, DEC-032, DEC-035).
 * The wire is snake_case; the global case-converter interceptor converts request bodies
 * to snake_case and response bodies to camelCase.
 */

/** Lifecycle status of a chest configured by a professor (ChestStatus). */
export type ChestStatus = 'DRAFT' | 'PUBLISHED' | 'DEACTIVATED';

/** Rarity tiers for chest prizes (ChestRarity, DEC-031, DEC-032). */
export const CHEST_RARITIES = ['COMMON', 'RARE', 'EPIC', 'LEGENDARY'] as const;
export type ChestRarity = (typeof CHEST_RARITIES)[number];

/** Rarity order from lowest to highest. */
export const CHEST_RARITY_ORDER: readonly ChestRarity[] = CHEST_RARITIES;

/** Period for the optional per-student purchase limit (ChestLimitPeriod). */
export type ChestLimitPeriod = 'DAY' | 'WEEK' | 'COHORT';

/** Kind of prize a chest can award (ChestRewardKind): `ITEM`, `COINS` (DEC-034) or `XP` (DEC-033), DEC-035 H6. */
export type ChestRewardKind = 'ITEM' | 'COINS' | 'XP';

/** Non-blocking warning codes emitted during chest evaluation (ChestWarningCode). */
export type ChestWarningCode =
  | 'PRIZE_WORTH_MORE_THAN_CHEST'
  | 'AVERAGE_RETURN_ABOVE_PRICE'
  | 'LIFE_PRIZE_AT_CAP'
  | 'EMPTY_RARITY_WITH_WEIGHT'
  | 'PRIZE_CANNOT_BE_DRAWN'
  | 'OFFER_SOLD_OUT';

/** Discriminator for direct purchases vs chest purchases (OrderKind). */
export type OrderKind = 'DIRECT' | 'CHEST';

/** Draw weights of the four chest rarities (ChestRarityWeightsDto, DEC-032). */
export interface ChestRarityWeights {
  readonly common: number;
  readonly rare: number;
  readonly epic: number;
  readonly legendary: number;
}

/** Default weights of DEC-032: 60 common / 25 rare / 12 epic / 3 legendary. */
export const DEFAULT_CHEST_RARITY_WEIGHTS: ChestRarityWeights = {
  common: 60,
  rare: 25,
  epic: 12,
  legendary: 3,
} as const;

/** Optional per-student purchase limit (ChestPurchaseLimitDto). */
export interface ChestPurchaseLimit {
  readonly maxPerStudent: number;
  readonly period: ChestLimitPeriod;
}

/** Warning about a chest configuration that does not prevent saving it (ChestWarningDto). */
export interface ChestWarning {
  readonly code: ChestWarningCode;
  readonly message: string;
  readonly prizePosition?: number | null;
  readonly rarity?: ChestRarity | null;
}

/**
 * Prize in a chest creation or update request (ChestPrizeRequestDto).
 * An `ITEM` prize names its `sourceOfferId`; a `COINS` prize carries `coinAmount` (1 to
 * `MAX_CHEST_COIN_PRIZE` of `market-input-limits.ts`) and no offer (DEC-031, DEC-035 H6). An `XP`
 * prize carries `xpAmount` (1 to `MAX_CHEST_XP_PRIZE`) and a mandatory `rarity`, since it has no
 * coin value to suggest one (DEC-033). `rewardKind` defaults to `ITEM`.
 */
export interface ChestPrizeRequest {
  readonly rewardKind?: ChestRewardKind;
  readonly sourceOfferId?: number;
  readonly coinAmount?: number;
  readonly xpAmount?: number;
  readonly rarity?: ChestRarity;
}

/**
 * Prize of a chest in the professor management view (ChestPrizeResponseDto).
 * A `COINS` prize has no source offer nor item copy: `coinAmount` carries the amount and
 * `itemValue` repeats it, while `sourceOfferId`, `itemType` and the item fields come as `null` and
 * `name` is a Spanish label built by the backend (screens name it with `chestPrizeLabel`).
 * An `XP` prize carries `xpAmount` instead and has no coin value: `itemValue` and
 * `suggestedRarity` come as `null`. `sourceOfferId` is only an item's; check
 * {@link isItemPrize} before reading it.
 */
export interface ChestPrizeResponse {
  readonly prizeId: number;
  readonly rewardKind: ChestRewardKind;
  readonly position: number;
  readonly rarity: ChestRarity;
  /** Rarity suggested by value and chest price; `null` for an `XP` prize, which has no coin value. */
  readonly suggestedRarity: ChestRarity | null;
  readonly probability: number;
  readonly sourceOfferId: number;
  /** Value in coins; `null` for an `XP` prize. */
  readonly itemValue: number | null;
  /** Coins a `COINS` prize gives; `null` for the other kinds. */
  readonly coinAmount?: number | null;
  /** XP an `XP` prize gives; `null` for the other kinds. */
  readonly xpAmount?: number | null;
  readonly itemType?: ItemType | null;
  readonly name: string;
  readonly description?: string | null;
  readonly charges?: number | null;
  readonly applicableChallenges?: ApplicableChallenges | null;
  readonly usableInExams?: boolean | null;
  readonly multiplier?: number | null;
  readonly boostMode?: BoostMode | null;
  readonly durationMinutes?: number | null;
  readonly attempts?: number | null;
  readonly consumptionRule?: ConsumptionRule | null;
  readonly livesGranted?: number | null;
  readonly iconShape?: number | null;
  readonly iconVariant?: string | null;
}

/** Request payload to create or replace a chest (ChestRequestDto). */
export interface ChestRequest {
  readonly name: string;
  readonly description?: string | null;
  readonly coinPrice: number;
  readonly showProbabilities?: boolean;
  readonly rarityWeights?: ChestRarityWeights;
  readonly purchaseLimit?: ChestPurchaseLimit | null;
  /** 1-based position in the kit's chest drawings; omitted keeps the stored one on edit. */
  readonly iconShape?: number;
  /** Omitted keeps the stored one on edit. */
  readonly iconVariant?: string;
  readonly prizes: readonly ChestPrizeRequest[];
  /** Version read before editing; omitted when creating. */
  readonly version?: number;
}

/** Chest in the professor's management view (ChestResponseDto). */
export interface ChestResponse {
  readonly chestId: number;
  readonly courseId: string;
  readonly name: string;
  readonly description?: string | null;
  readonly coinPrice: number;
  readonly status: ChestStatus;
  readonly showProbabilities: boolean;
  readonly rarityWeights: ChestRarityWeights;
  readonly purchaseLimit?: ChestPurchaseLimit | null;
  readonly iconShape?: number | null;
  readonly iconVariant?: string | null;
  readonly prizes: readonly ChestPrizeResponse[];
  readonly warnings: readonly ChestWarning[];
  readonly createdAt: string;
  readonly updatedAt: string;
  readonly version: number;
}

/** Paged response of chests in the professor management listing (PageResponseDto<ChestResponseDto>). */
export interface ChestPageResponse {
  readonly content: readonly ChestResponse[];
  readonly page: PageMetadata;
}

/** Per-student chest limit and remaining quota in the current period (ChestStudentLimitDto). */
export interface ChestStudentLimit {
  readonly maxPerStudent: number;
  readonly period: ChestLimitPeriod;
  readonly remainingInPeriod: number;
}

/**
 * Prize in a published chest as seen by a student (ChestStudentPrizeDto).
 * A `COINS` prize carries `coinAmount` and an `XP` prize `xpAmount`; both have a `null`
 * `itemType` and no `configuration` (see {@link isItemPrize}).
 */
export interface ChestStudentPrize {
  readonly prizeId: number;
  readonly rewardKind: ChestRewardKind;
  readonly rarity: ChestRarity;
  /** Probability percentage; absent when the professor chose to hide probabilities. */
  readonly probability?: number | null;
  /** Coins a `COINS` prize gives; `null` for the other kinds. */
  readonly coinAmount?: number | null;
  /** XP an `XP` prize gives; `null` for the other kinds. */
  readonly xpAmount?: number | null;
  readonly itemType?: ItemType | null;
  readonly name: string;
  readonly description?: string | null;
  readonly configuration?: BaseTemplateDefaultConfiguration | null;
  readonly iconShape?: number | null;
  readonly iconVariant?: string | null;
}

/** Published chest of a course as seen by a student (ChestStudentViewDto). */
export interface ChestStudentView {
  readonly chestId: number;
  readonly courseId: string;
  readonly name: string;
  readonly description?: string | null;
  readonly coinPrice: number;
  readonly showProbabilities: boolean;
  readonly purchaseLimit?: ChestStudentLimit | null;
  readonly iconShape?: number | null;
  readonly iconVariant?: string | null;
  readonly prizes: readonly ChestStudentPrize[];
}

/** Request payload to buy a chest (ChestPurchaseRequestDto). */
export interface ChestPurchaseRequest {
  readonly idempotencyKey: string;
}

/** 202 Accepted response when a chest purchase order is created (PurchaseOrderResponseDto). */
export interface ChestPurchaseOrderResponse {
  readonly orderId: string;
  readonly orderRef?: string;
  readonly status: string;
  readonly courseId: string;
  readonly offerId?: number | null;
  readonly orderKind?: OrderKind;
  readonly chestId?: number | null;
  readonly message?: string;
  readonly code?: string;
  readonly sseStreamUrl: string;
  readonly createdAt: string;
}

/**
 * Prize drawn for a chest purchase order (OrderChestRewardDto). The backend omits null fields, so
 * a `COINS` or `XP` draw has no `itemType`, `itemValue` nor item fields, and draws stored before
 * coins prizes existed have no `rewardKind` and are items (see {@link isItemPrize}).
 */
export interface OrderChestReward {
  readonly rewardId: number;
  readonly chestId: number;
  readonly chestName: string;
  readonly rewardName: string;
  readonly rarity: ChestRarity;
  readonly rewardKind?: ChestRewardKind;
  /** Coins of a `COINS` draw; absent for the other kinds. */
  readonly coinAmount?: number;
  /** XP of an `XP` draw; absent for the other kinds. */
  readonly xpAmount?: number;
  readonly itemType?: ItemType;
  /** Value in coins; absent for an `XP` draw. */
  readonly itemValue?: number;
  readonly charges?: number | null;
  readonly applicableChallenges?: ApplicableChallenges | null;
  readonly usableInExams?: boolean | null;
  readonly multiplier?: number | null;
  readonly boostMode?: BoostMode | null;
  readonly durationMinutes?: number | null;
  readonly attempts?: number | null;
  readonly consumptionRule?: ConsumptionRule | null;
  readonly livesGranted?: number | null;
  readonly iconShape?: number | null;
  readonly iconVariant?: string | null;
}

/** Detail of a student order with chest-related fields (OrderDetailDto). */
export interface ChestOrderDetail {
  readonly orderId: number | string;
  readonly orderRef?: string;
  readonly orderKind?: OrderKind;
  readonly chestId?: number | null;
  readonly courseId: string;
  readonly offerId?: number | null;
  readonly customName?: string | null;
  readonly itemType?: ItemType | null;
  readonly iconShape?: number | null;
  readonly iconVariant?: string | null;
  readonly coinPrice: number;
  readonly status: OrderStatus;
  readonly createdAt: string;
  readonly updatedAt?: string;
  readonly failureReason?: string | null;
  readonly failureCode?: string | null;
  readonly cancellationReason?: string | null;
  readonly settlementMark?: 'SETTLED_UNCREDITED' | null;
  /** Drawn prize; present when confirmed for chest purchase orders. */
  readonly drawnPrize?: OrderChestReward | null;
}

/** SSE status event with chest-related fields (OrderStatusEventDto). */
export interface ChestOrderStatusEvent extends OrderStatusEvent {
  readonly orderKind?: OrderKind;
  readonly chestId?: number;
  readonly drawnPrize?: OrderChestReward;
  readonly code?: string;
  readonly params?: Readonly<Record<string, unknown>>;
  /** True when order is confirmed but reading the drawn prize failed after bounded retries. */
  readonly prizePending?: boolean;
}

/**
 * Tells whether a chest prize gives coins instead of an item (DEC-031, DEC-035 H6). A prize
 * without `rewardKind` is an item: that is the backend default and the shape of draws stored
 * before coins prizes existed. Every screen decides between the item and the coins view with it.
 */
export function isCoinsPrize(prize: { readonly rewardKind?: ChestRewardKind | null }): boolean {
  return prize.rewardKind === 'COINS';
}

/**
 * Tells whether a chest prize gives XP, credited by Roadmap after the charge (DEC-031, DEC-033).
 * An XP prize has no offer and no coin value.
 */
export function isXpPrize(prize: { readonly rewardKind?: ChestRewardKind | null }): boolean {
  return prize.rewardKind === 'XP';
}

/**
 * Tells whether a chest prize is an item copied from an offer, the only kind with a source offer
 * and an item type. A prize without `rewardKind` is an item (see {@link isCoinsPrize}).
 */
export function isItemPrize(prize: { readonly rewardKind?: ChestRewardKind | null }): boolean {
  return !isCoinsPrize(prize) && !isXpPrize(prize);
}

/**
 * Converts a ChestOrderDetail into a ChestOrderStatusEvent, matching the SSE stream structure.
 */
export function toChestOrderStatusEvent(detail: ChestOrderDetail): ChestOrderStatusEvent {
  return {
    orderId: String(detail.orderId),
    courseId: detail.courseId,
    offerId: detail.offerId ?? 0,
    status: detail.settlementMark ?? (detail.status === 'CREATED' ? 'PROCESSING' : detail.status),
    createdAt: detail.createdAt,
    reason:
      detail.status === 'REJECTED_INSUFFICIENT_FUNDS'
        ? 'INSUFFICIENT_FUNDS'
        : (detail.cancellationReason ?? undefined),
    message: detail.failureReason ?? undefined,
    orderKind: detail.orderKind ?? 'CHEST',
    chestId: detail.chestId ?? undefined,
    drawnPrize: detail.drawnPrize ?? undefined,
    code: detail.failureCode ?? undefined,
  };
}

// ============================================================================
// Shared pure helpers
// ============================================================================

/**
 * Returns the numeric rank of a chest rarity (0 = COMMON, 1 = RARE, 2 = EPIC, 3 = LEGENDARY).
 */
export function rarityRank(rarity: ChestRarity): number {
  return CHEST_RARITY_ORDER.indexOf(rarity);
}

/**
 * Compares two chest rarities by their hierarchy (ascending: COMMON -> LEGENDARY).
 */
export function compareRarity(a: ChestRarity, b: ChestRarity): number {
  return rarityRank(a) - rarityRank(b);
}

/**
 * Suggests the rarity of a prize based on its coin value relative to the chest price (DEC-031, DEC-032).
 * Rule:
 * - value / price < 1.0 -> COMMON
 * - 1.0 <= value / price < 1.5 -> RARE
 * - 1.5 <= value / price < 2.5 -> EPIC
 * - value / price >= 2.5 -> LEGENDARY
 *
 * Uses integer arithmetic matching backend `ChestRules.suggestRarity` to avoid floating point issues.
 */
export function suggestRarity(itemValue: number, chestPrice: number): ChestRarity {
  if (chestPrice <= 0) {
    throw new Error('Chest price must be positive');
  }
  if (itemValue < chestPrice) {
    return 'COMMON';
  }
  const doubleValue = 2 * itemValue;
  if (doubleValue < 3 * chestPrice) {
    return 'RARE';
  }
  if (doubleValue < 5 * chestPrice) {
    return 'EPIC';
  }
  return 'LEGENDARY';
}

/**
 * Percent sign after a formatted probability. Spanish and Portuguese separate it with a
 * non-breaking space ("17,65 %"); English writes it right after the number ("17.65%").
 * Built by hand because `Intl` with `style: 'percent'` places the space differently per engine.
 */
function percentSuffix(locale: string): string {
  return locale.toLowerCase().startsWith('en') ? '%' : ' %';
}

/**
 * Formats a probability value (percentage from 0 to 100) into a display string in `locale`,
 * the locale of the active language (`I18nPort.locale()`).
 * Returns an empty string when absent, invalid or negative.
 * Formats up to 2 decimal places, omitting trailing zeroes
 * (es-AR: 25 -> "25 %", 12.5 -> "12,5 %"; en: 12.5 -> "12.5%").
 */
export function formatProbability(
  probability: number | string | null | undefined,
  locale: string,
): string {
  if (probability == null || probability === '') {
    return '';
  }
  const num = typeof probability === 'number' ? probability : Number.parseFloat(probability);
  if (!Number.isFinite(num) || num < 0) {
    return '';
  }
  const formatted = new Intl.NumberFormat(locale, {
    minimumFractionDigits: 0,
    maximumFractionDigits: 2,
  }).format(num);
  return `${formatted}${percentSuffix(locale)}`;
}
