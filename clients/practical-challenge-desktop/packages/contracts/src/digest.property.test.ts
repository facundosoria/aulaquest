/**
 * Property-based tests for digest and pinned image parsing.
 * Uses a deterministic pseudo-random generator (no external dependencies).
 */
import { describe, expect, it } from 'vitest';
import { isDigest, parseDigest, parsePinnedImage } from './digest';

function createRng(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1103515245 + 12345) & 0x7fffffff;
    return state / 0x7fffffff;
  };
}

const rng = createRng(123);

function randomInt(min: number, max: number): number {
  return Math.floor(rng() * (max - min + 1)) + min;
}

function randomString(length: number): string {
  let result = '';
  for (let i = 0; i < length; i++) {
    result += String.fromCharCode(randomInt(32, 126));
  }
  return result;
}

describe('isDigest (property-based)', () => {
  it('returns true only for valid sha256:hex format', () => {
    for (let i = 0; i < 100; i++) {
      const input = randomString(randomInt(1, 100));
      const result = isDigest(input);
      if (result) {
        expect(input).toMatch(/^sha256:[0-9a-f]{64}$/);
      }
    }
  });

  it('returns true for a known valid digest', () => {
    const valid = 'sha256:1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef';
    expect(isDigest(valid)).toBe(true);
  });

  it('returns false for invalid digests', () => {
    const invalid = [
      'sha256:xyz',
      'sha256:123',
      'md5:1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef',
      'sha256:1234567890ABCDEF1234567890abcdef1234567890abcdef1234567890abcdef',
      'sha256:1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcde',
      'sha256:1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef0',
    ];
    for (const d of invalid) {
      expect(isDigest(d)).toBe(false);
    }
  });
});

describe('parseDigest (property-based)', () => {
  it('returns ok only for valid digests', () => {
    for (let i = 0; i < 100; i++) {
      const input = randomString(randomInt(1, 100));
      const result = parseDigest(input);
      if (result.ok) {
        expect(input).toMatch(/^sha256:[0-9a-f]{64}$/);
      } else {
        expect(input).not.toMatch(/^sha256:[0-9a-f]{64}$/);
      }
    }
  });

  it('returns ok for a known valid digest', () => {
    const valid = 'sha256:1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef';
    const result = parseDigest(valid);
    expect(result.ok).toBe(true);
    if (result.ok) {
      expect(result.value).toBe(valid);
    }
  });
});

describe('parsePinnedImage (property-based)', () => {
  it('returns ok only for valid pinned image format', () => {
    for (let i = 0; i < 100; i++) {
      const input = randomString(randomInt(1, 100));
      const result = parsePinnedImage(input);
      if (result.ok) {
        expect(input).toMatch(/^[^@\s]+@sha256:[0-9a-f]{64}$/);
        expect(input.startsWith('-')).toBe(false);
      }
    }
  });

  it('rejects images starting with a dash', () => {
    const result = parsePinnedImage(
      '-repo@sha256:1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef',
    );
    expect(result.ok).toBe(false);
  });

  it('rejects tag-only references', () => {
    const result = parsePinnedImage('repo:latest');
    expect(result.ok).toBe(false);
  });

  it('parses a valid pinned image', () => {
    const valid = 'repo@sha256:1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef';
    const result = parsePinnedImage(valid);
    expect(result.ok).toBe(true);
    if (result.ok) {
      expect(result.value.repository).toBe('repo');
      expect(result.value.digest).toBe(
        'sha256:1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef',
      );
    }
  });

  it('rejects empty repository', () => {
    const result = parsePinnedImage(
      '@sha256:1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef',
    );
    expect(result.ok).toBe(false);
  });
});
