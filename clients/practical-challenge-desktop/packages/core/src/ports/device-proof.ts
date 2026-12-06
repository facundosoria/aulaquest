import type { SessionApiResult, SessionCredentials } from './session-api';
import type { GitChallenge } from '@tpi/contracts';
import type { SessionTokenAccessor } from './repository-provisioner';

/**
 * Git device-proof credential bridge (Corte D1). The private key stays under custody and signs ONLY
 * a single-use challenge the backend issues for this session or installation, with a TTL. The bridge
 * never signs arbitrary text and exposes no endpoint the student can choose. When the custody (the
 * key, the session or the agent that holds it) is absent, it fails closed.
 *
 * The challenge route follows the backend Git v2 contract. Its concrete HTTP details live in one
 * adapter behind `GitChallengeApiPort` (see `@tpi/contracts` `device-proof`).
 */

export interface GitChallengeApiPort {
  /**
   * `POST {private}/assessment/sessions/{sessionId}/git/challenge` with an assessment Bearer token.
   * Resolves for HTTP and network problems (`ok: false`); it never rejects for them.
   */
  challenge(credentials: SessionCredentials): Promise<SessionApiResult<GitChallenge>>;
}

/**
 * Custody handle of one paired session. The ONLY message it can sign is the backend-issued
 * challenge: there is no general-purpose signing method on this port.
 */
export interface DeviceProofCustody {
  /** Server-issued id of the registered device key (lowercase hex SHA-256). */
  readonly keyId: string;
  /** The installation id of the session; the proof header must equal it. */
  readonly installId: string;
  /** Ed25519 signature, base64, of the UTF-8 bytes of the challenge. Nothing else is signable. */
  signChallenge(challenge: string): string;
}

export interface DeviceKeyCustody {
  /**
   * The custody of the paired session, or `undefined` when there is no device key or session (or the
   * agent that holds them is absent). `undefined` makes the bridge fail closed: no proof is produced.
   */
  forSession(sessionId: string): Promise<DeviceProofCustody | undefined>;
}

/** Why no proof was produced. The caller fails the Git request closed on any of these. */
export type DeviceProofFailure =
  /** No device key, session or signing agent: fail closed. */
  | { readonly kind: 'signer-absent' }
  /** The session is over (lost, revoked, logged out). */
  | { readonly kind: 'session-ended' }
  /** The challenge route could not be reached or answered. */
  | { readonly kind: 'unavailable'; readonly retryAfterSec?: number }
  /** The challenge was unknown, expired, replayed or unusable. */
  | { readonly kind: 'challenge-invalid' };

export type DeviceProofResult =
  | { readonly ok: true; readonly headers: DeviceProofHeaders }
  | { readonly ok: false; readonly failure: DeviceProofFailure };

/** The three proof headers of a Git Smart HTTP request. */
export interface DeviceProofHeaders {
  readonly 'X-Assessment-Challenge-Id': string;
  readonly 'X-Assessment-Install-Id': string;
  readonly 'X-Assessment-Device-Proof': string;
}

export interface DeviceProofBridgeDeps {
  /** The challenge route, behind one substitutable adapter. */
  readonly challenges: GitChallengeApiPort;
  /** In-memory token accessor of the session: asked per use, never kept. */
  readonly credentials: SessionTokenAccessor;
  /** The custody of the device key, in the main process; absent → fail closed. */
  readonly custody: DeviceKeyCustody;
  /** Monotonic-ish wall clock in ms; injected so TTL is testable. */
  readonly now: () => number;
  /**
   * A challenge that expires within this many ms is refused, so a proof that would be stale by the
   * time the Git request reaches the proxy is never produced. Default 5 s.
   */
  readonly minimumValidityMs?: number;
  /** How many single-use challenge ids to remember against replay. Default 256. */
  readonly replayWindow?: number;
}

export interface DeviceProofBridge {
  /**
   * The proof headers for a Git request of `sessionId`, or a typed failure. It takes no URL, path,
   * text or header from the caller: the only message it ever signs is the challenge the backend
   * issued for this session, and it never reuses a challenge id.
   */
  proofHeaders(sessionId: string): Promise<DeviceProofResult>;
  /** Checks key custody without requesting a challenge or signing anything. */
  signerReady(sessionId: string): Promise<boolean>;
}
