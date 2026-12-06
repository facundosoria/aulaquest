import { afterEach, vi } from 'vitest';

import { sha256Hex } from './sha256-hex';

const A_MILLION = 'a'.repeat(1_000_000);

describe('sha256Hex', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('hashesTheEmptyString', async () => {
    expect(await sha256Hex('')).toBe(
      'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855',
    );
  });

  it('hashesAnAsciiString', async () => {
    expect(await sha256Hex('abc')).toBe(
      'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad',
    );
  });

  it('hashesTheUtf8BytesOfAccentedText', async () => {
    expect(await sha256Hex('profile: java21\nname: "Evaluación – árbol ñandú"\n')).toBe(
      '8d830561b0343e233b56dfd72c09646672c7e4e8fe62c6f06c77d871651d8a8c',
    );
  });

  it('hashesAMultiBlockPublishedVector', async () => {
    expect(await sha256Hex('abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq')).toBe(
      '248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1',
    );
    expect(await sha256Hex(A_MILLION)).toBe(
      'cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0',
    );
  });

  it('usesTheFallbackWhenTheBrowserHasNoWebCrypto', async () => {
    vi.stubGlobal('crypto', {});
    expect(await sha256Hex('abc')).toBe(
      'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad',
    );
    expect(await sha256Hex('')).toBe(
      'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855',
    );
  });

  it('fallsBackWhenWebCryptoRejectsOutsideASecureContext', async () => {
    vi.spyOn(crypto.subtle, 'digest').mockRejectedValueOnce(new Error('insecure context'));
    expect(await sha256Hex('abc')).toBe(
      'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad',
    );
  });

  it('matchesTheNativeDigestOnAMultiBlockUnicodeText', async () => {
    const text = `${'línea con acentos – árbol ñandú\r\n'.repeat(5_000)}fin`;
    const native = await sha256Hex(text);
    vi.stubGlobal('crypto', {});
    expect(await sha256Hex(text)).toBe(native);
  });
});
