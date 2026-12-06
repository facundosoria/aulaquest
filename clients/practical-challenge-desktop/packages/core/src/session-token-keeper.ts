import { refreshSigningText } from '@tpi/contracts';
import {
  DEFAULT_BACKOFF,
  DEFAULT_QUICK_RETRY,
  backoffDelayMs,
  quickRetryDelayMs,
  type BackoffPolicy,
  type QuickRetryPolicy,
} from './backoff';
import { SessionEndedError, SessionTokenUnavailableError } from './errors';
import type { DeviceCryptoPort } from './ports/device-crypto';
import type { Schedule } from './ports/scheduler';
import type { SecureStoragePort } from './ports/secure-storage';
import type { SessionApiPort, SessionApiResult, SessionCredentials } from './ports/session-api';
import { classifyRefreshError } from './session-errors';
import type { ServerClock } from './server-clock';
import type { SessionLostReason, SessionStateStore } from './session-state';

/** Renewal happens at this fraction of the token lifetime or this long before expiry, whichever is earlier. */
export const RENEWAL_FRACTION = 0.75;
export const RENEWAL_LEAD_MS = 5 * 60_000;
/**
 * Floor between two renewals: short tokens and tokens capped by the end of the attempt must not
 * spin. It is clamped to half of the remaining life of the token, so a token of 30 s or less is
 * still renewed before it expires.
 */
export const MIN_RENEWAL_INTERVAL_MS = 30_000;
/** The server accepts a renewal signed within this distance of its own clock (SES-006, +-2 minutes). */
export const SIGNING_WINDOW_MS = 2 * 60_000;

export interface SessionTokenKeeperDeps {
  readonly api: SessionApiPort;
  readonly storage: SecureStoragePort;
  readonly crypto: DeviceCryptoPort;
  readonly serverClock: ServerClock;
  readonly state: SessionStateStore;
  readonly schedule: Schedule;
  /** Returns a number in `[0, 1)`. */
  readonly random: () => number;
  /** Reported in the `blocked` state when the backend refuses this app version. */
  readonly appVersion: string;
  readonly backoff?: BackoffPolicy;
  /** Retries after a lost answer (network error or timeout), before the normal backoff. */
  readonly quickRetry?: QuickRetryPolicy;
  readonly minRenewalIntervalMs?: number;
  /** Diagnostics only; never receives a token, key or code. */
  readonly onWarning?: (message: string) => void;
}

export interface ActiveSession {
  readonly sessionId: string;
  /** MUST NOT be logged. */
  readonly token: string;
  readonly expiresAtMs: number;
}

export type RefreshOutcome =
  | { readonly kind: 'renewed'; readonly expiresAt: string }
  /** Failed temporarily; another attempt is scheduled and the token was kept. */
  | { readonly kind: 'retry-scheduled'; readonly delayMs: number }
  /**
   * The gateway reports the renewal route as not deployed (`route-not-found`). Not a lost session:
   * the token is kept and the next check is scheduled slowly (at the backoff cap).
   */
  | { readonly kind: 'service-not-available'; readonly delayMs: number }
  | { readonly kind: 'lost'; readonly reason: SessionLostReason }
  | { readonly kind: 'blocked' }
  /** Nothing to renew, or the keeper was stopped while the call was in flight. */
  | { readonly kind: 'stopped' };

export type RestoreResult = { readonly restored: boolean };

