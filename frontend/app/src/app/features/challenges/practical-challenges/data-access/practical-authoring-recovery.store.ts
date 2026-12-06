import { DraftStorage } from './workspace-draft.store';

/**
 * Version of the persisted authoring copilot tracking payload. Bumping it
 * invalidates older records instead of reading a shape this build cannot use.
 */
export const PRACTICAL_AUTHORING_TRACKING_VERSION = 1;

/**
 * Non-secret identifier of the last authoring operation started by one teacher
 * on one challenge. It carries no instruction, code, proposal content or token:
 * the backend revalidates the id on every read and answers 404/403 for another
 * teacher or challenge. It only lets the same browser resume an operation that
 * is still generating after a reload; a finished proposal is discovered from the
 * backend without it.
 */
export interface PracticalAuthoringTracking {
  readonly version: number;
  readonly challengeId: string;
  readonly operationId: string;
}

/**
 * Builds the storage key of the copilot tracking record, scoped by user and
 * challenge so another account or challenge never recovers this operation.
 * @param userId current user identifier, or null before the session is known
 * @param challengeId challenge identifier
 * @returns the storage key
 */
export const practicalAuthoringTrackingKey = (userId: string | null, challengeId: string): string =>
  `practical-challenge:authoring-copilot:${encodeURIComponent(
    userId ?? 'anonymous',
  )}:${encodeURIComponent(challengeId)}`;

/**
 * Parses a persisted tracking record, discarding anything this build cannot
 * read and any field beyond the non-secret identifiers.
 * @param raw raw payload read from storage
 * @param challengeId challenge that must own the record
 * @returns the parsed record, or null when it is missing or invalid
 */
export const parsePracticalAuthoringTracking = (
  raw: string | null,
  challengeId: string,
): PracticalAuthoringTracking | null => {
  if (!raw) return null;
  try {
    const parsed: unknown = JSON.parse(raw);
    if (typeof parsed !== 'object' || parsed === null) return null;
    const candidate = parsed as Partial<PracticalAuthoringTracking>;
    if (
      candidate.version !== PRACTICAL_AUTHORING_TRACKING_VERSION ||
      candidate.challengeId !== challengeId ||
      typeof candidate.operationId !== 'string' ||
      candidate.operationId.length === 0
    ) {
      return null;
    }
    return {
      version: PRACTICAL_AUTHORING_TRACKING_VERSION,
      challengeId,
      operationId: candidate.operationId,
    };
  } catch {
    return null;
  }
};

/**
 * Reads the tracking record of one user and challenge.
 * @param storage draft storage
 * @param userId current user identifier, or null before the session is known
 * @param challengeId challenge identifier
 * @returns the stored record, or null when there is none or it is invalid
 */
export const readPracticalAuthoringTracking = (
  storage: DraftStorage,
  userId: string | null,
  challengeId: string,
): PracticalAuthoringTracking | null =>
  parsePracticalAuthoringTracking(
    storage.getItem(practicalAuthoringTrackingKey(userId, challengeId)),
    challengeId,
  );

/**
 * Persists the operation id started by one user on one challenge, ignoring
 * storage failures so a full or disabled storage never breaks the copilot.
 * @param storage draft storage
 * @param userId current user identifier
 * @param challengeId challenge identifier
 * @param operationId operation to recover after a reload
 */
export const writePracticalAuthoringTracking = (
  storage: DraftStorage,
  userId: string | null,
  challengeId: string,
  operationId: string,
): void => {
  try {
    const tracking: PracticalAuthoringTracking = {
      version: PRACTICAL_AUTHORING_TRACKING_VERSION,
      challengeId,
      operationId,
    };
    storage.setItem(practicalAuthoringTrackingKey(userId, challengeId), JSON.stringify(tracking));
  } catch {
    // A failed write only costs the reload recovery; the current session keeps working.
  }
};

/**
 * Removes the tracking record of one user and challenge.
 * @param storage draft storage
 * @param userId current user identifier
 * @param challengeId challenge identifier
 */
export const clearPracticalAuthoringTracking = (
  storage: DraftStorage,
  userId: string | null,
  challengeId: string,
): void => {
  try {
    storage.removeItem(practicalAuthoringTrackingKey(userId, challengeId));
  } catch {
    // Nothing to recover from a failed removal.
  }
};
