import { GoalSummary } from './course-goals-manage.models';
import { parseMarketDateTime } from './offer-publication';

/**
 * Closing state of an OPEN goal as the professor sees it (Taiga issue #11155).
 *
 * - `RUNNING`: more than 24 hours left.
 * - `CLOSING_SOON`: 24 hours or less left, the same window tpi-market uses for its
 *   closing-soon notification (`market.goals.closing-soon`, PT24H).
 * - `CLOSING`: the deadline has passed but the goal is still OPEN. `GoalClosureJob`
 *   settles it within seconds, so it is waiting to be closed, not failed.
 */
export type GoalDeadlineState = 'RUNNING' | 'CLOSING_SOON' | 'CLOSING';

/** Window before `closesAt` during which an OPEN goal is flagged as closing soon. */
export const GOAL_CLOSING_SOON_WINDOW_MS = 24 * 60 * 60 * 1000;

const FULL_PROGRESS = 100;

/**
 * Time left until the goal closes, measured against the given clock.
 * `remainingSeconds` is not used: the server computes it once and it goes stale on screen.
 *
 * @returns milliseconds until `closesAt` (negative once passed), or `undefined` when unreadable
 */
export function goalRemainingMs(
  goal: Pick<GoalSummary, 'closesAt'>,
  now: Date = new Date(),
): number | undefined {
  const closesAt = parseMarketDateTime(goal.closesAt);
  return closesAt === undefined ? undefined : closesAt.getTime() - now.getTime();
}

/**
 * The closing state of a goal.
 *
 * @returns the state for an OPEN goal (`RUNNING` when its deadline cannot be read), `null` otherwise
 */
export function goalDeadlineState(
  goal: Pick<GoalSummary, 'status' | 'closesAt'>,
  now: Date = new Date(),
): GoalDeadlineState | null {
  if (goal.status !== 'OPEN') {
    return null;
  }
  const remainingMs = goalRemainingMs(goal, now);
  if (remainingMs === undefined || remainingMs > GOAL_CLOSING_SOON_WINDOW_MS) {
    return 'RUNNING';
  }
  return remainingMs > 0 ? 'CLOSING_SOON' : 'CLOSING';
}

/**
 * The real progress of a goal whose confirmed amount passed its target.
 * tpi-market caps `progressPercent` at 100 and no longer accepts contributions over the
 * target, so this only shows up with data older than those rules.
 *
 * @returns the percentage rounded down like tpi-market, or `null` when the target was not passed
 */
export function goalOverTargetPercent(
  goal: Pick<GoalSummary, 'confirmedAmount' | 'targetAmount'>,
): number | null {
  if (goal.targetAmount <= 0 || goal.confirmedAmount <= goal.targetAmount) {
    return null;
  }
  return Math.floor((goal.confirmedAmount * FULL_PROGRESS) / goal.targetAmount);
}
