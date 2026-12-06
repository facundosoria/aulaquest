import test from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync } from 'node:crypto';
import {
  canonicalizeJson,
  computeSha256,
  normalizeArtifactPath,
  buildReleaseManifest,
  signReleaseManifest,
  verifyManifestSignature,
  verifyReleasePackage,
} from '../../../../packaging/src/release-integrity.ts';

const SAMPLE_ARTIFACTS = Object.freeze([
  { path: 'images/vmlinuz-6.6.78', bytes: Buffer.from('TEST_LINUX_KERNEL_BINARY_BYTES') },
  { path: 'images/rootfs.squashfs', bytes: Buffer.from('TEST_ROOTFS_SQUASHFS_BYTES') },
  {
    path: 'images/verity.roothash',
    bytes: Buffer.from('e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855'),
  },
]);

test('canonicalizeJson provides strictly deterministic field ordering', () => {
  const obj1 = {
    runtime: 'vm',
    schemaVersion: '1.0.0',
    releaseVersion: '2026.10.16',
    artifacts: [
      { path: 'b', sha256: '2', sizeBytes: 20 },
      { path: 'a', sha256: '1', sizeBytes: 10 },
    ],
    metadata: { z: '1', a: '2' },
  };

  const obj2 = {
    metadata: { a: '2', z: '1' },
    artifacts: [
      { sizeBytes: 20, sha256: '2', path: 'b' },
      { sha256: '1', path: 'a', sizeBytes: 10 },
    ],
    releaseVersion: '2026.10.16',
    schemaVersion: '1.0.0',
    runtime: 'vm',
  };

  const c1 = canonicalizeJson(obj1);
  const c2 = canonicalizeJson(obj2);

  assert.equal(c1, c2, 'Canonical JSON output must be identical regardless of input key ordering');
  assert.equal(computeSha256(c1), computeSha256(c2));
});

test('manifest verification validates legitimate signature and matching artifact contents', () => {
  const { publicKey, privateKey } = generateKeyPairSync('ed25519');
  const spkiPem = publicKey.export({ type: 'spki', format: 'pem' }).toString();
  const pkcs8Pem = privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();

  const manifest = buildReleaseManifest({
    releaseVersion: '2026.10.16',
    artifacts: SAMPLE_ARTIFACTS,
    metadata: {
      arch: 'x86_64',
      channel: 'vsock',
    },
  });

  assert.equal(manifest.schemaVersion, '1.0.0');
  assert.equal(manifest.runtime, 'vm');
  assert.equal(manifest.releaseVersion, '2026.10.16');
  assert.equal(manifest.artifacts.length, 3);
  // Ensure artifacts are sorted deterministically by path
  assert.deepEqual(
    manifest.artifacts.map((a) => a.path),
    ['images/rootfs.squashfs', 'images/verity.roothash', 'images/vmlinuz-6.6.78'],
  );

  const signed = signReleaseManifest(manifest, {
    keyId: 'test-key-1',
    privateKey: pkcs8Pem,
  });
  assert.ok(signed.signature);
  assert.ok(signed.manifestHash);

  // Verification against public key directly
  const sigValid = verifyManifestSignature(signed, spkiPem);
  assert.equal(sigValid, true);

  // Full package verification
  const result = verifyReleasePackage({
    signedManifest: signed,
    publicKey: spkiPem,
    artifacts: SAMPLE_ARTIFACTS,
  });
  assert.equal(result.valid, true);
  assert.equal(result.errors.length, 0);
});

test('manifest verification fails closed on tampered manifest fields or manifestHash', () => {
  const { publicKey, privateKey } = generateKeyPairSync('ed25519');
  const spkiPem = publicKey.export({ type: 'spki', format: 'pem' }).toString();
  const pkcs8Pem = privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();

  const manifest = buildReleaseManifest({
    releaseVersion: '2026.10.16',
    artifacts: SAMPLE_ARTIFACTS,
  });
  const signed = signReleaseManifest(manifest, {
    keyId: 'test-key-1',
    privateKey: pkcs8Pem,
  });

  // 1. Tamper with releaseVersion in manifest
  const tamperedManifest = {
    ...signed.manifest,
    releaseVersion: '9999.99.99',
  };
  const tamperedSigned = {
    ...signed,
    manifest: tamperedManifest,
  };

  assert.equal(verifyManifestSignature(tamperedSigned, spkiPem), false);

  const result1 = verifyReleasePackage({
    signedManifest: tamperedSigned,
    publicKey: spkiPem,
    artifacts: SAMPLE_ARTIFACTS,
  });
  assert.equal(result1.valid, false);
  assert.ok(result1.errors.some((e) => e.includes('signature verification failed')));

  // 2. Tamper with manifestHash directly
  const tamperedHashSigned = {
    ...signed,
    manifestHash: '0000000000000000000000000000000000000000000000000000000000000000',
  };
  assert.equal(verifyManifestSignature(tamperedHashSigned, spkiPem), false);
});

