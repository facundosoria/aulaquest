import {
  GoalBenefitType,
  GoalContributionMode,
  GoalContributionStatus,
  GoalExternalBenefit,
  GoalFailurePolicy,
  GoalRewardItem,
  GoalStatus,
  GoalSummary,
} from './course-goals-manage.models';

export type {
  GoalBenefitType,
  GoalContributionMode,
  GoalContributionStatus,
  GoalExternalBenefit,
  GoalFailurePolicy,
  GoalRewardItem,
  GoalStatus,
  GoalSummary,
};

/**
 * The calling student's own contribution to a goal, as tpi-market's `GoalMyContributionDto`.
 */
export interface GoalMyContribution {
  /** Coins already held by Accounting. */
  confirmedAmount: number;
  /** Coins of the contribution in flight (D15). */
  pendingAmount: number;
  /** Null while the student never contributed. */
  status: GoalContributionStatus | null;
  /**
   * Coins the student can still contribute: `min(cap − contributed, target − committed)`,
   * or the fixed quota capped by what is missing; 0 when the goal is not OPEN.
   */
  remainingAllowance: number;
}

/**
 * A goal as an enrolled student sees it, as tpi-market's `GoalStudentViewDto`.
 * It never carries the contributors roster nor other students' amounts (D16).
 */
export interface GoalStudentView {
  goalId: number;
  title: string;
  description?: string | null;
  status: GoalStatus;
  benefitType: GoalBenefitType;
  rewardItem?: GoalRewardItem | null;
  externalBenefit?: GoalExternalBenefit | null;
  contributionMode: GoalContributionMode;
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
  myContribution: GoalMyContribution;
}

/** Body of a contribution, as tpi-market's `GoalContributionRequestDto`. */
export interface GoalContributionRequest {
  /** Whole coins the student asked for; the backend may lower it (D13). */
  amount: number;
  /** One key per confirmed attempt, reused only to retry that same attempt. */
  idempotencyKey: string;
}

/** `202` of a contribution, as tpi-market's `GoalContributionResponseDto`. */
export interface GoalContributionResponse {
  contributionId: number;
  requestedAmount: number;
  /** Real amount after the backend clamp (D13). */
  effectiveAmount: number;
  /** `HOLD_REQUESTED` or `INCREASE_REQUESTED`: Accounting confirms it later. */
  status: GoalContributionStatus;
  /** The student's total in the goal, counting this contribution. */
  myTotalAmount: number;
  goalConfirmedAmount: number;
  goalTargetAmount: number;
}

/** One contributor of a goal as the students of the course see it (DEC-048). */
export interface GoalContributorSummary {
  /** Name from Cursos; null when Cursos did not answer. */
  displayName: string | null;
  /** Confirmed coins of the contribution, in FREE and FIXED goals. */
  amount: number;
  /** The row belongs to the student who asks. */
  isMe: boolean;
  /** When the contribution was made. */
  contributedAt: string;
}

/** `GET /goals/{goalId}/contributors/summary`: who contributed and how much, oldest first. */
export interface GoalContributorsSummary {
  goalId: number;
  contributors: GoalContributorSummary[];
}
