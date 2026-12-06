import { submitSigningText, type SubmitRequestBody, type SubmitResponse } from '@tpi/contracts';
import { SessionEndedError } from './errors';
import type { DeviceCryptoPort } from './ports/device-crypto';
import type { SessionTokenAccessor } from './ports/repository-provisioner';
import type { SecureStoragePort } from './ports/secure-storage';
import type { SessionApiError, SessionApiResult } from './ports/session-api';
import type { SubmitApiPort } from './ports/submit-api';
import type { ServerClock } from './server-clock';
import { m, messageIn, type CoreMessageKey, type MessageLocale } from './messages/index';

/** The token is used for a single call, so it only has to outlive the request. */
export const SUBMIT_MIN_TOKEN_VALIDITY_MS = 30_000;

/** Why a submit did not freeze the attempt. The app branches on this, never on a message. */
export type SubmitFailureReason =
  /** The stored session has no attempt id (a backend that does not deliver it yet). */
  | 'no-attempt'
  /** The session is over: lost, revoked, expired or logged out. */
  | 'session-ended'
  /** The delivery branch has no commit (`submission-head-unavailable`): nothing was frozen. */
  | 'nothing-to-submit'
  /**
   * The delivery is beyond the bounds of the Sandbox hand-over (more than 500 files or 5 MiB):
   * either the automatic commit measured it before pushing (nothing was pushed), or the server
   * refused it with `submission-too-large`.
   */
  | 'too-large'
  /** The automatic commit of the working tree failed, so nothing was pushed or submitted. */
  | 'commit-failed'
  /**
   * A folder of the working tree is a separate Git repository (it has its own `.git`): its files
   * would not be part of the delivery, so the automatic commit refused it and nothing was pushed.
   */
  | 'nested-repository'
  /**
   * A refusal known to come before the freeze (`assessment-disabled`, a Git provider problem) or no
   * token: nothing was frozen, trying again may work. A bare 503/429 is NOT this: see `unconfirmed`.
   */
  | 'unavailable'
  /**
   * The server refused the device proof even after the app re-signed it with the server's time: the
   * computer's clock is too far off to correct, or the stored device key is not the one registered at
   * pairing. Nothing was frozen.
   */
  | 'device-unverified'
  /** Assessment telemetry could not be delivered and acknowledged before submit. */
  | 'telemetry-unavailable'
  /** The attempt branch could not be pushed through the Git proxy. */
  | 'push-failed'
  /**
   * The request was sent but its result is unknown (timeout, dropped response, gateway fallback 503,
   * 429, unmapped 5xx): the
   * server may have frozen the attempt. The route is idempotent, so trying again is safe.
   */
  | 'unconfirmed'
  /** The answer did not have the expected shape: the freeze may have happened. */
  | 'unexpected-answer'
  /** Any other refusal. */
  | 'rejected';

export type SubmitOutcome =
  | { readonly kind: 'submitted'; readonly submission: SubmitResponse }
  | {
      readonly kind: 'failed';
      readonly reason: SubmitFailureReason;
      /** Student-friendly text. */
      readonly message: string;
    };

/** Result of the automatic commit that precedes the push of a submit. */
export type WorkingTreeCommitOutcome =
  /**
   * The commit that holds the delivered tree. Present only for a caller that asked for it
   * (`captureSha`): the deadline seal needs the exact commit without a second read of the workspace.
   */
  | { readonly kind: 'committed'; readonly commitSha?: string }
  | { readonly kind: 'clean'; readonly commitSha?: string }
  | {
      readonly kind: 'failed';
      readonly reason: 'commit-failed' | 'too-large' | 'nested-repository';
      /**
       * Largest folders that would have been delivered, biggest first. Present only when the
       * automatic commit measured the tree itself (`too-large`): the student text names them so the
       * oversized delivery points at what to clean up. A server-side `submission-too-large` has none.
       */
      readonly largestFolders?: readonly string[];
    };

