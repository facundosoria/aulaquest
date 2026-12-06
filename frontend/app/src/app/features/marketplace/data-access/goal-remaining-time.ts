import { GoalStatus } from './course-goals-manage.models';
import { goalRemainingMs } from './goal-deadline';

/** Translation key and params of the time left until a goal closes. */
export interface RemainingTimeText {
  key: string;
  params?: Record<string, number>;
}

const HOUR = 3600;
const DAY = 24 * HOUR;
const KEYS = 'marketplace.goals.remaining';

/**
 * Time left until a goal closes, shared by the student and the professor screens:
 * days from two days on, then one day, hours (singular for one) and less than an hour.
 * @param remainingSeconds seconds until `closesAt`
 * @returns the text to show, or `null` when there is no time left to show
 */
export function remainingTimeText(remainingSeconds: number): RemainingTimeText | null {
  if (remainingSeconds <= 0) return null;
  if (remainingSeconds >= 2 * DAY) {
    return { key: `${KEYS}.days`, params: { count: Math.floor(remainingSeconds / DAY) } };
  }
  if (remainingSeconds >= DAY) return { key: `${KEYS}.oneDay` };
  if (remainingSeconds >= 2 * HOUR) {
    return { key: `${KEYS}.hours`, params: { count: Math.floor(remainingSeconds / HOUR) } };
  }
  if (remainingSeconds >= HOUR) return { key: `${KEYS}.oneHour` };
  return { key: `${KEYS}.lessThanHour` };
}

/**
 * Time left of an OPEN goal measured against the given clock, so a list card and the
 * detail page fed by the same clock always show the same text.
 * @returns the text to show, or `null` when the goal is not OPEN, its deadline passed or cannot be read
 */
export function goalRemainingTimeText(
  goal: { status: GoalStatus; closesAt: string },
  now: Date = new Date(),
): RemainingTimeText | null {
  if (goal.status !== 'OPEN') return null;
  const remainingMs = goalRemainingMs(goal, now);
  return remainingMs === undefined ? null : remainingTimeText(Math.floor(remainingMs / 1000));
}
