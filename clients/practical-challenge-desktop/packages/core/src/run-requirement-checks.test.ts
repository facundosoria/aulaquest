import { describe, expect, it, vi } from 'vitest';
import type { ContainerRuntimeProbe, ContainerUi } from './container-checks';
import type { EngineInfo } from './engine-compat';
import { PortError } from './errors';
import type { BackendConnectivityPort } from './ports/connectivity';
import type { ContainerEngineProbe } from './ports/container-engine';
import type { HostOs, HostSystemPort, Wsl2Report } from './ports/host-system';
import { GIB, type RequirementCheck, type RequirementCheckId } from './requirements';
import { runRequirementChecks } from './run-requirement-checks';
import { IMAGE_DISK_HEADROOM_BYTES } from './setup/image-provisioner';
import { DEFAULT_UNKNOWN_IMAGE_BYTES } from './image-sizes';

interface HostOptions {
  os?: HostOs;
  ramBytes?: number;
  diskBytes?: Record<string, number> | number;
  wsl2?: Wsl2Report;
  failRam?: boolean;
  diskPath?: string;
}

function fakeHost(options: HostOptions = {}): HostSystemPort {
  const { os = 'linux', ramBytes = 16 * GIB, diskBytes = 100 * GIB } = options;
  return {
    os: () => os,
    totalRamBytes: () =>
      options.failRam === true ? Promise.reject(new Error('boom')) : Promise.resolve(ramBytes),
    freeDiskBytes: (path) =>
      Promise.resolve(
        typeof diskBytes === 'number' ? diskBytes : (diskBytes[path ?? 'default'] ?? 0),
      ),
    diskPath: () => options.diskPath ?? (os === 'windows' ? 'C:' : '/home/student'),
    wsl2Status: () => Promise.resolve(options.wsl2 ?? { status: 'not-applicable' }),
    findFreePort: () => Promise.resolve(0),
  };
}

interface EngineOptions {
  running?: boolean;
  /** The CLI is refused the daemon socket (user outside the `docker` group). */
  socketDenied?: boolean;
  version?: string;
  dataRoot?: string | undefined;
  /** Presence by reference; absent means the probe cannot answer. */
  images?: Readonly<Record<string, boolean>>;
}

interface FakeEngine extends ContainerEngineProbe {
  /** Names of the engine calls received, in order. */
  readonly calls: string[];
}

function fakeEngine(options: EngineOptions = {}): FakeEngine {
  const { running = true, socketDenied = false, version = '27.1.0' } = options;
  const calls: string[] = [];
  return {
    calls,
    ping: () => {
      calls.push('ping');
      return Promise.resolve(running && !socketDenied);
    },
    version: () => {
      calls.push('version');
      if (socketDenied) {
        return Promise.reject(new PortError('permission', 'permission denied on docker.sock'));
      }
      if (!running) {
        return Promise.reject(new PortError('unavailable', 'The Docker daemon is not running.'));
      }
      return Promise.resolve({
        engineVersion: version,
        apiVersion: '1.46',
        os: 'linux',
        arch: 'amd64',
      });
    },
    dataRoot: () => {
      calls.push('dataRoot');
      return Promise.resolve(options.dataRoot);
    },
    ...(options.images === undefined
      ? {}
      : {
          hasImage: (image: string) => {
            calls.push(`hasImage:${image}`);
            return Promise.resolve(options.images?.[image] ?? false);
          },
        }),
  };
}

const reachable: BackendConnectivityPort = { check: () => Promise.resolve({ reachable: true }) };

function byId(checks: readonly RequirementCheck[], id: RequirementCheckId): RequirementCheck {
  const found = checks.find((c) => c.id === id);
  if (found === undefined) {
    throw new Error(`missing check ${id}`);
  }
  return found;
}

