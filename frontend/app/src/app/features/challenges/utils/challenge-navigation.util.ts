import { Challenge } from '../types/challenge-response';

/**
 * Challenge handed over by the screen that navigated here (creation hand-off or catalog edit).
 * The title the professor already wrote travels in the router state, so the destination can show
 * it without another request; anything that does not look like a complete challenge is ignored.
 * @param state value of `Location.getState()`, or `null` on a direct visit
 * @param challengeId id the destination route carries; a mismatch discards the hand-over
 */
export function readChallengeFromState(
  state: unknown,
  challengeId: string | undefined,
): Challenge | undefined {
  if (typeof state !== 'object' || state === null || !challengeId) return undefined;
  const candidate = (state as Record<string, unknown>)['challenge'];
  if (typeof candidate !== 'object' || candidate === null) return undefined;
  const challenge = candidate as Record<string, unknown>;
  if (
    challenge['id'] !== challengeId ||
    typeof challenge['title'] !== 'string' ||
    (challenge['type'] !== 'PRACTICAL' && challenge['type'] !== 'THEORETICAL') ||
    !['BASIC', 'MEDIUM', 'ADVANCED'].includes(String(challenge['difficulty'])) ||
    typeof challenge['retries'] !== 'number' ||
    typeof challenge['approvalThreshold'] !== 'number' ||
    typeof challenge['currentVersion'] !== 'number'
  ) {
    return undefined;
  }
  return candidate as Challenge;
}
