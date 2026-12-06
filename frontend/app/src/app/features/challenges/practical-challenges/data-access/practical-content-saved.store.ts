/**
 * Marker the practical editor leaves in the tab when it saves the content of a challenge.
 * The roadmap wizard uses it when the editor hands the challenge back, including a browser
 * back or a reload, where the navigation history state is not available.
 */
const KEY_PREFIX = 'practical-challenge:content-saved:';

/**
 * Builds the storage key of the marker of a challenge.
 * @param challengeId challenge identifier
 * @returns the storage key
 */
export const practicalContentSavedKey = (challengeId: string): string =>
  `${KEY_PREFIX}${challengeId}`;

const FROZEN_PREFIX = 'practical-challenge:revision-frozen:';

/**
 * Builds the storage key of the marker that says the last committed revision was frozen.
 * @param challengeId challenge identifier
 * @returns the storage key
 */
export const practicalRevisionFrozenKey = (challengeId: string): string =>
  `${FROZEN_PREFIX}${challengeId}`;

/**
 * Marks the last committed revision of a challenge as frozen (published), so nobody freezes it twice.
 * A later save clears it.
 * @param challengeId challenge identifier
 */
export const markPracticalRevisionFrozen = (challengeId: string): void => {
  try {
    sessionStorage.setItem(practicalRevisionFrozenKey(challengeId), 'true');
  } catch {
    // Without storage the revision may be frozen again, which the engine tolerates.
  }
};

/**
 * Whether the last committed revision of a challenge was already frozen in this tab.
 * @param challengeId challenge identifier
 * @returns true when no commit landed since the last freeze
 */
export const isPracticalRevisionFrozen = (challengeId: string): boolean => {
  try {
    return sessionStorage.getItem(practicalRevisionFrozenKey(challengeId)) === 'true';
  } catch {
    return false;
  }
};

/**
 * Marks the content of a challenge as saved in this tab.
 * @param challengeId challenge identifier
 */
export const markPracticalContentSaved = (challengeId: string): void => {
  try {
    sessionStorage.setItem(practicalContentSavedKey(challengeId), 'true');
    // A new commit makes the last frozen revision stale: it must be frozen again.
    sessionStorage.removeItem(practicalRevisionFrozenKey(challengeId));
  } catch {
    // A disabled storage only costs the hand-back hint; the save itself already landed.
  }
};

/**
 * Whether the practical editor saved the content of a challenge in this tab.
 * @param challengeId challenge identifier
 * @returns true when the editor reported a successful save
 */
export const isPracticalContentSaved = (challengeId: string): boolean => {
  try {
    return sessionStorage.getItem(practicalContentSavedKey(challengeId)) === 'true';
  } catch {
    return false;
  }
};
