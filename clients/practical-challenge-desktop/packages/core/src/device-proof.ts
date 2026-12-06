import { SessionEndedError } from './errors';
import type {
  DeviceProofBridge,
  DeviceProofBridgeDeps,
  DeviceProofFailure,
} from './ports/device-proof';
import type { SessionApiError } from './ports/session-api';

const DEFAULT_MIN_VALIDITY_MS = 5_000;
const DEFAULT_REPLAY_WINDOW = 256;
/** The Git request is immediate; a token valid for a minute is enough to present it. */
const TOKEN_MIN_VALIDITY_MS = 60_000;

function mapApiError(error: SessionApiError): DeviceProofFailure {
  if (error.kind === 'network') return { kind: 'unavailable' };
  if (error.kind === 'invalid-response') return { kind: 'challenge-invalid' };
  if (error.status === 401 || error.status === 403) return { kind: 'session-ended' };
  return {
    kind: 'unavailable',
    ...(error.retryAfterSec === undefined ? {} : { retryAfterSec: error.retryAfterSec }),
  };
}

/**
 * Credential bridge of the Git device proof (Corte D1). It asks the backend for a single-use
 * challenge bound to this session, signs EXACTLY that challenge with the custody handle and returns
 * the three proof headers. It fails closed (no headers, no signature) when the custody is absent,
 * when the challenge is expired, already used or unusable, and it never accepts a message, a path or
 * a URL from the caller: the only text it signs is the challenge the backend issued.
 */
export function createDeviceProofBridge(deps: DeviceProofBridgeDeps): DeviceProofBridge {
  const minimumValidityMs = deps.minimumValidityMs ?? DEFAULT_MIN_VALIDITY_MS;
  const replayWindow = deps.replayWindow ?? DEFAULT_REPLAY_WINDOW;
  /** Single-use challenge ids seen, so a replayed challenge is refused before signing. */
  const used = new Set<string>();

  return {
    async signerReady(sessionId) {
      try {
        return (await deps.custody.forSession(sessionId)) !== undefined;
      } catch {
        return false;
      }
    },
    async proofHeaders(sessionId) {
      // Custody first: a missing key, session or signing agent fails closed before any network call.
      let custody;
      try {
        custody = await deps.custody.forSession(sessionId);
      } catch {
        return { ok: false, failure: { kind: 'signer-absent' } };
      }
      if (custody === undefined) return { ok: false, failure: { kind: 'signer-absent' } };

      let token: string;
      try {
        token = await deps.credentials.token(TOKEN_MIN_VALIDITY_MS);
      } catch (error) {
        return {
          ok: false,
          failure:
            error instanceof SessionEndedError
              ? { kind: 'session-ended' }
              : { kind: 'unavailable' },
        };
      }

      const answer = await deps.challenges.challenge({ sessionId, token });
      if (!answer.ok) return { ok: false, failure: mapApiError(answer.error) };
      const { challengeId, challenge, expiresAt } = answer.value;

      if (used.has(challengeId)) return { ok: false, failure: { kind: 'challenge-invalid' } };
      const expiry = Date.parse(expiresAt);
      if (!Number.isFinite(expiry) || expiry - deps.now() < minimumValidityMs) {
        return { ok: false, failure: { kind: 'challenge-invalid' } };
      }

      let proof: string;
      try {
        proof = custody.signChallenge(challenge);
      } catch {
        return { ok: false, failure: { kind: 'signer-absent' } };
      }
      if (proof.trim() === '') return { ok: false, failure: { kind: 'signer-absent' } };

      used.add(challengeId);
      if (used.size > replayWindow) {
        const oldest = used.values().next().value;
        if (oldest !== undefined) used.delete(oldest);
      }
      return {
        ok: true,
        headers: {
          'X-Assessment-Challenge-Id': challengeId,
          'X-Assessment-Install-Id': custody.installId,
          'X-Assessment-Device-Proof': proof,
        },
      };
    },
  };
}
