import { describe, expect, it } from 'vitest';
import { SESSION_ID_PATTERN, STUDENT_USER, isValidSessionId } from './session';

describe('isValidSessionId', () => {
  it.each(['a', 'abc', 'sess-1', 'a.b_c-1', 'A1'])('accepts %s', (id) => {
    expect(isValidSessionId(id)).toBe(true);
  });

  it('accepts exactly 41 characters and rejects 42', () => {
    expect(isValidSessionId('a'.repeat(41))).toBe(true);
    expect(isValidSessionId('a'.repeat(42))).toBe(false);
  });

  it.each(['', '-abc', '_abc', '.abc', 'a b', 'a/b', 'a:b', 'Ünï'])('rejects %s', (id) => {
    expect(isValidSessionId(id)).toBe(false);
  });

  it('exposes the pattern used for Docker resource names', () => {
    expect(SESSION_ID_PATTERN.test('abc')).toBe(true);
    expect(SESSION_ID_PATTERN.test('-abc')).toBe(false);
  });
});

describe('STUDENT_USER', () => {
  it('is the uid:gid every container and volume uses', () => {
    expect(STUDENT_USER).toBe('1000:1000');
  });
});
