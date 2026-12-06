/**
 * Property-based tests for pairing code normalization, launch URI parsing,
 * and author identity validation.
 *
 * Uses a simple deterministic pseudo-random generator (no external dependencies)
 * to generate hundreds of random inputs and verify invariants.
 */
import { describe, expect, it } from 'vitest';
import {
  buildLaunchUri,
  normalizePairingCode,
  parseLaunchUri,
  PAIRING_CODE_ALPHABET,
  PAIRING_CODE_PATTERN,
} from './pairing';

// =============================================================================
// Simple deterministic pseudo-random generator (reproducible tests)
// =============================================================================

function createRng(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1103515245 + 12345) & 0x7fffffff;
    return state / 0x7fffffff;
  };
}

const rng = createRng(42);

function randomInt(min: number, max: number): number {
  return Math.floor(rng() * (max - min + 1)) + min;
}

function randomFromArray<T>(arr: readonly T[]): T {
  const value = arr[randomInt(0, arr.length - 1)];
  if (value === undefined) throw new Error('empty array');
  return value;
}

function randomAsciiString(length: number): string {
  let result = '';
  for (let i = 0; i < length; i++) {
    result += String.fromCharCode(randomInt(32, 126));
  }
  return result;
}

function randomString(length: number, charset: string): string {
  let result = '';
  for (let i = 0; i < length; i++) {
    result += charset.charAt(randomInt(0, charset.length - 1));
  }
  return result;
}

function randomPairingCode(): string {
  const chars = PAIRING_CODE_ALPHABET.split('');
  const part1 = Array.from({ length: 4 }, () => randomFromArray(chars)).join('');
  const part2 = Array.from({ length: 4 }, () => randomFromArray(chars)).join('');
  return `${part1}-${part2}`;
}

const RUNS = 200;

// =============================================================================
// Tests
// =============================================================================

describe('normalizePairingCode (property-based)', () => {
  it('always returns undefined or a valid pairing code pattern', () => {
    for (let i = 0; i < RUNS; i++) {
      const input = randomAsciiString(randomInt(0, 50));
      const result = normalizePairingCode(input);
      if (result !== undefined) {
        expect(PAIRING_CODE_PATTERN.test(result)).toBe(true);
      }
    }
  });

  it('returns undefined for strings longer than 32 characters', () => {
    for (let i = 0; i < 50; i++) {
      const input = randomAsciiString(randomInt(33, 100));
      expect(normalizePairingCode(input)).toBeUndefined();
    }
  });

  it('returns undefined for strings with no valid code characters', () => {
    const invalidChars = '!@#$%^&*()';
    for (let i = 0; i < 50; i++) {
      const input = randomString(randomInt(1, 20), invalidChars);
      expect(normalizePairingCode(input)).toBeUndefined();
    }
  });

  it('normalizes spaces and dashes correctly', () => {
    for (let i = 0; i < 50; i++) {
      const code = randomPairingCode();
      const compact = code.replace('-', '');
      const withSpaces = code.split('').join(' ');
      expect(normalizePairingCode(compact)).toBe(code);
      expect(normalizePairingCode(code)).toBe(code);
      expect(normalizePairingCode(withSpaces)).toBe(code);
    }
  });

  it('normalizes lowercase to uppercase', () => {
    for (let i = 0; i < 50; i++) {
      const code = randomPairingCode();
      const lower = code.toLowerCase();
      expect(normalizePairingCode(lower)).toBe(code);
    }
  });

  it('is idempotent: normalizing twice gives the same result', () => {
    for (let i = 0; i < RUNS; i++) {
      const input = randomAsciiString(randomInt(0, 32));
      const first = normalizePairingCode(input);
      if (first !== undefined) {
        const second = normalizePairingCode(first);
        expect(second).toBe(first);
      }
    }
  });
});

describe('parseLaunchUri (property-based)', () => {
  it('always returns err or a valid code', () => {
    for (let i = 0; i < RUNS; i++) {
      const input = randomAsciiString(randomInt(0, 100));
      const result = parseLaunchUri(input);
      if (result.ok) {
        expect(PAIRING_CODE_PATTERN.test(result.value.code)).toBe(true);
      }
    }
  });

  it('returns too-long for strings over 64 characters', () => {
    for (let i = 0; i < 50; i++) {
      const input = randomAsciiString(randomInt(65, 200));
      const result = parseLaunchUri(input);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.reason).toBe('too-long');
      }
    }
  });

  it('parses a valid launch URI correctly', () => {
    for (let i = 0; i < 50; i++) {
      const code = randomPairingCode();
      const uri = buildLaunchUri(code);
      const result = parseLaunchUri(uri);
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.code).toBe(code);
      }
    }
  });

  it('rejects non-matching schemes', () => {
    for (let i = 0; i < 100; i++) {
      const input = randomAsciiString(randomInt(1, 60));
      const result = parseLaunchUri(input);
      if (result.ok) {
        expect(input).toMatch(/^tpi-assessment:\/\/pair\/?code=/i);
      }
    }
  });

  it('rejects codes with characters outside the pairing alphabet', () => {
    const invalidChars = ['0', '1', 'I', 'O'];
    for (let i = 0; i < 50; i++) {
      const part1 = Array.from({ length: 4 }, () => randomFromArray(invalidChars)).join('');
      const part2 = Array.from({ length: 4 }, () => randomFromArray(invalidChars)).join('');
      const uri = `tpi-assessment://pair?code=${part1}-${part2}`;
      const result = parseLaunchUri(uri);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.reason).toBe('not-a-pairing-link');
      }
    }
  });
});
