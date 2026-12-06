import { mkdtemp, readdir, rm, writeFile } from 'node:fs/promises';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it, vi } from 'vitest';
import {
  containerIdFromMountinfo,
  createContainerRuntimeProbe,
  isMountPoint,
  networkDisplayTarget,
  nodeContainerRuntimeDeps,
  x11SocketPath,
  type ContainerRuntimeProbeDeps,
} from './container-runtime-probe';
import type { CommandResult } from './exec';

const ID = 'adb86425bd279acb764d2c1785ccfe2d8c6ad041646872a0afe7480507c2651f';

// Shaped like `/proc/self/mountinfo` of the app container on Docker Desktop 4.92 / engine 29.8 (the
// `/data` and `hostname` lines are copied from a real run; the others are trimmed).
const MOUNTINFO = [
  '505 450 0:350 / / rw,relatime master:567 - overlay overlay rw,lowerdir=/var/lib/desktop-containerd/x',
  '506 505 0:353 / /proc rw,nosuid,nodev,noexec,relatime - proc proc rw',
  '514 505 8:48 /data/docker/volumes/tpict-data-c2/_data /data rw,relatime master:29 - ext4 /dev/sdd rw',
  `515 505 8:48 /data/docker/containers/${ID}/hostname /etc/hostname rw,relatime - ext4 /dev/sdd rw`,
  `516 505 8:48 /data/docker/containers/${ID}/hosts /etc/hosts rw,relatime - ext4 /dev/sdd rw`,
].join('\n');

const ok = (stdout: string): CommandResult => ({
  exitCode: 0,
  stdout: Buffer.from(stdout),
  stderr: Buffer.alloc(0),
});

function deps(overrides: Partial<ContainerRuntimeProbeDeps> = {}): ContainerRuntimeProbeDeps {
  return {
    env: { DISPLAY: ':0' },
    readText: vi.fn(() => Promise.resolve(MOUNTINFO)),
    run: vi.fn((_file: string, args: readonly string[]) =>
      Promise.resolve(
        args[0] === 'info' ? ok('linux|16732622848\n') : ok(args[0] === 'inspect' ? 'host\n' : ''),
      ),
    ),
    connectUnix: vi.fn(() => Promise.resolve()),
    probeWrite: vi.fn(() => Promise.resolve()),
    statfs: vi.fn(() => Promise.resolve({ bavail: 1000, bsize: 4096 })),
    userDataDir: '/data',
    ...overrides,
  };
}

describe('container facts parsers', () => {
  it('finds the own container id in mountinfo, or nothing outside Docker', () => {
    expect(containerIdFromMountinfo(MOUNTINFO)).toBe(ID);
    expect(containerIdFromMountinfo('1 0 0:1 / / rw - ext4 /dev/sda rw')).toBeUndefined();
  });

  it('tells whether a path is its own mount', () => {
    expect(isMountPoint(MOUNTINFO, '/data')).toBe(true);
    expect(isMountPoint(MOUNTINFO, '/data/')).toBe(true);
    expect(isMountPoint(MOUNTINFO, '/home')).toBe(false);
  });

  it('maps a local X display to its socket', () => {
    expect(x11SocketPath(':0')).toBe('/tmp/.X11-unix/X0');
    expect(x11SocketPath(':1.0')).toBe('/tmp/.X11-unix/X1');
    expect(x11SocketPath('unix:2')).toBe('/tmp/.X11-unix/X2');
    expect(x11SocketPath('remote.example:0')).toBeUndefined();
    expect(x11SocketPath('')).toBeUndefined();
  });

  it('maps a network X display to the host and TCP port of its X server', () => {
    expect(networkDisplayTarget('host.docker.internal:0')).toEqual({
      host: 'host.docker.internal',
      port: 6000,
    });
    expect(networkDisplayTarget('192.168.1.5:10.2')).toEqual({ host: '192.168.1.5', port: 6010 });
    expect(networkDisplayTarget('mac:08')).toEqual({ host: 'mac', port: 6008 });
    expect(networkDisplayTarget(':0')).toBeUndefined();
    expect(networkDisplayTarget('unix:0')).toBeUndefined();
    expect(networkDisplayTarget('mac')).toBeUndefined();
    expect(networkDisplayTarget('mac:')).toBeUndefined();
    expect(networkDisplayTarget('mac:x')).toBeUndefined();
  });
});

