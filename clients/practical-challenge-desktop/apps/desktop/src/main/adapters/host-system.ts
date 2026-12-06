import { statfs } from 'node:fs/promises';
import { createServer } from 'node:net';
import { homedir, totalmem } from 'node:os';
import { PortError, type HostOs, type HostSystemPort } from '@tpi/core';
import type { CommandRunner } from './exec';
import { checkWsl2 } from './wsl';

export interface HostSystemDeps {
  readonly platform: NodeJS.Platform;
  readonly run: CommandRunner;
  readonly totalMemory?: () => number;
  /** Default measurement path: the user's home volume, where Docker Desktop and workspaces live. */
  readonly defaultDiskPath?: string;
  readonly statfs?: (path: string) => Promise<{ bavail: number | bigint; bsize: number | bigint }>;
}

/**
 * Where the disk check measures. In a container the default (the home directory) is a small tmpfs,
 * so a first run that must pull images would fail with `images/disk-full`: measure the user data
 * directory instead, which is the `/data` volume on Docker's data disk. Elsewhere keep the default.
 */
export function diskPathDeps(
  containerMode: boolean,
  userDataDir: string,
): Pick<HostSystemDeps, 'defaultDiskPath'> {
  return containerMode ? { defaultDiskPath: userDataDir } : {};
}

export function toHostOs(platform: NodeJS.Platform): HostOs {
  switch (platform) {
    case 'win32':
      return 'windows';
    case 'darwin':
      return 'macos';
    default:
      return 'linux';
  }
}

/**
 * The drive or mount point a free-space reading belongs to, for the checks report. On Windows it
 * names the drive (`C:`) of `path`; elsewhere it is the path itself (a mount point already tells the
 * student which disk it is). Never a personal value beyond what the student already knows.
 */
export function diskUnitOf(path: string, platform: NodeJS.Platform): string {
  if (platform === 'win32') {
    const drive = /^([A-Za-z]):/.exec(path)?.[1];
    if (drive !== undefined) return `${drive.toUpperCase()}:`;
  }
  return path;
}

function listenOn(port: number): Promise<number> {
  return new Promise((resolve, reject) => {
    const server = createServer();
    server.once('error', reject);
    server.listen(port, '127.0.0.1', () => {
      const address = server.address();
      const bound = typeof address === 'object' && address !== null ? address.port : 0;
      server.close(() => {
        resolve(bound);
      });
    });
  });
}

/** `HostSystemPort` backed by Node `os`/`fs` and, on Windows, `wsl.exe`. */
export function createHostSystem(deps: HostSystemDeps): HostSystemPort {
  const totalMemory = deps.totalMemory ?? totalmem;
  const stat = deps.statfs ?? ((path: string) => statfs(path, { bigint: false }));
  const defaultDiskPath = deps.defaultDiskPath ?? homedir();

  return {
    os: () => toHostOs(deps.platform),

    totalRamBytes: () => Promise.resolve(totalMemory()),

    diskPath: () => diskUnitOf(defaultDiskPath, deps.platform),

    async freeDiskBytes(path) {
      const target = path ?? defaultDiskPath;
      try {
        const stats = await stat(target);
        return Number(stats.bavail) * Number(stats.bsize);
      } catch (cause) {
        throw new PortError('unavailable', `Cannot read free space of ${target}.`, { cause });
      }
    },

    wsl2Status: () =>
      deps.platform === 'win32'
        ? checkWsl2(deps.run)
        : Promise.resolve({ status: 'not-applicable' as const }),

    async findFreePort(preferred) {
      try {
        return await listenOn(preferred ?? 0);
      } catch (cause) {
        if (preferred === undefined) {
          throw new PortError('conflict', 'No free loopback port is available.', { cause });
        }
        return listenOn(0).catch((error: unknown) => {
          throw new PortError('conflict', 'No free loopback port is available.', { cause: error });
        });
      }
    },
  };
}
