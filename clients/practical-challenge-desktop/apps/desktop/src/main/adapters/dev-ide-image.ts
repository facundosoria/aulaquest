import { PortError } from '@tpi/core';
import { ENVIRONMENT_NOT_INSTALLED, type IdeImageSource } from './docker-ide-provider';
import { decodeOutput, summarize, type CommandRunner } from './exec';

export const DEV_IDE_TAG = 'tpi-ide:dev';

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

const IMAGE_ID = /^sha256:[0-9a-f]{64}$/;
const NO_SUCH_IMAGE = /no such image|not found/i;
const BUILD_TIMEOUT_MS = 15 * 60_000;
const INSPECT_TIMEOUT_MS = 15_000;

export interface DevIdeImageDeps {
  readonly run: CommandRunner;
  /** Directory holding the IDE `Dockerfile` (`images/ide` in the repository). */
  readonly contextDir: string;
  readonly tag?: string;
  /** Name used in messages. Default `IDE`. */
  readonly label?: string;
  /** What the user runs to build the image by hand. Default `npm run ide:build`. */
  readonly buildCommand?: string;
  /** Produces build-context artifacts (for example the standalone TypeScript telemetry agent). */
  readonly prepareBuild?: (signal: AbortSignal) => Promise<void>;
  /** Forces old local images to rebuild when a required bundled capability is missing. */
  readonly requiredLabel?: { readonly key: string; readonly value: string };
  /**
   * Build the image when it is missing. Only for development (`!app.isPackaged`): the production
   * path pulls the image by digest and never builds on the student's machine.
   */
  readonly buildIfMissing: boolean;
  /**
   * Development only, with `buildIfMissing`: build once per process even when the image exists.
   * The layer cache makes it cheap when nothing changed, and a Dockerfile or script change (the
   * egress proxy policy format, the IDE settings) is never left running from a stale local image.
   */
  readonly rebuild?: boolean;
  /**
   * The app is packaged: a missing image is not something the student can build, so the message says
   * the installation is broken instead of giving the developer instruction.
   */
  readonly packaged?: boolean;
  /** Anomalies that do not stop the start (a rebuild that failed while a good image exists). */
  readonly onWarning?: (message: string) => void;
}

/**
 * Development image source: the locally built `tpi-ide:dev`, referenced by its immutable image id
 * as `tpi-ide@sha256:<id>` so the adapter's digest-pinning guard stays untouched (with the
 * containerd image store, Docker Desktop's default, a local image answers to that reference).
 */
export function createDevIdeImageSource(deps: DevIdeImageDeps): IdeImageSource {
  const tag = deps.tag ?? DEV_IDE_TAG;
  const repository = tag.split(':')[0] ?? tag;
  const label = deps.label ?? 'IDE';
  const buildCommand = deps.buildCommand ?? 'npm run ide:build';

  async function imageId(): Promise<string | undefined> {
    const format =
      deps.requiredLabel === undefined
        ? '{{.Id}}'
        : `{{.Id}}|{{index .Config.Labels "${deps.requiredLabel.key}"}}`;
    const result = await deps.run('docker', ['image', 'inspect', '--format', format, tag], {
      timeoutMs: INSPECT_TIMEOUT_MS,
    });
    if (result.failure === 'not-found') {
      throw new PortError('unavailable', 'The docker CLI was not found.');
    }
    if (result.exitCode === 0) {
      const [id = '', labelValue] = decodeOutput(result.stdout).trim().split('|');
      if (!IMAGE_ID.test(id)) return undefined;
      if (deps.requiredLabel !== undefined && labelValue !== deps.requiredLabel.value)
        return undefined;
      return id;
    }
    const stderr = summarize(decodeOutput(result.stderr));
    if (NO_SUCH_IMAGE.test(stderr)) return undefined;
    throw new PortError('unavailable', stderr === '' ? 'Docker did not answer.' : stderr);
  }

  async function runBuild(signal: AbortSignal): Promise<void> {
    const isAborted = (): boolean => signal.aborted;
    try {
      await deps.prepareBuild?.(signal);
    } catch (error) {
      if (isAborted())
        throw new PortError('unavailable', `Building the ${label} image was cancelled.`);
      throw error;
    }
    if (isAborted())
      throw new PortError('unavailable', `Building the ${label} image was cancelled.`);
    const result = await deps.run(
      'docker',
      ['build', '--platform=linux/amd64', '--quiet', '--tag', tag, deps.contextDir],
      {
        timeoutMs: BUILD_TIMEOUT_MS,
        signal,
      },
    );
    if (result.failure === 'aborted' || isAborted()) {
      throw new PortError('unavailable', `Building the ${label} image was cancelled.`);
    }
    if (result.exitCode !== 0 || result.failure !== undefined) {
      throw new PortError(
        'unknown',
        `Building the ${label} image failed: ${summarize(decodeOutput(result.stderr), 400)}`,
      );
    }
  }

  /** The one `docker build` in flight: concurrent callers share it instead of starting another. */
  let building: { promise: Promise<void>; abort: AbortController } | undefined;

  function build(): Promise<void> {
    if (building !== undefined) return building.promise;
    const abort = new AbortController();
    const promise = runBuild(abort.signal).finally(() => {
      if (building?.abort === abort) building = undefined;
    });
    building = { promise, abort };
    return promise;
  }

  /** The rebuild of this run was attempted (and finished, failed or not): it is not repeated. */
  let rebuildDone = false;

  return {
    cancel(): void {
      building?.abort.abort();
    },

    async resolve(): Promise<string> {
      if (deps.buildIfMissing && deps.rebuild === true && !rebuildDone) {
        try {
          await build();
          rebuildDone = true;
        } catch (error) {
          // A cancelled build is not an attempt: the next start builds again.
          if (error instanceof PortError && error.code === 'unavailable') throw error;
          rebuildDone = true;
          // A failed REBUILD must not lock the student out when a good local image exists: run what
          // there is and say so. Without any image the failure is the answer.
          const existing = await imageId();
          if (existing === undefined) throw error;
          deps.onWarning?.(
            `Rebuilding the ${label} image failed, so the existing local image is used (it may be out of date): ${messageOf(error)}`,
          );
        }
      }
      let id = await imageId();
      if (id === undefined) {
        if (!deps.buildIfMissing) {
          throw new PortError(
            'not-found',
            deps.packaged === true
              ? ENVIRONMENT_NOT_INSTALLED()
              : `The ${label} image ${tag} is not built. Run "${buildCommand}" and try again.`,
          );
        }
        await build();
        id = await imageId();
      }
      if (id === undefined) {
        throw new PortError(
          'not-found',
          `The ${label} image ${tag} is not available after building.`,
        );
      }
      return `${repository}@${id}`;
    },
  };
}
