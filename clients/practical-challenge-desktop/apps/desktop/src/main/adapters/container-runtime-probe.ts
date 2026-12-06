import { randomBytes } from 'node:crypto';
import { readFile, statfs as nodeStatfs, unlink, writeFile } from 'node:fs/promises';
import { connect } from 'node:net';
import { join } from 'node:path';
import type {
  ContainerRuntimeProbe,
  DataVolumeReport,
  DisplayReport,
  EngineResources,
} from '@tpi/core';
import { decodeOutput, type CommandRunner } from './exec';

/**
 * The facts of the container flavour's requirement checks (`@tpi/core` `container-checks.ts`), read
 * from inside the app container: `docker info` through the mounted socket, the X socket of WSLg,
 * `/proc/self/mountinfo` (own container id, whether `/data` is a volume) and `statfs`.
 */
export interface ContainerRuntimeProbeDeps {
  readonly env: Readonly<Record<string, string | undefined>>;
  /** Reads a text file (`/proc/self/mountinfo`). */
  readonly readText: (path: string) => Promise<string>;
  readonly run: CommandRunner;
  /** Connects to a Unix socket and closes it; rejects with the socket error (`code`). */
  readonly connectUnix: (path: string) => Promise<void>;
  /** Writes and removes a small file in `dir`; rejects when that is not possible. */
  readonly probeWrite: (dir: string) => Promise<void>;
  readonly statfs: (path: string) => Promise<{ bavail: number | bigint; bsize: number | bigint }>;
  /** The app's user data directory (`--user-data-dir`, `/data` in the image). */
  readonly userDataDir: string;
}

const MOUNTINFO = '/proc/self/mountinfo';
const TIMEOUT_MS = 10_000;

/**
 * The app's own container id. Docker bind-mounts `/etc/hostname`, `/etc/hosts` and
 * `/etc/resolv.conf` from `<data root>/containers/<id>/`, and that source path shows in mountinfo
 * whatever the network mode (the hostname is the host's under `--network host`, so it cannot be used).
 */
export function containerIdFromMountinfo(mountinfo: string): string | undefined {
  return /\/containers\/([0-9a-f]{64})\/(?:hostname|hosts|resolv\.conf)\s/.exec(mountinfo)?.[1];
}

/** Whether `path` is a mount point of its own (field 5 of a mountinfo line). */
export function isMountPoint(mountinfo: string, path: string): boolean {
  const wanted = path.length > 1 ? path.replace(/\/+$/, '') : path;
  return mountinfo.split('\n').some((line) => line.split(' ')[4] === wanted);
}

/** The Unix socket of a local X display (`:0`, `:1.0`, `unix:2`); `undefined` for anything else. */
export function x11SocketPath(display: string): string | undefined {
  const match = /^(?:unix)?:(\d+)(?:\.\d+)?$/.exec(display.trim());
  return match === null ? undefined : `/tmp/.X11-unix/X${match[1] ?? ''}`;
}

/**
 * The TCP endpoint of a network X display (`host.docker.internal:0` is port 6000); `undefined` for a
 * local display (`:0`, `unix:0`) or anything that is not `<host>:<n>[.<s>]`.
 */
