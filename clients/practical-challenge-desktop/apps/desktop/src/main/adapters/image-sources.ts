import { parsePinnedImage, type Result } from '@tpi/contracts';
import {
  PortError,
  type ImageSourcePort,
  type PlatformImageSources,
  type ResolvedImage,
} from '@tpi/core';
import type { ImageLock, ImageLockEntry } from '../image-lock';
import type { IdeImageSource } from './docker-ide-provider';

/**
 * Where the platform images (IDE, editor gateway, egress proxy) come from (design
 * `environment-setup`, section 5):
 *
 * - an unpackaged build builds them from `images/` (the dev source, `local-build`);
 * - a packaged build pulls them from the registry by the digests of the lockfile compiled into the
 *   bundle (`registry`) and NEVER builds on the student's machine.
 *
 * A source only resolves: it names the pinned reference. The pull, with its progress, cancel and
 * digest verification, is the image provisioner's.
 */

/** What a packaged build without usable platform images tells the developer (never the student). */
const NOT_PUBLISHED =
  'The image lockfile is a stub (no images are published yet), so this packaged build has no platform images to pull.';

/** A registry image of the lockfile: `repository@digest`, pulled and verified by the provisioner. */
export function createRegistryImageSource(lock: ImageLock, entry: ImageLockEntry): ImageSourcePort {
  return {
    resolve(): Promise<ResolvedImage> {
      if (lock.stub) return Promise.reject(new PortError('not-found', NOT_PUBLISHED));
      return Promise.resolve({
        reference: `${entry.repository}@${entry.digest}`,
        digest: entry.digest,
        origin: 'registry',
        ...(entry.sizeBytes === undefined ? {} : { sizeBytes: entry.sizeBytes }),
      });
    },
  };
}

/**
 * A development image built locally. The dev source answers `repository@sha256:<image id>`: the
 * digest is the id of the image the engine holds, flagged `local-build` so it is never read as a
 * registry digest.
 */
export function createLocalBuildImageSource(dev: IdeImageSource): ImageSourcePort {
  return {
    async resolve(): Promise<ResolvedImage> {
      const reference = await dev.resolve();
      const pinned = parsePinnedImage(reference);
      if (!pinned.ok) throw new PortError('invalid-response', pinned.error);
      return { reference, digest: pinned.value.digest, origin: 'local-build' };
    },
    cancel(): void {
      dev.cancel?.();
    },
  };
}

export interface DevImageSources {
  readonly ide: IdeImageSource;
  readonly editorGateway: IdeImageSource;
  readonly egressProxy: IdeImageSource;
}

export interface PlatformImageSourcesDeps {
  readonly packaged: boolean;
  /** The parsed lockfile compiled into the bundle (or why it could not be read). */
  readonly lock: Result<ImageLock, readonly string[]>;
  /**
   * Creates the development sources. Called only for an unpackaged build, so a packaged one never
   * even holds something that could run `docker build`.
   */
  readonly dev: () => DevImageSources;
  readonly onWarning?: (message: string) => void;
}

/** The three platform image sources of this build. */
export function createPlatformImageSources(deps: PlatformImageSourcesDeps): PlatformImageSources {
  if (!deps.packaged) {
    const dev = deps.dev();
    return {
      ide: createLocalBuildImageSource(dev.ide),
      editorGateway: createLocalBuildImageSource(dev.editorGateway),
      egressProxy: createLocalBuildImageSource(dev.egressProxy),
    };
  }

  if (!deps.lock.ok) {
    try {
      deps.onWarning?.(`The image lockfile is invalid: ${deps.lock.error.join('; ')}.`);
    } catch {
      // Logging is best effort.
    }
    const unusable: ImageSourcePort = {
      resolve: () =>
        Promise.reject(new PortError('not-found', 'The image lockfile of this build is invalid.')),
    };
    return { ide: unusable, editorGateway: unusable, egressProxy: unusable };
  }

  const lock = deps.lock.value;
  if (lock.stub) {
    try {
      deps.onWarning?.(NOT_PUBLISHED);
    } catch {
      // Logging is best effort.
    }
  }
  return {
    ide: createRegistryImageSource(lock, lock.images.ide),
    editorGateway: createRegistryImageSource(lock, lock.images.editorGateway),
    egressProxy: createRegistryImageSource(lock, lock.images.egressProxy),
  };
}

/** The shape the IDE provider, the editor gateway and the egress proxy adapters consume. */
export function toIdeImageSource(source: ImageSourcePort): IdeImageSource {
  return {
    async resolve(): Promise<string> {
      return (await source.resolve()).reference;
    },
    cancel(): void {
      source.cancel?.();
    },
  };
}
