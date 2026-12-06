import { createHash, createPrivateKey, generateKeyPairSync, sign } from 'node:crypto';
import type { DeviceCryptoPort } from '@tpi/core';

/** Canonical Ed25519 SubjectPublicKeyInfo DER prefix (RFC 8410): SEQUENCE, id-Ed25519, BIT STRING. */
const ED25519_SPKI_PREFIX = Buffer.from('302a300506032b6570032100', 'hex');
const RAW_KEY_BYTES = 32;
const SPKI_KEY_BYTES = ED25519_SPKI_PREFIX.length + RAW_KEY_BYTES;

/**
 * The raw 32 RFC 8032 bytes of a device public key. It accepts the contract form (SPKI-DER in
 * base64, CON-205) and, for records written before the SPKI change, the legacy raw 32-byte form.
 */
function rawPublicKeyBytes(publicKeyBase64: string): Buffer {
  const decoded = Buffer.from(publicKeyBase64, 'base64');
  if (
    decoded.length === SPKI_KEY_BYTES &&
    decoded.subarray(0, ED25519_SPKI_PREFIX.length).equals(ED25519_SPKI_PREFIX)
  ) {
    return decoded.subarray(ED25519_SPKI_PREFIX.length);
  }
  if (decoded.length === RAW_KEY_BYTES) {
    return decoded;
  }
  throw new Error('device public key must be a 32-byte raw key or its SPKI-DER form');
}

/**
 * `keyId` of CON-205: lowercase hex SHA-256 of the raw 32 bytes of the public key. The exchange
 * response carries the server-issued `keyId`; this local helper only cross-checks the stored key
 * against it (it is never sent to the backend).
 */
export function keyIdOf(publicKeyBase64: string): string {
  return createHash('sha256').update(rawPublicKeyBytes(publicKeyBase64)).digest('hex');
}

/**
 * Ed25519 device key with `node:crypto` (DSK-003).
 *
 * - The public key is sent as the X.509 SubjectPublicKeyInfo DER in standard padded base64
 *   (RFC 8410, CON-205/CON-202), which is what the backend registers and verifies.
 * - The private key is serialized as PKCS#8 DER in base64, an opaque string that only goes to
 *   secure storage.
 * - Signing uses `crypto.sign(null, ...)`: Ed25519 hashes internally, so there is no digest.
 */
export function createNodeDeviceCrypto(): DeviceCryptoPort {
  return {
    generateKeyPair() {
      const { publicKey, privateKey } = generateKeyPairSync('ed25519');
      return {
        publicKey: publicKey.export({ format: 'der', type: 'spki' }).toString('base64'),
        privateKey: privateKey.export({ format: 'der', type: 'pkcs8' }).toString('base64'),
      };
    },
    sign(privateKey, message) {
      const key = createPrivateKey({
        key: Buffer.from(privateKey, 'base64'),
        format: 'der',
        type: 'pkcs8',
      });
      return sign(null, Buffer.from(message, 'utf8'), key).toString('base64');
    },
  };
}
