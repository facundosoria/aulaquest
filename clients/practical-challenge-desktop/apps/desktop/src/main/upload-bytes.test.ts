import { describe, expect, it } from 'vitest';
import { decodeUpload, maxBase64Length, uploadBodyLimit } from './upload-bytes';

const OPTIONS = { extension: '.java', maxBytes: 16 } as const;
const b64 = (text: string): string => Buffer.from(text, 'utf8').toString('base64');

describe('decodeUpload', () => {
  it('decodes a canonical base64 body and keeps the name', () => {
    const result = decodeUpload({ name: 'Main.java', base64: b64('class A {}') }, OPTIONS);
    expect(result.ok).toBe(true);
    if (result.ok) {
      expect(result.name).toBe('Main.java');
      expect(Buffer.from(result.bytes).toString('utf8')).toBe('class A {}');
    }
  });

  it('accepts an empty body and every padding shape', () => {
    for (const text of ['', 'a', 'ab', 'abc', 'abcd']) {
      const result = decodeUpload({ name: 'A.java', base64: b64(text) }, OPTIONS);
      expect(result.ok && Buffer.from(result.bytes).toString('utf8')).toBe(text);
    }
  });

  it('matches the extension case-insensitively', () => {
    expect(decodeUpload({ name: 'A.JAVA', base64: b64('x') }, OPTIONS).ok).toBe(true);
  });

  it('refuses another extension', () => {
    expect(decodeUpload({ name: 'A.txt', base64: b64('x') }, OPTIONS)).toEqual({
      ok: false,
      error: 'bad-extension',
    });
  });

  it.each(['', 'dir/A.java', 'dir\\A.java', '../A.java', 'A\0.java', 'a'.repeat(300) + '.java'])(
    'refuses the name %j',
    (name) => {
      expect(decodeUpload({ name, base64: b64('x') }, OPTIONS)).toEqual({
        ok: false,
        error: 'bad-name',
      });
    },
  );

  it.each([
    ['whitespace', 'YW Jj'],
    ['a newline', 'YWJj\n'],
    ['a url-safe alphabet', 'YW-_'],
    ['padding in the middle', 'YQ==YQ=='],
    ['a missing pad', 'YQ'],
    ['too much padding', 'YQ==='],
    ['a wrong length', 'YWJjZ'],
    ['non-canonical trailing bits', 'YR=='],
    ['non-canonical trailing bits in three chars', 'YWK='],
  ])('refuses %s', (_label, base64) => {
    expect(decodeUpload({ name: 'A.java', base64 }, OPTIONS)).toEqual({
      ok: false,
      error: 'bad-encoding',
    });
  });

  it('refuses anything that is not an object with two strings', () => {
    for (const upload of [
      undefined,
      null,
      'x',
      [],
      {},
      { name: 'A.java' },
      { base64: '' },
      { name: 1, base64: '' },
      { name: 'A.java', base64: 2 },
    ]) {
      expect(decodeUpload(upload, OPTIONS)).toEqual({ ok: false, error: 'bad-encoding' });
    }
  });

  it('refuses a decoded size over the limit', () => {
    expect(decodeUpload({ name: 'A.java', base64: b64('x'.repeat(17)) }, OPTIONS)).toEqual({
      ok: false,
      error: 'too-large',
    });
    expect(decodeUpload({ name: 'A.java', base64: b64('x'.repeat(16)) }, OPTIONS).ok).toBe(true);
  });

  it('refuses by base64 length BEFORE decoding', () => {
    // Invalid characters would be `bad-encoding` if the string were inspected; the length wins.
    const oversized = '!'.repeat(maxBase64Length(OPTIONS.maxBytes) + 1);
    expect(decodeUpload({ name: 'A.java', base64: oversized }, OPTIONS)).toEqual({
      ok: false,
      error: 'too-large',
    });
  });
});

describe('maxBase64Length and uploadBodyLimit', () => {
  it('is the exact base64 length of the largest payload', () => {
    for (const bytes of [0, 1, 2, 3, 4, 100, 64 * 1024]) {
      expect(maxBase64Length(bytes)).toBe(Buffer.alloc(bytes).toString('base64').length);
    }
  });

  it('leaves room for the JSON envelope around the base64', () => {
    const body = JSON.stringify({ args: [{ name: 'a'.repeat(255), base64: 'A'.repeat(100) }] });
    expect(uploadBodyLimit(100)).toBeGreaterThanOrEqual(maxBase64Length(100) + body.length - 100);
  });
});
