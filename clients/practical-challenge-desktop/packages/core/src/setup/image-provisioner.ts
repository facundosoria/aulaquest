import { parsePinnedImage, type Digest } from '@tpi/contracts';
import type { CancellationToken } from '../cancellation';
import { PortError } from '../errors';
import type { ContainerEnginePort } from '../ports/container-engine';
import type { HostSystemPort } from '../ports/host-system';
import type { ImageOrigin } from '../ports/image-source';
import { estimatedImageSizeBytes } from '../image-sizes';
import { GIB } from '../requirements';
import type { SetupDiskFacts } from './disk-facts';

/**
 * Makes every image of an environment present on this machine and verified by digest (DSK-005,
 * DSK-016; design `environment-setup`, section 4): the toolchains and services of the delivered
 * stack and the platform images (IDE, editor gateway, egress proxy).
 *
 * - An image already present with the expected digest is skipped (idempotent, resumable: Docker keeps
 *   the layers of an interrupted pull, so a retry continues where it stopped).
 * - A pull that fails never deletes what was already pulled.
 * - A digest that does not match is a configuration error and is never retried; an unreachable
 *   registry is retryable (the setup orchestrator applies the IDE-019 backoff, `Retry-After` included).
 * - The disk is checked once, before the first download.
 */

export type ImageRole =
  | 'toolchain'
  | 'service'
  | 'ide'
  | 'editor-gateway'
  | 'egress-proxy'
  /** An image a runner of the Desktop pulls for a local exercise (today the SQL runner). */
  | 'sql-runner'
  /** An image the repository provisioner runs (`RepositoryProvisioner.requiredImages`, P3). */
  | 'repository-provisioner';

export interface ImageToEnsure {
  /** `repository@sha256:<64 hex>`. */
  readonly reference: string;
  readonly role: ImageRole;
  /** `local-build` images cannot be pulled: they are verified only. */
  readonly origin: ImageOrigin;
  /** Uncompressed size when known (the build's lockfile); feeds the disk pre-check. */
  readonly sizeBytes?: number;
}

/** An image the engine confirmed. `digest` is what the ENGINE reports, not what the caller asked for. */
export interface VerifiedImage {
  readonly reference: string;
  readonly digest: Digest;
  readonly role: ImageRole;
  readonly origin: ImageOrigin;
  /** True when this run downloaded it; false when it was already there. */
  readonly pulled: boolean;
}

export type ImageFailureReason =
  | 'network'
  | 'pull-timeout'
  | 'registry-unavailable'
  | 'image-not-found'
  | 'digest-mismatch'
  | 'disk-full'
  | 'daemon-unavailable'
  /** The Docker daemon refused this user (DSK-031). */
  | 'docker-permission'
  | 'cancelled'
  | 'internal';

export interface ImageFailure {
  readonly reason: ImageFailureReason;
  /** The image that failed; absent for a failure that belongs to the whole set (the disk). */
  readonly role?: ImageRole;
  /** Seconds the registry asked to wait, when it said so. */
  readonly retryAfterSec?: number;
  /** Only for `disk-full`: measured amounts for the actionable message. */
  readonly disk?: SetupDiskFacts;
}

export type EnsureImagesOutcome =
  | { readonly kind: 'ensured'; readonly images: readonly VerifiedImage[] }
  /** `ensured` are the images that were present or pulled before the failure: they are kept. */
  | {
      readonly kind: 'failed';
      readonly failure: ImageFailure;
      readonly ensured: readonly VerifiedImage[];
    };

export interface ImageProgress {
  /** Images present so far (already there, or pulled). */
  readonly done: number;
  /** Distinct images of the set. */
  readonly total: number;
  /** The image being pulled right now. */
  readonly current?: ImageRole;
}

export interface EnsureImagesOptions {
  /** Aborted on cancel: the running pull is killed, nothing already pulled is removed. */
  readonly signal: CancellationToken;
  readonly onProgress: (progress: ImageProgress) => void;
}

export interface ImageProvisionerPort {
  /** Resolves for every EXPECTED result; it rejects only for a programming error. */
  ensure(
    images: readonly ImageToEnsure[],
    options: EnsureImagesOptions,
  ): Promise<EnsureImagesOutcome>;
}

/** Free space kept on top of the images themselves: layers are unpacked, the workspace needs room. */
export const IMAGE_DISK_HEADROOM_BYTES = 2 * GIB;

