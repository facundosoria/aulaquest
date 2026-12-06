import { describe, expect, it } from 'vitest';
import { isSessionActive, isSessionAuthenticated } from './session-activity';

describe('isSessionActive', () => {
  it.each([
    ['active', true],
    ['lost', true],
    ['unpaired', false],
    ['pairing', false],
    ['awaiting-consent', false],
    ['restoring', false],
  ])('%s -> %s', (kind, expected) => {
    expect(isSessionActive({ kind })).toBe(expected);
  });
});

describe('isSessionAuthenticated', () => {
  it('is true only for an active session: a lost one has no valid token', () => {
    expect(isSessionAuthenticated({ kind: 'active' })).toBe(true);
    expect(isSessionAuthenticated({ kind: 'lost' })).toBe(false);
    expect(isSessionAuthenticated({ kind: 'unpaired' })).toBe(false);
  });
});
