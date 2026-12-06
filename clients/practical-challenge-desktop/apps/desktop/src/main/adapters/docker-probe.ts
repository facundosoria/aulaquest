import { existsSync } from 'node:fs';
import { isDigest, parsePinnedImage } from '@tpi/contracts';
import {
  PortError,
  type ContainerEngineProbe,
  type EngineInfo,
  type EngineVersion,
} from '@tpi/core';
import { decodeOutput, summarize, type CommandRunner } from './exec';

export interface DockerProbeDeps {
  readonly platform: NodeJS.Platform;
  readonly run: CommandRunner;
  readonly pathExists?: (path: string) => boolean;
  /** Environment for `DOCKER_HOST` (defaults to this process's). */
  readonly env?: Readonly<Record<string, string | undefined>>;
}

const TIMEOUT_MS = 10_000;
/** The single retry of `docker info` when the first answer timed out. */
const INFO_RETRY_TIMEOUT_MS = 30_000;

/**
 * Fixed `docker info` template: only what the compatibility checks need. The full `docker info`
 * dump is never read (it lists the host name and credential helpers).
 */
const INFO_TEMPLATE =
  '{"OSType":{{json .OSType}},"MemTotal":{{json .MemTotal}},"NCPU":{{json .NCPU}},"ServerVersion":{{json .ServerVersion}},"OperatingSystem":{{json .OperatingSystem}},"Name":{{json .Name}},"Driver":{{json .Driver}},"SecurityOptions":{{json .SecurityOptions}},"KernelVersion":{{json .KernelVersion}}}';

interface InfoJson {
  OSType?: unknown;
  MemTotal?: unknown;
  NCPU?: unknown;
  ServerVersion?: unknown;
  OperatingSystem?: unknown;
  Name?: unknown;
  SecurityOptions?: unknown;
  KernelVersion?: unknown;
}

const stripQuotes = (value: string): string => value.replace(/^"(.*)"$/, '$1');

function platformNameOf(server: ServerJson): string {
  const platform = server.Platform as { Name?: unknown } | null | undefined;
  return text(platform?.Name, '');
}

function componentNamesOf(server: ServerJson): string[] {
  if (!Array.isArray(server.Components)) return [];
  return (server.Components as unknown[]).flatMap((c) => {
    const name = (c as { Name?: unknown } | null)?.Name;
    return typeof name === 'string' ? [name] : [];
  });
}

/**
 * The CLI may not use the daemon socket or pipe (DSK-031): on Linux a user outside the `docker`
 * group (`docker.sock`), on Windows a user outside Docker Desktop's local `docker-users` group (the
 * named pipe answers "Access is denied"). Tested before every other pattern: the message also says
 * "denied", "error during connect" or "connect to the Docker daemon". A missing pipe ("cannot find
 * the file specified") stays a stopped daemon.
 */
export const SOCKET_PERMISSION_DENIED =
  /permission denied while trying to connect to the docker (?:daemon socket|api)|dial unix \S*docker\.sock: connect: permission denied|open \/\/\.\/pipe\/[^\s:]+: access is denied/i;

interface ServerJson {
  Platform?: unknown;
  Version?: unknown;
  ApiVersion?: unknown;
  Os?: unknown;
  Arch?: unknown;
  Components?: unknown;
}

const text = (value: unknown, fallback: string): string =>
  typeof value === 'string' && value !== '' ? value : fallback;

function engineVersionOf(server: ServerJson): string {
  if (Array.isArray(server.Components)) {
    for (const component of server.Components as unknown[]) {
      const c = component as { Name?: unknown; Version?: unknown } | null;
      if (c?.Name === 'Engine' && typeof c.Version === 'string') {
        return c.Version;
      }
    }
  }
  return text(server.Version, '');
}

