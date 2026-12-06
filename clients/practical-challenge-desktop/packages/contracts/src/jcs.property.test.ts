/**
 * Property-based tests for JCS (JSON Canonicalization Scheme).
 *
 * Verifies that canonicalization produces deterministic output regardless
 * of object member order.
 * Uses a deterministic pseudo-random generator (no external dependencies).
 */
import { describe, expect, it } from 'vitest';
import { canonicalizeJcs } from './jcs';

function createRng(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1103515245 + 12345) & 0x7fffffff;
    return state / 0x7fffffff;
  };
}

const rng = createRng(789);

function randomInt(min: number, max: number): number {
  return Math.floor(rng() * (max - min + 1)) + min;
}

function randomAlphaString(length: number): string {
  const chars = 'abcdefghijklmnopqrstuvwxyz';
  let result = '';
  for (let i = 0; i < length; i++) {
    result += chars.charAt(randomInt(0, chars.length - 1));
  }
  return result;
}

function randomJsonObject(): Record<string, string> {
  const obj: Record<string, string> = {};
  const numKeys = randomInt(1, 5);
  for (let i = 0; i < numKeys; i++) {
    obj[randomAlphaString(randomInt(1, 10))] = randomAlphaString(randomInt(1, 20));
  }
  return obj;
}

describe('canonicalizeJcs (property-based)', () => {
  it('is deterministic: same input always produces same output', () => {
    for (let i = 0; i < 50; i++) {
      const obj = randomJsonObject();
      const first = canonicalizeJcs(obj);
      const second = canonicalizeJcs(obj);
      expect(first).toBe(second);
    }
  });

  it('ignores member order: different insertion orders produce same output', () => {
    for (let i = 0; i < 50; i++) {
      const obj = randomJsonObject();
      const keys = Object.keys(obj);
      const obj1: Record<string, string> = {};
      const obj2: Record<string, string> = {};
      for (const key of keys) {
        obj1[key] = obj[key] ?? '';
      }
      for (const key of [...keys].reverse()) {
        obj2[key] = obj[key] ?? '';
      }
      expect(canonicalizeJcs(obj1)).toBe(canonicalizeJcs(obj2));
    }
  });

  it('produces different output for different values', () => {
    for (let i = 0; i < 50; i++) {
      const obj1 = randomJsonObject();
      const obj2 = randomJsonObject();
      const str1 = JSON.stringify(obj1);
      const str2 = JSON.stringify(obj2);
      if (str1 !== str2) {
        expect(canonicalizeJcs(obj1)).not.toBe(canonicalizeJcs(obj2));
      }
    }
  });

  it('handles nested objects', () => {
    const nested = {
      outer: {
        inner: {
          value: 'test',
        },
      },
    };
    const result = canonicalizeJcs(nested);
    expect(result).toBe('{"outer":{"inner":{"value":"test"}}}');
  });

  it('handles arrays', () => {
    const arr = { items: [1, 2, 3] };
    const result = canonicalizeJcs(arr);
    expect(result).toBe('{"items":[1,2,3]}');
  });

  it('handles empty objects and arrays', () => {
    expect(canonicalizeJcs({})).toBe('{}');
    expect(canonicalizeJcs([])).toBe('[]');
    expect(canonicalizeJcs({ a: {} })).toBe('{"a":{}}');
  });
});