export interface SessionTokenKeeper {
  /** Starts keeping `session` renewed (after an exchange). Replaces any previous one. */
  start(session: ActiveSession): void;
  /** Reattaches to the session found in secure storage after a restart (DSK-012). */
  restore(): Promise<RestoreResult>;
  /** Renews now, outside the schedule. Concurrent calls share one request. */
  refreshNow(): Promise<RefreshOutcome>;
  /**
   * Stops renewing and waits only for a renewal that is already writing to storage, so a late
   * answer can never put a token back after a logout. Returns what the session held, if anything,
   * so a logout can still notify the backend with the latest token.
   */
  stop(): Promise<(SessionCredentials & { readonly signedAtMs: number }) | undefined>;
  /**
   * The current token, valid for at least `minValidityMs` more (measured on the server clock):
   * renews first, sharing any renewal in flight, when it expires sooner. The in-memory accessor of
   * the repository provisioning port (DSK-018, P6): the token is never stored by the caller.
   * Rejects with `SessionEndedError` once the session is no longer active (logout, lost, blocked,
   * nothing paired), and with `SessionTokenUnavailableError` while it is active but a token with
   * that validity cannot be had right now (renewal failed temporarily, or the server cannot extend it).
   */
  token(minValidityMs: number): Promise<string>;
  /**
   * Ends the held session as `lost(reason)` when something other than a renewal learned it is over
   * (the repository provisioner got a 401 with a session-ended reason, DSK-018): wipes the token and
   * the device key, stops renewing and moves the state to `lost`, so the student is offered to open
   * the web (DSK-006). Does nothing when there is no session.
   */
  markLost(reason: SessionLostReason): Promise<void>;
}

/**
 * Keeps the session token alive (DSK-006, SES-006): renews before it expires, signing each renewal
 * with the device key, and reacts to failures by `type`.
 *
 * - Schedule: at 75% of the remaining lifetime or 5 minutes before expiry, whichever is earlier.
 * - A LOST ANSWER (network error, timeout) is retried quickly first: the server may have rotated the
 *   token, and the previous one stays valid only for a short overlap. Three attempts of 1-5 s with
 *   jitter, using the same token and a strictly later `signedAt`, then the normal backoff. The
 *   proper fix is server-side idempotency of a repeated `signedAt` (a backend finding).
 * - Temporary failures (network, `rate-limited`, `service-overloaded`, `assessment-disabled`, any
 *   429 or 503 including the gateway's `too-many-attempts` and `service-unavailable`, 502/504,
 *   gateway auth errors such as `not-authenticated`, anything unknown) keep the token and retry with
 *   exponential backoff and full jitter, honoring `Retry-After` (IDE-019, capped). They never wipe
 *   anything.
 * - `route-not-found` from the gateway (route not deployed) keeps the token, reports
 *   `service-not-available` and probes again only at the backoff cap.
 * - `signature-invalid` is treated as a clock problem: the failed response already corrected the
 *   server clock estimate, so the retry signs with the corrected time.
 * - `session-revoked`, `session-expired`, `session-token-invalid` end the session: the keeper stops,
 *   wipes the token and device key (not the `installId`) and moves the state to `lost`.
 */
