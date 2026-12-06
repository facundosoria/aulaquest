/**
 * Identifiers of the "prepare the equipment" tutorial. The tutorial is not an assessment session: it
 * has no backend, no token and no telemetry, and its resources must never be confused with a real
 * session's. Every id carries a prefix only the tutorial uses, so the cleanup can recognise it.
 */

export const TUTORIAL_SESSION_PREFIX = 'tpi-tutorial-';

const HEX_12 = /^[0-9a-f]{12}$/;
const TUTORIAL_SESSION_ID = /^tpi-tutorial-[0-9a-f]{12}$/;
const TUTORIAL_ATTEMPT_KEY = /^a-tutorial-[0-9a-f]{12}$/;
const TUTORIAL_WORKSPACE_VOLUME = /^tpi-ws-a-tutorial-[0-9a-f]{12}(?:\.data)?$/;

export interface TutorialIds {
  readonly sessionId: string;
  readonly attemptKey: string;
  readonly workspaceVolume: string;
}

/**
 * Builds the three ids of one tutorial run from a random 12-character lowercase hex string. The
 * random source is injected so the module stays pure; a value of any other shape is a bug in the
 * caller and throws instead of producing an id the cleanup would not recognise.
 */
export function newTutorialIds(randomHex: () => string): TutorialIds {
  const hex = randomHex();
  if (typeof hex !== 'string' || !HEX_12.test(hex)) {
    throw new RangeError('the tutorial random id must be 12 lowercase hex characters');
  }
  return {
    sessionId: `${TUTORIAL_SESSION_PREFIX}${hex}`,
    attemptKey: `a-tutorial-${hex}`,
    workspaceVolume: `tpi-ws-a-tutorial-${hex}`,
  };
}

export function isTutorialSessionId(id: unknown): id is string {
  return typeof id === 'string' && TUTORIAL_SESSION_ID.test(id);
}

export function isTutorialAttemptKey(key: unknown): key is string {
  return typeof key === 'string' && TUTORIAL_ATTEMPT_KEY.test(key);
}

export function isTutorialWorkspaceVolume(name: unknown): name is string {
  return typeof name === 'string' && TUTORIAL_WORKSPACE_VOLUME.test(name);
}
