import {
  authorIdentityOf,
  buildLaunchUri,
  logoutSigningText,
  normalizePairingCode,
  parseLaunchUri,
  type ExchangeResponse,
  type LaunchUriRejection,
  type Result,
  err,
  ok,
} from '@tpi/contracts';
import type { ConsentDocument, ConsentTextPort } from './ports/consent-text';
import type { DeviceCryptoPort } from './ports/device-crypto';
import type { SecureStoragePort, StoredSession } from './ports/secure-storage';
import type { SessionApiPort } from './ports/session-api';
import { describePairingFailure } from './session-errors';
import type { ServerClock } from './server-clock';
import {
  pairingFailure,
  type PairingFailure,
  type PairingPhase,
  type SessionState,
  type SessionStateStore,
} from './session-state';
import type { SessionTokenKeeper } from './session-token-keeper';
import { m } from './messages/index';

export interface PairingFlowDeps {
  readonly api: SessionApiPort;
  readonly storage: SecureStoragePort;
  readonly crypto: DeviceCryptoPort;
  readonly consentText: ConsentTextPort;
  readonly serverClock: ServerClock;
  readonly state: SessionStateStore;
  readonly keeper: SessionTokenKeeper;
  /** A random UUID, used once at first run (DSK-003). */
  readonly newInstallId: () => string;
  readonly appVersion: string;
  readonly os: string;
  readonly onWarning?: (message: string) => void;
}

/** What a launch link can be refused for besides being malformed. */
export type BeginRejection =
  | LaunchUriRejection
  | 'session-active'
  | 'busy'
  | 'blocked'
  /** A pairing waits for the student (consent or retry): a newer link must not replace its code. */
  | 'pairing-pending'
  /** A typed code that is not 8 symbols of the code alphabet. */
  | 'invalid-code';

/**
 * `7KQ2-M9XP` -> `7K••-••XP`: enough for the student to tell two codes apart, not enough to use
 * one. Codes of four characters or fewer are masked entirely.
 */
export function maskPairingCode(code: string): string {
  const chars = Array.from(code);
  return chars
    .map((char, index) =>
      char === '-' || (chars.length > 4 && (index < 2 || index >= chars.length - 2)) ? char : '•',
    )
    .join('');
}

/** The session the exchange opened, without its token. */
export type PairedSession = StoredSession;

export type PairingOutcome =
  | { readonly ok: true; readonly session: PairedSession }
  | { readonly ok: false; readonly failure: PairingFailure };

export interface PairingFlow {
  /**
   * A launch link arrived: parse it strictly, remember the code and move to the consent step. The
   * code stays inside this object; nothing exposes it afterwards.
   */
  begin(uri: string): Result<void, BeginRejection>;
  /**
   * The student typed the code shown on the web (the link did not open the app). It is normalized
   * and then follows exactly the path of a link, with the same guards (SWF-003).
   */
  beginWithCode(typed: string): Result<void, BeginRejection>;
  /** The consent text to show. Never touches the network. */
  consent(): Promise<ConsentDocument>;
  /** The student accepted: exchange the code and persist the session. */
  accept(): Promise<PairingOutcome>;
  /** The student declined: end the flow. NO request is made (DSK-004). */
  decline(): void;
}

/**
 * Pairing: link -> consent -> exchange -> persist (DSK-001, DSK-003, DSK-004).
 *
 * Order matters: the consent is shown BEFORE anything is sent; a new Ed25519 key is generated for
 * every pairing and only the public key leaves the machine; the `installId` is created once and
 * reused; the key, token and session are stored only after a successful exchange; and the token
 * keeper starts only after they are stored.
 */
