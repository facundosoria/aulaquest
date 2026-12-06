import type { DeadlineUploadClaim, DeadlineUploadRequestBody } from '@tpi/contracts';
import type { SessionApiResult } from './session-api';

/**
 * What the deadline-only upload route needs: the session token (scope `SUBMIT`), the attempt and the
 * device proof of the sealed commit.
 */
export interface DeadlineUploadClaimRequest {
  /** Sent as `Authorization: Bearer`. MUST NOT be logged. */
  readonly token: string;
  /** The attempt of the session; the backend refuses any other (`access-denied`). */
  readonly attemptId: string;
  /**
   * The session, the sealed commit and the signature of its device key. The text the device signed
   * names the attempt, the session and the commit, so a manual submit proof cannot be replayed here.
   */
  readonly proof: DeadlineUploadRequestBody;
}

/**
 * Client of the deadline-only upload route. It reserves one immutable `(attempt, session, sha)` and
 * reports the end of the window in which that one commit may be delivered; it never extends editing,
 * tutoring or ordinary Git writes and it never grants a second commit. Like `SubmitApiPort`, every
 * call resolves: failures are values, an adapter never rejects for an HTTP or network problem.
 */
export interface DeadlineUploadApiPort {
  /** `POST /assessment/attempts/{attemptId}/deadline-upload`. Idempotent for the same sealed sha. */
  claimUpload(request: DeadlineUploadClaimRequest): Promise<SessionApiResult<DeadlineUploadClaim>>;
}
