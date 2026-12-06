import { z } from 'zod';
import { API_BASE_PATH, signatureSchema } from './pairing';

/**
 * Wire shape of the deadline-only upload route (additive): at the academic cutoff the app reserves
 * ONE sealed commit, so a delivery that finishes a few seconds late is still accepted. It is not a
 * general deadline extension: editing, tutoring and ordinary Git writes stay closed, and an
 * `ASSESSMENT` (exam) attempt is never offered the window.
 *
 * The proof is domain separated from the manual submit (CON-208): the signed text names this route,
 * the attempt, the session and the exact commit, so a submit proof, or a proof for another attempt,
 * session or commit, cannot be replayed as a claim. Only the paired device of the attempt's current
 * session can produce it (S3-HU16 rules).
 */

/** `POST` route of the deadline upload; the `attemptId` must be the attempt of the session. */
export const deadlineUploadPath = (attemptId: string): string =>
  `${API_BASE_PATH}/assessment/attempts/${encodeURIComponent(attemptId)}/deadline-upload`;

/** First line of what the app signs, so a deadline-upload signature is good for nothing else. */
export const DEADLINE_UPLOAD_SIGNED_PREFIX = 'tpi-assessment-deadline-upload\n';

/**
 * The exact UTF-8 text signed with the device key to claim the window:
 * `"tpi-assessment-deadline-upload\n" + attemptId + "\n" + sessionId + "\n" + commitSha + "\n" +
 * signedAt`, with every value exactly as sent.
 */
export function deadlineUploadSigningText(
  attemptId: string,
  sessionId: string,
  commitSha: string,
  signedAt: string,
): string {
  return `${DEADLINE_UPLOAD_SIGNED_PREFIX}${attemptId}\n${sessionId}\n${commitSha}\n${signedAt}`;
}

/** Full lowercase Git object id of a sealed commit, as the app's commit adapters produce it. */
export const commitShaSchema = z.string().regex(/^[0-9a-f]{40}$/, 'expected a full commit sha');

/** Body of the claim: which session seals which commit, and its device's proof of both. */
export const deadlineUploadRequestSchema = z.object({
  /** The session of the app; the backend refuses any session but the current one of the attempt. */
  sessionId: z.guid(),
  /** The commit sealed at cutoff. The server reserves this one and refuses a second sha. */
  commitSha: commitShaSchema,
  /** ISO-8601 instant, signed exactly as sent; the backend accepts it within ±2 minutes. */
  signedAt: z.iso.datetime(),
  signature: signatureSchema,
});
export type DeadlineUploadRequestBody = z.output<typeof deadlineUploadRequestSchema>;

/**
 * Answer of the claim: the opaque id that travels with the Git write, and the end of the window
 * during which that one write is authorized. A replay of the same `(attempt, session, sha)` answers
 * the same claim; the app never asks for a new one, so its authority cannot be renewed.
 */
export const deadlineUploadClaimSchema = z.object({
  uploadId: z.string().min(1),
  uploadUntil: z.iso.datetime(),
});
export type DeadlineUploadClaim = z.output<typeof deadlineUploadClaimSchema>;
