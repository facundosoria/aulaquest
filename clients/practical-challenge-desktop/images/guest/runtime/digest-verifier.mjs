import { createHash } from 'node:crypto';
import { createReadStream } from 'node:fs';
import { stat } from 'node:fs/promises';

/**
 * Validates cryptographic image digests and verifies layer/content integrity
 * in compliance with CON-400 and RUN-016.
 */

export const DIGEST_REGEX = /^sha256:[0-9a-f]{64}$/;
export const PINNED_IMAGE_REGEX = /^([^\s@]+)@(sha256:[0-9a-f]{64})$/;

export class DigestError extends Error {
  /**
   * @param {string} code
   * @param {string} message
   */
  constructor(code, message) {
    super(message);
    this.name = 'DigestError';
    this.code = code;
  }
}

/**
 * Validates that a string is a standard SHA-256 digest format: sha256:<64 hex>
 * @param {string} digest
 * @returns {boolean}
 */
export function isValidDigest(digest) {
  return typeof digest === 'string' && DIGEST_REGEX.test(digest);
}

/**
 * Parses a pinned image reference (<repo>@sha256:<64 hex>).
 * Rejects unpinned images (tags only) and invalid references (CON-400, RUN-003, RUN-016).
 *
 * @param {string} imageRef
 * @returns {{ repository: string, digest: string }}
 */
export function parsePinnedImage(imageRef) {
  if (typeof imageRef !== 'string' || !imageRef.trim()) {
    throw new DigestError('INVALID_IMAGE_REFERENCE', 'Image reference cannot be empty');
  }

  if (imageRef.startsWith('-')) {
    throw new DigestError(
      'INVALID_IMAGE_REFERENCE',
      'Image reference must not start with a CLI flag',
    );
  }

  const match = PINNED_IMAGE_REGEX.exec(imageRef);
  if (!match) {
    throw new DigestError(
      'UNPINNED_IMAGE_REJECTED',
      `Image "${imageRef}" is not pinned by digest. Expected format: <repository>@sha256:<64 hex>`,
    );
  }

  const repository = match[1];
  const digest = match[2];

  if (repository.startsWith('-')) {
    throw new DigestError('INVALID_IMAGE_REFERENCE', 'Repository name must not start with a dash');
  }

  return { repository, digest };
}

/**
 * Computes SHA-256 digest of a Buffer or string.
 * @param {Buffer | string} data
 * @returns {string} sha256:<hex>
 */
export function computeSha256(data) {
  const hash = createHash('sha256');
  hash.update(data);
  return `sha256:${hash.digest('hex')}`;
}

/**
 * Computes SHA-256 digest of a stream or file.
 * @param {string} filePath
 * @returns {Promise<string>} sha256:<hex>
 */
export async function computeFileDigest(filePath) {
  await stat(filePath); // Ensures file exists
  return new Promise((resolve, reject) => {
    const hash = createHash('sha256');
    const stream = createReadStream(filePath);
    stream.on('data', (chunk) => hash.update(chunk));
    stream.on('end', () => resolve(`sha256:${hash.digest('hex')}`));
    stream.on('error', reject);
  });
}

/**
 * Enforces that layer or image data matches expected digest.
 * Throws DigestError('IMAGE_DIGEST_MISMATCH') if verification fails.
 *
 * @param {Buffer | string} content
 * @param {string} expectedDigest
 */
export function verifyContentDigest(content, expectedDigest) {
  if (!isValidDigest(expectedDigest)) {
    throw new DigestError(
      'INVALID_EXPECTED_DIGEST',
      `Expected digest "${expectedDigest}" is not a valid SHA-256 digest`,
    );
  }

  const actualDigest = computeSha256(content);
  if (actualDigest !== expectedDigest) {
    throw new DigestError(
      'IMAGE_DIGEST_MISMATCH',
      `Content digest mismatch: expected ${expectedDigest}, computed ${actualDigest}`,
    );
  }

  return { valid: true, digest: actualDigest };
}

/**
 * Verifies a file on disk against its declared digest.
 *
 * @param {string} filePath
 * @param {string} expectedDigest
 * @returns {Promise<{ valid: boolean, digest: string }>}
 */
export async function verifyFileDigest(filePath, expectedDigest) {
  if (!isValidDigest(expectedDigest)) {
    throw new DigestError(
      'INVALID_EXPECTED_DIGEST',
      `Expected digest "${expectedDigest}" is not a valid SHA-256 digest`,
    );
  }

  const actualDigest = await computeFileDigest(filePath);
  if (actualDigest !== expectedDigest) {
    throw new DigestError(
      'IMAGE_DIGEST_MISMATCH',
      `Layer file "${filePath}" digest mismatch: expected ${expectedDigest}, computed ${actualDigest}`,
    );
  }

  return { valid: true, digest: actualDigest };
}
