import type { Schedule } from './ports/scheduler';

/** Conservative default; product must confirm the release interval. */
export const DEFAULT_PERIODIC_PUSH_INTERVAL_MS = 60_000;

export interface PeriodicPushContext {
  readonly sessionId: string;
  readonly attemptId: string;
  readonly branch: string;
  readonly active: boolean;
}

/**
 * `session-ended`: the push failed because the backend ended the session (the device proof was
 * refused as session-ended). Retrying cannot help: the loop stops by itself and reports it once.
 */
export type PeriodicPushResult = 'pushed' | 'up-to-date' | 'unconfirmed' | 'session-ended';

export interface PeriodicPushDeps {
  readonly intervalMs?: number;
  readonly schedule: Schedule;
  readonly context: () => PeriodicPushContext | undefined;
  readonly push: (context: PeriodicPushContext) => Promise<PeriodicPushResult>;
  readonly onOutcome: (result: PeriodicPushResult) => void;
  /**
   * Called once, after the loop stopped itself because a push reported `session-ended`. The owner
   * decides what the end means (confirm it, move the session to its ended state); calling `refresh()`
   * re-arms the loop if the end was not confirmed.
   */
  readonly onSessionEnded?: (context: PeriodicPushContext) => void;
}

export interface PeriodicPush {
  refresh(): void;
  stop(): void;
}

export function createPeriodicPush(deps: PeriodicPushDeps): PeriodicPush {
  const intervalMs = deps.intervalMs ?? DEFAULT_PERIODIC_PUSH_INTERVAL_MS;
  if (!Number.isFinite(intervalMs) || intervalMs <= 0) {
    throw new RangeError('Periodic push interval must be a positive finite number.');
  }

  let cancelTimer: (() => void) | undefined;
  let identity: string | undefined;
  let inFlight = false;
  let generation = 0;

  const currentContext = (): PeriodicPushContext | undefined => {
    const context = deps.context();
    if (
      context === undefined ||
      !context.active ||
      context.sessionId.trim() === '' ||
      context.attemptId.trim() === '' ||
      context.branch.trim() === ''
    ) {
      return undefined;
    }
    return context;
  };

  const identityOf = (context: PeriodicPushContext): string =>
    JSON.stringify([context.sessionId, context.attemptId, context.branch]);

  const stop = (): void => {
    generation += 1;
    cancelTimer?.();
    cancelTimer = undefined;
    identity = undefined;
  };

  const scheduleNext = (expectedIdentity: string): void => {
    if (cancelTimer !== undefined || identity !== expectedIdentity) return;
    cancelTimer = deps.schedule(() => {
      cancelTimer = undefined;
      void tick(expectedIdentity);
    }, intervalMs);
  };

  const tick = async (expectedIdentity: string): Promise<void> => {
    const context = currentContext();
    if (identity !== expectedIdentity) return;
    if (context === undefined || identityOf(context) !== expectedIdentity) {
      stop();
      return;
    }
    if (inFlight) {
      scheduleNext(expectedIdentity);
      return;
    }
    inFlight = true;
    const tickGeneration = generation;
    let result: PeriodicPushResult;
    try {
      result = await deps.push(context);
    } catch {
      result = 'unconfirmed';
    } finally {
      inFlight = false;
    }
    const after = currentContext();
    if (
      tickGeneration !== generation ||
      after === undefined ||
      identityOf(after) !== expectedIdentity ||
      identity !== expectedIdentity
    ) {
      return;
    }
    if (result === 'session-ended') {
      // No more attempts: the session is over, every further push would fail the same way.
      stop();
      deps.onSessionEnded?.(context);
      return;
    }
    deps.onOutcome(result);
    scheduleNext(expectedIdentity);
  };

  return {
    refresh() {
      const context = currentContext();
      if (context === undefined) {
        stop();
        return;
      }
      const nextIdentity = identityOf(context);
      if (identity !== nextIdentity) {
        stop();
        identity = nextIdentity;
      }
      scheduleNext(nextIdentity);
    },
    stop,
  };
}
