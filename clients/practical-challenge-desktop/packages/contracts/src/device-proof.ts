import { z } from 'zod';
import { API_BASE_PATH } from './pairing';

/**
 * Wire shape of the Git device-proof challenge in the backend Git v2 contract. The private route
 * requires an assessment Bearer credential and returns a single-use challenge in snake_case.
 */

/** `POST {private}/assessment/sessions/{sessionId}/git/challenge` (GIT-018, CON-209). */
export const gitChallengePath = (sessionId: string): string =>
  `${API_BASE_PATH}/assessment/sessions/${encodeURIComponent(sessionId)}/git/challenge`;

/** The three proof headers required on a Git Smart HTTP request. */
export const GIT_PROOF_HEADERS = {
  challengeId: 'X-Assessment-Challenge-Id',
  installId: 'X-Assessment-Install-Id',
  proof: 'X-Assessment-Device-Proof',
} as const;

export const gitChallengeSchema = z.object({
  /** Server-issued id of the single-use challenge; consumed once. */
  challengeId: z.string().min(1).max(256),
  /** The exact bytes to sign, UTF-8. Never chosen by the client. */
  challenge: z.string().min(1).max(8192),
  expiresAt: z.iso.datetime(),
});
export type GitChallenge = z.output<typeof gitChallengeSchema>;

/** Maps the snake_case answer of the Git challenge route to the camelCase model. */
export function gitChallengeFromWire(body: unknown): unknown {
  if (typeof body !== 'object' || body === null) return body;
  const record = body as Record<string, unknown>;
  return {
    challengeId: record['challenge_id'],
    challenge: record['challenge'],
    expiresAt: record['expires_at'],
  };
}