describe('runRequirementChecks', () => {
  it('passes everything on a capable machine and reports os and Docker version (DSK-002, DSK-010)', async () => {
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine: fakeEngine(),
      connectivity: reachable,
    });

    expect(report.passed).toBe(true);
    expect(report.checks.map((c) => c.id)).toEqual([
      'docker-access',
      'docker-running',
      'docker-version',
      'wsl2',
      'ram',
      'disk',
      'connectivity',
    ]);
    expect(report.checks.every((c) => c.status === 'pass')).toBe(true);
    expect(report.system).toMatchObject({
      os: 'linux',
      dockerVersion: '27.1.0',
      totalRamBytes: 16 * GIB,
      freeDiskBytes: 100 * GIB,
    });
  });

  it('reports Docker stopped and skips the checks that need the engine (DSK-002)', async () => {
    const engine = fakeEngine({ running: false });
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine,
      connectivity: reachable,
    });

    expect(report.passed).toBe(false);
    const running = byId(report.checks, 'docker-running');
    expect(running.status).toBe('fail');
    expect(running.remediation).toMatch(/iniciá Docker/i);
    expect(byId(report.checks, 'docker-version').status).toBe('skipped');
    expect(byId(report.checks, 'docker-access').status).toBe('skipped');
    // `version` only tells why the daemon did not answer.
    expect(engine.calls).toEqual(['ping', 'version']);
    // Host-only checks still run so the student sees everything at once.
    expect(byId(report.checks, 'ram').status).toBe('pass');
    expect(report.system.dockerVersion).toBeUndefined();
  });

  it('reports a refused Docker socket as its own failure, not as Docker stopped (DSK-031)', async () => {
    const engine = fakeEngine({ socketDenied: true });
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine,
      connectivity: reachable,
    });

    expect(report.passed).toBe(false);
    const access = byId(report.checks, 'docker-access');
    expect(access.status).toBe('fail');
    expect(access.remediation).toMatch(/grupo docker/);
    expect(access.remediation).toMatch(/equivalente a root/);
    for (const id of ['docker-running', 'docker-version'] as const) {
      expect(byId(report.checks, id)).toMatchObject({
        status: 'skipped',
        detail: 'No se revisó porque este usuario no puede usar Docker.',
      });
    }
    expect(report.checks.filter((c) => c.status === 'fail').map((c) => c.id)).toEqual([
      'docker-access',
    ]);
    expect(engine.calls).toEqual(['ping', 'version']);
    expect(report.system.dockerVersion).toBeUndefined();
  });

  it('gives the Windows remediation for a refused Docker Desktop pipe (DSK-031)', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({ os: 'windows', wsl2: { status: 'ok' } }),
      engine: fakeEngine({ socketDenied: true }),
      connectivity: reachable,
    });
    const access = byId(report.checks, 'docker-access');
    expect(access.status).toBe('fail');
    expect(access.remediation).toMatch(/grupo local docker-users/);
    expect(access.remediation).not.toMatch(/sudo/);
  });

  it('waits for a hung daemon once, not twice, while asking why it did not answer (R3-002)', async () => {
    vi.useFakeTimers();
    try {
      const hangMs = 10_000;
      const engine: ContainerEngineProbe = {
        ping: () =>
          new Promise((resolve) => {
            setTimeout(() => {
              resolve(false);
            }, hangMs);
          }),
        version: () =>
          new Promise((_, reject) => {
            setTimeout(() => {
              reject(new PortError('timeout', 'The Docker daemon did not answer in time.'));
            }, hangMs);
          }),
        dataRoot: () => Promise.resolve(undefined),
      };
      let settled = false;
      const pending = runRequirementChecks({ host: fakeHost(), engine, connectivity: reachable });
      void pending.then(() => {
        settled = true;
      });
      await vi.advanceTimersByTimeAsync(hangMs);
      expect(settled).toBe(true);
      const report = await pending;
      expect(byId(report.checks, 'docker-running').status).toBe('fail');
      expect(byId(report.checks, 'docker-access').status).toBe('skipped');
    } finally {
      vi.useRealTimers();
    }
  });

  it('passes the Docker access check once the user may use the socket (DSK-031)', async () => {
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine: fakeEngine(),
      connectivity: reachable,
    });
    expect(byId(report.checks, 'docker-access').status).toBe('pass');
  });

  it('fails an old Docker Engine with the detected version', async () => {
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine: fakeEngine({ version: '23.0.6' }),
      connectivity: reachable,
    });
    const check = byId(report.checks, 'docker-version');
    expect(check.status).toBe('fail');
    expect(check.remediation).toContain('23.0.6');
  });

  it('fails WSL2 on Windows when it is missing', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({ os: 'windows', wsl2: { status: 'missing' } }),
      engine: fakeEngine(),
      connectivity: reachable,
    });
    const wsl = byId(report.checks, 'wsl2');
    expect(wsl.status).toBe('fail');
    expect(wsl.remediation).toContain('wsl --install');
  });

  it('fails WSL2 when its virtual machine cannot start and surfaces the cause', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({
        os: 'windows',
        wsl2: { status: 'broken', detail: 'HCS_E_INSUFFICIENT_RESOURCES' },
      }),
      engine: fakeEngine(),
      connectivity: reachable,
    });
    const wsl = byId(report.checks, 'wsl2');
    expect(wsl.status).toBe('fail');
    expect(wsl.remediation).toMatch(/wsl --shutdown/);
    expect(wsl.detail).toContain('HCS_E_INSUFFICIENT_RESOURCES');
  });

  it('passes WSL2 on Windows when it works', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({ os: 'windows', wsl2: { status: 'ok' } }),
      engine: fakeEngine(),
      connectivity: reachable,
    });
    expect(byId(report.checks, 'wsl2').status).toBe('pass');
  });

  it('fails low RAM naming the detected and required amounts', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({ ramBytes: 4 * GIB }),
      engine: fakeEngine(),
      connectivity: reachable,
    });
    const ram = byId(report.checks, 'ram');
    expect(ram.status).toBe('fail');
    expect(ram.remediation).toContain('8.0 GB');
    expect(ram.remediation).toContain('4.0 GB');
    expect(report.passed).toBe(false);
  });

  it('uses the scarcest volume between the workspace and the Docker data root', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({ diskBytes: { default: 100 * GIB, '/data/docker': 10 * GIB } }),
      engine: fakeEngine({ dataRoot: '/data/docker' }),
      connectivity: reachable,
    });
    const disk = byId(report.checks, 'disk');
    expect(disk.status).toBe('warn');
    expect(disk.detail).toContain('Datos de Docker');
    expect(report.system.freeDiskBytes).toBe(10 * GIB);
    expect(report.passed).toBe(true);
  });

  it('blocks below the floor even with every image present, and warns between floor and 15 GiB', async () => {
    const below = await runRequirementChecks({
      host: fakeHost({ diskBytes: 3 * GIB }),
      engine: fakeEngine({ dataRoot: undefined }),
      connectivity: reachable,
    });
    expect(byId(below.checks, 'disk').status).toBe('fail');
    expect(below.passed).toBe(false);

    const warned = await runRequirementChecks({
      host: fakeHost({ diskBytes: 10 * GIB }),
      engine: fakeEngine({ dataRoot: undefined }),
      connectivity: reachable,
      platformImages: [
        { reference: `ghcr.io/org/ide@sha256:${'a'.repeat(64)}`, sizeBytes: 1_000_000_000 },
      ],
    });
    // The image is present in this fake engine only when `images` says so; absent means missing.
    expect(byId(warned.checks, 'disk').status).toBe('warn');
    expect(warned.passed).toBe(true);
  });

  it('reports the host reading with its drive and the Docker reading with its path (DSK-002)', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({
        os: 'windows',
        wsl2: { status: 'ok' },
        diskBytes: { default: 100 * GIB, 'C:': 100 * GIB, '/data/docker': 40 * GIB },
        diskPath: 'C:',
      }),
      engine: fakeEngine({ dataRoot: '/data/docker' }),
      connectivity: reachable,
    });
    expect(report.system).toMatchObject({
      hostPath: 'C:',
      hostFreeBytes: 100 * GIB,
      dockerPath: '/data/docker',
      dockerFreeBytes: 40 * GIB,
      dockerDiskStatus: 'measured',
      freeDiskBytes: 40 * GIB,
    });
    expect(byId(report.checks, 'disk').detail).toContain('Disco C:');
    expect(byId(report.checks, 'disk').detail).toContain('/data/docker');
  });

  it('marks the Docker disk as NOT measured when the engine lives in a VM (Windows/macOS)', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({
        os: 'windows',
        wsl2: { status: 'ok' },
        diskBytes: 100 * GIB,
        diskPath: 'C:',
      }),
      engine: fakeEngine({ dataRoot: undefined }),
      connectivity: reachable,
    });
    expect(report.system.dockerDiskStatus).toBe('not-measured');
    expect(report.system.dockerFreeBytes).toBeUndefined();
    expect(report.system.dockerPath).toBeUndefined();
    expect(report.system.hostFreeBytes).toBe(100 * GIB);
    expect(byId(report.checks, 'disk').detail).toContain('no medidos');
  });

  it('reports the missing platform images and uses conservative defaults when no size is delivered', async () => {
    const present = `ghcr.io/org/ide@sha256:${'a'.repeat(64)}`;
    const missing = `ghcr.io/org/gateway@sha256:${'b'.repeat(64)}`;
    const unknownSize = `ghcr.io/org/proxy@sha256:${'c'.repeat(64)}`;
    const report = await runRequirementChecks({
      host: fakeHost({ diskBytes: 20 * GIB }),
      engine: fakeEngine({ images: { [present]: true, [missing]: false, [unknownSize]: false } }),
      connectivity: reachable,
      platformImages: [
        { reference: present, sizeBytes: 1_000_000_000 },
        { reference: missing, sizeBytes: 500_000_000 },
        { reference: unknownSize },
      ],
    });
    expect(report.system.missingImages).toEqual([missing, unknownSize]);
    // 0.5 GB real + 2 GB conservative default for the unknown one, plus the pull headroom.
    expect(report.system.requiredBytes).toBe(
      500_000_000 + DEFAULT_UNKNOWN_IMAGE_BYTES + IMAGE_DISK_HEADROOM_BYTES,
    );
    expect(byId(report.checks, 'disk').status).toBe('pass');
  });

  it('states the exact pull requirement when every missing image has a size, and zero when all are present', async () => {
    const a = `ghcr.io/org/a@sha256:${'a'.repeat(64)}`;
    const b = `ghcr.io/org/b@sha256:${'b'.repeat(64)}`;
    const withMissing = await runRequirementChecks({
      host: fakeHost({ diskBytes: 20 * GIB }),
      engine: fakeEngine({ images: { [a]: true, [b]: false } }),
      connectivity: reachable,
      platformImages: [
        { reference: a, sizeBytes: 1_000_000_000 },
        { reference: b, sizeBytes: 2_000_000_000 },
      ],
    });
    expect(withMissing.system.missingImages).toEqual([b]);
    expect(withMissing.system.requiredBytes).toBe(2_000_000_000 + IMAGE_DISK_HEADROOM_BYTES);

    const allPresent = await runRequirementChecks({
      host: fakeHost({ diskBytes: 20 * GIB }),
      engine: fakeEngine({ images: { [a]: true, [b]: true } }),
      connectivity: reachable,
      platformImages: [
        { reference: a, sizeBytes: 1_000_000_000 },
        { reference: b, sizeBytes: 2_000_000_000 },
      ],
    });
    expect(allPresent.system.missingImages).toBeUndefined();
    expect(allPresent.system.requiredBytes).toBe(0);
    expect(byId(allPresent.checks, 'disk').detail).not.toContain('Se necesitan');
  });

  it('fails when the backend is unreachable and keeps going', async () => {
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine: fakeEngine(),
      connectivity: { check: () => Promise.resolve({ reachable: false, detail: 'timeout' }) },
    });
    const check = byId(report.checks, 'connectivity');
    expect(check.status).toBe('fail');
    expect(check.remediation).toMatch(/internet|network/i);
    expect(check.detail).toBe('timeout');
  });

  it('never throws: a failing port turns into a failed check', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({ failRam: true }),
      engine: fakeEngine(),
      connectivity: { check: () => Promise.reject(new Error('boom')) },
    });
    expect(byId(report.checks, 'ram').status).toBe('fail');
    expect(byId(report.checks, 'connectivity').status).toBe('fail');
    expect(report.passed).toBe(false);
  });

  it('honours threshold overrides', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({ ramBytes: 4 * GIB }),
      engine: fakeEngine(),
      connectivity: reachable,
      thresholds: { minRamBytes: 2 * GIB },
    });
    expect(report.passed).toBe(true);
  });
});

