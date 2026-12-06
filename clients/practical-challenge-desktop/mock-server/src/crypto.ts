import {
  createHash,
  createPublicKey,
  randomBytes,
  randomInt,
  verify,
  type KeyObject,
} from 'node:crypto';

/** Alphabet of a pairing code: no `0`, `1`, `I`, `O` (PR #77 `PairingCodeFormat`). */
export const CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

/** ASN.1 prefix of an Ed25519 SubjectPublicKeyInfo; the raw 32 bytes follow. */
const ED25519_SPKI_PREFIX = Buffer.from('302a300506032b6570032100', 'hex');

export const sha256Hex = (data: Buffer | string): string =>
  createHash('sha256').update(data).digest('hex');

/** 8 symbols drawn with a CSPRNG, shown as `XXXX-XXXX` (40 bits). */
export function newPairingCode(): string {
  let code = '';
  for (let i = 0; i < 8; i++) {
    code += CODE_ALPHABET.charAt(randomInt(CODE_ALPHABET.length));
  }
  return `${code.slice(0, 4)}-${code.slice(4)}`;
}

/** Turns what a caller typed into the canonical 8 symbols, or `undefined` (`PairingCodeFormat.normalize`). */
export function normalizeCode(raw: string): string | undefined {
  const candidate = raw.replaceAll('-', '').replaceAll(/\s/g, '').toUpperCase();
  return candidate.length === 8 && Array.from(candidate).every((c) => CODE_ALPHABET.includes(c))
    ? candidate
    : undefined;
}

/** JWT-shaped opaque test credential; clients must transport it without decoding it. */
export const newSessionToken = (): string =>
  [randomBytes(8), randomBytes(24), randomBytes(32)]
    .map((part) => part.toString('base64url'))
    .join('.');

/**
 * Decodes an Ed25519 device public key and returns its raw 32 bytes. The contract form is the
 * canonical X.509 SPKI-DER in standard padded base64 (RFC 8410, CON-205); every other shape,
 * INCLUDING the legacy raw 32-byte form, is refused by default. Pass `{ allowLegacyRaw: true }`
 * only to read a stored record written before the SPKI change: the exchange route always uses the
 * strict default, so the mock request surface matches the wire contract (no silent fallback).
 */
export function decodeDevicePublicKey(
  base64: string,
  options: { readonly allowLegacyRaw?: boolean } = {},
): Buffer | undefined {
  const trimmed = base64.trim();
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(trimmed)) {
    return undefined;
  }
  const decoded = Buffer.from(trimmed, 'base64');
  if (
    decoded.length === ED25519_SPKI_PREFIX.length + 32 &&
    decoded.subarray(0, ED25519_SPKI_PREFIX.length).equals(ED25519_SPKI_PREFIX)
  ) {
    return decoded.subarray(ED25519_SPKI_PREFIX.length);
  }
  return options.allowLegacyRaw === true && decoded.length === 32 ? decoded : undefined;
}

export function publicKeyObject(raw: Buffer): KeyObject {
  return createPublicKey({
    key: Buffer.concat([ED25519_SPKI_PREFIX, raw]),
    format: 'der',
    type: 'spki',
  });
}

/** Real Ed25519 verification. A signature that is not base64 verifies nothing. */
export function verifyEd25519(raw: Buffer, message: string, signatureBase64: string): boolean {
  try {
    const trimmed = signatureBase64.trim();
    if (!/^[A-Za-z0-9+/]+={0,2}$/.test(trimmed)) {
      return false;
    }
    return verify(
      null,
      Buffer.from(message, 'utf8'),
      publicKeyObject(raw),
      Buffer.from(trimmed, 'base64'),
    );
  } catch {
    return false;
  }
}
