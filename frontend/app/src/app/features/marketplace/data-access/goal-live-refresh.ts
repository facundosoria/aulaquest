import { DEFAULT_POLL_MS } from '../../../core/utils/poll-every';
import { GoalStatus } from './course-goals-manage.models';

/**
 * How often a goal detail reads data again while the goal is open.
 */
export const GOAL_DETAIL_POLL_MS = DEFAULT_POLL_MS;

/**
 * How often a goal detail reads data again while the goal is settling or forfeiting,
 * so the completion or failure outcome shows up promptly.
 */
export const GOAL_SETTLING_POLL_MS = 2_000;

/** Statuses during which the backend is settling the goal outcome. */
const SETTLING_GOAL_STATUSES: ReadonlySet<string> = new Set<GoalStatus>(['SETTLING', 'FORFEITING']);

/** Terminal statuses where the goal has concluded and will not change on its own. */
const TERMINAL_GOAL_STATUSES: ReadonlySet<string> = new Set<GoalStatus>([
  'FUNDED',
  'FAILED',
  'CANCELLED',
]);

/** Whether the goal is currently in an in-progress settlement status. */
export function goalIsSettling(status: string | null | undefined): boolean {
  return !!status && SETTLING_GOAL_STATUSES.has(status);
}

/** Whether the goal has reached a terminal status (funded, failed or cancelled). */
export function goalIsTerminal(status: string | null | undefined): boolean {
  return !!status && TERMINAL_GOAL_STATUSES.has(status);
}

/**
 * Polling interval for goal detail:
 * - {@link GOAL_SETTLING_POLL_MS} (2000 ms) while settling or forfeiting
 * - {@link GOAL_DETAIL_POLL_MS} (5000 ms) while open
 * - null when terminal or inactive (stops polling)
 */
export function goalDetailPollInterval(status: string | null | undefined): number | null {
  if (goalIsSettling(status)) {
    return GOAL_SETTLING_POLL_MS;
  }
  if (status === 'OPEN') {
    return GOAL_DETAIL_POLL_MS;
  }
  return null;
}
