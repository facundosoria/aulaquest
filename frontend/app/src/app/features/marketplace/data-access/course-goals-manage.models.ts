import type { ItemKind } from '@2026-p4-fe/ui';

import {
  ApplicableChallenges,
  BoostMode,
  ConsumptionRule,
  ItemType,
} from './catalog-manage.models';
import type { StoredItemIcon } from './item-icon';

/**
 * Lifecycle status of a collective goal.
 */
export type GoalStatus =
  'DRAFT' | 'OPEN' | 'SETTLING' | 'FUNDED' | 'FORFEITING' | 'FAILED' | 'CANCELLED';

/**
 * Benefit category: either an inventory item granted to contributors or an external benefit.
 */
export type GoalBenefitType = 'ITEM' | 'EXTERNAL';

/**
 * Modality of student contributions: free amount or fixed quota.
 */
export type GoalContributionMode = 'FREE' | 'FIXED';

/**
 * Policy applied to committed coins if the goal fails.
 */
export type GoalFailurePolicy = 'REFUND' | 'FORFEIT';

/**
 * Mechanical parameters of the reward item.
 */
export interface GoalRewardItemConfiguration {
  charges?: number;
  applicableChallenges?: ApplicableChallenges;
  usableInExams?: boolean;
  multiplier?: number;
  boostMode?: BoostMode;
  durationMinutes?: number;
  attempts?: number;
  consumptionRule?: ConsumptionRule;
  livesGranted?: number;
}

/**
 * Reward item specification or snapshot for a collective goal (D27, D28).
 */
export interface GoalRewardItem extends StoredItemIcon {
  sourceOfferId?: number;
  templateId?: string;
  itemType?: ItemType;
  customName?: string;
  customDescription?: string;
  configuration?: GoalRewardItemConfiguration;
}

/**
 * Reward item wire request payload for creating/updating a collective goal.
 * Backend GoalRewardItemDto requires either source_offer_id alone or all template fields.
 */
export type GoalRewardItemRequest =
  | { sourceOfferId: number }
  | {
      templateId: string;
      itemType: ItemType;
      customName: string;
      customDescription: string;
      configuration: GoalRewardItemConfiguration;
      /** Icon the professor picked for the template copy; an offer copy keeps the offer's. */
      iconShape?: number;
      iconVariant?: string;
    };

/**
 * Details of an external benefit managed directly by the professor (D4, D10).
 */
export interface GoalExternalBenefit {
  title: string;
  description?: string;
  /** Sprite the professor picked for the benefit; null or absent means none (a trophy shows). */
  icon?: ItemKind | null;
}

/**
 * One collective goal summary in the listing (US-9478).
 */
export interface GoalSummary {
  goalId: number;
  title: string;
  status: GoalStatus;
  benefitType: GoalBenefitType;
  rewardItem?: GoalRewardItem | null;
  externalBenefit?: GoalExternalBenefit | null;
  contributionMode: GoalContributionMode;
  targetAmount: number;
  confirmedAmount: number;
  progressPercent: number;
  contributorsCount: number;
  closesAt: string;
  remainingSeconds: number;
}

/**
 * Full collective goal details in professor management view (US-9465, US-9478).
 */
export interface GoalProfessorView {
  goalId: number;
  title: string;
  description?: string;
  status: GoalStatus;
  benefitType: GoalBenefitType;
  rewardItem?: GoalRewardItem;
  externalBenefit?: GoalExternalBenefit;
  contributionMode: GoalContributionMode;
  /** Optional BigDecimal bounds: tpi-market serializes an absent one as `null`. */
  minContribution?: number | null;
  maxPerStudent?: number | null;
  fixedAmount?: number | null;
  onFailure: GoalFailurePolicy;
  targetAmount: number;
  confirmedAmount: number;
  progressPercent: number;
  contributorsCount: number;
  closesAt: string;
  remainingSeconds: number;
  committedAmount: number;
  publishedAt?: string;
  hasContributions: boolean;
}

/**
 * Lifecycle of one student's contribution, as tpi-market's `GoalContributionStatus`.
 */
export type GoalContributionStatus =
  'HOLD_REQUESTED' | 'HELD' | 'INCREASE_REQUESTED' | 'REJECTED' | 'CHARGED' | 'RELEASED';

/**
 * Student contributor with a confirmed contribution (US-9478).
 */
export interface GoalContributor {
  studentId: string;
  displayName?: string | null;
  status: GoalContributionStatus;
  confirmedAmount?: number;
}

/**
 * Student of the course without a confirmed contribution (US-9478).
 */
export interface GoalNonContributor {
  studentId: string;
  displayName?: string | null;
}

/**
 * Contributors and non-contributors payload for professor view (US-9478).
 */
export interface GoalContributors {
  goalId: number;
  contributionMode: GoalContributionMode;
  contributors: GoalContributor[];
  nonContributors: GoalNonContributor[];
  nonContributorsAvailable: boolean;
}

/**
 * Paging metadata returned by Spring Data / PageResponseDto.
 */
export interface PageMetadata {
  size: number;
  number: number;
  totalElements: number;
  totalPages: number;
}

/**
 * Generic paginated response wrapper for collection endpoints.
 */
export interface GoalPageResponse {
  content: GoalSummary[];
  page: PageMetadata;
}

/**
 * Response returned by mutation operations (create, update, publish, cancel).
 * Matches backend GoalResponseDto (US-9465).
 */
export interface GoalMutationResponse {
  goalId: number;
  title: string;
  description?: string;
  benefitType: GoalBenefitType;
  rewardItem?: GoalRewardItem;
  externalBenefit?: GoalExternalBenefit;
  targetAmount: number;
  contributionMode: GoalContributionMode;
  minContribution?: number;
  maxPerStudent?: number;
  fixedAmount?: number;
  closesAt: string;
  pendingClosesAt?: string | null;
  onFailure: GoalFailurePolicy;
  status: GoalStatus;
  committedAmount?: number;
  confirmedAmount?: number;
  contributorsCount?: number;
  publishedAt?: string | null;
  hasContributions?: boolean;
}

/**
 * Request payload for creating a collective goal (US-9465).
 */
export interface GoalCreateRequest {
  title: string;
  description?: string;
  benefitType: GoalBenefitType;
  rewardItem?: GoalRewardItemRequest | GoalRewardItem;
  externalBenefit?: GoalExternalBenefit;
  targetAmount: number;
  contributionMode: GoalContributionMode;
  minContribution?: number;
  maxPerStudent?: number;
  fixedAmount?: number;
  closesAt: string;
  onFailure?: GoalFailurePolicy;
  publish?: boolean;
}

/**
 * Request payload for updating a collective goal (US-9465).
 */
export interface GoalUpdateRequest {
  title?: string;
  description?: string;
  benefitType?: GoalBenefitType;
  rewardItem?: GoalRewardItemRequest | GoalRewardItem;
  externalBenefit?: GoalExternalBenefit;
  targetAmount?: number;
  contributionMode?: GoalContributionMode;
  minContribution?: number;
  maxPerStudent?: number;
  fixedAmount?: number;
  closesAt?: string;
  onFailure?: GoalFailurePolicy;
  publish?: boolean;
}
