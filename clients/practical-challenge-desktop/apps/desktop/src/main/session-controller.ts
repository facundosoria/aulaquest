import {
  describeLinkRejection,
  describeLostReason,
  type AssessmentSession,
  type SealedDeadlineCommit,
  type SecureStoragePort,
  type SessionState,
  type SessionStateStore,
  type SessionTokenAccessor,
  type StoredSession,
} from '@tpi/core';
import type {
  DeadlineUploadRequestBody,
  SessionLifecycleStatus,
  SubmitRequestBody,
} from '@tpi/contracts';
import type { CodeEntryView, ConsentView, LogoutView, SessionView } from '../shared/ipc';
import { keyIdOf } from './adapters/node-device-crypto';
import { DEADLINE_RECEIPT_EXTRA_MS } from './deadline-submit-workflow';
import { m } from '@tpi/core';

/**
 * Maps the core state to what the renderer may see: the lost state gets its student text, and a
 * pairing failure is copied to plain data with its text written now, in the current language.
 */
export function toSessionView(state: SessionState): SessionView {
  if (state.kind === 'lost') {
    return {
      kind: 'lost',
      reason: state.reason,
      message: describeLostReason(state.reason),
      ...(state.sessionId === undefined ? {} : { sessionId: state.sessionId }),
    };
  }
  if ((state.kind === 'unpaired' || state.kind === 'pairing') && state.failure !== undefined) {
    return { ...state, failure: { ...state.failure } };
  }
  return state;
}

export interface SessionControllerDeps {
  readonly session: AssessmentSession;
  readonly storage: Pick<SecureStoragePort, 'getSession' | 'getSessionToken' | 'getDeviceKey'>;
  /**
   * Throws unless the requirement checks passed (DSK-002). The renderer disables the button, but
   * the main process does not trust that.
   */
  readonly assertChecksPassed: () => void;
  readonly onWarning?: (message: string) => void;
  /**
   * Which sessions already submitted their attempt. A session that did is not resumed: the backend may
   * keep it alive, but its environment can no longer be prepared.
   */
  readonly submittedSessions?: { readonly isSubmitted: (sessionId: string) => Promise<boolean> };
  /**
   * Reads the lifecycle of the stored session from the server. Its `closeReason` tells that the attempt
   * was closed (submitted from another place, or timed out) even though the local ledger does not know it.
   */
  readonly lifecycle?: {
    readonly status: (credentials: {
      readonly sessionId: string;
      readonly token: string;
    }) => Promise<
      | {
          readonly ok: true;
          readonly value: {
            readonly closeReason?: string | null | undefined;
            readonly sessionState?: SessionLifecycleStatus['sessionState'] | null | undefined;
            readonly deadlineUploadUntil?: string | null | undefined;
            readonly submission?: SessionLifecycleStatus['submission'] | undefined;
          };
        }
      | { readonly ok: false }
    >;
  };
  /** Sends the telemetry still pending of a session; run before a closed session is ended locally. */
  readonly flushTelemetry?: (sessionId: string) => Promise<unknown>;
}

