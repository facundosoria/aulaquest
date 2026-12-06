import { describe, expect, it, vi } from 'vitest';

import { generateUuidV4, SecureRandomCrypto } from './secure-random-uuid';

const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

function fakeCrypto(fill: number, native?: string): SecureRandomCrypto {
  return {
    getRandomValues: array => {
      array.fill(fill);
      return array;
    },
    randomUUID: native === undefined ? undefined : () => native,
  };
}

describe('generateUuidV4', () => {
  it('delegates to the native generator when it exists', () => {
    expect(generateUuidV4(fakeCrypto(0, 'native-uuid'))).toBe('native-uuid');
  });

  it('builds a valid v4 UUID from random bytes when randomUUID is missing', () => {
    expect(generateUuidV4(fakeCrypto(0xab))).toMatch(UUID_V4);
  });

  it('forces the version nibble and the RFC 4122 variant bits', () => {
    // All-ones bytes would otherwise yield version "f" and variant "f".
    expect(generateUuidV4(fakeCrypto(0xff))).toBe('ffffffff-ffff-4fff-bfff-ffffffffffff');
    // All-zero bytes would otherwise yield version "0" and variant "0".
    expect(generateUuidV4(fakeCrypto(0x00))).toBe('00000000-0000-4000-8000-000000000000');
  });

  it('requests exactly 16 random bytes', () => {
    const getRandomValues = vi.fn((array: Uint8Array<ArrayBuffer>) => array);
    generateUuidV4({ getRandomValues });
    expect(getRandomValues).toHaveBeenCalledTimes(1);
    expect(getRandomValues.mock.calls[0][0].length).toBe(16);
  });

  it('works with the real Web Crypto API', () => {
    expect(generateUuidV4()).toMatch(UUID_V4);
  });
});