export interface ImageProvisionerDeps {
  readonly engine: Pick<
    ContainerEnginePort,
    'hasImage' | 'pullByDigest' | 'inspectImage' | 'dataRoot'
  >;
  readonly host: Pick<HostSystemPort, 'freeDiskBytes' | 'diskPath'>;
  /** A line for the developer log; never shown to the student. */
  readonly onWarning?: (message: string) => void;
}

function failureOf(error: unknown): { reason: ImageFailureReason; retryAfterSec?: number } {
  if (!(error instanceof PortError)) return { reason: 'internal' };
  switch (error.code) {
    case 'integrity':
      return { reason: 'digest-mismatch' };
    case 'not-found':
    case 'denied':
      // A manifest that does not exist (a placeholder digest) and a repository the registry will not
      // serve are the same thing to the student: this image cannot be had.
      return { reason: 'image-not-found' };
    case 'network':
      return { reason: 'network' };
    case 'timeout':
      // A deadline does not establish a broken connection; Docker keeps downloaded layers.
      return { reason: 'pull-timeout' };
    case 'rate-limited':
      return {
        reason: 'registry-unavailable',
        ...(error.retryAfterSec === undefined ? {} : { retryAfterSec: error.retryAfterSec }),
      };
    case 'disk-full':
      return { reason: 'disk-full' };
    case 'unavailable':
      return { reason: 'daemon-unavailable' };
    case 'permission':
      return { reason: 'docker-permission' };
    default:
      return { reason: 'internal' };
  }
}

const nameOfError = (error: unknown): string =>
  error instanceof Error ? error.name : 'a non-error';

/** The amounts the actionable disk message shows, never Docker output. */
function diskFactsOf(
  requiredBytes: number | undefined,
  free: { readonly freeBytes: number; readonly path?: string },
): SetupDiskFacts {
  return {
    freeBytes: free.freeBytes,
    ...(free.path === undefined ? {} : { path: free.path }),
    ...(requiredBytes === undefined ? {} : { requiredBytes }),
  };
}