export function createPairingFlow(deps: PairingFlowDeps): PairingFlow {
  const warn = deps.onWarning ?? (() => undefined);
  let pendingCode: string | undefined;

  const pairingState = (phase: PairingPhase, failure?: PairingFailure): SessionState => ({
    kind: 'pairing',
    phase,
    ...(failure === undefined ? {} : { failure }),
    ...(pendingCode === undefined ? {} : { codeHint: maskPairingCode(pendingCode) }),
  });

  async function installId(): Promise<string> {
    const existing = await deps.storage.getInstallId();
    if (existing !== undefined) {
      return existing;
    }
    const created = deps.newInstallId();
    await deps.storage.setInstallId(created);
    return created;
  }

  function fail(failure: PairingFailure): PairingOutcome {
    if (failure.action === 'update-app') {
      pendingCode = undefined;
      deps.state.set({ kind: 'blocked', appVersion: deps.appVersion });
    } else if (failure.retryable) {
      deps.state.set(pairingState('retry', failure));
    } else {
      pendingCode = undefined;
      deps.state.set({ kind: 'unpaired', failure });
    }
    return { ok: false, failure };
  }

  const localFailure = (type: string, message: () => string): PairingFailure =>
    pairingFailure({ type, action: 'none', retryable: false }, message);

  async function persist(
    response: ExchangeResponse,
    privateKey: string,
    publicKey: string,
    consentVersion: string,
  ) {
    const { sessionToken, ...exchanged } = response;
    const session = { ...exchanged, consentVersion };
    await deps.storage.setDeviceKey({ publicKey, privateKey });
    await deps.storage.setSessionToken(sessionToken);
    await deps.storage.setSession(session);
    return session;
  }

  async function wipePartial(): Promise<void> {
    for (const wipe of [
      () => deps.storage.clearSessionToken(),
      () => deps.storage.clearSession(),
      () => deps.storage.clearDeviceKey(),
    ]) {
      try {
        await wipe();
      } catch {
        warn('Could not wipe partially stored session data.');
      }
    }
  }

  const flow: PairingFlow = {
    begin(uri) {
      const current = deps.state.get();
      if (current.kind === 'active') {
        return err('session-active');
      }
      if (current.kind === 'blocked') {
        return err('blocked');
      }
      if (current.kind === 'pairing' && current.phase === 'exchanging') {
        return err('busy');
      }
      if (current.kind === 'pairing') {
        // `consent` or `retry`: the student is deciding about a code. Replacing it silently would
        // make them accept the consent for a code they did not see.
        return err('pairing-pending');
      }
      const parsed = parseLaunchUri(uri);
      if (!parsed.ok) {
        return err(parsed.error.reason);
      }
      pendingCode = parsed.value.code;
      deps.state.set(pairingState('consent'));
      return ok(undefined);
    },

    beginWithCode(typed) {
      const code = normalizePairingCode(typed);
      if (code === undefined) {
        return err('invalid-code');
      }
      return flow.begin(buildLaunchUri(code));
    },

    consent: () => deps.consentText.current(),

    decline() {
      const state = deps.state.get();
      if (state.kind === 'pairing' && state.phase !== 'exchanging') {
        pendingCode = undefined;
        deps.state.set({ kind: 'unpaired' });
      }
    },

    async accept() {
      const state = deps.state.get();
      const code = pendingCode;
      if (code === undefined || state.kind !== 'pairing' || state.phase === 'exchanging') {
        return {
          ok: false,
          failure: localFailure('no-pending-pairing', () =>
            m('pairingFlow.no-hay-ninguna-vinculacion-en'),
          ),
        };
      }
      deps.state.set(pairingState('exchanging'));

      let consent: ConsentDocument;
      let id: string;
      try {
        consent = await deps.consentText.current();
        id = await installId();
      } catch {
        return fail(
          localFailure('storage-unavailable', () => m('pairingFlow.la-app-no-pudo-leer')),
        );
      }

      let keyPair: ReturnType<DeviceCryptoPort['generateKeyPair']>;
      try {
        keyPair = deps.crypto.generateKeyPair();
      } catch {
        // Nothing was sent: the code is intact and the student can try again.
        warn('The device key pair could not be generated.');
        return fail(
          pairingFailure({ type: 'unexpected', action: 'retry', retryable: true }, () =>
            m('pairingFlow.la-app-no-pudo-crear'),
          ),
        );
      }

      let result: Awaited<ReturnType<SessionApiPort['exchange']>>;
      try {
        result = await deps.api.exchange({
          code,
          devicePublicKey: keyPair.publicKey,
          installId: id,
          consent: {
            version: consent.version,
            // Stamped with the server's time estimate, so a wrong PC clock does not make the backend
            // reject an acceptance that "happens in the future".
            acceptedAt: new Date(deps.serverClock.nowMs()).toISOString(),
            textHash: consent.textHash,
          },
          appVersion: deps.appVersion,
          os: deps.os,
        });
      } catch {
        // The port promises values, not exceptions. If one breaks that promise the request may or
        // may not have reached the server, so the code is treated as possibly spent.
        warn('The exchange failed unexpectedly.');
        return fail(
          pairingFailure({ type: 'unexpected', action: 'request-new-code', retryable: false }, () =>
            m('pairingFlow.algo-salio-mal-al-conectar'),
          ),
        );
      }
      // The `Date` header is untrusted (see `ServerClock`): only a success and the `consent-required`
      // refusal (a clock problem by definition) may correct the estimate, never a gateway page.
      if (
        result.serverDateMs !== undefined &&
        (result.ok || (result.error.kind === 'problem' && result.error.slug === 'consent-required'))
      ) {
        if (!deps.serverClock.observe(result.serverDateMs)) {
          warn('The server time was ignored because it differs too much from this computer.');
        }
      }
      if (!result.ok) {
        return fail(describePairingFailure(result.error));
      }

      let session: PairedSession;
      try {
        session = await persist(
          result.value,
          keyPair.privateKey,
          keyPair.publicKey,
          consent.version,
        );
      } catch {
        // The code is spent and a session exists on the server that nobody holds: close it now.
        let logoutRequest: { signedAt: string; signature: string } | undefined;
        try {
          const signedAt = new Date(deps.serverClock.nowMs()).toISOString();
          logoutRequest = {
            signedAt,
            signature: deps.crypto.sign(
              keyPair.privateKey,
              logoutSigningText(result.value.sessionId, signedAt),
            ),
          };
        } catch {
          warn('The unpersisted session could not be signed for logout.');
        }
        await wipePartial();
        if (logoutRequest !== undefined) {
          void deps.api.logout(result.value.sessionId, logoutRequest).catch(() => undefined);
        }
        return fail(
          localFailure('storage-unavailable', () =>
            m('pairingFlow.no-se-pudo-guardar-la-keychain'),
          ),
        );
      }

      pendingCode = undefined;
      // Absence is tolerated, never invented: the workspace keeps its default identity and the
      // student sees an explicit notice. The desktop never recomputes the email.
      if (authorIdentityOf(session.repo) === undefined) {
        warn(
          'The pairing did not include the author identity, so new commits will use the workspace default until a pairing provides it.',
        );
      }
      deps.keeper.start({
        sessionId: session.sessionId,
        token: result.value.sessionToken,
        expiresAtMs: Date.parse(session.expiresAt),
      });
      deps.state.set({
        kind: 'active',
        sessionId: session.sessionId,
        expiresAt: session.expiresAt,
        renewal: 'ok',
        branch: session.repo.branch,
      });
      return { ok: true, session };
    },
  };
  return flow;
}
