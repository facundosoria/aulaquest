import { describe, expect, it } from 'vitest';
import { PortError } from '@tpi/core';
import { createDockerProbe } from './docker-probe';
import type { CommandResult, CommandRunner } from './exec';

const ok = (stdout: string): CommandResult => ({
  exitCode: 0,
  stdout: Buffer.from(stdout),
  stderr: Buffer.alloc(0),
});

const failed = (stderr: string): CommandResult => ({
  exitCode: 1,
  stdout: Buffer.alloc(0),
  stderr: Buffer.from(stderr),
  failure: 'failed',
});

const noProcess = (failure: 'not-found' | 'timeout'): CommandResult => ({
  exitCode: null,
  stdout: Buffer.alloc(0),
  stderr: Buffer.alloc(0),
  failure,
});

const probe = (result: CommandResult, platform: NodeJS.Platform = 'linux', exists = true) => {
  const calls: string[][] = [];
  const run: CommandRunner = (file, args) => {
    calls.push([file, ...args]);
    return Promise.resolve(result);
  };
  return { calls, engine: createDockerProbe({ platform, run, pathExists: () => exists }) };
};

const SERVER = JSON.stringify({
  Platform: { Name: 'Docker Engine - Community' },
  Components: [{ Name: 'Engine', Version: '27.1.0' }],
  Version: '27.1.0',
  ApiVersion: '1.46',
  Os: 'linux',
  Arch: 'amd64',
});

