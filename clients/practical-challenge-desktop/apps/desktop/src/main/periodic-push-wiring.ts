import type { PeriodicPushResult } from '@tpi/core';
import { createSessionEndConfirmer, type ProofSessionEndObserver } from './proof-session-end';

export interface PeriodicPushWiringDeps {
  readonly pushAttempt: (
    sessionId: string,
    branch: string,
    trigger: 'AUTO_PERIODIC',
  ) => Promise<'pushed' | 'up-to-date' | 'unconfirmed'>;
  readonly proofSessionEnd: Pick<ProofSessionEndObserver, 'beginAttempt'>;
  readonly verifySession: () => Promise<'active' | 'ended'>;
  /** Re-arms the periodic loop (it stopped itself on `session-ended`, or a submit paused it). */
  readonly resume: () => void;
  /** Stops the periodic loop. */
  readonly stop: () => void;
  readonly log: { readonly warn: (message: string) => void };
  readonly now?: () => number;
  readonly minConfirmIntervalMs?: number;
}

export interface PeriodicPushWiring {
  /** The `push` of the periodic loop: maps a proof-reported end of the session to `session-ended`. */
  push(context: {
    readonly sessionId: string;
    readonly branch: string;
  }): Promise<PeriodicPushResult>;
  /** The `onSessionEnded` of the periodic loop. */
  onSessionEnded(context: { readonly sessionId: string }): void;
  /**
   * A SUBMIT of this session started: the loop stops and, from now on, the end of the session is the
   * expected outcome, not an error.
   */
  submitStarted(sessionId: string): void;
  /**
   * The SUBMIT finished. When it did not submit, the session is not over because of it: the loop is
   * re-armed and checks for itself.
   */
  submitFinished(sessionId: string, submitted: boolean): void;
  /**
   * Runs a SUBMIT inside that bracket. Looking up the session to silence is best effort: when the
   * lookup fails (an unrelated storage error) the SUBMIT still runs, only without the silencing.
   */
  runSubmit<T>(
    lookupSessionId: () => Promise<string | undefined>,
    run: () => Promise<T>,
    wasSubmitted: (outcome: T) => boolean,
  ): Promise<T>;
}

/**
 * The decisions around the periodic push that the Electron shell must not get wrong, kept out of
 * `index.ts` so they are testable: where the "session ended" signal comes from, how it is confirmed
 * (rate-limited) and when it is ignored because a SUBMIT is the reason the session ends.
 */
export function createPeriodicPushWiring(deps: PeriodicPushWiringDeps): PeriodicPushWiring {
  const confirm = createSessionEndConfirmer({
    verifySession: deps.verifySession,
    resume: deps.resume,
    log: deps.log,
    ...(deps.now === undefined ? {} : { now: deps.now }),
    ...(deps.minConfirmIntervalMs === undefined
      ? {}
      : { minIntervalMs: deps.minConfirmIntervalMs }),
  });
  const submits = new Map<string, 'submitting' | 'submitted'>();

  const wiring: PeriodicPushWiring = {
    async push({ sessionId, branch }) {
      const reportedEnd = deps.proofSessionEnd.beginAttempt(sessionId);
      const outcome = await deps.pushAttempt(sessionId, branch, 'AUTO_PERIODIC');
      // The relay answers 401 when the device proof says the session ended and Git only reports
      // "could not read Username": the proof bridge knows the real reason, for this attempt only.
      return outcome === 'unconfirmed' && reportedEnd() ? 'session-ended' : outcome;
    },

    onSessionEnded({ sessionId }) {
      if (submits.has(sessionId)) {
        deps.log.warn('session end ignored: a submit is in progress or already delivered');
        return;
      }
      void confirm();
    },

    submitStarted(sessionId) {
      submits.set(sessionId, 'submitting');
      deps.stop();
    },

    submitFinished(sessionId, submitted) {
      if (submitted) {
        submits.set(sessionId, 'submitted');
        return;
      }
      submits.delete(sessionId);
      deps.resume();
    },

    async runSubmit(lookupSessionId, run, wasSubmitted) {
      const sessionId = await lookupSessionId().catch(() => undefined);
      if (sessionId !== undefined) wiring.submitStarted(sessionId);
      let submitted = false;
      try {
        const outcome = await run();
        submitted = wasSubmitted(outcome);
        return outcome;
      } finally {
        if (sessionId !== undefined) wiring.submitFinished(sessionId, submitted);
      }
    },
  };
  return wiring;
}
