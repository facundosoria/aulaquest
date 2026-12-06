import { createPublicKey, verify } from 'node:crypto';
import { describe, expect, it } from 'vitest';
import { fixtures } from '../../../../../mock-server/fixtures';
import { createNodeDeviceCrypto, keyIdOf } from './node-device-crypto';

/** Canonical Ed25519 SubjectPublicKeyInfo DER prefix (RFC 8410), from the shared contract. */
const SPKI_PREFIX = Buffer.from('302a300506032b6570032100', 'hex');

/**
 * Cross-language vector from the backend SPKI-alignment branch
 * (`assessment-contract/assessment-batch-v1.json`). It is test-only and proposed, not an approved
 * shared fixture: it pins that Node verifies a signature produced with the JDK over the raw digest.
 */
const JAVA_VECTOR = {
  publicKeySpkiBase64: 'MCowBQYDK2VwAyEAF23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=',
  signatureBase64:
    '3YPtRiooHOWJ0pnculuOd5zWDzuCAA5bixWyXx0Y2XNDKP1usbnW2Az0e5CVVdi9hVgJvA2SldJCvc2x7MaUBA==',
  signatureInputHex: '46a330269f45f1d58d0353d3d7a8e3eba0965e68310cfdd79e8bc6566ba9dba8',
};

describe('createNodeDeviceCrypto', () => {
  const crypto = createNodeDeviceCrypto();

  it('exports the full X.509 SPKI-DER public key in padded base64 (CON-205)', () => {
    const { publicKey } = crypto.generateKeyPair();
    const der = Buffer.from(publicKey, 'base64');
    expect(der).toHaveLength(44);
    expect(der.subarray(0, SPKI_PREFIX.length)).toEqual(SPKI_PREFIX);
    expect(publicKey).toMatch(/^[A-Za-z0-9+/]{59}=$/);
  });

  it('generates a different key every time', () => {
    expect(crypto.generateKeyPair().publicKey).not.toBe(crypto.generateKeyPair().publicKey);
  });

  it('signs UTF-8 text with Ed25519 so the exported SPKI key verifies it', () => {
    const { publicKey, privateKey } = crypto.generateKeyPair();
    const message = 'tpi-assessment-refresh\nsession\n2026-10-03T12:00:00.000Z';
    const signature = crypto.sign(privateKey, message);

    expect(Buffer.from(signature, 'base64')).toHaveLength(64);
    const key = createPublicKey({
      key: Buffer.from(publicKey, 'base64'),
      format: 'der',
      type: 'spki',
    });
    expect(verify(null, Buffer.from(message, 'utf8'), key, Buffer.from(signature, 'base64'))).toBe(
      true,
    );
    expect(
      verify(null, Buffer.from(`${message}x`, 'utf8'), key, Buffer.from(signature, 'base64')),
    ).toBe(false);
  });

  it('is deterministic for the same key and message (Ed25519)', () => {
    const { privateKey } = crypto.generateKeyPair();
    expect(crypto.sign(privateKey, 'm')).toBe(crypto.sign(privateKey, 'm'));
  });

  it('verifies a JDK-produced signature over the raw digest with its SPKI key (shared vector)', () => {
    const key = createPublicKey({
      key: Buffer.from(JAVA_VECTOR.publicKeySpkiBase64, 'base64'),
      format: 'der',
      type: 'spki',
    });
    expect(
      verify(
        null,
        Buffer.from(JAVA_VECTOR.signatureInputHex, 'hex'),
        key,
        Buffer.from(JAVA_VECTOR.signatureBase64, 'base64'),
      ),
    ).toBe(true);
  });

  it('does not verify a tampered signature of the same vector', () => {
    const key = createPublicKey({
      key: Buffer.from(JAVA_VECTOR.publicKeySpkiBase64, 'base64'),
      format: 'der',
      type: 'spki',
    });
    const tampered = Buffer.from(JAVA_VECTOR.signatureBase64, 'base64');
    tampered[0] = (tampered[0] ?? 0) ^ 0x01;
    expect(verify(null, Buffer.from(JAVA_VECTOR.signatureInputHex, 'hex'), key, tampered)).toBe(
      false,
    );
  });
});

describe('keyIdOf', () => {
  it('is the lowercase hex SHA-256 of the raw 32 bytes inside the SPKI key (CON-205)', () => {
    const v = fixtures.refreshSigningVector;
    expect(keyIdOf(v.devicePublicKey)).toBe(v.keyId);
    expect(keyIdOf(v.devicePublicKey)).toMatch(/^[0-9a-f]{64}$/);
  });

  it('still accepts the legacy raw 32-byte form of a stored key', () => {
    const derived = Buffer.from(JAVA_VECTOR.publicKeySpkiBase64, 'base64').subarray(
      SPKI_PREFIX.length,
    );
    expect(keyIdOf(derived.toString('base64'))).toBe(keyIdOf(JAVA_VECTOR.publicKeySpkiBase64));
  });

  it.each([
    ['invalid Base64', 'not base64!!'],
    ['truncated DER', Buffer.concat([SPKI_PREFIX, Buffer.alloc(16, 7)]).toString('base64')],
    [
      'extra bytes after the DER',
      Buffer.concat([SPKI_PREFIX, Buffer.alloc(33, 7)]).toString('base64'),
    ],
    [
      'another algorithm (EC P-256 SPKI)',
      Buffer.concat([
        Buffer.from('3059301306072a8648ce3d020106082a8648ce3d030107034200', 'hex'),
        Buffer.alloc(64, 7),
      ]).toString('base64'),
    ],
    ['a key that is neither raw nor SPKI', Buffer.alloc(10, 7).toString('base64')],
  ])('refuses %s', (_name, key) => {
    expect(() => keyIdOf(key)).toThrow();
  });
});