test('manifest verification fails closed on forged or corrupted Ed25519 signature', () => {
  const { publicKey, privateKey } = generateKeyPairSync('ed25519');
  const { publicKey: otherPublicKey } = generateKeyPairSync('ed25519');
  const spkiPem = publicKey.export({ type: 'spki', format: 'pem' }).toString();
  const otherSpkiPem = otherPublicKey.export({ type: 'spki', format: 'pem' }).toString();
  const pkcs8Pem = privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();

  const manifest = buildReleaseManifest({
    releaseVersion: '2026.10.16',
    artifacts: SAMPLE_ARTIFACTS,
  });
  const signed = signReleaseManifest(manifest, {
    keyId: 'test-key-1',
    privateKey: pkcs8Pem,
  });

  // 1. Wrong public key
  assert.equal(verifyManifestSignature(signed, otherSpkiPem), false);

  // 2. Corrupted signature string
  const corruptedSignatureSigned = {
    ...signed,
    signature: Buffer.from('corrupted_signature_payload').toString('base64'),
  };
  assert.equal(verifyManifestSignature(corruptedSignatureSigned, spkiPem), false);

  // 3. Empty signature string
  const emptySignatureSigned = {
    ...signed,
    signature: '',
  };
  assert.equal(verifyManifestSignature(emptySignatureSigned, spkiPem), false);
});

test('manifest content verification fails closed on tampered artifact bytes, size mismatch, or missing files', () => {
  const { publicKey, privateKey } = generateKeyPairSync('ed25519');
  const spkiPem = publicKey.export({ type: 'spki', format: 'pem' }).toString();
  const pkcs8Pem = privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();

  const manifest = buildReleaseManifest({
    releaseVersion: '2026.10.16',
    artifacts: SAMPLE_ARTIFACTS,
  });
  const signed = signReleaseManifest(manifest, {
    keyId: 'test-key-1',
    privateKey: pkcs8Pem,
  });

  // 1. Modified byte
  const tamperedArtifacts = [
    SAMPLE_ARTIFACTS[0],
    { path: 'images/rootfs.squashfs', bytes: Buffer.from('TAMPERED_ROOTFS_SQUASHFS_BYTES') },
    SAMPLE_ARTIFACTS[2],
  ];
  const res1 = verifyReleasePackage({
    signedManifest: signed,
    publicKey: spkiPem,
    artifacts: tamperedArtifacts,
  });
  assert.equal(res1.valid, false);
  assert.ok(res1.errors.some((e) => e.includes('digest mismatch') || e.includes('size mismatch')));

  // 2. Missing artifact
  const missingArtifacts = [SAMPLE_ARTIFACTS[0], SAMPLE_ARTIFACTS[1]];
  const res2 = verifyReleasePackage({
    signedManifest: signed,
    publicKey: spkiPem,
    artifacts: missingArtifacts,
  });
  assert.equal(res2.valid, false);
  assert.ok(res2.errors.some((e) => e.includes('Missing artifact')));

  // 3. Undeclared extra artifact under strict mode
  const extraArtifacts = [
    ...SAMPLE_ARTIFACTS,
    { path: 'images/backdoor.sh', bytes: Buffer.from('#!/bin/sh\necho hack\n') },
  ];
  const res3 = verifyReleasePackage({
    signedManifest: signed,
    publicKey: spkiPem,
    artifacts: extraArtifacts,
    strictArtifacts: true,
  });
  assert.equal(res3.valid, false);
  assert.ok(res3.errors.some((e) => e.includes('Undeclared extraneous artifact')));
});

test('normalizeArtifactPath rejects escaping and path traversal attacks', () => {
  assert.throws(() => normalizeArtifactPath('../foo'), /invalid components/);
  assert.throws(() => normalizeArtifactPath('foo/../../bar'), /invalid components/);
  assert.throws(() => normalizeArtifactPath('/absolute/path'), /must be a relative POSIX path/);
  assert.throws(() => normalizeArtifactPath('win\\path'), /must be a relative POSIX path/);
  assert.throws(() => normalizeArtifactPath(''), /must be a non-empty string/);
  assert.throws(() => normalizeArtifactPath('   '), /must be a non-empty string/);
});
