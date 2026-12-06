import { I18nPort } from '../../../core/i18n';
import { GoalMyContribution } from './course-goals-student.models';
import { GOAL_ERROR_SLUGS, extractMarketSlug, marketErrorMessage } from './market-api-error';
import { shouldReuseIdempotencyKey } from './orders.errors';

const ERRORS = 'marketplace.goals.student.contribute.errors';

/** tpi-market's slug for an idempotency key already used with a different body. */
export const IDEMPOTENCY_KEY_CONFLICT_SLUG = 'idempotency-key-conflict';

/** Student-facing message of each contribution rejection tpi-market answers with. */
const CONTRIBUTION_ERROR_KEYS: Record<string, string> = {
  [GOAL_ERROR_SLUGS.ALREADY_FUNDED]: `${ERRORS}.goalAlreadyFunded`,
  [GOAL_ERROR_SLUGS.NOT_OPEN]: `${ERRORS}.goalNotOpen`,
  [GOAL_ERROR_SLUGS.CONTRIBUTION_IN_PROGRESS]: `${ERRORS}.contributionInProgress`,
  [GOAL_ERROR_SLUGS.CONTRIBUTION_ABOVE_STUDENT_MAX]: `${ERRORS}.contributionAboveStudentMax`,
  [GOAL_ERROR_SLUGS.FIXED_CONTRIBUTION_ALREADY_MADE]: `${ERRORS}.fixedContributionAlreadyMade`,
  [GOAL_ERROR_SLUGS.CONTRIBUTION_BELOW_MINIMUM]: `${ERRORS}.contributionBelowMinimum`,
  [GOAL_ERROR_SLUGS.NOT_FOUND]: `${ERRORS}.goalNotFound`,
  [IDEMPOTENCY_KEY_CONFLICT_SLUG]: `${ERRORS}.idempotencyConflict`,
};

/**
 * Rejections that mean the goal or the student's contribution changed since the page loaded:
 * the detail must be reloaded so the form shows the real state.
 */
const STALE_STATE_SLUGS: ReadonlySet<string> = new Set([
  GOAL_ERROR_SLUGS.ALREADY_FUNDED,
  GOAL_ERROR_SLUGS.NOT_OPEN,
  GOAL_ERROR_SLUGS.CONTRIBUTION_IN_PROGRESS,
  GOAL_ERROR_SLUGS.CONTRIBUTION_ABOVE_STUDENT_MAX,
  GOAL_ERROR_SLUGS.FIXED_CONTRIBUTION_ALREADY_MADE,
]);

/**
 * Whether a failed contribution may have reached tpi-market (timeout, no response or 5xx).
 * Then the same attempt is retried with the same idempotency key, so it is never charged twice.
 * @param error the failure of the contribution request
 * @returns true when the attempt must be retried with its key
 */
export function isUncertainContributionFailure(error: unknown): boolean {
  return shouldReuseIdempotencyKey(error);
}

/**
 * Whether the rejection means the page shows an outdated goal.
 * @param error the failure of the contribution request
 * @returns true when the detail must be reloaded
 */
export function contributionErrorRefreshesGoal(error: unknown): boolean {
  const slug = extractMarketSlug(error);
  return slug !== undefined && STALE_STATE_SLUGS.has(slug);
}

/**
 * Message for a failed contribution, in the student's words.
 * @param i18n translation port, read in the active language
 * @param error the failure of the contribution request
 * @returns what happened and how to continue
 */
export function contributionErrorMessage(i18n: I18nPort, error: unknown): string {
  if (isUncertainContributionFailure(error)) return i18n.t(`${ERRORS}.uncertain`);
  const slug = extractMarketSlug(error);
  const key = slug ? CONTRIBUTION_ERROR_KEYS[slug] : undefined;
  return key ? i18n.t(key) : marketErrorMessage(i18n, error, i18n.t(`${ERRORS}.generic`));
}

/** Where an accepted contribution stands once Accounting answered. */
export type ContributionOutcome = 'pending' | 'confirmed' | 'rejected' | 'released';

/**
 * Reads the student's contribution after a `202`. Accounting rejects a first contribution as
 * `REJECTED`, but a rejected increase goes back to `HELD` with the previous total, so the
 * confirmed amount is compared with the total the `202` promised.
 * @param expectedTotal `myTotalAmount` of the `202`
 * @param mine the student's contribution in a fresh detail
 * @returns the outcome, `pending` while Accounting has not answered
 */
export function contributionOutcome(
  expectedTotal: number,
  mine: GoalMyContribution,
): ContributionOutcome {
  if (mine.pendingAmount > 0) return 'pending';
  if (mine.status === 'REJECTED') return 'rejected';
  // A hold that arrived after the goal closed is released, never charged (D25).
  if (mine.status === 'RELEASED') return 'released';
  return mine.confirmedAmount >= expectedTotal ? 'confirmed' : 'rejected';
}
