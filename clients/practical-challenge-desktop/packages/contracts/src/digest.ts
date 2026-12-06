import { err, ok, type Result } from './result';

/** Content digest in `sha256:<64 lowercase hex>` form (CON-400: images pinned by digest). */
export type Digest = `sha256:${string}`;

const DIGEST_PATTERN = /^sha256:[0-9a-f]{64}$/;
const PINNED_IMAGE_PATTERN = /^([^\s@]+)@(sha256:[0-9a-f]{64})$/;

export function isDigest(value: string): value is Digest {
  return DIGEST_PATTERN.test(value);
}

export function parseDigest(value: string): Result<Digest, string> {
  return isDigest(value) ? ok(value) : err(`invalid digest "${value}": expected sha256:<64 hex>`);
}

export interface PinnedImage {
  readonly repository: string;
  readonly digest: Digest;
}

/** Parses `<repository>@sha256:<64 hex>`; tag-only references are rejected (CON-400, RUN-003). */
export function parsePinnedImage(image: string): Result<PinnedImage, string> {
  if (image.startsWith('-')) return err('image reference must not start with a CLI flag');
  const match = PINNED_IMAGE_PATTERN.exec(image);
  const repository = match?.[1];
  const digest = match?.[2];
  if (repository === undefined || repository.startsWith('-') || digest === undefined) {
    return err(`image "${image}" must be pinned by digest (<repository>@sha256:<64 hex>)`);
  }
  return ok({ repository, digest: digest as Digest });
}
