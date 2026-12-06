import type { Digest } from '@tpi/contracts';

/**
 * Where an image of the platform (the IDE, the editor gateway, the egress proxy) comes from.
 *
 * - `registry`: a published image, pulled by its manifest digest. The digest is what the registry
 *   serves and what the engine verifies after the pull (a packaged build, design `environment-setup`
 *   section 5).
 * - `local-build`: an image built on this machine from `images/` (an unpackaged development build).
 *   Its digest is the image id (the config digest): the true content address of what runs, but not
 *   something a registry can resolve. It is never reported as if it were a registry digest.
 */
export type ImageOrigin = 'registry' | 'local-build';

export interface ResolvedImage {
  /** Always `repository@sha256:<digest>`: the form the engine adapter accepts for a container. */
  readonly reference: string;
  /** `sha256:<64 hex>`: the manifest digest for `registry`, the image id for `local-build`. */
  readonly digest: Digest;
  readonly origin: ImageOrigin;
  /** Uncompressed size when the source knows it (the build's lockfile does); drives the disk pre-check. */
  readonly sizeBytes?: number;
}

/**
 * Resolves one platform image to a pinned reference. It does NOT pull: pulling is the image
 * provisioner's job, so every download has progress, cancel and the same failure classes. A source
 * that cannot offer the image rejects with `PortError`: `not-found` when it does not exist (a stub
 * lockfile, an image that is not built), `unavailable` when the engine cannot be reached.
 *
 * Serves: DSK-016, IDE-001.
 */
export interface ImageSourcePort {
  resolve(): Promise<ResolvedImage>;
  /** Aborts a build that is in flight (a development source), so quitting does not wait for it. */
  cancel?(): void;
}

/** The three platform images a session needs, by what they do. */
export interface PlatformImageSources {
  readonly ide: ImageSourcePort;
  readonly editorGateway: ImageSourcePort;
  /** The egress proxy; the toolchain proxy shares it with the IDE's. */
  readonly egressProxy: ImageSourcePort;
}
