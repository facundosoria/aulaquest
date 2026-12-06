/**
 * Fakes for the image provisioning of the setup: an engine that holds a set of images, pulls them
 * with scripted outcomes and reads them back, and a host that reports a configurable free disk. Used
 * by the unit tests of the provisioner and the images step and by the headless `demo:setup`. Not part
 * of the production build.
 */
import { parsePinnedImage, type Digest } from '@tpi/contracts';
import type { CancellationToken } from '../cancellation';
import { PortError } from '../errors';
import type { ContainerEnginePort, ImageInfo } from '../ports/container-engine';
import type { HostSystemPort } from '../ports/host-system';
import { GIB } from '../requirements';

export type PullBehavior = 'ok' | PortError | 'hold';

export interface FakeImageEngine extends Pick<
  ContainerEnginePort,
  'hasImage' | 'pullByDigest' | 'inspectImage' | 'dataRoot'
> {
  /** What the engine holds, by reference. */
  readonly images: Map<string, ImageInfo>;
  /** Every pull that was started, in order (a pull that failed is listed too). */
  readonly pulls: string[];
  /** Every call, in order, as `<method> <reference>`. */
  readonly calls: string[];
  /** Adds an image as if it had been pulled earlier. */
  have(reference: string, info?: Partial<ImageInfo>): void;
  /**
   * Scripts the pulls of one reference: behaviors are consumed in order, the last one repeats. `'ok'`
   * stores the image; a `PortError` rejects; `'hold'` waits for the abort and then rejects like a
   * killed `docker pull` does.
   */
  script(reference: string, ...behaviors: PullBehavior[]): void;
  /** Makes `inspectImage` answer something else than the truth for one reference. */
  lie(reference: string, info: ImageInfo | undefined): void;
  /** Makes every call reject with this error until cleared with `undefined`. */
  breakWith(error: PortError | undefined): void;
  /** Where `dataRoot` points (host path), or `undefined` for a VM that hides it. */
  dataRootPath: string | undefined;
  /** Resolves when the first pull of `reference` has started. */
  pullStarted(reference: string): Promise<void>;
}

export function createFakeImageEngine(): FakeImageEngine {
  const images = new Map<string, ImageInfo>();
  const lies = new Map<string, ImageInfo | undefined>();
  const scripts = new Map<string, PullBehavior[]>();
  const started = new Map<string, { promise: Promise<void>; resolve: () => void }>();
  const calls: string[] = [];
  const pulls: string[] = [];
  let broken: PortError | undefined;

  const startedOf = (reference: string): { promise: Promise<void>; resolve: () => void } => {
    let entry = started.get(reference);
    if (entry === undefined) {
      let resolve!: () => void;
      const promise = new Promise<void>((done) => {
        resolve = done;
      });
      entry = { promise, resolve };
      started.set(reference, entry);
    }
    return entry;
  };

  const storeOf = (reference: string): ImageInfo => {
    const pinned = parsePinnedImage(reference);
    const digest = pinned.ok ? pinned.value.digest : `sha256:${'0'.repeat(64)}`;
    const repository = pinned.ok ? pinned.value.repository : reference;
    return { id: `sha256:${'9'.repeat(64)}`, repoDigests: [`${repository}@${digest}`] };
  };

  const engine: FakeImageEngine = {
    images,
    pulls,
    calls,
    dataRootPath: undefined,
    have(reference, info = {}) {
      images.set(reference, { ...storeOf(reference), ...info });
    },
    script(reference, ...behaviors) {
      scripts.set(reference, behaviors);
    },
    lie(reference, info) {
      lies.set(reference, info);
    },
    breakWith(error) {
      broken = error;
    },
    pullStarted: (reference) => startedOf(reference).promise,

    hasImage(reference) {
      calls.push(`hasImage ${reference}`);
      if (broken !== undefined) return Promise.reject(broken);
      const info = images.get(reference);
      const pinned = parsePinnedImage(reference);
      if (info === undefined) return Promise.resolve(false);
      if (!pinned.ok) return Promise.resolve(true);
      // A local image answers to its own id; a pulled one to the digest in RepoDigests.
      return Promise.resolve(
        info.id === pinned.value.digest ||
          info.repoDigests.some((d) => d.endsWith(`@${pinned.value.digest}`)),
      );
    },

    async pullByDigest(reference: string, _expected: Digest, signal?: CancellationToken) {
      calls.push(`pull ${reference}`);
      pulls.push(reference);
      startedOf(reference).resolve();
      if (broken !== undefined) throw broken;
      const queue = scripts.get(reference) ?? ['ok'];
      const behavior = (queue.length > 1 ? queue.shift() : queue[0]) ?? 'ok';
      if (behavior === 'hold') {
        await new Promise<void>((resolve) => {
          signal?.onAbort(resolve);
        });
        throw new PortError('timeout', 'Docker was cancelled while trying to pull.');
      }
      if (behavior !== 'ok') throw behavior;
      images.set(reference, storeOf(reference));
    },

    inspectImage(reference) {
      calls.push(`inspectImage ${reference}`);
      if (broken !== undefined) return Promise.reject(broken);
      if (lies.has(reference)) return Promise.resolve(lies.get(reference));
      return Promise.resolve(images.get(reference));
    },

    dataRoot() {
      return Promise.resolve(engine.dataRootPath);
    },
  };
  return engine;
}

export interface FakeDiskHost extends Pick<HostSystemPort, 'freeDiskBytes'> {
  /** Free bytes by path (`undefined` key: the default volume). */
  readonly free: Map<string | undefined, number>;
  /** Makes every read reject. */
  failing: boolean;
}

/** A host with 100 GB free on every path unless told otherwise. */
export function createFakeDiskHost(freeBytes = 100 * GIB): FakeDiskHost {
  const host: FakeDiskHost = {
    free: new Map(),
    failing: false,
    freeDiskBytes(path) {
      if (host.failing) return Promise.reject(new Error('the disk cannot be read'));
      return Promise.resolve(host.free.get(path) ?? freeBytes);
    },
  };
  return host;
}
