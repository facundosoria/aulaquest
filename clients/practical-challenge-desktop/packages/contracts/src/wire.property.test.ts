/**
 * Property-based tests for wire transformation (camelCase <-> snake_case).
 *
 * These tests verify that the wire transformation functions behave correctly
 * for data that does not have data keys (like env maps).
 * Uses a deterministic pseudo-random generator (no external dependencies).
 */
import { describe, expect, it } from 'vitest';
import { camelToSnake, snakeToCamel } from './wire';

function createRng(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1103515245 + 12345) & 0x7fffffff;
    return state / 0x7fffffff;
  };
}

const rng = createRng(456);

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

describe('camelToSnake (property-based)', () => {
  it('converts camelCase keys to snake_case for non-empty keys', () => {
    for (let i = 0; i < 100; i++) {
      const obj = randomJsonObject();
      const result = camelToSnake(obj) as Record<string, unknown>;
      for (const key of Object.keys(result)) {
        expect(key).toMatch(/^[a-z][a-z0-9_]*$/);
      }
    }
  });

  it('converts known camelCase keys', () => {
    const input = {
      sessionId: 'abc',
      attemptId: 'def',
      createdAt: '2024-01-01T00:00:00Z',
    };
    const result = camelToSnake(input) as Record<string, unknown>;
    expect(result).toEqual({
      session_id: 'abc',
      attempt_id: 'def',
      created_at: '2024-01-01T00:00:00Z',
    });
  });

  it('preserves non-object values', () => {
    for (let i = 0; i < 100; i++) {
      const value = randomAlphaString(randomInt(1, 20));
      const result = camelToSnake(value);
      expect(result).toBe(value);
    }
  });
});

describe('snakeToCamel (property-based)', () => {
  it('converts snake_case keys to camelCase for non-empty keys', () => {
    for (let i = 0; i < 100; i++) {
      const obj = randomJsonObject();
      const result = snakeToCamel(obj) as Record<string, unknown>;
      for (const key of Object.keys(result)) {
        expect(key).toMatch(/^[a-z][a-zA-Z0-9]*$/);
      }
    }
  });

  it('converts known snake_case keys', () => {
    const input = {
      session_id: 'abc',
      attempt_id: 'def',
      created_at: '2024-01-01T00:00:00Z',
    };
    const result = snakeToCamel(input) as Record<string, unknown>;
    expect(result).toEqual({
      sessionId: 'abc',
      attemptId: 'def',
      createdAt: '2024-01-01T00:00:00Z',
    });
  });

  it('preserves non-object values', () => {
    for (let i = 0; i < 100; i++) {
      const value = randomAlphaString(randomInt(1, 20));
      const result = snakeToCamel(value);
      expect(result).toBe(value);
    }
  });
});

describe('camelToSnake and snakeToCamel are inverses (property-based)', () => {
  it('snakeToCamel(camelToSnake(obj)) === obj for single-word camelCase keys', () => {
    for (let i = 0; i < 100; i++) {
      const obj = randomJsonObject();
      const roundTrip = snakeToCamel(camelToSnake(obj));
      expect(roundTrip).toEqual(obj);
    }
  });
});