export function networkDisplayTarget(
  display: string,
): { readonly host: string; readonly port: number } | undefined {
  const match = /^([A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?):(\d+)(?:\.\d+)?$/.exec(
    display.trim(),
  );
  const host = match?.[1];
  if (host === undefined || host === 'unix') return undefined;
  return { host, port: 6000 + Number(match?.[2]) };
}

const codeOf = (error: unknown): string =>
  typeof error === 'object' && error !== null && 'code' in error && typeof error.code === 'string'
    ? error.code
    : 'unknown error';

export function createContainerRuntimeProbe(
  deps: ContainerRuntimeProbeDeps,
): ContainerRuntimeProbe {
  return {
    dataPath: deps.userDataDir,
    async engineResources(): Promise<EngineResources> {
      const result = await deps.run('docker', ['info', '--format', '{{.OSType}}|{{.MemTotal}}'], {
        timeoutMs: TIMEOUT_MS,
      });
      const [osType = '', mem = ''] = decodeOutput(result.stdout).trim().split('|');
      const memTotalBytes = Number(mem);
      if (result.exitCode !== 0 || osType === '' || !Number.isFinite(memTotalBytes)) {
        throw new Error('docker info gave no OS type and memory');
      }
      return { osType, memTotalBytes };
    },

    async display(): Promise<DisplayReport> {
      const display = deps.env['DISPLAY']?.trim() ?? '';
      if (display === '') return { status: 'missing', detail: 'DISPLAY is not set' };
      const network = networkDisplayTarget(display);
      if (network !== undefined) {
        try {
          const result = await deps.run('xdpyinfo', ['-display', display], { timeoutMs: 3_000 });
          if (result.exitCode !== 0) {
            return {
              status: 'unreachable',
              detail: `X11 ${display} refused the display handshake or authorization`,
              network: true,
            };
          }
          return { status: 'ok', detail: `X11 ${display}`, network: true };
        } catch (error) {
          return {
            status: 'unreachable',
            detail: `The X server at ${network.host}:${String(network.port)} did not answer (${codeOf(error)})`,
            network: true,
          };
        }
      }
      const socket = x11SocketPath(display);
      if (socket === undefined) {
        return { status: 'missing', detail: `DISPLAY ${display} is not a local X display` };
      }
      try {
        await deps.connectUnix(socket);
        return { status: 'ok', detail: `X11 ${display}` };
      } catch (error) {
        const code = codeOf(error);
        return code === 'ENOENT'
          ? { status: 'missing', detail: `No X server socket at ${socket}` }
          : { status: 'unreachable', detail: `The X server at ${socket} did not answer (${code})` };
      }
    },

    async networkMode(): Promise<string | undefined> {
      const id = containerIdFromMountinfo(await deps.readText(MOUNTINFO));
      if (id === undefined) return undefined;
      const result = await deps.run(
        'docker',
        ['inspect', '--format', '{{.HostConfig.NetworkMode}}', id],
        { timeoutMs: TIMEOUT_MS },
      );
      const mode = decodeOutput(result.stdout).trim();
      return result.exitCode === 0 && mode !== '' ? mode : undefined;
    },

    async dataVolume(): Promise<DataVolumeReport> {
      const mounted = isMountPoint(await deps.readText(MOUNTINFO), deps.userDataDir);
      try {
        await deps.probeWrite(deps.userDataDir);
        return { mounted, writable: true };
      } catch (error) {
        return { mounted, writable: false, detail: codeOf(error) };
      }
    },

    async dataFreeBytes(): Promise<number> {
      const stats = await deps.statfs(deps.userDataDir);
      return Number(stats.bavail) * Number(stats.bsize);
    },
  };
}

/** The real dependencies, for `index.ts`. */
export function nodeContainerRuntimeDeps(
  run: CommandRunner,
  userDataDir: string,
): ContainerRuntimeProbeDeps {
  return {
    env: process.env,
    readText: (path) => readFile(path, 'utf8'),
    run,
    connectUnix: (path) =>
      new Promise((resolve, reject) => {
        const socket = connect(path);
        const timer = setTimeout(() => {
          socket.destroy();
          reject(Object.assign(new Error('timeout'), { code: 'ETIMEDOUT' }));
        }, 3_000);
        socket.once('connect', () => {
          clearTimeout(timer);
          socket.end();
          resolve();
        });
        socket.once('error', (error) => {
          clearTimeout(timer);
          reject(error);
        });
      }),
    probeWrite: async (dir) => {
      const file = join(dir, `.tpi-write-check-${randomBytes(4).toString('hex')}`);
      await writeFile(file, 'ok', { mode: 0o600 });
      await unlink(file);
    },
    statfs: (path) => nodeStatfs(path),
    userDataDir,
  };
}
