import { createServer } from 'node:net';
import { describe, expect, it } from 'vitest';
import type { CommandRunner } from './exec';
import { createHostSystem, diskPathDeps, diskUnitOf, toHostOs } from './host-system';

const neverRun: CommandRunner = () => Promise.reject(new Error('must not run'));

describe('toHostOs', () => {
  it('maps Node platforms', () => {
    expect(toHostOs('win32')).toBe('windows');
    expect(toHostOs('darwin')).toBe('macos');
    expect(toHostOs('linux')).toBe('linux');
    expect(toHostOs('freebsd')).toBe('linux');
  });
});

describe('createHostSystem', () => {
  it('names the drive or path the default reading belongs to (checks report)', () => {
    expect(diskUnitOf('C:\\Users\\student', 'win32')).toBe('C:');
    expect(diskUnitOf('d:/data', 'win32')).toBe('D:');
    expect(diskUnitOf('/home/student', 'linux')).toBe('/home/student');
    expect(diskUnitOf('/Users/student', 'darwin')).toBe('/Users/student');
    const host = createHostSystem({
      platform: 'win32',
      run: neverRun,
      defaultDiskPath: 'C:\\Users\\student',
    });
    expect(host.diskPath?.()).toBe('C:');
  });

  it('reports RAM and OS', async () => {
    const host = createHostSystem({ platform: 'linux', run: neverRun, totalMemory: () => 123 });
    expect(host.os()).toBe('linux');
    expect(await host.totalRamBytes()).toBe(123);
  });

  it('computes free disk from statfs for the default and for a given path', async () => {
    const seen: string[] = [];
    const host = createHostSystem({
      platform: 'linux',
      run: neverRun,
      defaultDiskPath: '/home/me',
      statfs: (path) => {
        seen.push(path);
        return Promise.resolve({ bavail: 1000, bsize: 4096n });
      },
    });
    expect(await host.freeDiskBytes()).toBe(4_096_000);
    expect(await host.freeDiskBytes('/data')).toBe(4_096_000);
    expect(seen).toEqual(['/home/me', '/data']);
  });

  it('turns a statfs failure into a PortError', async () => {
    const host = createHostSystem({
      platform: 'linux',
      run: neverRun,
      statfs: () => Promise.reject(new Error('ENOENT')),
    });
    await expect(host.freeDiskBytes('/nope')).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('does not touch WSL outside Windows', async () => {
    const host = createHostSystem({ platform: 'darwin', run: neverRun });
    expect(await host.wsl2Status()).toEqual({ status: 'not-applicable' });
  });

  it('asks wsl.exe on Windows', async () => {
    const files: string[] = [];
    const host = createHostSystem({
      platform: 'win32',
      run: (file) => {
        files.push(file);
        return Promise.resolve({
          exitCode: null,
          stdout: Buffer.alloc(0),
          stderr: Buffer.alloc(0),
          failure: 'not-found' as const,
        });
      },
    });
    expect((await host.wsl2Status()).status).toBe('missing');
    expect(files).toEqual(['wsl.exe']);
  });

  it('finds free loopback ports, honouring a free preferred port', async () => {
    const host = createHostSystem({ platform: 'linux', run: neverRun });
    const any = await host.findFreePort();
    expect(any).toBeGreaterThan(0);
    expect(await host.findFreePort(any)).toBe(any);
  });

  it('falls back to another port when the preferred one is taken', async () => {
    const host = createHostSystem({ platform: 'linux', run: neverRun });
    const preferred = await host.findFreePort();
    const blocker = createServer();
    await new Promise<void>((resolve, reject) => {
      blocker.once('error', reject);
      blocker.listen(preferred, '127.0.0.1', () => {
        resolve();
      });
    });

    try {
      const chosen = await host.findFreePort(preferred);
      expect(chosen).toBeGreaterThan(0);
      expect(chosen).not.toBe(preferred);
    } finally {
      await new Promise<void>((resolve) => {
        blocker.close(() => {
          resolve();
        });
      });
    }
  });

  it('measures the home directory when no path is given', async () => {
    const host = createHostSystem({ platform: 'linux', run: neverRun });

    const bytes = await host.freeDiskBytes();

    expect(Number.isFinite(bytes)).toBe(true);
    expect(bytes).toBeGreaterThanOrEqual(0);
  });
});

describe('diskPathDeps', () => {
  it('measures the user data directory (the data volume) in container mode', () => {
    expect(diskPathDeps(true, '/data')).toEqual({ defaultDiskPath: '/data' });
  });

  it('leaves the default (the home directory) outside container mode', () => {
    expect(diskPathDeps(false, '/home/me/.config/app')).toEqual({});
  });

  it('feeds the disk check of a container host', async () => {
    const seen: string[] = [];
    const host = createHostSystem({
      platform: 'linux',
      run: neverRun,
      ...diskPathDeps(true, '/data'),
      statfs: (path) => {
        seen.push(path);
        return Promise.resolve({ bavail: 1, bsize: 1 });
      },
    });
    await host.freeDiskBytes();
    expect(seen).toEqual(['/data']);
  });
});
