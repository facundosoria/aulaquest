import { describe, expect, it } from 'vitest';
import { bakedReleasePublicKeys, packagedReleaseKeysForBuild } from './baked-release-keys';

const PEM = '-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEAabc=\n-----END PUBLIC KEY-----\n';

describe('packagedReleaseKeysForBuild', () => {
  it('accepts a map of key identifiers to PEM public keys', () => {
    expect(packagedReleaseKeysForBuild(JSON.stringify({ 'release-2026': PEM }))).toEqual({
      'release-2026': PEM,
    });
  });

  it('refuses to build a packaged app that trusts nothing', () => {
    expect(() => packagedReleaseKeysForBuild(undefined)).toThrow(/required/);
    expect(() => packagedReleaseKeysForBuild('{}')).toThrow(/at least one key/);
  });

  it('refuses the development key, anything that is not a PEM public key, and bad JSON', () => {
    expect(() => packagedReleaseKeysForBuild(JSON.stringify({ 'dev-only': PEM }))).toThrow(
      /not an accepted key identifier/,
    );
    expect(() => packagedReleaseKeysForBuild(JSON.stringify({ k: 'not a key' }))).toThrow(
      /not a PEM public key/,
    );
    expect(() => packagedReleaseKeysForBuild('[]')).toThrow(/JSON object/);
    expect(() => packagedReleaseKeysForBuild('{nope')).toThrow(/must be JSON/);
  });
});

describe('bakedReleasePublicKeys', () => {
  it('is empty in a build that bakes nothing', () => {
    expect(bakedReleasePublicKeys()).toEqual({});
  });
});