describe('createContainerRuntimeProbe', () => {
  it('reads the engine OS type and memory from docker info', async () => {
    const d = deps();
    await expect(createContainerRuntimeProbe(d).engineResources()).resolves.toEqual({
      osType: 'linux',
      memTotalBytes: 16732622848,
    });
    expect(d.run).toHaveBeenCalledWith(
      'docker',
      ['info', '--format', '{{.OSType}}|{{.MemTotal}}'],
      expect.anything(),
    );
  });

  it('rejects unreadable docker info output', async () => {
    const probe = createContainerRuntimeProbe(
      deps({ run: () => Promise.resolve({ ...ok(''), exitCode: 1 }) }),
    );
    await expect(probe.engineResources()).rejects.toThrow();
  });

  it.each(['|16732622848\n', 'linux|not-a-number\n'])(
    'rejects docker info without both facts: %j',
    async (stdout) => {
      const probe = createContainerRuntimeProbe(deps({ run: () => Promise.resolve(ok(stdout)) }));
      await expect(probe.engineResources()).rejects.toThrow(
        'docker info gave no OS type and memory',
      );
    },
  );

  it('reports the display as ok, missing or unreachable', async () => {
    await expect(createContainerRuntimeProbe(deps()).display()).resolves.toEqual({
      status: 'ok',
      detail: 'X11 :0',
    });
    await expect(createContainerRuntimeProbe(deps({ env: {} })).display()).resolves.toEqual({
      status: 'missing',
      detail: 'DISPLAY is not set',
    });
    const enoent = Object.assign(new Error('nope'), { code: 'ENOENT' });
    await expect(
      createContainerRuntimeProbe(deps({ connectUnix: () => Promise.reject(enoent) })).display(),
    ).resolves.toEqual({ status: 'missing', detail: 'No X server socket at /tmp/.X11-unix/X0' });
    const refused = Object.assign(new Error('nope'), { code: 'ECONNREFUSED' });
    await expect(
      createContainerRuntimeProbe(deps({ connectUnix: () => Promise.reject(refused) })).display(),
    ).resolves.toEqual({
      status: 'unreachable',
      detail: 'The X server at /tmp/.X11-unix/X0 did not answer (ECONNREFUSED)',
    });
    await expect(
      createContainerRuntimeProbe(deps({ env: { DISPLAY: '$(id)' } })).display(),
    ).resolves.toMatchObject({ status: 'missing' });
  });

  it('opens a network X display with a bounded authorization handshake', async () => {
    const d = deps({ env: { DISPLAY: 'host.docker.internal:1' } });
    await expect(createContainerRuntimeProbe(d).display()).resolves.toEqual({
      status: 'ok',
      detail: 'X11 host.docker.internal:1',
      network: true,
    });
    expect(d.run).toHaveBeenCalledWith('xdpyinfo', ['-display', 'host.docker.internal:1'], {
      timeoutMs: 3_000,
    });
    expect(d.connectUnix).not.toHaveBeenCalled();
    await expect(
      createContainerRuntimeProbe(
        deps({
          env: { DISPLAY: 'host.docker.internal:0' },
          run: () => Promise.resolve({ ...ok(''), exitCode: 1 }),
        }),
      ).display(),
    ).resolves.toEqual({
      status: 'unreachable',
      detail: 'X11 host.docker.internal:0 refused the display handshake or authorization',
      network: true,
    });
  });

  it('reports a network display that cannot be probed as unreachable', async () => {
    const timeout = Object.assign(new Error('xdpyinfo timed out'), { code: 'ETIMEDOUT' });
    await expect(
      createContainerRuntimeProbe(
        deps({ env: { DISPLAY: 'mac:1' }, run: () => Promise.reject(timeout) }),
      ).display(),
    ).resolves.toEqual({
      status: 'unreachable',
      detail: 'The X server at mac:6001 did not answer (ETIMEDOUT)',
      network: true,
    });
  });

  it('does not report a local display as network based', async () => {
    const report = await createContainerRuntimeProbe(deps()).display();
    expect(report).not.toHaveProperty('network');
  });

  it('reads the network mode of its own container', async () => {
    const d = deps();
    await expect(createContainerRuntimeProbe(d).networkMode()).resolves.toBe('host');
    expect(d.run).toHaveBeenCalledWith(
      'docker',
      ['inspect', '--format', '{{.HostConfig.NetworkMode}}', ID],
      expect.anything(),
    );
    await expect(
      createContainerRuntimeProbe(deps({ readText: () => Promise.resolve('') })).networkMode(),
    ).resolves.toBeUndefined();
    await expect(
      createContainerRuntimeProbe(
        deps({ run: () => Promise.resolve({ ...ok(''), exitCode: 1 }) }),
      ).networkMode(),
    ).resolves.toBeUndefined();
    await expect(
      createContainerRuntimeProbe(deps({ run: () => Promise.resolve(ok('\n')) })).networkMode(),
    ).resolves.toBeUndefined();
  });

  it('checks that the data directory is a mounted, writable volume', async () => {
    await expect(createContainerRuntimeProbe(deps()).dataVolume()).resolves.toEqual({
      mounted: true,
      writable: true,
    });
    const denied = Object.assign(new Error('x'), { code: 'EACCES' });
    await expect(
      createContainerRuntimeProbe(
        deps({ userDataDir: '/home/user', probeWrite: () => Promise.reject(denied) }),
      ).dataVolume(),
    ).resolves.toEqual({ mounted: false, writable: false, detail: 'EACCES' });
    await expect(
      createContainerRuntimeProbe(deps({ probeWrite: () => Promise.reject(denied) })).dataVolume(),
    ).resolves.toEqual({ mounted: true, writable: false, detail: 'EACCES' });
  });

  it('measures the free space of the data disk', async () => {
    await expect(createContainerRuntimeProbe(deps()).dataFreeBytes()).resolves.toBe(4096000);
  });

  it('wires the real container dependencies to the injected runner and user data dir', async () => {
    const directory = await mkdtemp(join(tmpdir(), 'tpi-container-probe-'));
    try {
      const run = vi.fn(() => Promise.resolve(ok('')));
      const real = nodeContainerRuntimeDeps(run, directory);
      const mountinfo = join(directory, 'mountinfo');
      await writeFile(mountinfo, 'a mounted file');

      expect(real.env).toBe(process.env);
      expect(real.userDataDir).toBe(directory);
      expect(real.run).toBe(run);
      await expect(real.readText(mountinfo)).resolves.toBe('a mounted file');
      await expect(real.probeWrite(directory)).resolves.toBeUndefined();
      await expect(readdir(directory)).resolves.toEqual(['mountinfo']);
      const stats = await real.statfs(directory);
      expect(Number(stats.bavail)).toBeGreaterThan(0);
      expect(Number(stats.bsize)).toBeGreaterThan(0);
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });

  it.skipIf(process.platform === 'win32')(
    'connects to a real local Unix socket and reports a missing one',
    async () => {
      const directory = await mkdtemp(join(tmpdir(), 'tpi-container-probe-'));
      const socketPath = join(directory, 'x11.sock');
      const server = createServer((socket) => socket.end());
      await new Promise<void>((resolve) => server.listen(socketPath, resolve));
      try {
        const real = nodeContainerRuntimeDeps(vi.fn(), directory);
        await expect(real.connectUnix(socketPath)).resolves.toBeUndefined();
        await expect(real.connectUnix(join(directory, 'missing.sock'))).rejects.toMatchObject({
          code: 'ENOENT',
        });
      } finally {
        await new Promise<void>((resolve) => {
          server.close(() => {
            resolve();
          });
        });
        await rm(directory, { recursive: true, force: true });
      }
    },
  );
});