describe('runRequirementChecks engine compatibility (DSK-028)', () => {
  const engineInfo: EngineInfo = {
    osType: 'linux',
    memTotalBytes: 15 * GIB,
    ncpu: 8,
    serverVersion: '27.1.0',
    operatingSystem: 'Ubuntu 22.04.5 LTS',
    name: 'host',
    kernelVersion: '5.15.0',
    rootless: false,
    contextName: 'default',
    endpoint: 'unix:///var/run/docker.sock',
    platformName: '',
    components: ['Engine'],
  };
  const withInfo = (info: Promise<EngineInfo> | (() => Promise<EngineInfo>)): FakeEngine => ({
    ...fakeEngine(),
    info: typeof info === 'function' ? info : () => info,
  });

  it('adds the engine checks after docker-version when the probe can describe the engine', async () => {
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine: withInfo(Promise.resolve(engineInfo)),
      connectivity: reachable,
    });
    expect(report.checks.map((c) => c.id)).toEqual([
      'docker-access',
      'docker-running',
      'docker-version',
      'engine-os-type',
      'engine-memory',
      'engine-supported',
      'wsl2',
      'ram',
      'disk',
      'connectivity',
    ]);
    expect(report.passed).toBe(true);
    expect(report.system.engine).toMatchObject({ flavour: 'docker-engine', tier: 1 });
  });

  it('keeps the previous checks when the probe has no info()', async () => {
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine: fakeEngine(),
      connectivity: reachable,
    });
    expect(report.checks.map((c) => c.id)).not.toContain('engine-os-type');
    expect(report.system.engine).toBeUndefined();
  });

  it('skips the engine checks and never calls info() when Docker is down', async () => {
    let called = false;
    const engine = withInfo(() => {
      called = true;
      return Promise.resolve(engineInfo);
    });
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine: { ...engine, ping: () => Promise.resolve(false) },
      connectivity: reachable,
    });
    expect(called).toBe(false);
    for (const id of ['engine-os-type', 'engine-memory', 'engine-supported'] as const) {
      expect(byId(report.checks, id).status).toBe('skipped');
    }
    expect(report.passed).toBe(false);
  });

  it('skips compatibility probes when Docker permission is denied without reporting a stopped daemon', async () => {
    const info = vi.fn(() => Promise.resolve(engineInfo));
    const engine = { ...fakeEngine({ socketDenied: true }), info };
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine,
      connectivity: reachable,
    });
    expect(info).not.toHaveBeenCalled();
    expect(engine.calls).toEqual(['ping', 'version']);
    for (const id of ['engine-os-type', 'engine-memory', 'engine-supported'] as const) {
      expect(byId(report.checks, id)).toMatchObject({
        status: 'skipped',
        detail: 'No se revisó porque este usuario no puede usar Docker.',
      });
    }
    expect(report.system.engine).toBeUndefined();
  });

  it('fails Windows containers mode with the switch instruction', async () => {
    const report = await runRequirementChecks({
      host: fakeHost({ os: 'windows', wsl2: { status: 'ok' } }),
      engine: withInfo(
        Promise.resolve({
          ...engineInfo,
          osType: 'windows',
          operatingSystem: 'Docker Desktop',
          name: 'docker-desktop',
        }),
      ),
      connectivity: reachable,
    });
    const check = byId(report.checks, 'engine-os-type');
    expect(check.status).toBe('fail');
    expect(check.remediation).toMatch(/Switch to Linux containers/);
    expect(report.passed).toBe(false);
  });

  it('fails low engine memory and honours the threshold override', async () => {
    const low = { ...engineInfo, memTotalBytes: 1.5 * GIB };
    const failed = await runRequirementChecks({
      host: fakeHost(),
      engine: withInfo(Promise.resolve(low)),
      connectivity: reachable,
    });
    expect(byId(failed.checks, 'engine-memory').status).toBe('fail');
    const relaxed = await runRequirementChecks({
      host: fakeHost(),
      engine: withInfo(Promise.resolve(low)),
      connectivity: reachable,
      thresholds: { minEngineMemoryBytes: 1 * GIB, recommendedEngineMemoryBytes: 1 * GIB },
    });
    expect(byId(relaxed.checks, 'engine-memory').status).toBe('pass');
  });

  it('refuses an unsupported engine', async () => {
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine: withInfo(Promise.resolve({ ...engineInfo, components: ['Podman Engine'] })),
      connectivity: reachable,
    });
    expect(byId(report.checks, 'engine-supported').status).toBe('fail');
  });

  it('fails the three checks with a readable message when info() rejects', async () => {
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine: withInfo(() => Promise.reject(new Error('boom'))),
      connectivity: reachable,
    });
    const check = byId(report.checks, 'engine-supported');
    expect(check.status).toBe('fail');
    expect(check.remediation).toMatch(/Reiniciá la app/);
    expect(byId(report.checks, 'engine-os-type').status).toBe('fail');
  });

  it('says Docker is still starting, and to run the checks again, when info() times out (review F13)', async () => {
    const report = await runRequirementChecks({
      host: fakeHost(),
      engine: withInfo(() => Promise.reject(new PortError('timeout', 'slow'))),
      connectivity: reachable,
    });
    for (const id of ['engine-os-type', 'engine-memory', 'engine-supported'] as const) {
      const check = byId(report.checks, id);
      // Not a failure (Docker may just be starting) and never a pass: the gate stays closed.
      expect(check.status).toBe('skipped');
      expect(check.detail).toMatch(/todavía está iniciando/i);
      expect(check.remediation).toMatch(/todavía está iniciando/i);
      expect(check.remediation).toMatch(/volvé a revisar/i);
      expect(check.remediation).not.toMatch(/restart the app/i);
    }
    expect(report.passed).toBe(false);
  });
});