export function createImageProvisioner(deps: ImageProvisionerDeps): ImageProvisionerPort {
  const warn = (message: string): void => {
    try {
      deps.onWarning?.(message);
    } catch {
      // Logging is best effort.
    }
  };

  /** The scarcest free space among the volumes that will hold images and the workspace. */
  async function freeBytes(): Promise<{ freeBytes: number; path?: string } | undefined> {
    const readings: { freeBytes: number; path?: string }[] = [];
    try {
      const hostPath = deps.host.diskPath?.();
      readings.push({
        freeBytes: await deps.host.freeDiskBytes(),
        ...(hostPath === undefined ? {} : { path: hostPath }),
      });
    } catch {
      // An unreadable disk does not block the pull: the pull itself reports a full one.
    }
    try {
      const root = await deps.engine.dataRoot();
      if (root !== undefined) {
        readings.push({ freeBytes: await deps.host.freeDiskBytes(root), path: root });
      }
    } catch {
      // Same: the daemon may be a VM whose disk the host cannot see.
    }
    if (readings.length === 0) return undefined;
    return readings.reduce((min, reading) => (reading.freeBytes < min.freeBytes ? reading : min));
  }

  /** What the engine says the image is; falls back to the verified expectation when it cannot say. */
  async function digestOf(image: ImageToEnsure, expected: Digest): Promise<Digest | undefined> {
    let info;
    try {
      info = await deps.engine.inspectImage(image.reference);
    } catch (error) {
      warn(`The engine could not describe the ${image.role} image (${nameOfError(error)}).`);
      return expected;
    }
    if (info === undefined) return expected;
    if (image.origin === 'local-build') {
      // A local build is addressed by its image id: that is what the engine holds and what ran.
      return info.id === expected ? expected : undefined;
    }
    return info.repoDigests.some((d) => d.endsWith(`@${expected}`)) ? expected : undefined;
  }

  return {
    async ensure(images, options) {
      const { signal, onProgress } = options;
      /** A function, so a check after an `await` is not narrowed to the value it had before it. */
      const aborted = (): boolean => signal.aborted;

      interface Entry {
        readonly image: ImageToEnsure;
        readonly expected: Digest;
      }
      const entries: Entry[] = [];
      const present = new Set<string>();
      // What is on the machine when something fails: kept, never removed (design section 4).
      const fail = (failure: ImageFailure): EnsureImagesOutcome => ({
        kind: 'failed',
        failure,
        ensured: entries
          .filter((entry) => present.has(entry.image.reference))
          .map(({ image, expected }) => ({
            reference: image.reference,
            digest: expected,
            role: image.role,
            origin: image.origin,
            pulled: false,
          })),
      });

      // One download per distinct reference: the same toolchain image declared twice is pulled once.
      const unique = new Map<string, Entry>();
      for (const image of images) {
        const pinned = parsePinnedImage(image.reference);
        if (!pinned.ok) {
          warn(`An image of the ${image.role} role is not pinned by digest.`);
          return fail({ reason: 'digest-mismatch', role: image.role });
        }
        const entry = { image, expected: pinned.value.digest };
        entries.push(entry);
        if (!unique.has(image.reference)) unique.set(image.reference, entry);
      }
      const total = unique.size;
      let done = 0;

      // Present or missing, decided before anything is downloaded (and before the disk is read).
      const missing: Entry[] = [];
      for (const entry of unique.values()) {
        if (aborted()) return fail({ reason: 'cancelled' });
        try {
          if (await deps.engine.hasImage(entry.image.reference)) {
            present.add(entry.image.reference);
            done += 1;
          } else {
            missing.push(entry);
          }
        } catch (error) {
          warn(`Checking the ${entry.image.role} image failed (${nameOfError(error)}).`);
          return fail({ ...failureOf(error), role: entry.image.role });
        }
      }
      onProgress({ done, total });

      // A local build is not something a registry can serve: it is there, or the install is broken.
      const unpullable = missing.find((entry) => entry.image.origin === 'local-build');
      if (unpullable !== undefined) {
        return fail({ reason: 'image-not-found', role: unpullable.image.role });
      }

      let requiredBytes: number | undefined;
      if (missing.length > 0) {
        const sizes: number[] = [];
        let estimated = false;
        for (const { image } of missing) {
          if (aborted()) return fail({ reason: 'cancelled' });
          let size = image.sizeBytes;
          if (size === undefined || !Number.isFinite(size) || size <= 0) {
            try {
              size = (await deps.engine.inspectImage(image.reference))?.sizeBytes;
            } catch {
              // A missing image normally cannot be inspected; the default below reserves room.
            }
          }
          if (size !== undefined && Number.isFinite(size) && size > 0) {
            sizes.push(size);
          } else {
            sizes.push(estimatedImageSizeBytes(image));
            estimated = true;
          }
        }
        if (estimated) {
          warn(
            'Some image sizes are unknown: the disk check uses conservative defaults by image type.',
          );
        }
        const free = await freeBytes();
        if (aborted()) return fail({ reason: 'cancelled' });
        requiredBytes = IMAGE_DISK_HEADROOM_BYTES + sizes.reduce((sum, size) => sum + size, 0);
        if (free !== undefined && free.freeBytes < requiredBytes) {
          return fail({ reason: 'disk-full', disk: diskFactsOf(requiredBytes, free) });
        }
      }

      // Pull one by one: the progress is "image n of m", and a failure leaves the rest untouched.
      for (const { image, expected } of missing) {
        if (aborted()) return fail({ reason: 'cancelled' });
        onProgress({ done, total, current: image.role });
        try {
          await deps.engine.pullByDigest(image.reference, expected, signal);
        } catch (error) {
          if (aborted()) return fail({ reason: 'cancelled' });
          warn(
            `Pulling the ${image.role} image failed (${error instanceof PortError ? error.code : nameOfError(error)}).`,
          );
          const failure = failureOf(error);
          if (failure.reason === 'disk-full') {
            // The pull itself hit ENOSPC: measure after the fact so the message can name the disk.
            const measured = await freeBytes();
            return fail({
              ...failure,
              role: image.role,
              ...(measured === undefined || requiredBytes === undefined
                ? {}
                : { disk: diskFactsOf(requiredBytes, measured) }),
            });
          }
          return fail({ ...failure, role: image.role });
        }
        present.add(image.reference);
        done += 1;
        onProgress({ done, total });
      }

      // The report is the engine's own word: every image is read back once.
      const pulledNow = new Set(missing.map(({ image }) => image.reference));
      const verified = new Map<string, Digest>();
      const ensured: VerifiedImage[] = [];
      for (const { image, expected } of entries) {
        if (aborted()) return fail({ reason: 'cancelled' });
        let digest = verified.get(image.reference);
        if (digest === undefined) {
          digest = await digestOf(image, expected);
          if (digest === undefined) return fail({ reason: 'digest-mismatch', role: image.role });
          verified.set(image.reference, digest);
        }
        ensured.push({
          reference: image.reference,
          digest,
          role: image.role,
          origin: image.origin,
          pulled: pulledNow.has(image.reference),
        });
      }
      return { kind: 'ensured', images: ensured };
    },
  };
}
