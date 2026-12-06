import { z } from 'zod';
import { API_BASE_PATH, signatureSchema } from './pairing';

/**
 * Wire shape of the desktop submit route (CON-208, HU-25), as the backend implements it
 * (`AttemptSubmitController`, `docs/app_doc/assessment-session.md#submit-route`).
 *
 * The client never sends a sha: the server reads the head of the delivery branch itself. The private
 * route uses the session token as a Bearer credential and needs the `SUBMIT` scope. Since S3-HU16 the
 * body proves the submit comes from the device of the attempt's CURRENT session: the session id and a
 * fresh signature of the paired device key, like the renewal and the logout. A device replaced by a
 * newer pairing is refused even while its token lives (`session-revoked`, reason `SUPERSEDED`).
 */

/** `POST` route of the submit; the `attemptId` must be the attempt of the session. */
export const submitPath = (attemptId: string): string =>
  `${API_BASE_PATH}/assessment/attempts/${encodeURIComponent(attemptId)}/submit`;

/** First line of what the app signs to submit, so a submit signature is good for nothing else. */
export const SUBMIT_SIGNED_PREFIX = 'tpi-assessment-submit\n';

/**
 * The exact UTF-8 text signed with the device key to submit:
 * `"tpi-assessment-submit\n" + sessionId + "\n" + signedAt`, with `signedAt` exactly as sent.
 */
export function submitSigningText(sessionId: string, signedAt: string): string {
  return `${SUBMIT_SIGNED_PREFIX}${sessionId}\n${signedAt}`;
}

/** Body of the submit: which session submits, and its device's proof. */
export const submitRequestSchema = z.object({
  /** The session of the app; the backend refuses any session but the current one of the attempt. */
  sessionId: z.guid(),
  /** ISO-8601 instant, signed exactly as sent; the backend accepts it within ±2 minutes. */
  signedAt: z.iso.datetime(),
  signature: signatureSchema,
});
export type SubmitRequestBody = z.output<typeof submitRequestSchema>;

/**
 * The freeze of the attempt. `200` for the first call and for the repeated ones: `alreadyFrozen`
 * tells them apart, and the app treats `true` as a success that shows the existing freeze.
 */
export const submitResponseSchema = z.object({
  attemptId: z.string().min(1),
  /** The head of the delivery branch the server froze. Absent when the freeze has none. */
  submittedSha: z.string().min(1).optional(),
  /** `MANUAL` for this route, `AUTO_DEADLINE` when the deadline job froze the attempt first. */
  mode: z.string().min(1),
  /** The instant of the freeze. Absent when the backend has no stored instant for it. */
  frozenAt: z.iso.datetime().optional(),
  alreadyFrozen: z.boolean(),
  /**
   * Evaluation status of this call's hand-over to the Sandbox (for example `PARTIAL_PENDING`), or
   * `DISPATCH_FAILED` when it could not be handed over (the attempt stays frozen). Absent when
   * `alreadyFrozen` is `true`.
   */
  dispatchStatus: z.string().min(1).optional(),
  /** The delivery was recorded after the academic deadline (a late delivery). Absent on an older server. */
  late: z.boolean().optional(),
});
export type SubmitResponse = z.output<typeof submitResponseSchema>;
