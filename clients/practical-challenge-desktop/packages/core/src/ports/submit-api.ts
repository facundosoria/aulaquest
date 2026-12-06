import type { SubmitRequestBody, SubmitResponse } from '@tpi/contracts';
import type { SessionApiResult } from './session-api';

/** What the submit route needs: the session token (scope `SUBMIT`), the attempt and the device proof. */
export interface SubmitRequest {
  /** Sent as `Authorization: Bearer`. MUST NOT be logged. */
  readonly token: string;
  /** The attempt of the session; the backend refuses any other (`access-denied`). */
  readonly attemptId: string;
  /**
   * The session of the app and the signature of its device key (S3-HU16): only the current session
   * of the attempt may submit, so a device a newer pairing replaced is refused.
   */
  readonly proof: SubmitRequestBody;
}

/**
 * Client of the desktop submit route (CON-208). The call carries no sha: the server freezes the head
 * of the delivery branch itself; the body only proves which device submits. Like `SessionApiPort`,
 * every call resolves: failures are values, an adapter never rejects for an HTTP or network problem.
 *
 * Serves: HU-25 (submit from the app), S3-HU16 (only the current session's device submits).
 */
export interface SubmitApiPort {
  /** `POST /assessment/attempts/{attemptId}/submit`. Idempotent: a repeat answers the same freeze. */
  submit(request: SubmitRequest): Promise<SessionApiResult<SubmitResponse>>;
}
