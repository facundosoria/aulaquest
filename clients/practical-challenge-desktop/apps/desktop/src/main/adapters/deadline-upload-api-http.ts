import {
  deadlineUploadClaimFromWire,
  deadlineUploadClaimSchema,
  deadlineUploadPath,
  deadlineUploadRequestToWire,
} from '@tpi/contracts';
import type { DeadlineUploadApiPort } from '@tpi/core';
import { bySchema, createSessionCall, type HttpSessionApiDeps } from './session-api-http';

/**
 * The claim only reserves the sealed commit and answers the end of the window, which is lighter than
 * the manual submit. It may still snapshot the remote fallback head before enabling the write, which
 * is a provider read, so 15 s lets that answer arrive; a timeout is safe because the route answers
 * the same claim for the same `(attempt, session, sha)` and the app retries only that sealed sha.
 */
export const DEADLINE_UPLOAD_TIMEOUT_MS = 15_000;

/**
 * `DeadlineUploadApiPort` over `fetch`: a `POST` to the deadline-upload route of the attempt,
 * authenticated by the session token (scope `SUBMIT`) and by the device proof in the body (session,
 * sealed commit, `signed_at` and signature, in snake_case). It shares the plumbing of the session API
 * (contract and request id headers, `Authorization: Bearer`, timeout, no redirects, failures as
 * values) and validates the claim with `deadlineUploadClaimSchema`.
 *
 * Nothing here logs: bodies, tokens and proofs never reach a log (DSK-011).
 */
export function createHttpDeadlineUploadApi(deps: HttpSessionApiDeps): DeadlineUploadApiPort {
  const call = createSessionCall({
    ...deps,
    timeoutMs: deps.timeoutMs ?? DEADLINE_UPLOAD_TIMEOUT_MS,
  });
  return {
    claimUpload: ({ token, attemptId, proof }) =>
      call(
        deadlineUploadPath(attemptId),
        { token, body: deadlineUploadRequestToWire(proof) },
        (body) => bySchema(deadlineUploadClaimSchema)(deadlineUploadClaimFromWire(body)),
      ),
  };
}