export interface SessionController {
  /** Reattaches to a stored session, if there is one (DSK-012). */
  start(): Promise<void>;
  /**
   * A `tpi-assessment://` link reached the app (second instance, `open-url` or the command line).
   * Only a strictly valid `pair` link has an effect; anything else is dropped with a notice.
   * A link that arrives while the stored session is still being restored waits for the restore to
   * finish, so it meets the real state (an active session answers `session-active`) instead of
   * racing it.
   * While a session is active the answer is not immediate: the session is first checked with the server
   * (it may have ended after the app started), so the "ya hay una sesión activa" notice of a session that
   * still stands arrives once that check answers or fails, which can take a network timeout when offline.
   * With no active session the link is handled synchronously.
   */
  launch(uri: string): void;
  /**
   * The student typed the pairing code (SWF-003). Same guards as a link; a code typed while the
   * stored session is being restored waits for the restore. The code never leaves this process.
   */
  submitCode(typed: string): Promise<CodeEntryView>;
  view(): SessionView;
  consent(): Promise<ConsentView>;
  accept(): Promise<SessionView>;
  decline(): SessionView;
  logout(): Promise<LogoutView>;
  /** What the exchange returned (without the token): the input of the environment setup (DSK-016). */
  pairedSession(): Promise<StoredSession | undefined>;
  /**
   * The in-memory token accessor of the repository provisioning port (DSK-018): the current token,
   * renewed first when it is about to expire. It never leaves the main process and nothing keeps it.
   */
  readonly tokens: SessionTokenAccessor;
  /**
   * Asks the server (a renewal) whether the session still stands, after a provisioner said its token
   * was rejected. `ended` when the session was lost, blocked or is gone; anything else (even a
   * renewal that failed for now) leaves it `active`.
   */
  verifySession(): Promise<'active' | 'ended'>;
  /**
   * The repository provisioner learned the session is over (DSK-018): moves it to `lost`, so the
   * student sees the lost-session text with "Open in web" and no Retry (DSK-006).
   */
  markSessionLost(): Promise<void>;
  /** The core state machine of the session, for the setup sequence (the renderer only gets views). */
  readonly state: Pick<SessionStateStore, 'get' | 'subscribe'>;
  /** Main-process-only signing identity for the IDE agent; never exposed through IPC. */
  telemetryCredentials(): Promise<
    | {
        readonly sessionId: string;
        readonly keyId: string;
        readonly privateKeyPkcs8Base64: string;
        readonly heartbeatIntervalSec: number;
        /** Version of the consent accepted at pairing; absent for a build that did not keep it. */
        readonly consentVersion?: string;
      }
    | undefined
  >;
  /** Read by the main-process HTTP transport for each flush so token renewal is observed. */
  sessionToken(): Promise<string | undefined>;
  /**
   * Main-process-only device proof of a submit (S3-HU16): the session id signed with the paired key.
   * `undefined` once the key is gone. Never exposed through IPC.
   */
  signSubmit(sessionId: string): Promise<SubmitRequestBody | undefined>;
  /**
   * Main-process-only device proof of the deadline-only upload: the sealed attempt, session and commit
   * signed with the paired key. `undefined` once that exact session or the key is gone. Never exposed
   * through IPC and never handed to the renderer or the Git process.
   */
  signDeadlineUpload(sealed: SealedDeadlineCommit): Promise<DeadlineUploadRequestBody | undefined>;
  /**
   * Corrects the server clock from the `Date` of a refused submit proof (`signature-invalid`), so the
   * submit can sign again with the server's time. Main process only.
   */
  observeServerTime(serverDateMs: number): void;
  /**
   * Best estimate of the server's current time (epoch ms), anchored to the monotonic clock: the
   * attempt countdown follows it, so moving the PC clock does not change the time left (DSK-006).
   */
  serverNowMs(): number;
  onChange(listener: (view: SessionView) => void): () => void;
  onNotice(listener: (message: string) => void): () => void;
}

/** The use cases of pairing as the Electron shell needs them: no Electron types, fully testable. */
/** How long a confirmation of the stored session by the server is reused before a new link or code asks again. */
const RECENT_CONFIRMATION_MS = 30_000;

/** `close_reason` values that mean the attempt is over and its session cannot be used again. */
const CLOSED_ATTEMPT_REASONS: ReadonlySet<string> = new Set(['SUBMIT', 'TIMEOUT']);

/**
 * Keeps the session while the deadline job may still read its receipt. TIMEOUT or EXPIRED by
 * itself is not the receipt, and waiting a little beyond the upload window grants no write.
 */
function awaitingDeadlineReceipt(
  status: {
    readonly deadlineUploadUntil?: string | null | undefined;
    readonly submission?: SessionLifecycleStatus['submission'] | undefined;
  },
  serverNowMs: number,
): boolean {
  const until = status.deadlineUploadUntil;
  if (until === null || until === undefined) return false;
  if (status.submission !== undefined) return false;
  const untilMs = Date.parse(until);
  return Number.isFinite(untilMs) && serverNowMs < untilMs + DEADLINE_RECEIPT_EXTRA_MS;
}

