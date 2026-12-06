import { GoalStudentView } from './course-goals-student.models';
import { AllowanceBlockReason, allowanceBlockReason } from './goal-student-display';

/**
 * Most coins the student can contribute now (D6): `min(remainingAllowance, target − confirmed)`,
 * in whole coins. tpi-market already caps `remainingAllowance` by the committed amount, so the
 * second term only guards against an inconsistent response. The backend validates again (D13).
 * With a known balance the cap is also limited by the coins the student has available.
 * @param goal the student view of the goal
 * @param available coins available to the student, `null` or `undefined` while unknown
 * @returns the cap, 0 when nothing can be contributed
 */
export function contributionCap(goal: GoalStudentView, available?: number | null): number {
  if (goal.status !== 'OPEN') return 0;
  const missing = goal.targetAmount - goal.confirmedAmount;
  const byGoal = Math.max(0, Math.floor(Math.min(goal.myContribution.remainingAllowance, missing)));
  return available == null ? byGoal : Math.min(byGoal, wholeCoins(available));
}

/** Whole coins of a balance, never negative. */
function wholeCoins(balance: number): number {
  return Math.max(0, Math.floor(balance));
}

/**
 * Whether the minimum contribution applies (D14): only to a first contribution in free mode,
 * and never to the one that completes the goal, which pays what is missing.
 * @param goal the student view of the goal
 * @returns true when the amount must reach `minContribution`
 */
export function minimumApplies(goal: GoalStudentView): boolean {
  const minimum = goal.minContribution ?? 0;
  if (goal.contributionMode !== 'FREE' || minimum <= 0) return false;
  const mine = goal.myContribution;
  if (mine.confirmedAmount + mine.pendingAmount > 0) return false;
  return contributionCap(goal) >= minimum;
}

/** What the student typed, turned into a valid amount. */
export interface ClampedContribution {
  /** Whole coins to contribute, or `null` when the field is empty or not a positive number. */
  amount: number | null;
  /** True when the typed value was lowered to the cap or rounded down to whole coins. */
  clamped: boolean;
}

/**
 * Clamps a free-mode amount to the cap (D6). tpi-market rejects decimals, so they are dropped.
 * @param raw the text of the field
 * @param goal the student view of the goal
 * @param available coins available to the student, `null` or `undefined` while unknown
 * @returns the amount to use and whether it differs from what was typed
 */
export function clampContribution(
  raw: string,
  goal: GoalStudentView,
  available?: number | null,
): ClampedContribution {
  const typed = Number(raw.trim());
  if (raw.trim() === '' || !Number.isFinite(typed) || typed <= 0) {
    return { amount: null, clamped: false };
  }
  const whole = Math.floor(typed);
  const amount = Math.min(whole, contributionCap(goal, available));
  return { amount: amount > 0 ? amount : null, clamped: amount !== typed };
}

/** The fixed-mode contribution: the quota, or what is missing when that is less (D8). */
export interface FixedContribution {
  amount: number;
  /** True when the student pays only what is missing instead of the whole quota. */
  isRemainder: boolean;
}

/**
 * Amount a fixed-mode goal charges the student now.
 * @param goal the student view of the goal
 * @returns the amount, or `null` when the goal is not fixed or nothing can be contributed
 */
export function fixedContribution(goal: GoalStudentView): FixedContribution | null {
  if (goal.contributionMode !== 'FIXED') return null;
  const amount = contributionCap(goal);
  if (amount <= 0) return null;
  return { amount, isRemainder: amount < (goal.fixedAmount ?? amount) };
}

/** Why the student cannot contribute right now. */
export type ContributionBlockReason =
  'notOpen' | 'inFlight' | AllowanceBlockReason | 'insufficientBalance';

/**
 * Whether a known balance cannot cover the least the student can contribute now: the quota or
 * what is missing in fixed mode (never a part of it), the first-contribution minimum or one coin
 * in free mode. An unknown balance never blocks: the backend validates it (D13).
 */
function lacksBalance(goal: GoalStudentView, available: number | null | undefined): boolean {
  if (available == null) return false;
  const needed =
    goal.contributionMode === 'FIXED'
      ? contributionCap(goal)
      : minimumApplies(goal)
        ? (goal.minContribution ?? 1)
        : 1;
  return wholeCoins(available) < needed;
}

/**
 * Explains why the contribute action is unavailable.
 * @param goal the student view of the goal
 * @param available coins available to the student, `null` or `undefined` while unknown
 * @returns the reason, or `null` when the student can contribute
 */
export function contributionBlockReason(
  goal: GoalStudentView,
  available?: number | null,
): ContributionBlockReason | null {
  if (goal.status !== 'OPEN') return 'notOpen';
  // One contribution in flight per student (D15).
  if (goal.myContribution.pendingAmount > 0) return 'inFlight';
  if (contributionCap(goal) > 0)
    return lacksBalance(goal, available) ? 'insufficientBalance' : null;
  return allowanceBlockReason(goal) ?? 'goalCommitted';
}

/** Validation error of a free-mode amount. */
export type ContributionAmountError = 'required' | 'belowMinimum';

/**
 * Validates a free-mode amount that was already clamped.
 * @param amount the clamped amount
 * @param goal the student view of the goal
 * @returns the error, or `null` when the amount can be sent
 */
export function contributionAmountError(
  amount: number | null,
  goal: GoalStudentView,
): ContributionAmountError | null {
  if (amount === null || amount <= 0) return 'required';
  if (minimumApplies(goal) && amount < (goal.minContribution ?? 0)) return 'belowMinimum';
  return null;
}
