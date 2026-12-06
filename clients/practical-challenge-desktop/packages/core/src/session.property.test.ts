/**
 * Property-based tests for session ID validation.
 * Uses a deterministic pseudo-random generator (no external dependencies).
 */
import { describe, expect, it } from 'vitest';
import { isValidSessionId } from './session';

function createRng(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1103515245 + 12345) & 0x7fffffff;
    return state / 0x7fffffff;
  };
}

const rng = createRng(321);

function randomInt(min: number, max: number): number {
  return Math.floor(rng() * (max - min + 1)) + min;
}

function randomAsciiString(length: number): string {
  let result = '';
  for (let i = 0; i < length; i++) {
    result += String.fromCharCode(randomInt(32, 126));
  }
  return result;
}

describe('isValidSessionId (property-based)', () => {
  it('returns true only for valid session IDs', () => {
    for (let i = 0; i < 200; i++) {
      const input = randomAsciiString(randomInt(0, 50));
      const result = isValidSessionId(input);
      if (result) {
        expect(input).toMatch(/^[A-Za-z0-9][A-Za-z0-9_.-]{0,40}$/);
      }
    }
  });

  it('returns false for empty strings', () => {
    expect(isValidSessionId('')).toBe(false);
  });

  it('returns false for strings longer than 41 characters', () => {
    expect(isValidSessionId('a'.repeat(42))).toBe(false);
  });

  it('returns false for strings starting with special chars', () => {
    const invalid = ['-abc', '_abc', '.abc'];
    for (const id of invalid) {
      expect(isValidSessionId(id)).toBe(false);
    }
  });

  it('returns true for valid session IDs', () => {
    const valid = ['abc', 'a', 'A', '0', 'a-b_c.d'];
    for (const id of valid) {
      expect(isValidSessionId(id)).toBe(true);
    }
  });

  it('returns false for strings with invalid characters', () => {
    const invalid = ['abc!', 'abc@', 'abc#', 'abc$', 'abc%', 'abc^', 'abc&', 'abc*'];
    for (const id of invalid) {
      expect(isValidSessionId(id)).toBe(false);
    }
  });

  it('returns false for strings with spaces', () => {
    expect(isValidSessionId('abc def')).toBe(false);
  });

  it('returns false for strings with unicode', () => {
    expect(isValidSessionId('ábc')).toBe(false);
  });
});