export function createSessionController(deps: SessionControllerDeps): SessionController {
  const { session } = deps;
  const noticeListeners = new Set<(message: string) => void>();
  const notice = (message: string): void => {
    for (const listener of [...noticeListeners]) {
      listener(message);
    }
  };

  /** The restore in progress, while there is one. Never rejects. */
  let restoring: Promise<void> | undefined;

  /** The check of the stored session in flight, shared by whoever needs it meanwhile. */
  let confirming: Promise<void> | undefined;

  /** When the server last confirmed that the stored session stands; 0 when it has not. */
  let lastConfirmedAt = 0;

  /**
   * The active session already submitted its attempt (the student did not press "Unlink"): the backend
   * may still renew it, so the check with the server does not end it, yet it can only fail to prepare
   * its environment. It is unlinked locally, and the app goes back to pairing with a clear notice, so a
   * new code is redeemed instead of being refused or the old session resumed.
   * @returns whether the session was discarded
   */
  const unlinkIfSubmitted = async (sessionId: string): Promise<boolean> => {
    if (deps.submittedSessions === undefined) return false;
    const submitted = await deps.submittedSessions.isSubmitted(sessionId).catch(() => false);
    if (!submitted) return false;
    deps.onWarning?.('The stored session had already submitted its attempt; it was unlinked.');
    await session.logout.run();
    notice(m('sessionController.tu-intento-anterior-ya-fue'));
    return true;
  };

  /**
   * The server says the attempt of the active session is closed (`SUBMIT` or `TIMEOUT`): the backend keeps
   * such a session ACTIVE for a while, so the renewal would still confirm it, yet its repository can no
   * longer be prepared and a new code would be refused. Pending telemetry is flushed first, then the
   * session is ended locally. A status that cannot be read (offline, rejected token) changes nothing.
   * @returns whether the session was ended
   */
  const endIfAttemptClosed = async (): Promise<boolean> => {
    if (deps.lifecycle === undefined) return false;
    const current = session.state.get();
    if (current.kind !== 'active') return false;
    const token = await deps.storage.getSessionToken().catch(() => undefined);
    if (token === undefined) return false;
    const status = await deps.lifecycle
      .status({ sessionId: current.sessionId, token })
      .catch(() => undefined);
    if (status?.ok !== true) return false;
    const reason = status.value.closeReason;
    const closed =
      CLOSED_ATTEMPT_REASONS.has(reason ?? '') ||
      (status.value.sessionState === 'EXPIRED' && status.value.deadlineUploadUntil != null);
    if (!closed) return false;
    // A manual submission still ends it as before. A timeout alone must not discard the
    // credential while the deadline workflow is waiting for the persisted receipt.
    if (reason !== 'SUBMIT' && awaitingDeadlineReceipt(status.value, session.serverClock.nowMs())) {
      return false;
    }
    await deps.flushTelemetry?.(current.sessionId).catch(() => undefined);
    deps.onWarning?.('The stored session belongs to a closed attempt; it was unlinked.');
    await session.logout.run();
    notice(m('sessionController.tu-intento-anterior-ya-fue'));
    return true;
  };

  // Not `async` on purpose: it hands back the promise of `unlinkIfSubmitted` without extra ticks.
  const discardSubmittedSession = (): Promise<boolean> => {
    const current = session.state.get();
    return current.kind === 'active'
      ? unlinkIfSubmitted(current.sessionId)
      : Promise.resolve(false);
  };

  /**
   * At launch the stored session is judged BEFORE `restore()` and before any renewal: `restore()` already
   * moves the state to `active` (which the setup orchestrator observes to prepare the environment) and
   * the renewal rotates the token. A submitted attempt must trigger neither, so it is unlinked straight
   * from the stored id. Reading storage that fails counts as "nothing stored" and the normal restore runs.
   */
  const discardStoredSubmittedSession = async (): Promise<boolean> => {
    if (deps.submittedSessions === undefined) return false;
    const stored = await deps.storage.getSession().catch(() => undefined);
    if (stored === undefined) return false;
    return unlinkIfSubmitted(stored.sessionId);
  };

  const handleLink = (uri: string): void => {
    const result = session.flow.begin(uri);
    if (!result.ok) {
      notice(describeLinkRejection(result.error));
    }
  };

  /**
   * A session that is still stored as active may have ended on the server after the app started: the
   * attempt was submitted and its grace ran out, an admin revoked it or it expired. A new link or code
   * must not be refused for a session that no longer stands, so the stored one is checked with a renewal
   * first; the check does nothing when no session is active, and a renewal that fails for now (offline,
   * 5xx) leaves the session as it was, which keeps the refusal.
   */
  const confirmActiveSessionStands = async (): Promise<void> => {
    if (session.state.get().kind !== 'active') return;
    if (await discardSubmittedSession()) return;
    if (deps.lifecycle !== undefined && (await endIfAttemptClosed())) return;
    // The restore at start just asked the server: a link or code that arrives right after it must not rotate
    // the token again, and two arrivals while a check is in flight share it.
    if (Date.now() - lastConfirmedAt < RECENT_CONFIRMATION_MS) return;
    confirming ??= verifyRestored().finally(() => {
      confirming = undefined;
    });
    await confirming;
  };

  /**
   * A stored session is only a claim until the backend confirms it. A renewal at start answers that:
   * when the session ended (submitted, revoked, expired) its token and key are already wiped by the
   * keeper and the app goes back to the pairing screen, as if nothing had been stored. Containers of
   * that session are removed by the same teardown any ended session gets (the setup observes the
   * state change; the startup scan removes leftovers); the workspace volume is never touched. A
   * renewal that fails for now (offline, 5xx) says nothing: the session stays as it was.
   */
  const verifyRestored = async (): Promise<void> => {
    const outcome = await session.keeper.refreshNow();
    if (outcome.kind !== 'lost') {
      lastConfirmedAt = Date.now();
      return;
    }
    deps.onWarning?.('The stored session had already ended; it was discarded.');
    session.state.set({ kind: 'unpaired' });
    notice(m('sessionController.tu-sesion-anterior-ya-habia'));
  };

  return {
    async start() {
      const restore = discardStoredSubmittedSession()
        .then((discarded) => (discarded ? { restored: false } : session.restore()))
        .then(async ({ restored }) => {
          if (restored) {
            await verifyRestored();
          }
        })
        .catch(() => {
          deps.onWarning?.('The stored session could not be restored.');
        });
      restoring = restore;
      await restore;
      if (restoring === restore) {
        restoring = undefined;
      }
    },

    launch(uri) {
      if (restoring === undefined && session.state.get().kind !== 'active') {
        handleLink(uri);
        return;
      }
      if (restoring === undefined) {
        void confirmActiveSessionStands()
          .catch(() => undefined)
          .then(() => {
            handleLink(uri);
          });
        return;
      }
      // Links held during the restore (which includes the check of the stored session) are handled in
      // arrival order, once it has finished: an ended session is already gone, a live one still refuses.
      void restoring
        .then(confirmActiveSessionStands)
        .catch(() => undefined)
        .then(() => {
          handleLink(uri);
        });
    },

    async submitCode(typed) {
      if (restoring !== undefined) {
        await restoring;
      }
      if (session.state.get().kind === 'active') {
        await confirmActiveSessionStands().catch(() => undefined);
      }
      const result = session.flow.beginWithCode(typed);
      return result.ok
        ? { accepted: true }
        : { accepted: false, message: describeLinkRejection(result.error) };
    },

    view: () => toSessionView(session.state.get()),

    async consent() {
      deps.assertChecksPassed();
      const { version, text } = await session.flow.consent();
      return { version, text };
    },

    async accept() {
      deps.assertChecksPassed();
      await session.flow.accept();
      return toSessionView(session.state.get());
    },

    decline() {
      session.flow.decline();
      return toSessionView(session.state.get());
    },

    logout: () => session.logout.run(),

    pairedSession: () => deps.storage.getSession(),

    tokens: { token: (minValidityMs) => session.keeper.token(minValidityMs) },

    async verifySession() {
      const outcome = await session.keeper.refreshNow();
      return outcome.kind === 'lost' || outcome.kind === 'blocked' || outcome.kind === 'stopped'
        ? 'ended'
        : 'active';
    },

    markSessionLost: () => session.keeper.markLost('token-invalid'),

    signSubmit: (sessionId) => session.signSubmit(sessionId),

    signDeadlineUpload: (sealed) => session.signDeadlineUpload(sealed),

    observeServerTime(serverDateMs) {
      session.serverClock.observe(serverDateMs);
    },

    serverNowMs: () => session.serverClock.nowMs(),

    state: session.state,
    async telemetryCredentials() {
      const [storedSession, deviceKey] = await Promise.all([
        deps.storage.getSession(),
        deps.storage.getDeviceKey(),
      ]);
      if (storedSession === undefined || deviceKey === undefined) return undefined;
      if (keyIdOf(deviceKey.publicKey) !== storedSession.keyId) {
        throw new Error('The stored signing key does not match the paired session.');
      }
      return {
        sessionId: storedSession.sessionId,
        keyId: storedSession.keyId,
        privateKeyPkcs8Base64: deviceKey.privateKey,
        heartbeatIntervalSec: storedSession.heartbeatIntervalSec,
        ...(storedSession.consentVersion === undefined
          ? {}
          : { consentVersion: storedSession.consentVersion }),
        limits: {
          maxBatchBytes: storedSession.limits.maxBatchBytes,
          maxEventsPerBatch: storedSession.limits.maxEventsPerBatch,
          maxPayloadBytes: storedSession.limits.maxPayloadBytes,
        },
      };
    },

    sessionToken: () => deps.storage.getSessionToken(),

    onChange: (listener) =>
      session.state.subscribe((state) => {
        listener(toSessionView(state));
      }),

    onNotice(listener) {
      noticeListeners.add(listener);
      return () => {
        noticeListeners.delete(listener);
      };
    },
  };
}
