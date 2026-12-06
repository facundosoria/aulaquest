import { describe, expect, it } from 'vitest';

import { crc32 } from './crc32';

const ascii = (text: string): Uint8Array => new TextEncoder().encode(text);

describe('crc32', () => {
  it('returns 0 for empty data', () => {
    expect(crc32(new Uint8Array(0))).toBe(0);
  });

  it('matches the standard check value of "123456789"', () => {
    expect(crc32(ascii('123456789'))).toBe(0xcbf43926);
  });

  it('matches a known value for a short text', () => {
    expect(crc32(ascii('The quick brown fox jumps over the lazy dog'))).toBe(0x414fa339);
  });

  it('continues a checksum across chunks', () => {
    const whole = crc32(ascii('123456789'));
    const chunked = crc32(ascii('6789'), crc32(ascii('12345')));
    expect(chunked).toBe(whole);
  });

  it('returns an unsigned integer', () => {
    expect(crc32(ascii('a'))).toBeGreaterThanOrEqual(0);
  });
});
