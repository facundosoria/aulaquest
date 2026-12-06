import { describe, expect, it } from 'vitest';
import { ideResourceNames } from '../adapters/docker-ide-provider';
import {
  TUTORIAL_SESSION_PREFIX,
  isTutorialAttemptKey,
  isTutorialSessionId,
  isTutorialWorkspaceVolume,
  newTutorialIds,
} from './tutorial-ids';

const HEX = '0123456789ab';

describe('newTutorialIds', () => {
  it('derives the session, attempt and workspace ids from one random hex value', () => {
    expect(newTutorialIds(() => HEX)).toEqual({
      sessionId: `tpi-tutorial-${HEX}`,
      attemptKey: `a-tutorial-${HEX}`,
      workspaceVolume: `tpi-ws-a-tutorial-${HEX}`,
    });
  });

  it('produces ids that the recognisers accept', () => {
    const ids = newTutorialIds(() => HEX);
    expect(isTutorialSessionId(ids.sessionId)).toBe(true);
    expect(isTutorialAttemptKey(ids.attemptKey)).toBe(true);
    expect(isTutorialWorkspaceVolume(ids.workspaceVolume)).toBe(true);
    expect(ids.sessionId.startsWith(TUTORIAL_SESSION_PREFIX)).toBe(true);
  });

  it('names a key the IDE provider accepts and the workspace volume it will really create', () => {
    const ids = newTutorialIds(() => HEX);
    // The provider only takes `a-<id>` or `s-<id>` (assertAttemptKey in docker-ide-provider.ts).
    expect(ids.attemptKey).toMatch(/^[as]-[A-Za-z0-9][A-Za-z0-9_-]{0,63}$/);
    expect(ideResourceNames(ids.sessionId, ids.attemptKey).workspace).toBe(ids.workspaceVolume);
  });

  it.each([
    ['too short', '0123456789a'],
    ['too long', '0123456789abc'],
    ['uppercase', '0123456789AB'],
    ['non-hex letter', '0123456789ag'],
    ['empty', ''],
    ['with a dash', '0123-456789ab'],
  ])('throws RangeError when the random value is %s', (_label, value) => {
    expect(() => newTutorialIds(() => value)).toThrow(RangeError);
  });
});

describe('isTutorialSessionId', () => {
  it('accepts a tutorial session id', () => {
    expect(isTutorialSessionId(`tpi-tutorial-${HEX}`)).toBe(true);
  });

  it.each([
    ['a real session id', 's-abc'],
    ['a short id with a similar shape', 'a-123'],
    ['the prefix alone', 'tpi-tutorial-'],
    ['a prefix with a longer tail', `tpi-tutorial-${HEX}0`],
    ['a prefix with a shorter tail', 'tpi-tutorial-0123456789'],
    ['uppercase hex', 'tpi-tutorial-0123456789AB'],
    ['a prefix that is only similar', `tpi-tutorial_${HEX}`],
    ['a prefix with a suffix', `tpi-tutorial-${HEX}-x`],
    ['the attempt key', `a-tutorial-${HEX}`],
    ['the workspace volume', `tpi-ws-a-tutorial-${HEX}`],
    ['a non-string', 42],
    ['undefined', undefined],
  ])('rejects %s', (_label, value) => {
    expect(isTutorialSessionId(value)).toBe(false);
  });
});

describe('isTutorialAttemptKey', () => {
  it('accepts a tutorial attempt key only', () => {
    expect(isTutorialAttemptKey(`a-tutorial-${HEX}`)).toBe(true);
    expect(isTutorialAttemptKey(`a-tutorial-${HEX}X`)).toBe(false);
    expect(isTutorialAttemptKey(`a-tutorial-${HEX.toUpperCase()}`)).toBe(false);
    expect(isTutorialAttemptKey(`a-tutorial-0123`)).toBe(false);
    expect(isTutorialAttemptKey(`attempt-${HEX}`)).toBe(false);
    expect(isTutorialAttemptKey(`tpi-tutorial-${HEX}`)).toBe(false);
    expect(isTutorialAttemptKey(null)).toBe(false);
  });
});

describe('isTutorialWorkspaceVolume', () => {
  it('accepts a tutorial workspace volume only', () => {
    expect(isTutorialWorkspaceVolume(`tpi-ws-a-tutorial-${HEX}`)).toBe(true);
    // The backing volume the IDE provider creates next to the workspace.
    expect(isTutorialWorkspaceVolume(`tpi-ws-a-tutorial-${HEX}.data`)).toBe(true);
    expect(isTutorialWorkspaceVolume(`tpi-ws-a-tutorial-${HEX}xdata`)).toBe(false);
    expect(isTutorialWorkspaceVolume(`tpi-ws-a-tutorial-${HEX}1`)).toBe(false);
    expect(isTutorialWorkspaceVolume(`tpi-ws-a-tutorial-${HEX.toUpperCase()}`)).toBe(false);
    expect(isTutorialWorkspaceVolume(`tpi-ws-${HEX}`)).toBe(false);
    expect(isTutorialWorkspaceVolume(`tpi-ws-a-tutorial-${HEX} `)).toBe(false);
    expect(isTutorialWorkspaceVolume(undefined)).toBe(false);
  });
});
