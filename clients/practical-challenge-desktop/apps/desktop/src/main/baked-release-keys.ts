/**
 * The public keys a packaged build trusts to verify what it boots: the guest image and the stack layers.
 * They travel with the build, never with the environment: a student cannot add a key, and the
 * {@code dev-only} development key is refused in a packaged app on top of that.
 */

/** Public keys by key identifier, PEM encoded. */
export type ReleasePublicKeys = Readonly<Record<string, string>>;

const KEY_ID = /^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/;

/**
 * Validates the keys inlined into a packaged bundle.
 * @param raw the JSON text of `{ "<keyId>": "<PEM>" }`
 * @returns the keys
 * @throws when there is none, or one is not a public key in PEM form, or is the development key
 */
export function packagedReleaseKeysForBuild(raw: string | undefined): ReleasePublicKeys {
  const text = raw?.trim() ?? '';
  if (text === '') {
    throw new Error('TPI_RELEASE_PUBLIC_KEYS is required for a packaged desktop build.');
  }
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    throw new Error('TPI_RELEASE_PUBLIC_KEYS must be JSON: { "<keyId>": "<PEM>" }.');
  }
  if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
    throw new Error('TPI_RELEASE_PUBLIC_KEYS must be a JSON object of key identifiers.');
  }
  const entries = Object.entries(parsed as Record<string, unknown>);
  if (entries.length === 0) {
    throw new Error('TPI_RELEASE_PUBLIC_KEYS must hold at least one key.');
  }
  for (const [keyId, pem] of entries) {
    if (!KEY_ID.test(keyId) || keyId === 'dev-only') {
      throw new Error(`TPI_RELEASE_PUBLIC_KEYS: "${keyId}" is not an accepted key identifier.`);
    }
    if (typeof pem !== 'string' || !pem.includes('-----BEGIN PUBLIC KEY-----')) {
      throw new Error(`TPI_RELEASE_PUBLIC_KEYS: "${keyId}" is not a PEM public key.`);
    }
  }
  return Object.fromEntries(entries) as ReleasePublicKeys;
}

declare const __TPI_RELEASE_PUBLIC_KEYS__: unknown;

/**
 * The keys inlined into this bundle.
 * @returns the keys of a packaged build, or an empty map for any other build
 */
export function bakedReleasePublicKeys(): ReleasePublicKeys {
  return typeof __TPI_RELEASE_PUBLIC_KEYS__ === 'object' && __TPI_RELEASE_PUBLIC_KEYS__ !== null
    ? (__TPI_RELEASE_PUBLIC_KEYS__ as ReleasePublicKeys)
    : {};
}
