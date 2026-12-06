import { StageClock } from './auction-stage';
import { GoalSummary } from './course-goals-manage.models';
import { parseMarketDateTime } from './offer-publication';

/**
 * The closing time of a goal as the stage of its time reads it. tpi-market sends `closesAt` as a
 * local date-time of the platform, which is read as UTC like every goal deadline of the market. The
 * student views carry no opening date, so the stage assumes the usual length from the end; only an
 * OPEN goal counts down, any other state is already closed.
 *
 * @param goal what the list or the detail sends of the goal
 * @returns the clock for `app-auction-time`
 */
export function goalClock(goal: Pick<GoalSummary, 'status' | 'closesAt'>): StageClock {
  const closesAt = parseMarketDateTime(goal.closesAt);
  return { status: goal.status, startsAt: null, endsAt: closesAt ? closesAt.toISOString() : null };
}
