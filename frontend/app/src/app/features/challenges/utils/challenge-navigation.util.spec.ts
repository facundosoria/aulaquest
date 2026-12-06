import { describe, expect, it } from 'vitest';

import { readChallengeFromState } from './challenge-navigation.util';

const valid = {
  id: 'c-1',
  title: 'Intro to SQL',
  type: 'PRACTICAL',
  difficulty: 'BASIC',
  retries: 3,
  approvalThreshold: 60,
  currentVersion: 1,
};

describe('readChallengeFromState', () => {
  it('returns the challenge handed over in the router state', () => {
    expect(readChallengeFromState({ challenge: valid }, 'c-1')).toBe(valid);
  });

  it('accepts theoretical challenges and every difficulty', () => {
    for (const difficulty of ['BASIC', 'MEDIUM', 'ADVANCED']) {
      const challenge = { ...valid, type: 'THEORETICAL', difficulty };
      expect(readChallengeFromState({ challenge }, 'c-1')).toBe(challenge);
    }
  });

  it.each([
    ['a direct visit (null state)', null, 'c-1'],
    ['a non-object state', 'text', 'c-1'],
    ['a state without a challenge', {}, 'c-1'],
    ['a null challenge', { challenge: null }, 'c-1'],
    ['a non-object challenge', { challenge: 'c-1' }, 'c-1'],
    ['a missing route id', { challenge: valid }, undefined],
    ['an empty route id', { challenge: valid }, ''],
    ['an id that differs from the route', { challenge: valid }, 'c-2'],
  ])('ignores %s', (_label, state, id) => {
    expect(readChallengeFromState(state, id)).toBeUndefined();
  });

  it.each([
    ['title', { title: 42 }],
    ['type', { type: 'OTHER' }],
    ['difficulty', { difficulty: 'EXPERT' }],
    ['retries', { retries: '3' }],
    ['approvalThreshold', { approvalThreshold: undefined }],
    ['currentVersion', { currentVersion: null }],
  ])('discards a challenge with an invalid %s', (_field, override) => {
    expect(readChallengeFromState({ challenge: { ...valid, ...override } }, 'c-1')).toBeUndefined();
  });
});
