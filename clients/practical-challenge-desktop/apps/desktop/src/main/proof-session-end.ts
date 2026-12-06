import { MIN_RENEWAL_INTERVAL_MS, type DeviceProofBridge } from '@tpi/core';

/**
 * Remembers when the Git device-proof bridge answered `session-ended` for a session. The Git relay
 * turns that failure into a 401, which Git reports as "could not read Username": the push only sees
 * `unconfirmed`. This observer carries the real reason to whoever ran the push, without changing what
 * the bridge answers or how the relay replies.
 *
 * A report only counts for the push attempt that was running when it happened: each attempt asks for
 * its own window with `beginAttempt`, so an older report (a submit, a clone, the student's own Git)
 * can never explain a later, unrelated failure such as a network blip.
 */
export interface ProofSessionEndObserver {
  /** Same bridge, same answers; a `session-ended` failure is noted on the way out. */
  observe(bridge: DeviceProofBridge): DeviceProofBridge;
  /**
   * Opens the window of one push attempt. The returned function is called once the attempt failed
   * and says whether the bridge reported `session-ended` for `sessionId` since that start.
   */
  beginAttempt(sessionId: string): () => boolean;
}

export function createProofSessionEndObserver(): ProofSessionEndObserver {
  let clock = 0;
  const lastReport = new Map<string, number>();
  return {
    observe: (bridge) => ({
      signerReady: (sessionId) => bridge.signerReady(sessionId),
      async proofHeaders(sessionId) {
        const result = await bridge.proofHeaders(sessionId);
        if (!result.ok && result.failure.kind === 'session-ended') {
          clock += 1;
          lastReport.set(sessionId, clock);
        }
        return result;
      },
    }),
    beginAttempt(sessionId) {
      clock += 1;
      const startedAt = clock;
      return () => (lastReport.get(sessionId) ?? 0) > startedAt;
    },
  };
}

/** Confirming the end forces a token renewal; this keeps it from running on every failed push. */
export const SESSION_END_CONFIRM_MIN_INTERVAL_MS = 10 * MIN_RENEWAL_INTERVAL_MS;

export interface SessionEndConfirmation {
  readonly verifySession: () => Promise<'active' | 'ended'>;
  /** Re-arms the periodic push: the end was not confirmed. */
  readonly resume: () => void;
  readonly log: { readonly warn: (message: string) => void };
  readonly now?: () => number;
  /** Least time between two forced renewals; defaults to `SESSION_END_CONFIRM_MIN_INTERVAL_MS`. */
  readonly minIntervalMs?: number;
}

/**
 * The periodic push stopped because the device proof said the session ended. A refused proof is a
 * claim; the token renewal is the authority. An ended session moves to `lost` by itself (the setup
 * then tears its containers down and the periodic context goes inactive), so nothing is done here.
 * A session that still stands, or that cannot be checked right now, resumes the loop: a transient
 * failure must never end the periodic push for good. One log line for the stop, one for a resume.
 *
 * The renewal is forced, so it is rate-limited: within `minIntervalMs` of the previous check the loop
 * resumes without asking again (the next failure after the interval is checked for real).
 */
export function createSessionEndConfirmer(deps: SessionEndConfirmation): () => Promise<void> {
  const now = deps.now ?? (() => Date.now());
  const minIntervalMs = deps.minIntervalMs ?? SESSION_END_CONFIRM_MIN_INTERVAL_MS;
  let lastCheckAt: number | undefined;
  return async () => {
    deps.log.warn('session ended: stopping periodic push');
    if (lastCheckAt !== undefined && now() - lastCheckAt < minIntervalMs) {
      deps.log.warn('session end was checked recently; resuming periodic push without a new check');
      deps.resume();
      return;
    }
    lastCheckAt = now();
    let verdict: 'active' | 'ended';
    try {
      verdict = await deps.verifySession();
    } catch {
      verdict = 'active';
    }
    if (verdict === 'active') {
      deps.log.warn('session end was not confirmed; resuming periodic push');
      deps.resume();
    }
  };
}
