import test from 'node:test';
import assert from 'node:assert/strict';
import { writeFileSync, unlinkSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import {
  isValidDigest,
  parsePinnedImage,
  computeSha256,
  verifyContentDigest,
  verifyFileDigest,
  DigestError,
} from './digest-verifier.mjs';

test('isValidDigest enforces sha256:<64 hex> format', () => {
  assert.equal(
    isValidDigest('sha256:7b52044234567890123456789012345678901234567890123456789012345678'),
    true,
  );
  assert.equal(isValidDigest('sha256:invalid'), false);
  assert.equal(isValidDigest('md5:123456'), false);
  assert.equal(isValidDigest(''), false);
  assert.equal(isValidDigest(null), false);
});

test('parsePinnedImage accepts valid pinned image references', () => {
  const digest = 'sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855';
  const parsed = parsePinnedImage(`ghcr.io/tpi/maven@${digest}`);
  assert.equal(parsed.repository, 'ghcr.io/tpi/maven');
  assert.equal(parsed.digest, digest);
});

test('parsePinnedImage rejects unpinned images (tags only)', () => {
  assert.throws(
    () => parsePinnedImage('maven:3.9-eclipse-temurin-21'),
    (err) => {
      assert(err instanceof DigestError);
      assert.equal(err.code, 'UNPINNED_IMAGE_REJECTED');
      return true;
    },
  );
});

test('parsePinnedImage rejects CLI flags as repo names', () => {
  assert.throws(
    () =>
      parsePinnedImage(
        '--danger@sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855',
      ),
    (err) => {
      assert(err instanceof DigestError);
      assert.equal(err.code, 'INVALID_IMAGE_REFERENCE');
      return true;
    },
  );
});

test('verifyContentDigest succeeds on matching content', () => {
  const content = 'clean toolchain layer content';
  const digest = computeSha256(content);
  const result = verifyContentDigest(content, digest);
  assert.equal(result.valid, true);
  assert.equal(result.digest, digest);
});

test('verifyContentDigest rejects tampered content with IMAGE_DIGEST_MISMATCH', () => {
  const cleanContent = 'original clean layer';
  const cleanDigest = computeSha256(cleanContent);
  const tamperedContent = 'tampered malicious payload';

  assert.throws(
    () => verifyContentDigest(tamperedContent, cleanDigest),
    (err) => {
      assert(err instanceof DigestError);
      assert.equal(err.code, 'IMAGE_DIGEST_MISMATCH');
      assert.match(err.message, /Content digest mismatch/);
      return true;
    },
  );
});

test('verifyFileDigest verifies matching file and rejects tampered file', async () => {
  const tmpFile = join(tmpdir(), `test-layer-${Date.now()}.tar`);
  try {
    writeFileSync(tmpFile, 'layer archive content', 'utf8');
    const validDigest = computeSha256('layer archive content');

    const result = await verifyFileDigest(tmpFile, validDigest);
    assert.equal(result.valid, true);

    // Tamper the file
    writeFileSync(tmpFile, 'tampered layer archive', 'utf8');
    await assert.rejects(
      () => verifyFileDigest(tmpFile, validDigest),
      (err) => {
        assert(err instanceof DigestError);
        assert.equal(err.code, 'IMAGE_DIGEST_MISMATCH');
        return true;
      },
    );
  } finally {
    try {
      unlinkSync(tmpFile);
    } catch {
      // ignore
    }
  }
});
