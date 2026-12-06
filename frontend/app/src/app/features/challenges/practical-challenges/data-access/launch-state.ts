import { AssessmentSessionStatus } from './assessment-pairing.models';

/**
 * Moment of the student on the launch page, which decides the one thing the flow shows:
 * - `closed`: the attempt is over, so the app cannot be opened for it.
 * - `empty`: no pairing code requested yet.
 * - `live`: a code is active and its commands are on screen.
 * - `expired`: the code on screen is no longer valid.
 * - `connected`: the desktop app reports being connected.
 * - `preparing`: the attempt is still being created, so there is no attempt (nor code) yet.
 */
export type LaunchState = 'closed' | 'empty' | 'live' | 'expired' | 'connected' | 'preparing';

/** Facts the launch state is derived from. */
export interface LaunchStateFacts {
  readonly closed: boolean;
  /** The desktop app is connected and the student did not ask for another code since. */
  readonly connected: boolean;
  readonly hasCode: boolean;
  readonly codeExpired: boolean;
}

/**
 * Chooses the moment to show. A closed attempt wins over everything and a connected app wins over
 * a code that is no longer needed.
 * @param facts what the page knows
 * @returns the state of the flow
 */
export function deriveLaunchState(facts: LaunchStateFacts): LaunchState {
  if (facts.closed) {
    return 'closed';
  }
  if (facts.connected) {
    return 'connected';
  }
  if (!facts.hasCode) {
    return 'empty';
  }
  return facts.codeExpired ? 'expired' : 'live';
}

/**
 * Whether the backend reports the app as linked and connected. A missing connection flag is not a
 * connection.
 * @param status session status read from the backend, or null before the first read
 * @returns true only for an active session reported `ONLINE`
 */
export function isAppConnected(status: AssessmentSessionStatus | null): boolean {
  return (
    status !== null &&
    !status.closedAt &&
    status.session === 'ACTIVE' &&
    status.connection === 'ONLINE'
  );
}

/** Progress of one step of the launch sequence. */
export type LaunchStepProgress = 'done' | 'active' | 'todo' | 'blocked';

/** The three steps of opening the app. */
export type LaunchStepId = 'pull' | 'run' | 'consent';

/**
 * Progress of each step for the states that show the sequence. Step 1 is behind the student as soon
 * as the code is issued; step 2 is the current action and is blocked when the code expired; step 3
 * waits for the app to connect.
 * @param state the moment of the flow
 * @returns progress by step
 */
export function launchStepProgress(state: LaunchState): Record<LaunchStepId, LaunchStepProgress> {
  switch (state) {
    case 'expired':
      return { pull: 'done', run: 'blocked', consent: 'todo' };
    case 'connected':
      return { pull: 'done', run: 'done', consent: 'done' };
    default:
      return { pull: 'done', run: 'active', consent: 'todo' };
  }
}

/**
 * Seconds from now until an instant, never negative.
 * @param instant ISO-8601 instant
 * @param nowMs current time in milliseconds
 * @returns whole seconds left
 */
export function secondsUntil(instant: string, nowMs: number): number {
  const target = Date.parse(instant);
  return Number.isNaN(target) ? 0 : Math.max(0, Math.floor((target - nowMs) / 1000));
}

/**
 * Whether an instant is not in the future. An unreadable instant counts as passed, like the
 * countdown that gets zero seconds for it.
 * @param instant ISO-8601 instant
 * @param nowMs current time in milliseconds
 * @returns true when the instant is now or earlier
 */
export function isInstantPassed(instant: string, nowMs: number): boolean {
  return !(Date.parse(instant) > nowMs);
}