describe('runRequirementChecks container display by UI mode', () => {
  function runtimeProbe(display: ContainerRuntimeProbe['display']): ContainerRuntimeProbe {
    return {
      dataPath: '/data',
      engineResources: () => Promise.resolve({ osType: 'linux', memTotalBytes: 16 * GIB }),
      display,
      networkMode: () => Promise.resolve('host'),
      dataVolume: () => Promise.resolve({ mounted: true, writable: true }),
      dataFreeBytes: () => Promise.resolve(900 * GIB),
    };
  }
  const okDisplay = (): ReturnType<ContainerRuntimeProbe['display']> =>
    Promise.resolve({ status: 'ok', detail: 'X11 :0' });
  const missingDisplay = (): ReturnType<ContainerRuntimeProbe['display']> =>
    Promise.resolve({ status: 'missing', detail: 'DISPLAY is not set' });

  const run = (
    display: ContainerRuntimeProbe['display'],
    ui?: ContainerUi,
  ): Promise<Awaited<ReturnType<typeof runRequirementChecks>>> =>
    runRequirementChecks({
      host: fakeHost(),
      engine: fakeEngine(),
      connectivity: reachable,
      container: {
        probe: runtimeProbe(display),
        networkModes: ['host'],
        ...(ui === undefined ? {} : { ui }),
      },
    });

  it('does not probe the display in web mode and marks it not applicable', async () => {
    const display = vi.fn(okDisplay);
    const report = await run(display, 'web');
    expect(display).not.toHaveBeenCalled();
    expect(byId(report.checks, 'display').status).toBe('not-applicable');
    expect(report.passed).toBe(true);
    // Inside the container the data volume is the only disk the app writes, and it can measure it.
    expect(report.system).toMatchObject({
      hostFreeBytes: 900 * GIB,
      hostPath: '/data',
      dockerFreeBytes: 900 * GIB,
      dockerPath: '/data',
      dockerDiskStatus: 'measured',
    });
  });

  it('passes the display requirement in web mode even when the probe would fail', async () => {
    const display = vi.fn(missingDisplay);
    const report = await run(display, 'web');
    expect(display).not.toHaveBeenCalled();
    expect(byId(report.checks, 'display').status).toBe('not-applicable');
    expect(report.passed).toBe(true);
  });

  it.each([undefined, 'wslg'] as const)(
    'probes the display as before when ui is %s',
    async (ui) => {
      const display = vi.fn(okDisplay);
      const report = await run(display, ui);
      expect(display).toHaveBeenCalledTimes(1);
      expect(byId(report.checks, 'display').status).toBe('pass');
      expect(report.passed).toBe(true);
    },
  );

  it.each([undefined, 'wslg'] as const)(
    'still fails a missing display when ui is %s',
    async (ui) => {
      const display = vi.fn(missingDisplay);
      const report = await run(display, ui);
      expect(display).toHaveBeenCalledTimes(1);
      expect(byId(report.checks, 'display').status).toBe('fail');
      expect(report.passed).toBe(false);
    },
  );
});
