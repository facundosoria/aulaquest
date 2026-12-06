import { bySchema, createSessionCall, type HttpSessionApiDeps } from './session-api-http';
import {
  submitPath,
  submitRequestToWire,
  submitResponseFromWire,
  submitResponseSchema,
} from '@tpi/contracts';
import type { SubmitApiPort } from '@tpi/core';

/**
 * The backend reads the Git head, freezes, publishes and dispatches in one request, so the 10 s of the
 * other session routes is too short. The gateway gives up on the upstream after 25 s; waiting 30 s
 * lets its own answer (504) arrive before this client aborts, without leaving the student waiting
 * much longer than the gateway would.
 */
export const SUBMIT_TIMEOUT_MS = 30_000;

/**
 * `SubmitApiPort` over `fetch` (CON-208): a `POST` to the submit route of the attempt, authenticated
 * by the session token (scope `SUBMIT`) and by the device proof in the body (S3-HU16: session id,
 * `signed_at` and signature, in snake_case). It shares the plumbing of the session API
 * (contract and request id headers, as `Authorization: Bearer`, timeout, no redirects,
 * failures as values) and validates the success body with `submitResponseSchema`.
 *
 * Nothing here logs: bodies and tokens never reach a log (DSK-011).
 */
export function createHttpSubmitApi(deps: HttpSessionApiDeps): SubmitApiPort {
  const call = createSessionCall({ ...deps, timeoutMs: deps.timeoutMs ?? SUBMIT_TIMEOUT_MS });
  return {
    submit: ({ token, attemptId, proof }) =>
      call(submitPath(attemptId), { token, body: submitRequestToWire(proof) }, (body) =>
        bySchema(submitResponseSchema)(submitResponseFromWire(body)),
      ),
  };
}