export interface SubmitDeps {
  readonly api: SubmitApiPort;
  /** The in-memory token of the active session (renewed first when about to expire). */
  readonly tokens: SessionTokenAccessor;
  /** The attempt the session belongs to, from the stored exchange response. */
  readonly attemptId: () => Promise<string | undefined>;
  /** The id of the paired session, so a call is never shared with another session's. */
  readonly sessionId: () => Promise<string | undefined>;
  /** Flushes all assessment evidence for the paired session; true only after server receipt. */
  readonly flushTelemetry: (sessionId: string) => Promise<boolean>;
  /**
   * Saves everything in the working directory in one commit (nothing to commit is `clean`). Runs
   * before the push so the delivery is what the student has now, not their last manual commit. A
   * `failed` answer stops the submit: a stale commit is never delivered silently.
   */
  readonly commitWorkingTree: (sessionId: string) => Promise<WorkingTreeCommitOutcome>;
  /** Pushes the configured delivery branch through the app-owned Git proxy. */
  readonly pushAttempt: (sessionId: string, branch: string) => Promise<boolean>;
  readonly branch: () => Promise<string | undefined>;
  /**
   * Signs the submit with the device key of the session (S3-HU16). `undefined` when the key is gone
   * (the session was wiped) or belongs to another session: the app can no longer prove it is the
   * current device.
   */
  readonly proof: (sessionId: string) => Promise<SubmitRequestBody | undefined>;
  /**
   * Records the `Date` of a `signature-invalid` answer in the server clock, before the proof is signed
   * again. Like the renewal, that refusal exists to correct the clock (see `ServerClock`).
   */
  readonly observeServerTime: (serverDateMs: number) => void;
}

export interface SubmitSignerDeps {
  readonly storage: Pick<SecureStoragePort, 'getDeviceKey' | 'getSession'>;
  readonly crypto: DeviceCryptoPort;
  /** The backend accepts the signing time within ±2 minutes of ITS clock, not the computer's. */
  readonly serverClock: ServerClock;
}

/**
 * The device proof of a submit (S3-HU16): `"tpi-assessment-submit\n" + sessionId + "\n" + signedAt`
 * signed with the paired device key, `signedAt` taken from the server clock like the renewal and the
 * logout. A new signature per call, so a retry is never refused as stale. `undefined` when the stored
 * session is not `sessionId` (a new pairing replaced it while the submit was flushing or pushing): its
 * key belongs to another session and would only produce a signature the server refuses.
 */
export function createSubmitSigner(
  deps: SubmitSignerDeps,
): (sessionId: string) => Promise<SubmitRequestBody | undefined> {
  return async (sessionId) => {
    const [stored, key] = await Promise.all([
      deps.storage.getSession(),
      deps.storage.getDeviceKey(),
    ]);
    if (stored?.sessionId !== sessionId || key === undefined) return undefined;
    const signedAt = new Date(deps.serverClock.nowMs()).toISOString();
    return {
      sessionId,
      signedAt,
      signature: deps.crypto.sign(key.privateKey, submitSigningText(sessionId, signedAt)),
    };
  };
}

export interface Submit {
  /**
   * Freezes the attempt on the server-resolved head. Never rejects. A call made while another one of
   * the same session and attempt is in flight shares its outcome; a call of another session or
   * attempt never does.
   */
  run(): Promise<SubmitOutcome>;
}

const MESSAGE_KEYS: Readonly<Record<SubmitFailureReason, CoreMessageKey>> = {
  'no-attempt': 'submit.esta-sesion-no-conoce-su',
  'session-ended': 'submit.tu-sesion-termino-asi-que',
  'nothing-to-submit': 'submit.todavia-no-hay-nada-para',
  'too-large': 'submit.tu-entrega-es-demasiado-grande',
  'commit-failed': 'submit.la-app-no-pudo-guardar',
  'nested-repository': 'submit.una-carpeta-dentro-de-tu',
  unavailable: 'submit.el-servidor-no-pudo-recibir',
  'device-unverified': 'submit.el-servidor-no-pudo-comprobar',
  'telemetry-unavailable': 'submit.la-app-no-pudo-enviar',
  'push-failed': 'submit.la-app-no-pudo-subir',
  unconfirmed: 'submit.la-app-no-pudo-confirmar',
  'unexpected-answer': 'submit.el-servidor-respondio-algo-que',
  rejected: 'submit.el-servidor-rechazo-la-entrega',
};

