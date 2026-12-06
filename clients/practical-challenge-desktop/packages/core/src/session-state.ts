/**
 * What the student should do next after a failure. The renderer picks a button from it.
 */
export type FailureAction = 'request-new-code' | 'retry' | 'update-app' | 'open-web' | 'none';

/**
 * A pairing failure ready to show. `type` is the problem+json slug (or one of the local types
 * `network`, `timeout`, `invalid-response`, `consent-unavailable`, `storage-unavailable`,
 * `unexpected`); `message` is student-friendly text written here, never the server's message.
 */
export interface PairingFailure {
  readonly type: string;
  readonly message: string;
  readonly action: FailureAction;
  readonly retryable: boolean;
  readonly retryAfterSec?: number;
}

/**
 * A failure whose `message` is written again on every read, in the language of that moment: the
 * failure stays in the state while it is on screen, and a language change must reach its text.
 */
export function pairingFailure(
  fields: Omit<PairingFailure, 'message'>,
  message: () => string,
): PairingFailure {
  return Object.defineProperty({ ...fields }, 'message', {
    get: message,
    enumerable: true,
  }) as PairingFailure;
}

/** Why an active session was lost. Always derived from the problem `type`, never from a message. */
export type SessionLostReason =
  | 'revoked'
  /** A new pairing of the same attempt replaced this session (SES-003, decision E). */
  | 'superseded'
  /** An `ADMIN` or `GESTOR` revoked the session (SES-007). */
  | 'revoked-by-admin'
  | 'expired'
  | 'token-invalid'
  | 'attempt-not-active';

export type PairingPhase = 'consent' | 'exchanging' | 'retry';

/**
 * The state machine of the session as the app sees it (DSK-003, DSK-006, DSK-009, DSK-010).
 *
 * - `unpaired`: no session. `failure` carries the last pairing failure, if any.
 * - `pairing`: a valid launch link arrived. `consent` waits for the student, `exchanging` is the
 *   call in flight, `retry` is a retryable failure (the code was not burned).
 * - `active`: a session with a token the app keeps renewed. `renewal` is `retrying` while a renewal
 *   failed temporarily; the old token is still good until `expiresAt`.
 * - `lost`: the backend ended the session (revocation, expiry). No automatic reconnection (decision
 *   B): the student reopens the pairing from the web.
 * - `blocked`: this version of the app is not accepted (`app-version-unsupported`, DSK-010).
 */
export type SessionState =
  | { readonly kind: 'unpaired'; readonly failure?: PairingFailure }
  | {
      readonly kind: 'pairing';
      readonly phase: PairingPhase;
      readonly failure?: PairingFailure;
      /**
       * Which code is being paired, masked (`7K••-••XP`), so the student can tell it from a newer
       * one. Never the whole code.
       */
      readonly codeHint?: string;
    }
  | {
      readonly kind: 'active';
      readonly sessionId: string;
      readonly expiresAt: string;
      readonly renewal: 'ok' | 'retrying';
      /** The branch assigned by the trusted pairing response; never inferred from guest files. */
      readonly branch?: string;
    }
  | { readonly kind: 'lost'; readonly reason: SessionLostReason; readonly sessionId?: string }
  | { readonly kind: 'blocked'; readonly appVersion: string };

export type SessionStateKind = SessionState['kind'];

const ALLOWED: Readonly<Record<SessionStateKind, readonly SessionStateKind[]>> = {
  unpaired: ['unpaired', 'pairing', 'active', 'blocked'],
  pairing: ['pairing', 'unpaired', 'active', 'blocked'],
  active: ['active', 'lost', 'unpaired', 'blocked'],
  lost: ['lost', 'unpaired', 'pairing'],
  blocked: ['blocked', 'unpaired'],
};

export function canTransition(from: SessionStateKind, to: SessionStateKind): boolean {
  return ALLOWED[from].includes(to);
}

export interface SessionStateStore {
  get(): SessionState;
  /** Moves to `next`. Throws on a transition the machine does not allow: that is a bug, not input. */
  set(next: SessionState): void;
  /** Calls `listener` on every change; returns the unsubscribe function. */
  subscribe(listener: (state: SessionState) => void): () => void;
}

export function createSessionStateStore(
  initial: SessionState = { kind: 'unpaired' },
): SessionStateStore {
  let current = initial;
  const listeners = new Set<(state: SessionState) => void>();
  return {
    get: () => current,
    set(next) {
      if (!canTransition(current.kind, next.kind)) {
        throw new Error(`Illegal session state transition: ${current.kind} -> ${next.kind}`);
      }
      current = next;
      for (const listener of [...listeners]) {
        listener(next);
      }
    },
    subscribe(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
  };
}