/**
 * Minimal Docker adapter for the requirement checks: it drives the `docker` CLI through
 * `execFile` (argument vector, no shell), so the user's active Docker context (Docker Desktop,
 * Colima, rootless...) is honoured with no socket or pipe handling in the app.
 * Container, network and volume operations arrive with the full adapter (W2).
 */
export function createDockerProbe(deps: DockerProbeDeps): ContainerEngineProbe {
  const pathExists = deps.pathExists ?? existsSync;

  async function serverJson(timeoutMs: number = TIMEOUT_MS): Promise<ServerJson> {
    const result = await deps.run('docker', ['version', '--format', '{{json .Server}}'], {
      timeoutMs,
    });
    if (result.failure === 'not-found') {
      throw new PortError('unavailable', 'The docker CLI was not found.');
    }
    if (result.failure === 'timeout') {
      throw new PortError('timeout', 'The Docker daemon did not answer in time.');
    }
    const stderr = summarize(decodeOutput(result.stderr));
    if (result.exitCode !== 0) {
      if (SOCKET_PERMISSION_DENIED.test(stderr)) throw new PortError('permission', stderr);
      throw new PortError(
        'unavailable',
        stderr === '' ? 'The Docker daemon is not running.' : stderr,
      );
    }
    let parsed: ServerJson | null;
    try {
      parsed = JSON.parse(decodeOutput(result.stdout)) as ServerJson | null;
    } catch (cause) {
      throw new PortError('invalid-response', 'Unreadable output from `docker version`.', {
        cause,
      });
    }
    if (parsed === null || typeof parsed !== 'object') {
      throw new PortError('unavailable', 'The Docker daemon is not running.');
    }
    return parsed;
  }

  async function server(): Promise<EngineVersion> {
    const parsed = await serverJson();
    return {
      engineVersion: engineVersionOf(parsed),
      apiVersion: text(parsed.ApiVersion, 'unknown'),
      os: text(parsed.Os, 'unknown'),
      arch: text(parsed.Arch, 'unknown'),
    };
  }

  /** First line of a successful read-only command, else `''` (the facts are best effort). */
  async function line(args: readonly string[], timeoutMs: number = TIMEOUT_MS): Promise<string> {
    const result = await deps.run('docker', args, { timeoutMs });
    if (result.exitCode !== 0 || result.failure !== undefined) return '';
    return decodeOutput(result.stdout).split(/\r?\n/)[0]?.trim() ?? '';
  }

  /**
   * A daemon that is still starting (Docker Desktop right after login) can answer `ping` and then take
   * longer than the normal timeout to answer `docker info`: one retry with a longer timeout, and a
   * `timeout` error (not a generic failure) so the checks can say "still starting, run them again".
   */
  async function info(): Promise<EngineInfo> {
    try {
      return await infoWithin(TIMEOUT_MS);
    } catch (error) {
      if (error instanceof PortError && error.code === 'timeout') {
        return infoWithin(INFO_RETRY_TIMEOUT_MS);
      }
      throw error;
    }
  }

  async function infoWithin(timeoutMs: number): Promise<EngineInfo> {
    const [serverFacts, infoResult, contextName] = await Promise.all([
      serverJson(timeoutMs),
      deps.run('docker', ['info', '--format', INFO_TEMPLATE], { timeoutMs }),
      line(['context', 'show'], timeoutMs),
    ]);
    if (infoResult.failure === 'timeout') {
      throw new PortError('timeout', 'The Docker daemon did not answer `docker info` in time.');
    }
    if (infoResult.exitCode !== 0 || infoResult.failure !== undefined) {
      throw new PortError(
        'unavailable',
        summarize(decodeOutput(infoResult.stderr)) || 'docker info failed.',
      );
    }
    let facts: InfoJson;
    try {
      facts = JSON.parse(decodeOutput(infoResult.stdout)) as InfoJson;
    } catch (cause) {
      throw new PortError('invalid-response', 'Unreadable output from `docker info`.', { cause });
    }
    // DOCKER_HOST overrides the context for every CLI call, so it is the endpoint in use.
    const hostFromEnv = (deps.env ?? process.env).DOCKER_HOST?.trim() ?? '';
    const endpoint =
      hostFromEnv !== ''
        ? hostFromEnv
        : contextName === ''
          ? ''
          : stripQuotes(
              await line([
                'context',
                'inspect',
                contextName,
                '--format',
                '{{json .Endpoints.docker.Host}}',
              ]),
            );
    const memory = facts.MemTotal;
    return {
      osType: text(facts.OSType, ''),
      memTotalBytes:
        typeof memory === 'number' && Number.isFinite(memory) && memory > 0 ? memory : 0,
      ncpu: typeof facts.NCPU === 'number' ? facts.NCPU : 0,
      serverVersion: text(facts.ServerVersion, engineVersionOf(serverFacts)),
      operatingSystem: text(facts.OperatingSystem, ''),
      name: text(facts.Name, ''),
      kernelVersion: text(facts.KernelVersion, ''),
      rootless:
        Array.isArray(facts.SecurityOptions) &&
        (facts.SecurityOptions as unknown[]).some(
          (o) => typeof o === 'string' && /(^|,)name=rootless(,|$)/.test(o),
        ),
      contextName,
      endpoint,
      platformName: platformNameOf(serverFacts),
      components: componentNamesOf(serverFacts),
    };
  }

  return {
    info,

    async ping() {
      try {
        await server();
        return true;
      } catch {
        return false;
      }
    },

    version: server,

    async dataRoot() {
      // On Windows and macOS the daemon lives in a VM: its root is not a host path.
      if (deps.platform === 'win32' || deps.platform === 'darwin') {
        return undefined;
      }
      const result = await deps.run('docker', ['info', '--format', '{{.DockerRootDir}}'], {
        timeoutMs: TIMEOUT_MS,
      });
      const root = decodeOutput(result.stdout).trim();
      return result.exitCode === 0 && root !== '' && pathExists(root) ? root : undefined;
    },

    /**
     * Presence of a pinned image, read from its RepoDigests. A locally built platform image has no
     * RepoDigests on the classic store, so its own image id is accepted when it equals the pin. "No
     * such image" is `false`; any other CLI failure rejects, so the checks report "not measured"
     * instead of pretending the image is missing (which would overstate the disk requirement).
     */
    async hasImage(image) {
      const pinned = parsePinnedImage(image);
      if (!pinned.ok) return false;
      const field = async (args: readonly string[]): Promise<string | undefined> => {
        const result = await deps.run('docker', args, { timeoutMs: TIMEOUT_MS });
        if (result.failure === 'not-found') {
          throw new PortError('unavailable', 'The docker CLI was not found.');
        }
        if (result.failure === 'timeout') {
          throw new PortError('timeout', 'Docker did not answer in time.');
        }
        if (result.exitCode !== 0) {
          const stderr = summarize(decodeOutput(result.stderr));
          if (/no such image|not found|does not exist/i.test(stderr)) return undefined;
          throw new PortError('unavailable', stderr || 'docker image inspect failed.');
        }
        return decodeOutput(result.stdout).split(/\r?\n/)[0]?.trim() ?? '';
      };

      const digests = await field(['image', 'inspect', '--format', '{{json .RepoDigests}}', image]);
      if (digests !== undefined && digests !== '') {
        try {
          const parsed: unknown = JSON.parse(digests);
          if (
            Array.isArray(parsed) &&
            parsed.some(
              (digest) => typeof digest === 'string' && digest.endsWith(`@${pinned.value.digest}`),
            )
          ) {
            return true;
          }
        } catch {
          // Unreadable answer: try the image id below.
        }
      }
      const id = await field(['image', 'inspect', '--format', '{{.Id}}', pinned.value.digest]);
      return id !== undefined && isDigest(id) && id === pinned.value.digest;
    },
  };
}