/**
 * The student text of a failed submit, in `locale` or, without it, in the current language of the
 * core. The renderer words it when it draws, so the text follows a language change.
 */
export function describeSubmitFailure(reason: SubmitFailureReason, locale?: MessageLocale): string {
  const key = MESSAGE_KEYS[reason];
  return locale === undefined ? m(key) : messageIn(locale, key);
}

/**
 * The student text of a delivery that is still over the Sandbox bounds after the generated-output
 * exclusions. When the automatic commit measured the tree, it names its largest folders; otherwise
 * (a `submission-too-large` refused by the server) it stays the generic one. Same voice and language
 * as the rest of the catalog.
 */
export function describeTooLargeFailure(
  folders?: readonly string[],
  locale?: MessageLocale,
): string {
  if (folders === undefined || folders.length === 0)
    return describeSubmitFailure('too-large', locale);
  const params = { folders: folders.join(', ') };
  const key = 'submit.tu-entrega-es-demasiado-grande-carpetas';
  return locale === undefined ? m(key, params) : messageIn(locale, key, params);
}

const SESSION_ENDED_SLUGS: readonly string[] = [
  'session-revoked',
  'session-expired',
  'session-token-invalid',
];

/**
 * Problems the backend raises on this route before it resolves the head or freezes the attempt
 * (`AssessmentSubmitService.submit`: the enabled check and the head and tree reads). A client-side
 * list on purpose: a status alone never proves the freeze did not happen.
 */
const PRE_FREEZE_SLUGS: readonly string[] = [
  'assessment-disabled',
  'assessment-not-configured',
  'provider-unavailable',
  'provider-rate-limited',
];

function reasonOf(error: SessionApiError): SubmitFailureReason {
  switch (error.kind) {
    // The request left: a timeout or a dropped response may hide a freeze that already happened.
    case 'network':
      return 'unconfirmed';
    case 'invalid-response':
      return 'unexpected-answer';
    case 'problem':
      // The proof is checked before the freeze, so nothing was submitted. Reached only when the proof
      // signed again with the server's time was refused too (see `attempt`).
      if (error.slug === 'signature-invalid') return 'device-unverified';
      // Any other 401 means the credential is not usable, whatever the problem says (or does not say),
      // including a device a newer pairing replaced (`session-revoked`, reason `SUPERSEDED`).
      if (error.status === 401) return 'session-ended';
      if (error.slug !== undefined && SESSION_ENDED_SLUGS.includes(error.slug)) {
        return 'session-ended';
      }
      if (error.slug === 'submission-head-unavailable') return 'nothing-to-submit';
      if (error.slug === 'submission-too-large') return 'too-large';
      // Only the refusals the backend raises before it freezes anything are "nothing was submitted".
      if (error.slug !== undefined && PRE_FREEZE_SLUGS.includes(error.slug)) return 'unavailable';
      // Any other 429/5xx may come after the server froze the attempt (head read, freeze, dispatch):
      // the gateway turns an upstream 500/502/503/504 into its own `service-unavailable` 503 even when
      // the freeze is already committed, and a bodyless 503 says nothing either.
      return error.status >= 500 || error.status === 429 ? 'unconfirmed' : 'rejected';
  }
}

const isStaleProof = (error: SessionApiError): boolean =>
  error.kind === 'problem' && error.slug === 'signature-invalid';

const failed = (reason: SubmitFailureReason, message?: string): SubmitOutcome => ({
  kind: 'failed',
  reason,
  message: message ?? describeSubmitFailure(reason),
});