export function createSessionTokenKeeper(deps: SessionTokenKeeperDeps): SessionTokenKeeper {
  const backoff = deps.backoff ?? DEFAULT_BACKOFF;
  const quickRetry = deps.quickRetry ?? DEFAULT_QUICK_RETRY;
  const minInterval = deps.minRenewalIntervalMs ?? MIN_RENEWAL_INTERVAL_MS;
  const warn = deps.onWarning ?? (() => undefined);

  let current: { sessionId: string; token: string; expiresAtMs: number } | undefined;
  /** Bumped by `start` and `stop`: an answer that arrives for an older epoch is discarded. */
  let epoch = 0;
  let cancelTimer: (() => void) | undefined;
  let inFlight: { readonly epoch: number; readonly promise: Promise<RefreshOutcome> } | undefined;
  let persisting: Promise<void> | undefined;
  let failures = 0;
  /** Consecutive network-level failures; the first few are retried quickly. */
  let networkStreak = 0;
  let lastSignedAtMs = 0;

  const clearTimer = (): void => {
    cancelTimer?.();
    cancelTimer = undefined;
  };

  /** Delay to the next renewal measured on the server clock. */
  const normalDelayMs = (expiresAtMs: number): number => {
    const life = expiresAtMs - deps.serverClock.nowMs();
    return Math.max(0, Math.min(life * RENEWAL_FRACTION, life - RENEWAL_LEAD_MS));
  };

  /**
   * The floor between renewals, never more than half of the remaining life: a token that lives
   * as long as the floor (or less) would otherwise expire exactly when its renewal fires.
   */
  const renewalFloorMs = (expiresAtMs: number): number =>
    Math.max(0, Math.min(minInterval, (expiresAtMs - deps.serverClock.nowMs()) / 2));

  const scheduleIn = (delayMs: number): void => {
    clearTimer();
    cancelTimer = deps.schedule(() => {
      cancelTimer = undefined;
      void refreshNow();
    }, delayMs);
  };

  const setRenewal = (renewal: 'ok' | 'retrying'): void => {
    const state = deps.state.get();
    if (state.kind === 'active' && state.renewal !== renewal) {
      deps.state.set({ ...state, renewal });
    }
  };

  async function wipeSession(): Promise<void> {
    for (const wipe of [
      () => deps.storage.clearSessionToken(),
      () => deps.storage.clearSession(),
      () => deps.storage.clearDeviceKey(),
    ]) {
      try {
        await wipe();
      } catch {
        warn('Could not wipe part of the stored session.');
      }
    }
  }

  async function endSession(reason: SessionLostReason): Promise<RefreshOutcome> {
    const sessionId = current?.sessionId;
    epoch += 1;
    clearTimer();
    current = undefined;
    await wipeSession();
    deps.state.set({ kind: 'lost', reason, ...(sessionId === undefined ? {} : { sessionId }) });
    return { kind: 'lost', reason };
  }

  async function persistRenewal(token: string, expiresAt: string): Promise<void> {
    try {
      await deps.storage.setSessionToken(token);
      const stored = await deps.storage.getSession();
      if (stored !== undefined) {
        await deps.storage.setSession({ ...stored, expiresAt });
      }
    } catch {
      // The new token is held in memory and keeps working; only a restart would miss it.
      warn('The renewed token could not be saved to secure storage.');
    }
  }

  /**
   * The `Date` header is untrusted (see `ServerClock`): it is used only from a successful renewal
   * and from the `signature-invalid` refusal, whose purpose is to correct the clock. Gateway and
   * proxy errors never move the estimate.
   */
  function learnServerTime(result: SessionApiResult<unknown>): void {
    if (result.serverDateMs === undefined) {
      return;
    }
    const evidence =
      result.ok || classifyRefreshError(result.error).kind === 'retry-after-clock-sync';
    if (evidence && !deps.serverClock.observe(result.serverDateMs)) {
      warn('The server time was ignored because it differs too much from this computer.');
    }
  }

  async function doRefresh(myEpoch: number): Promise<RefreshOutcome> {
    const session = current;
    if (session === undefined) {
      return { kind: 'stopped' };
    }

    let signature: string;
    let signedAt: string;
    try {
      const key = await deps.storage.getDeviceKey();
      // Stopped (logout, a new pairing, a block) while the key was being read: this renewal belongs
      // to a session that is gone. A missing key here is the logout's wipe, not a broken session,
      // and acting on it would end whatever session replaced this one.
      if (epoch !== myEpoch) {
        return { kind: 'stopped' };
      }
      if (key === undefined) {
        warn('The device key is missing; the session cannot be renewed.');
        return await endSession('token-invalid');
      }
      const serverNowMs = Math.trunc(deps.serverClock.nowMs());
      // A floor beyond the signing window of the server clock cannot come from a renewal the server
      // accepted: it was signed with a PC clock that ran ahead and was refused as "in the future".
      // Keeping it would make every retry sign a future time again and fail forever.
      if (lastSignedAtMs > serverNowMs + SIGNING_WINDOW_MS) {
        lastSignedAtMs = 0;
      }
      // Strictly later than the previous renewal, as the server requires (SES-006).
      const signedAtMs = Math.max(serverNowMs, lastSignedAtMs + 1);
      lastSignedAtMs = signedAtMs;
      signedAt = new Date(signedAtMs).toISOString();
      signature = deps.crypto.sign(key.privateKey, refreshSigningText(session.sessionId, signedAt));
    } catch {
      warn('The renewal could not be signed.');
      return retryLater(myEpoch);
    }

    const result = await deps.api.refresh(
      { sessionId: session.sessionId, token: session.token },
      { signedAt, signature },
    );
    learnServerTime(result);
    if (epoch !== myEpoch) {
      return { kind: 'stopped' };
    }

    if (result.ok) {
      const expiresAtMs = Date.parse(result.value.expiresAt);
      session.token = result.value.sessionToken;
      session.expiresAtMs = expiresAtMs;
      failures = 0;
      networkStreak = 0;
      persisting = persistRenewal(result.value.sessionToken, result.value.expiresAt);
      await persisting;
      if (epoch !== myEpoch) {
        return { kind: 'stopped' };
      }
      const state = deps.state.get();
      if (state.kind === 'active') {
        deps.state.set({ ...state, expiresAt: result.value.expiresAt, renewal: 'ok' });
      }
      // Never faster than the floor: a token shorter than the lead time (or one the server cannot
      // extend because the attempt is about to end) would otherwise be renewed in a tight loop.
      scheduleIn(Math.max(normalDelayMs(expiresAtMs), renewalFloorMs(expiresAtMs)));
      return { kind: 'renewed', expiresAt: result.value.expiresAt };
    }

    const decision = classifyRefreshError(result.error);
    if (result.error.kind !== 'network') {
      networkStreak = 0;
    }
    switch (decision.kind) {
      case 'lost':
        return endSession(decision.reason);
      case 'blocked':
        epoch += 1;
        clearTimer();
        current = undefined;
        deps.state.set({ kind: 'blocked', appVersion: deps.appVersion });
        return { kind: 'blocked' };
      case 'retry-after-clock-sync':
        return retryLater(myEpoch);
      case 'service-not-available':
        return serviceNotAvailable(myEpoch);
      case 'retry':
        return result.error.kind === 'network'
          ? retryAfterLostAnswer(myEpoch)
          : retryLater(myEpoch, decision.retryAfterSec);
    }
  }

  /**
   * The request may have reached the server even though no answer came back: a renewal that did
   * would have rotated the token, and the previous one is accepted only for a short overlap. The
   * first attempts therefore come quickly (jittered 1-5 s), with the old token and a later
   * `signedAt`; after that the normal capped backoff applies.
   */
  function retryAfterLostAnswer(myEpoch: number): RefreshOutcome {
    networkStreak += 1;
    if (networkStreak > quickRetry.attempts) {
      return retryLater(myEpoch);
    }
    if (epoch !== myEpoch) {
      return { kind: 'stopped' };
    }
    const delayMs = quickRetryDelayMs(quickRetry, deps.random);
    setRenewal('retrying');
    scheduleIn(delayMs);
    return { kind: 'retry-scheduled', delayMs };
  }

  function retryLater(myEpoch: number, retryAfterSec?: number): RefreshOutcome {
    if (epoch !== myEpoch) {
      return { kind: 'stopped' };
    }
    const delayMs = backoffDelayMs(failures, backoff, deps.random, retryAfterSec);
    failures += 1;
    setRenewal('retrying');
    scheduleIn(delayMs);
    return { kind: 'retry-scheduled', delayMs };
  }

  /** Route not deployed: no fast retries, no failure counting, and the token stays untouched. */
  function serviceNotAvailable(myEpoch: number): RefreshOutcome {
    if (epoch !== myEpoch) {
      return { kind: 'stopped' };
    }
    warn('The assessment service is not available behind the gateway; probing again later.');
    setRenewal('retrying');
    scheduleIn(backoff.capMs);
    return { kind: 'service-not-available', delayMs: backoff.capMs };
  }

  async function guardedRefresh(myEpoch: number): Promise<RefreshOutcome> {
    try {
      return await doRefresh(myEpoch);
    } catch {
      // A bug or an adapter that broke its contract must not leave the session without renewals.
      warn('The renewal failed unexpectedly.');
      return retryLater(myEpoch);
    }
  }

  function refreshNow(): Promise<RefreshOutcome> {
    if (inFlight?.epoch === epoch) {
      return inFlight.promise;
    }
    const myEpoch = epoch;
    const entry = {
      epoch: myEpoch,
      promise: guardedRefresh(myEpoch).finally(() => {
        if (inFlight === entry) {
          inFlight = undefined;
        }
      }),
    };
    inFlight = entry;
    return entry.promise;
  }

  return {
    start(session) {
      epoch += 1;
      clearTimer();
      failures = 0;
      networkStreak = 0;
      // The replay rule is per session on the server: a new session starts without a floor.
      lastSignedAtMs = 0;
      current = { ...session };
      scheduleIn(normalDelayMs(session.expiresAtMs));
    },

    async restore() {
      let token: string | undefined;
      let stored: Awaited<ReturnType<SecureStoragePort['getSession']>>;
      let key: Awaited<ReturnType<SecureStoragePort['getDeviceKey']>>;
      try {
        [token, stored, key] = await Promise.all([
          deps.storage.getSessionToken(),
          deps.storage.getSession(),
          deps.storage.getDeviceKey(),
        ]);
      } catch {
        warn('Secure storage could not be read; pairing is required.');
        return { restored: false };
      }
      if (token === undefined && stored === undefined) {
        return { restored: false };
      }
      if (token === undefined || stored === undefined || key === undefined) {
        // Half a session cannot be renewed: clear it so the student pairs again.
        await wipeSession();
        return { restored: false };
      }
      const expiresAtMs = Date.parse(stored.expiresAt);
      if (Number.isNaN(expiresAtMs)) {
        await wipeSession();
        return { restored: false };
      }
      deps.state.set({
        kind: 'active',
        sessionId: stored.sessionId,
        expiresAt: stored.expiresAt,
        renewal: 'ok',
        branch: stored.repo.branch,
      });
      epoch += 1;
      clearTimer();
      failures = 0;
      networkStreak = 0;
      lastSignedAtMs = 0;
      current = { sessionId: stored.sessionId, token, expiresAtMs };
      scheduleIn(normalDelayMs(expiresAtMs));
      return { restored: true };
    },

    refreshNow,

    async token(minValidityMs) {
      // Read fresh every time: the session can end or be replaced while a renewal is in flight.
      const snapshot = (): { readonly token: string; readonly remainingMs: number } | undefined =>
        current === undefined
          ? undefined
          : { token: current.token, remainingMs: current.expiresAtMs - deps.serverClock.nowMs() };

      let held = snapshot();
      if (held === undefined) throw new SessionEndedError();
      if (held.remainingMs >= minValidityMs) return held.token;

      const outcome = await refreshNow();
      if (outcome.kind === 'lost' || outcome.kind === 'blocked' || outcome.kind === 'stopped') {
        throw new SessionEndedError();
      }
      held = snapshot();
      if (held === undefined) throw new SessionEndedError();
      if (outcome.kind !== 'renewed' || held.remainingMs < minValidityMs) {
        throw new SessionTokenUnavailableError();
      }
      return held.token;
    },

    async markLost(reason) {
      if (current === undefined) return;
      await endSession(reason);
    },

    async stop() {
      const held =
        current === undefined
          ? undefined
          : {
              sessionId: current.sessionId,
              token: current.token,
              signedAtMs: lastSignedAtMs,
            };
      epoch += 1;
      clearTimer();
      current = undefined;
      try {
        await persisting;
      } catch {
        // persistRenewal never rejects; this only keeps the rule explicit.
      }
      return held;
    },
  };
}
