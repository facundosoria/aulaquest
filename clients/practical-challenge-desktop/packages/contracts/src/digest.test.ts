import { describe, expect, it } from 'vitest';
import { isDigest, parseDigest, parsePinnedImage } from './digest';

const HEX = 'a'.repeat(64);

describe('digest', () => {
  it('accepts sha256 with 64 lowercase hex chars', () => {
    expect(isDigest(`sha256:${HEX}`)).toBe(true);
    expect(parseDigest(`sha256:${HEX}`)).toEqual({ ok: true, value: `sha256:${HEX}` });
  });

  it.each(['', 'sha256:abc', `sha256:${'A'.repeat(64)}`, `sha512:${HEX}`, `sha256:${HEX}0`])(
    'rejects %j',
    (value) => {
      expect(isDigest(value)).toBe(false);
      expect(parseDigest(value).ok).toBe(false);
    },
  );

  it('parses a pinned image into repository and digest', () => {
    const result = parsePinnedImage(`maven@sha256:${HEX}`);
    expect(result).toEqual({
      ok: true,
      value: { repository: 'maven', digest: `sha256:${HEX}` },
    });
  });

  it.each(['maven:3.9', 'maven', `maven@sha256:short`, `@sha256:${HEX}`, `ma ven@sha256:${HEX}`])(
    'rejects unpinned image %j',
    (image) => {
      const result = parsePinnedImage(image);
      expect(result.ok).toBe(false);
    },
  );
});

describe('image argument safety', () => {
  it('refuses a digest-pinned reference that starts with a CLI flag', () => {
    expect(parsePinnedImage(`--help@sha256:${HEX}`).ok).toBe(false);
  });

  it('refuses a repository that starts with a CLI flag', () => {
    const result = parsePinnedImage(`-repo@sha256:${HEX}`);
    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.error).toContain('must not start with a CLI flag');
    }
  });

  it('refuses an empty string', () => {
    const result = parsePinnedImage('');
    expect(result.ok).toBe(false);
  });

  it('refuses an empty repository', () => {
    const result = parsePinnedImage(`@sha256:${HEX}`);
    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.error).toContain('must be pinned by digest');
    }
  });

  it('refuses uppercase hex in the digest (CON-400: lowercase only)', () => {
    const result = parsePinnedImage(`maven@sha256:${'A'.repeat(64)}`);
    expect(result.ok).toBe(false);
  });

  it('error message includes the rejected image value', () => {
    const result = parsePinnedImage('maven:latest');
    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.error).toContain('maven:latest');
    }
  });

  it('parseDigest error includes the rejected digest value', () => {
    const result = parseDigest('bad-value');
    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.error).toContain('bad-value');
      expect(result.error).toContain('sha256');
    }
  });
});
