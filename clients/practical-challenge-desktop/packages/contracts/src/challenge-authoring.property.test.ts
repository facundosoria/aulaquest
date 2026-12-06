/**
 * Property-based tests for challenge authoring path validation.
 * Uses a deterministic pseudo-random generator (no external dependencies).
 */
import { describe, expect, it } from 'vitest';
import { isSafeRelativePath, AUTHORING_LIMITS } from './challenge-authoring';

function createRng(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1103515245 + 12345) & 0x7fffffff;
    return state / 0x7fffffff;
  };
}

const rng = createRng(654);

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

describe('isSafeRelativePath (property-based)', () => {
  it('returns true only for safe relative paths', () => {
    for (let i = 0; i < 200; i++) {
      const input = randomAsciiString(randomInt(0, 100));
      const result = isSafeRelativePath(input);
      if (result) {
        expect(input).not.toMatch(/^[/\\]/);
        expect(input).not.toMatch(/^[A-Za-z]:/);
        expect(input).not.toContain('..');
        expect(input).not.toContain(':');
        for (const segment of input.split(/[\\/]/)) {
          if (segment !== '.') expect(/[ .]$/.test(segment)).toBe(false);
          expect(segment).not.toMatch(/^(?:con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\..*)?$/i);
        }
        // eslint-disable-next-line no-control-regex -- justamente se buscan los caracteres de control
        expect(input).not.toMatch(/[\x00-\x1f\x7f]/);
        expect(input.length).toBeGreaterThan(0);
        expect(input.length).toBeLessThanOrEqual(AUTHORING_LIMITS.maxPathLength);
      }
    }
  });

  it('returns false for empty strings', () => {
    expect(isSafeRelativePath('')).toBe(false);
  });

  it('returns false for paths starting with / or \\', () => {
    const invalid = ['/abc', '\\abc', '/a/b', '\\a\\b'];
    for (const p of invalid) {
      expect(isSafeRelativePath(p)).toBe(false);
    }
  });

  it('returns false for paths with .. segments', () => {
    const invalid = ['..', '../abc', 'a/../b', 'a/..', '../'];
    for (const p of invalid) {
      expect(isSafeRelativePath(p)).toBe(false);
    }
  });

  it('returns false for paths with control characters', () => {
    const invalid = ['abc\u0000', 'abc\u001f', 'abc\u007f'];
    for (const p of invalid) {
      expect(isSafeRelativePath(p)).toBe(false);
    }
  });

  it('returns false for paths exceeding max length', () => {
    const longPath = 'a'.repeat(AUTHORING_LIMITS.maxPathLength + 1);
    expect(isSafeRelativePath(longPath)).toBe(false);
  });

  it('returns true for valid relative paths', () => {
    const valid = ['abc', 'a/b/c', 'a\\b\\c', 'src/Main.java', 'tests/Test.java'];
    for (const p of valid) {
      expect(isSafeRelativePath(p)).toBe(true);
    }
  });

  it('returns false for Windows drive letters', () => {
    const invalid = ['C:', 'C:\\', 'C:/', 'D:\\foo'];
    for (const p of invalid) {
      expect(isSafeRelativePath(p)).toBe(false);
    }
  });

  it('returns true for paths with dots but not ..', () => {
    const valid = ['a.b', 'a.b.c', '.hidden', 'a/.hidden/b'];
    for (const p of valid) {
      expect(isSafeRelativePath(p)).toBe(true);
    }
  });

  it('returns true for single dot (current directory reference)', () => {
    expect(isSafeRelativePath('.')).toBe(true);
  });

  it('returns false for paths that are only separators', () => {
    const invalid = ['/', '\\', '//', '\\\\'];
    for (const p of invalid) {
      expect(isSafeRelativePath(p)).toBe(false);
    }
  });

  it('rejects every reserved device name in any case, extension and position', () => {
    const names = ['con', 'prn', 'aux', 'nul'];
    for (let n = 1; n <= 9; n++) names.push(`com${n}`, `lpt${n}`);
    for (const name of names) {
      for (const cased of [
        name,
        name.toUpperCase(),
        name.charAt(0).toUpperCase() + name.slice(1),
      ]) {
        for (const suffix of ['', '.txt', '.tar.gz']) {
          for (const template of ['X', 'dir/X', 'dir\\X', 'X/file', 'a/X/b']) {
            expect(isSafeRelativePath(template.replace('X', `${cased}${suffix}`))).toBe(false);
          }
        }
      }
    }
  });

  it('rejects a colon, a trailing dot or a trailing space in any segment', () => {
    for (const bad of ['a:b', 'a.', 'a ', 'a:', ':a']) {
      for (const template of ['X', 'dir/X', 'dir\\X', 'X/file', 'a/X/b']) {
        expect(isSafeRelativePath(template.replace('X', bad))).toBe(false);
      }
    }
  });
});
