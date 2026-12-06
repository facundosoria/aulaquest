/**
 * Corte D remainder: negative cases of the device key decoder and the Ed25519 verifier (CON-205).
 *
 * These are test-only and proposed, not an approved shared fixture: they pin the behaviour the mock
 * server relies on. The decoder's default is strict: it accepts only the canonical SPKI-DER form,
 * exactly like the wire contract. The legacy raw 32-byte form is accepted ONLY when a caller
 * explicitly opts in with `{ allowLegacyRaw: true }`, which the exchange route never does; every
 * other shape is refused. The contract schema (the wire) also refuses the legacy raw form (see
 * `packages/contracts/src/pairing.test.ts`).
 */
import { describe, expect, it } from 'vitest';
import { fixtures } from '../fixtures';
import { decodeDevicePublicKey, verifyEd25519 } from '../src/crypto';

const SPKI_PREFIX = Buffer.from('302a300506032b6570032100', 'hex');
const EC_PREFIX = Buffer.from('3059301306072a8648ce3d020106082a8648ce3d030107034200', 'hex');

describe('decodeDevicePublicKey', () => {
  const vector = fixtures.refreshSigningVector;

  it('returns the raw 32 bytes of a canonical SPKI-DER key', () => {
    const raw = decodeDevicePublicKey(vector.devicePublicKey);
    expect(raw).toBeDefined();
    expect(raw).toHaveLength(32);
    expect(raw?.toString('base64')).toBe(
      Buffer.from(vector.devicePublicKey, 'base64').subarray(SPKI_PREFIX.length).toString('base64'),
    );
  });

  it('refuses the legacy raw 32-byte form by default (the exchange route is strict)', () => {
    const raw = Buffer.from(vector.devicePublicKey, 'base64').subarray(SPKI_PREFIX.length);
    expect(decodeDevicePublicKey(raw.toString('base64'))).toBeUndefined();
  });

  it('still accepts the legacy raw 32-byte form only when a caller opts in for a stored record', () => {
    const raw = Buffer.from(vector.devicePublicKey, 'base64').subarray(SPKI_PREFIX.length);
    expect(
      decodeDevicePublicKey(raw.toString('base64'), { allowLegacyRaw: true })?.toString('base64'),
    ).toBe(raw.toString('base64'));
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
      Buffer.concat([EC_PREFIX, Buffer.alloc(64, 7)]).toString('base64'),
    ],
    ['a key that is neither raw nor SPKI', Buffer.alloc(10, 7).toString('base64')],
    ['empty string', ''],
  ])('refuses %s', (_name, key) => {
    expect(decodeDevicePublicKey(key)).toBeUndefined();
  });
});

describe('verifyEd25519', () => {
  const vector = fixtures.refreshSigningVector;
  const raw = decodeDevicePublicKey(vector.devicePublicKey) ?? Buffer.alloc(0);

  it('verifies the shared renewal vector', () => {
    expect(verifyEd25519(raw, vector.signingText, vector.signature)).toBe(true);
  });

  it('refuses a tampered signature', () => {
    const tampered = Buffer.from(vector.signature, 'base64');
    tampered[0] = (tampered[0] ?? 0) ^ 0x01;
    expect(verifyEd25519(raw, vector.signingText, tampered.toString('base64'))).toBe(false);
  });

  it('refuses a signature over different text', () => {
    expect(verifyEd25519(raw, `${vector.signingText}x`, vector.signature)).toBe(false);
  });

  it('refuses a signature of another key', () => {
    const other = Buffer.alloc(32, 9);
    expect(verifyEd25519(other, vector.signingText, vector.signature)).toBe(false);
  });

  it('refuses a signature that is not base64', () => {
    expect(verifyEd25519(raw, vector.signingText, 'not base64!!')).toBe(false);
  });
});
