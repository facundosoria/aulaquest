/**
 * Conservative uncompressed sizes for images the delivered stack does not measure.
 *
 * The platform images come from the build's lockfile with their real `sizeBytes`; the toolchains,
 * services and SQL runner arrive from the challenge stack without one. Instead of skipping the disk
 * check when a size is unknown (the old behaviour), the app assumes these defaults: they are the
 * values measured in the 2026-11-10 audit (`AUDITORIA-disco-desktop-2026-11-10.md`, section 2.2),
 * rounded up, so a default never understates what the pull writes to disk.
 *
 * A real size from the stack or the engine always wins over a default.
 */
const GB = 1_000_000_000;

/** Maven toolchain image: measured 814 MB in the audit. */
export const DEFAULT_MAVEN_IMAGE_BYTES = 0.9 * GB;
/** Node toolchain image (`node:22`): measured 1.65 GB in the audit. */
export const DEFAULT_NODE_IMAGE_BYTES = 1.8 * GB;
/** .NET toolchain image: measured 1.53-1.7 GB in the audit. */
export const DEFAULT_DOTNET_IMAGE_BYTES = 1.8 * GB;
/** The SQL runner (`sandbox-sql-h2`): measured 432 MB in the audit. */
export const DEFAULT_SQL_RUNNER_BYTES = 0.5 * GB;
/** A declared service database (`postgres`, `mysql`): measured 0.65-1.12 GB in the audit. */
export const DEFAULT_SERVICE_IMAGE_BYTES = 1.2 * GB;
/** Any image whose type is unknown: conservative floor, never a zero. */
export const DEFAULT_UNKNOWN_IMAGE_BYTES = 2 * GB;

/** The little this module needs of an image; both the provisioner and the checks can pass theirs. */
export interface SizedImage {
  readonly reference: string;
  /** `toolchain`, `service`, `sql-runner`, `ide`, ...; decides the default when the size is absent. */
  readonly role?: string;
  /** Uncompressed bytes when the stack or the lock knows them. */
  readonly sizeBytes?: number;
}

/**
 * The size to charge for one image: its own uncompressed size when known, else a default by type.
 * Never zero and never `undefined`: an unknown image still reserves room before its pull.
 */
export function estimatedImageSizeBytes(image: SizedImage): number {
  if (image.sizeBytes !== undefined && Number.isFinite(image.sizeBytes) && image.sizeBytes > 0) {
    return image.sizeBytes;
  }
  const reference = image.reference.toLowerCase();
  if (image.role === 'sql-runner') return DEFAULT_SQL_RUNNER_BYTES;
  if (image.role === 'service') return DEFAULT_SERVICE_IMAGE_BYTES;
  if (image.role === 'toolchain') {
    if (reference.includes('maven')) return DEFAULT_MAVEN_IMAGE_BYTES;
    if (/(?:^|[/:@_-])node(?:js)?(?![a-z])/.test(reference)) return DEFAULT_NODE_IMAGE_BYTES;
    if (reference.includes('dotnet') || reference.includes('mcr.microsoft.com')) {
      return DEFAULT_DOTNET_IMAGE_BYTES;
    }
  }
  return DEFAULT_UNKNOWN_IMAGE_BYTES;
}

/** What the missing images still need, without the headroom the caller adds. */
export function estimatedImagesBytes(images: readonly SizedImage[]): number {
  return images.reduce((sum, image) => sum + estimatedImageSizeBytes(image), 0);
}