describe('createDockerProbe', () => {
  it('reads the engine version through the CLI without a shell', async () => {
    const { engine, calls } = probe(ok(SERVER));
    expect(await engine.version()).toEqual({
      engineVersion: '27.1.0',
      apiVersion: '1.46',
      os: 'linux',
      arch: 'amd64',
    });
    expect(calls[0]).toEqual(['docker', 'version', '--format', '{{json .Server}}']);
    expect(await engine.ping()).toBe(true);
  });

  it('falls back to Server.Version when there is no Engine component', async () => {
    const { engine } = probe(ok(JSON.stringify({ Version: '25.0.1', ApiVersion: '1.44' })));
    expect((await engine.version()).engineVersion).toBe('25.0.1');
  });

  it('reports a stopped daemon as unavailable and ping as false', async () => {
    const { engine } = probe(
      failed('Error response from daemon: Docker Desktop is unable to start'),
    );
    await expect(engine.version()).rejects.toThrow('unable to start');
    await expect(engine.version()).rejects.toMatchObject({ code: 'unavailable' });
    expect(await engine.ping()).toBe(false);
  });

  it.each([
    'permission denied while trying to connect to the Docker daemon socket at unix:///var/run/docker.sock: Get "http://%2Fvar%2Frun%2Fdocker.sock/v1.24/version": dial unix /var/run/docker.sock: connect: permission denied',
    'permission denied while trying to connect to the Docker daemon socket at npipe:////./pipe/dockerDesktopLinuxEngine: Get "http://%2F%2F.%2Fpipe%2FdockerDesktopLinuxEngine/v1.47/version": open //./pipe/dockerDesktopLinuxEngine: Access is denied.',
    'error during connect: in the default daemon configuration on Windows, the docker client must be run with elevated privileges to connect: Get "http://%2F%2F.%2Fpipe%2Fdocker_engine/v1.24/version": open //./pipe/docker_engine: Access is denied.',
  ])(
    'reports a denied daemon socket or pipe as permission, not as a stopped daemon (DSK-031): %s',
    async (stderr) => {
      const { engine } = probe(failed(stderr));
      await expect(engine.version()).rejects.toMatchObject({
        code: 'permission',
        retryable: false,
      });
      await expect(engine.version()).rejects.toThrow(/docker\.sock|pipe/);
      expect(await engine.ping()).toBe(false);
    },
  );

  it('keeps a missing Windows pipe as a stopped daemon (DSK-031)', async () => {
    const { engine } = probe(
      failed(
        'error during connect: in the default daemon configuration on Windows, the docker client must be run with elevated privileges to connect: Get "http://%2F%2F.%2Fpipe%2Fdocker_engine/v1.24/version": open //./pipe/docker_engine: The system cannot find the file specified.',
      ),
    );
    await expect(engine.version()).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('treats a null server section as a stopped daemon', async () => {
    const { engine } = probe(ok('null'));
    await expect(engine.version()).rejects.toBeInstanceOf(PortError);
  });

  it('rejects unreadable output', async () => {
    const { engine } = probe(ok('not json'));
    await expect(engine.version()).rejects.toMatchObject({ code: 'invalid-response' });
  });

  it('maps a missing CLI and a timeout', async () => {
    await expect(probe(noProcess('not-found')).engine.version()).rejects.toMatchObject({
      code: 'unavailable',
    });
    await expect(probe(noProcess('timeout')).engine.version()).rejects.toMatchObject({
      code: 'timeout',
    });
  });

  describe('a slow `docker info` (review F13)', () => {
    const INFO = JSON.stringify({
      OSType: 'linux',
      MemTotal: 8_000_000_000,
      NCPU: 4,
      ServerVersion: '27.1.0',
      OperatingSystem: 'Docker Desktop',
      Name: 'docker-desktop',
      SecurityOptions: [],
      KernelVersion: '6.1',
    });

    function slowInfo(infoAnswers: CommandResult[]) {
      const infoTimeouts: (number | undefined)[] = [];
      const remaining = [...infoAnswers];
      const run: CommandRunner = (_file, args, options) => {
        if (args[0] === 'info') {
          infoTimeouts.push(options?.timeoutMs);
          return Promise.resolve(remaining.shift() ?? noProcess('timeout'));
        }
        if (args[0] === 'version') return Promise.resolve(ok(SERVER));
        return Promise.resolve(ok('desktop-linux\n'));
      };
      return { infoTimeouts, engine: createDockerProbe({ platform: 'linux', run }) };
    }

    it('retries once with a longer timeout and succeeds when the daemon was only slow', async () => {
      const { engine, infoTimeouts } = slowInfo([noProcess('timeout'), ok(INFO)]);
      const info = await engine.info?.();
      expect(info?.osType).toBe('linux');
      expect(infoTimeouts).toHaveLength(2);
      expect(infoTimeouts[1] ?? 0).toBeGreaterThan(infoTimeouts[0] ?? 0);
    });

    it('rejects with a timeout error (not a generic failure) when it is still slow', async () => {
      const { engine, infoTimeouts } = slowInfo([noProcess('timeout'), noProcess('timeout')]);
      await expect(engine.info?.()).rejects.toMatchObject({ code: 'timeout' });
      expect(infoTimeouts).toHaveLength(2);
    });

    it('does not retry a failure that is not a timeout', async () => {
      const { engine, infoTimeouts } = slowInfo([failed('daemon error')]);
      await expect(engine.info?.()).rejects.toMatchObject({ code: 'unavailable' });
      expect(infoTimeouts).toHaveLength(1);
    });
  });

  it('reports a host-visible data root on Linux only', async () => {
    const linux = probe(ok('/var/lib/docker\n'));
    expect(await linux.engine.dataRoot()).toBe('/var/lib/docker');
    expect(linux.calls[0]).toEqual(['docker', 'info', '--format', '{{.DockerRootDir}}']);

    const windows = probe(ok('/var/lib/docker\n'), 'win32');
    expect(await windows.engine.dataRoot()).toBeUndefined();
    expect(windows.calls).toHaveLength(0);

    expect(await probe(ok('/var/lib/docker'), 'linux', false).engine.dataRoot()).toBeUndefined();
    expect(await probe(failed('boom')).engine.dataRoot()).toBeUndefined();
  });

  it('tells whether a pinned image is present, by digest and never by tag', async () => {
    const DIGEST = `sha256:${'a'.repeat(64)}`;
    const IMAGE = `ghcr.io/org/tpi-ide@${DIGEST}`;
    const replies = [ok(JSON.stringify([IMAGE]))];
    const calls: string[][] = [];
    const engine = createDockerProbe({
      platform: 'linux',
      run: (file, args) => {
        calls.push([file, ...args]);
        return Promise.resolve(replies.shift() ?? failed('unexpected call'));
      },
    });
    expect(await engine.hasImage?.(IMAGE)).toBe(true);
    expect(calls[0]).toEqual([
      'docker',
      'image',
      'inspect',
      '--format',
      '{{json .RepoDigests}}',
      IMAGE,
    ]);

    const mismatch = probe(ok(JSON.stringify([`ghcr.io/org/tpi-ide@sha256:${'b'.repeat(64)}`])));
    expect(await mismatch.engine.hasImage?.(IMAGE)).toBe(false);

    const missing = probe(failed('Error response from daemon: No such image: x'));
    expect(await missing.engine.hasImage?.(IMAGE)).toBe(false);

    // An unexpected engine failure is NOT "missing": the checks must say "not measured".
    const broken = probe(failed('Error response from daemon: i/o timeout'));
    await expect(broken.engine.hasImage?.(IMAGE)).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('accepts the exact image id of a locally built platform image, and refuses an unpinned name', async () => {
    const DIGEST = `sha256:${'c'.repeat(64)}`;
    const IMAGE = `tpi-ide@${DIGEST}`;
    const replies = [ok('[]'), ok(DIGEST)];
    const engine = createDockerProbe({
      platform: 'linux',
      run: () => Promise.resolve(replies.shift() ?? failed('unexpected call')),
    });
    expect(await engine.hasImage?.(IMAGE)).toBe(true);

    const calls: string[][] = [];
    const tagOnly = createDockerProbe({
      platform: 'linux',
      run: (file, args) => {
        calls.push([file, ...args]);
        return Promise.resolve(ok('[]'));
      },
    });
    expect(await tagOnly.hasImage?.('tpi-ide:latest')).toBe(false);
    expect(calls).toHaveLength(0);
  });
});
