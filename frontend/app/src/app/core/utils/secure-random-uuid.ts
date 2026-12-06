/** Subset of the Web Crypto API used to build a random UUID. */
export interface SecureRandomCrypto {
  /** Fills the array with cryptographically random bytes; available in any context. */
  getRandomValues(array: Uint8Array<ArrayBuffer>): Uint8Array<ArrayBuffer>;
  /** Native UUIDv4 generator; undefined outside secure contexts. */
  randomUUID?: () => string;
}

/**
 * Generates an RFC 4122 version 4 UUID.
 *
 * `crypto.randomUUID` only exists in secure contexts (HTTPS or localhost); on a
 * plain-HTTP origin, such as a Tailscale IP, it is undefined. `getRandomValues`
 * is available everywhere, so the fallback builds the same UUID from 16 random
 * bytes instead of degrading to a short `Math.random` string.
 *
 * @param cryptoApi Web Crypto implementation; injectable for tests
 * @returns a lowercase UUIDv4, e.g. "3b241101-e2bb-4255-8caf-4136c566a962"
 */
export function generateUuidV4(cryptoApi: SecureRandomCrypto = globalThis.crypto): string {
  if (typeof cryptoApi.randomUUID === 'function') {
    return cryptoApi.randomUUID();
  }
  const bytes = cryptoApi.getRandomValues(new Uint8Array(16));
  // Version 4 in the high nibble of byte 6, RFC 4122 variant (10xx) in byte 8.
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('');
  return [
    hex.slice(0, 8),
    hex.slice(8, 12),
    hex.slice(12, 16),
    hex.slice(16, 20),
    hex.slice(20),
  ].join('-');
}