/**
 * Submit from the app (CON-208, HU-25), happy path: one call to the submit route with the session
 * token. The call carries no sha; the server freezes the head of the delivery branch and hands it to
 * the Sandbox. The body is the device proof of S3-HU16 (the session id signed with the paired key),
 * so only the current session's device submits. The route is idempotent, so a repeat
 * (`alreadyFrozen`) is a success that shows the existing freeze.
 *
 * The signed telemetry buffer is flushed and acknowledged, then everything in the working directory
 * is saved in an automatic commit, then the attempt branch is pushed, before CON-208. The commit and
 * the push are done by the app, so the student never needs `git add`, `git commit` or `git push`:
 * what is delivered is what the working directory holds NOW, because the pushed ref is the student's
 * current HEAD (the automatic commit, even when it sits on another local branch) uploaded to the
 * delivery branch (`main`). If the commit fails, or the tree is beyond the Sandbox bounds, the submit
 * stops before pushing: a stale commit is never delivered silently. No retry: a failure is a value
 * the student sees, and pressing Submit again is the retry.
 */
export function createSubmit(deps: SubmitDeps): Submit {
  async function attempt(attemptId: string, sessionId: string | undefined): Promise<SubmitOutcome> {
    let branch: string | undefined;
    try {
      branch = await deps.branch();
    } catch {
      return failed('no-attempt');
    }
    if (sessionId === undefined || branch === undefined || branch.trim() === '') {
      return failed('no-attempt');
    }
    try {
      if (!(await deps.flushTelemetry(sessionId))) return failed('telemetry-unavailable');
    } catch {
      return failed('telemetry-unavailable');
    }
    try {
      const commit = await deps.commitWorkingTree(sessionId);
      if (commit.kind === 'failed') {
        return failed(
          commit.reason,
          commit.reason === 'too-large'
            ? describeTooLargeFailure(commit.largestFolders)
            : undefined,
        );
      }
    } catch {
      return failed('commit-failed');
    }
    try {
      if (!(await deps.pushAttempt(sessionId, branch))) return failed('push-failed');
    } catch {
      return failed('push-failed');
    }
    let token: string;
    try {
      token = await deps.tokens.token(SUBMIT_MIN_TOKEN_VALIDITY_MS);
    } catch (error) {
      return failed(error instanceof SessionEndedError ? 'session-ended' : 'unavailable');
    }

    /** One signed call; a reason when it fails on this side, the answer otherwise. */
    const signAndSend = async (): Promise<
      SubmitFailureReason | SessionApiResult<SubmitResponse>
    > => {
      let proof: SubmitRequestBody | undefined;
      try {
        proof = await deps.proof(sessionId);
      } catch {
        return 'unavailable';
      }
      if (proof === undefined) return 'session-ended';
      try {
        return await deps.api.submit({ token, attemptId, proof });
      } catch {
        return 'unconfirmed';
      }
    };

    let result = await signAndSend();
    // A stale proof (`signature-invalid`, the clock more than ±2 min from the server's) is refused
    // before the freeze. The server clock may never have been corrected in this run (a session
    // restored at startup is not renewed until its token is about to expire), and every retry would
    // sign the same wrong time, so the refusal corrects the clock and the proof is signed ONCE again.
    if (typeof result !== 'string' && !result.ok && isStaleProof(result.error)) {
      if (result.serverDateMs !== undefined) {
        try {
          deps.observeServerTime(result.serverDateMs);
        } catch {
          // The second proof is signed with the previous estimate and the server judges it.
        }
      }
      result = await signAndSend();
    }
    if (typeof result === 'string') return failed(result);
    return result.ok
      ? { kind: 'submitted', submission: result.value }
      : failed(reasonOf(result.error));
  }

  /** The calls in flight by session and attempt, so a double click (or two windows) is one request. */
  const inFlight = new Map<string, Promise<SubmitOutcome>>();
  return {
    async run() {
      let attemptId: string | undefined;
      let sessionId: string | undefined;
      try {
        [attemptId, sessionId] = await Promise.all([deps.attemptId(), deps.sessionId()]);
      } catch {
        return failed('no-attempt');
      }
      if (attemptId === undefined) return failed('no-attempt');

      const key = JSON.stringify([sessionId, attemptId]);
      let pending = inFlight.get(key);
      if (pending === undefined) {
        pending = attempt(attemptId, sessionId).finally(() => {
          inFlight.delete(key);
        });
        inFlight.set(key, pending);
      }
      return pending;
    },
  };
}
