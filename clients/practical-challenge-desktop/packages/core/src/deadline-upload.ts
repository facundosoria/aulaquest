import { deadlineUploadSigningText, type DeadlineUploadRequestBody } from '@tpi/contracts';
import type { DeviceCryptoPort } from './ports/device-crypto';
import type { SecureStoragePort } from './ports/secure-storage';
import type { ServerClock } from './server-clock';

/** The token is used for a single claim call, so it only has to outlive the request. */
export const DEADLINE_UPLOAD_MIN_TOKEN_VALIDITY_MS = 30_000;

/** The commit the app sealed at cutoff, with the attempt and session that own it. */
export interface SealedDeadlineCommit {
  readonly attemptId: string;
  readonly sessionId: string;
  readonly commitSha: string;
}

export interface DeadlineUploadSignerDeps {
  readonly storage: Pick<SecureStoragePort, 'getDeviceKey' | 'getSession'>;
  readonly crypto: DeviceCryptoPort;
  /** The backend accepts the signing time within ±2 minutes of ITS clock, not the computer's. */
  readonly serverClock: ServerClock;
}

/**
 * The device proof of a deadline upload: `"tpi-assessment-deadline-upload\n" + attemptId + "\n" +
 * sessionId + "\n" + commitSha + "\n" + signedAt`, signed with the paired device key and a `signedAt`
 * taken from the server clock like the renewal, the logout and the manual submit.
 *
 * The text names the attempt, the session and the exact commit, so the signature cannot be reused for
 * a manual submit or for another delivery, and a device a newer pairing replaced cannot claim the
 * window. `undefined` when the stored session is not `sessionId` (a new pairing replaced it while the
 * app was sealing) or the key is gone: the app can no longer prove it is the current device.
 */
export function createDeadlineUploadSigner(
  deps: DeadlineUploadSignerDeps,
): (sealed: SealedDeadlineCommit) => Promise<DeadlineUploadRequestBody | undefined> {
  return async ({ attemptId, sessionId, commitSha }) => {
    const [stored, key] = await Promise.all([
      deps.storage.getSession(),
      deps.storage.getDeviceKey(),
    ]);
    if (stored?.sessionId !== sessionId || key === undefined) return undefined;
    const signedAt = new Date(deps.serverClock.nowMs()).toISOString();
    return {
      sessionId,
      commitSha,
      signedAt,
      signature: deps.crypto.sign(
        key.privateKey,
        deadlineUploadSigningText(attemptId, sessionId, commitSha, signedAt),
      ),
    };
  };
}
