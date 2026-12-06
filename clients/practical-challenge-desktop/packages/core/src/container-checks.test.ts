import { describe, expect, it, vi } from 'vitest';
import {
  DISPLAY_REMEDIATION,
  DISPLAY_REMEDIATION_NETWORK,
  DISPLAY_REMEDIATION_NETWORK_ES,
  DISPLAY_REMEDIATION_ES,
  NOT_APPLICABLE_IN_CONTAINER,
  evaluateDataVolume,
  evaluateDisplay,
  evaluateEngineMemory,
  evaluateEngineOs,
  evaluateNetworkMode,
  type ContainerRuntimeProbe,
} from './container-checks';
import { ENGINE_MEMORY_REPORTING_MARGIN } from './engine-compat';
import { PortError } from './errors';
import type { BackendConnectivityPort } from './ports/connectivity';
import type { ContainerEngineProbe } from './ports/container-engine';
import type { HostSystemPort } from './ports/host-system';
import { GIB, allRequirementsPassed, type RequirementCheck } from './requirements';
import { runRequirementChecks } from './run-requirement-checks';
import { MIN_ENGINE_MEMORY_BYTES, RECOMMENDED_ENGINE_MEMORY_BYTES } from './wsl-standard';

describe('container requirement evaluators', () => {
  it('requires a Linux engine and explains Windows containers mode', () => {
    expect(evaluateEngineOs('linux')).toEqual({
      id: 'engine-os-type',
      status: 'pass',
      detail: 'Contenedores Linux',
    });
    const windows = evaluateEngineOs('windows');
    expect(windows).toMatchObject({ id: 'engine-os-type', status: 'fail', detail: 'windows' });
    expect(windows.remediation).toMatch(/Switch to Linux containers/);
    expect(evaluateEngineOs(undefined)).toMatchObject({ status: 'fail' });
  });

  it('checks the memory the Docker engine has, with the reporting margin (decision D3)', () => {
    const min = MIN_ENGINE_MEMORY_BYTES;
    const recommended = RECOMMENDED_ENGINE_MEMORY_BYTES;
    const floor = min * ENGINE_MEMORY_REPORTING_MARGIN;
    const good = recommended * ENGINE_MEMORY_REPORTING_MARGIN;
    expect(evaluateEngineMemory(good, min, recommended)).toEqual({
      id: 'engine-memory',
      status: 'pass',
      detail: `${(good / GIB).toFixed(1)} GB`,
    });
    // The 6 GB ceiling the launch script writes on a big computer passes too: there is no upper bound.
    expect(evaluateEngineMemory(16 * GIB, min, recommended).status).toBe('pass');

    const warned = evaluateEngineMemory(good - 1, min, recommended);
    expect(warned).toMatchObject({ id: 'engine-memory', status: 'warn' });
    expect(warned.remediation).toMatch(/Podés seguir/);
    expect(warned.remediation).toMatch(/cerrá los programas/);
    expect(warned.remediation).toMatch(/4 GB recomendados/);
    expect(evaluateEngineMemory(floor, min, recommended).status).toBe('warn');

    const low = evaluateEngineMemory(floor - 1, min, recommended);
    expect(low).toMatchObject({ id: 'engine-memory', status: 'fail' });
    expect(low.remediation).toMatch(/al menos 2.0 GB/);
    expect(low.remediation).toMatch(/comando de la página del curso/);
    expect(low.remediation).toMatch(/.wslconfig/);
    expect(low.remediation).toMatch(/memory=4GB/);
    expect(low.remediation).not.toMatch(/memory=5GB/);

    const unknown = evaluateEngineMemory(undefined, min, recommended);
    expect(unknown.status).toBe('fail');
    expect(unknown.remediation).toMatch(/no pudo leer/);
  });

  it('has no warning band when the recommendation is under the floor', () => {
    expect(evaluateEngineMemory(3 * GIB, 3 * GIB, 2 * GIB).status).toBe('pass');
    expect(evaluateEngineMemory(2 * GIB, 3 * GIB, 2 * GIB).status).toBe('fail');
  });

  it('reports a missing or unreachable display with the WSL update remediation', () => {
    expect(evaluateDisplay({ status: 'ok', detail: 'X11 :0' })).toEqual({
      id: 'display',
      status: 'pass',
      detail: 'X11 :0',
    });
    for (const status of ['missing', 'unreachable'] as const) {
      expect(evaluateDisplay({ status, detail: 'no X socket' })).toEqual({
        id: 'display',
        status: 'fail',
        detail: 'no X socket',
        remediation: DISPLAY_REMEDIATION_ES(),
      });
    }
    expect(DISPLAY_REMEDIATION_ES()).toMatch(/wsl --update/);
    expect(DISPLAY_REMEDIATION_ES()).toMatch(/WSLg/);
    // The English text is the entrypoint/web-page contract; the app shows the Spanish one.
    expect(DISPLAY_REMEDIATION).toMatch(/^The app cannot reach the Windows display/);
    expect(evaluateDisplay(undefined)).toMatchObject({ status: 'fail' });
  });

  it('reports an unreachable network display with the XQuartz remediation', () => {
    expect(evaluateDisplay({ status: 'unreachable', detail: 'no answer', network: true })).toEqual({
      id: 'display',
      status: 'fail',
      detail: 'no answer',
      remediation: DISPLAY_REMEDIATION_NETWORK_ES(),
    });
    expect(DISPLAY_REMEDIATION_NETWORK_ES()).toMatch(/XQuartz/);
    expect(DISPLAY_REMEDIATION_NETWORK_ES()).not.toMatch(/WSLg/);
    // The English text is the entrypoint contract.
    expect(DISPLAY_REMEDIATION_NETWORK).toMatch(/XQuartz/);
    expect(DISPLAY_REMEDIATION_NETWORK).toMatch(/Allow connections from network clients/);
    expect(DISPLAY_REMEDIATION_NETWORK).toMatch(/xhost \+localhost/);
    expect(DISPLAY_REMEDIATION_NETWORK).not.toMatch(/WSLg/);
    expect(evaluateDisplay({ status: 'ok', detail: 'X11 mac:0', network: true })).toMatchObject({
      status: 'pass',
    });
  });

  it('keeps the WSLg remediation when the report is not network based', () => {
    expect(evaluateDisplay({ status: 'missing', network: false })).toMatchObject({
      remediation: DISPLAY_REMEDIATION_ES(),
    });
  });

  it('does not apply the display requirement in browser mode, whatever the probe says', () => {
    const expected = {
      id: 'display',
      status: 'not-applicable',
      detail: NOT_APPLICABLE_IN_CONTAINER.display,
    };
    expect(NOT_APPLICABLE_IN_CONTAINER.display).toMatch(/navegador/i);
    expect(evaluateDisplay({ status: 'missing' }, 'web')).toEqual(expected);
    expect(evaluateDisplay({ status: 'ok', detail: 'X11 :0' }, 'web')).toEqual(expected);
    expect(evaluateDisplay(undefined, 'web')).toEqual(expected);
    expect(allRequirementsPassed([expected as RequirementCheck])).toBe(true);
    // WSLg stays the default.
    expect(evaluateDisplay({ status: 'missing' }, 'wslg')).toMatchObject({ status: 'fail' });
    expect(evaluateDisplay({ status: 'missing' })).toMatchObject({ status: 'fail' });
  });

  it('accepts only the network modes the app can work with', () => {
    expect(evaluateNetworkMode('host', ['host'])).toEqual({
      id: 'network-mode',
      status: 'pass',
      detail: 'host',
    });
    expect(evaluateNetworkMode('bridge', ['host', 'bridge'])).toMatchObject({ status: 'pass' });
    // Docker engines before v26 keep "default" for a command without --network.
    expect(evaluateNetworkMode('default', ['bridge', 'default', 'host'])).toMatchObject({
      status: 'pass',
      detail: 'default',
    });
    const none = evaluateNetworkMode('none', ['host', 'bridge']);
    expect(none).toMatchObject({ id: 'network-mode', status: 'fail', detail: 'none' });
    expect(none.remediation).toMatch(/Quitá la opción "--network"/);
    expect(evaluateNetworkMode(undefined, ['host'])).toMatchObject({
      status: 'fail',
      detail: 'desconocido',
    });
  });

  it('needs a writable /data that is a Docker volume', () => {
    expect(evaluateDataVolume({ mounted: true, writable: true })).toEqual({
      id: 'data-volume',
      status: 'pass',
    });
    const notMounted = evaluateDataVolume({ mounted: false, writable: true });
    expect(notMounted.status).toBe('fail');
    expect(notMounted.remediation).toMatch(/-v tpi-desktop-data:\/data/);
    const readOnly = evaluateDataVolume({ mounted: true, writable: false, detail: 'EACCES' });
    expect(readOnly).toMatchObject({ status: 'fail', detail: 'EACCES' });
    expect(readOnly.remediation).toMatch(/no puede escribir/);
    expect(evaluateDataVolume(undefined)).toMatchObject({ status: 'fail' });
  });

  it('does not count a check that does not apply as a failure', () => {
    const checks: RequirementCheck[] = [
      { id: 'ram', status: 'not-applicable', detail: 'x' },
      { id: 'disk', status: 'pass' },
    ];
    expect(allRequirementsPassed(checks)).toBe(true);
    expect(allRequirementsPassed([...checks, { id: 'wsl2', status: 'skipped' }])).toBe(false);
  });
});

const reachable: BackendConnectivityPort = { check: () => Promise.resolve({ reachable: true }) };

function host(): HostSystemPort & { calls: string[] } {
  const calls: string[] = [];
  return {
    calls,
    os: () => 'linux',
    totalRamBytes: () => {
      calls.push('totalRamBytes');
      return Promise.resolve(64 * GIB);
    },
    freeDiskBytes: (path) => {
      calls.push(`freeDiskBytes:${path ?? ''}`);
      return Promise.resolve(500 * GIB);
    },
    wsl2Status: () => {
      calls.push('wsl2Status');
      return Promise.resolve({ status: 'not-applicable' });
    },
    findFreePort: () => Promise.resolve(0),
  };
}

function engine(running = true): ContainerEngineProbe {
  return {
    ping: () => Promise.resolve(running),
    version: () =>
      running
        ? Promise.resolve({
            engineVersion: '29.8.0',
            apiVersion: '1.52',
            os: 'linux',
            arch: 'amd64',
          })
        : Promise.reject(new PortError('unavailable', 'not running')),
    dataRoot: () => Promise.resolve(undefined),
  };
}

function runtime(overrides: Partial<ContainerRuntimeProbe> = {}): ContainerRuntimeProbe {
  return {
    engineResources: () => Promise.resolve({ osType: 'linux', memTotalBytes: 15.6 * GIB }),
    display: () => Promise.resolve({ status: 'ok', detail: 'X11 :0' }),
    networkMode: () => Promise.resolve('host'),
    dataVolume: () => Promise.resolve({ mounted: true, writable: true }),
    dataFreeBytes: () => Promise.resolve(900 * GIB),
    ...overrides,
  };
}

describe('runRequirementChecks in a container', () => {
  it('names the measured data path in the disk check and blocks below the floor', async () => {
    const report = await runRequirementChecks({
      host: host(),
      engine: engine(),
      connectivity: reachable,
      container: {
        probe: runtime({ dataPath: '/data', dataFreeBytes: () => Promise.resolve(2 * GIB) }),
        networkModes: ['host'],
      },
    });
    const disk = report.checks.find((c) => c.id === 'disk');
    expect(disk?.status).toBe('fail');
    expect(disk?.detail).toContain('/data');
    expect(disk?.remediation).toContain('/data');
    expect(disk?.remediation).toContain('4.0 GB');
    expect(disk?.remediation).toContain('2.0 GB');
    expect(disk?.remediation).toContain('Docker Desktop');
  });

  it('warns below 15 GiB when the container still has room to work', async () => {
    const report = await runRequirementChecks({
      host: host(),
      engine: engine(),
      connectivity: reachable,
      container: {
        probe: runtime({ dataPath: '/data', dataFreeBytes: () => Promise.resolve(10 * GIB) }),
        networkModes: ['host'],
      },
    });
    const disk = report.checks.find((c) => c.id === 'disk');
    expect(disk?.status).toBe('warn');
    expect(report.passed).toBe(true);
  });

  it('replaces the host checks by the container ones, in a stable order', async () => {
    const hostPort = host();
    const report = await runRequirementChecks({
      host: hostPort,
      engine: engine(),
      connectivity: reachable,
      container: { probe: runtime(), networkModes: ['host'] },
    });
    expect(report.checks.map((c) => [c.id, c.status])).toEqual([
      ['docker-access', 'pass'],
      ['docker-running', 'pass'],
      ['docker-version', 'pass'],
      ['engine-os-type', 'pass'],
      ['engine-memory', 'pass'],
      ['engine-supported', 'not-applicable'],
      ['wsl2', 'not-applicable'],
      ['ram', 'not-applicable'],
      ['disk', 'pass'],
      ['display', 'pass'],
      ['network-mode', 'pass'],
      ['data-volume', 'pass'],
      ['connectivity', 'pass'],
    ]);
    expect(report.passed).toBe(true);
    // The container cannot see the student's computer: no host RAM, WSL or host disk is read.
    expect(hostPort.calls).toEqual([]);
    expect(report.checks.find((c) => c.id === 'disk')?.detail).toBe(
      'Disco de datos de Docker: 900.0 GB libres',
    );
    expect(report.checks.find((c) => c.id === 'wsl2')?.detail).toMatch(/dentro del contenedor/);
    expect(report.checks.find((c) => c.id === 'engine-supported')?.detail).toMatch(
      /no se aplica dentro del contenedor/,
    );
    expect(report.system).toEqual({
      os: 'linux',
      dockerVersion: '29.8.0',
      freeDiskBytes: 900 * GIB,
      hostFreeBytes: 900 * GIB,
      dockerFreeBytes: 900 * GIB,
      dockerDiskStatus: 'measured',
    });
  });

  it('accepts the 6 GB ceiling VM, which the old 5 GB standard refused', async () => {
    const report = await runRequirementChecks({
      host: host(),
      engine: engine(),
      connectivity: reachable,
      container: {
        probe: runtime({
          engineResources: () => Promise.resolve({ osType: 'linux', memTotalBytes: 5.8 * GIB }),
        }),
        networkModes: ['host'],
      },
    });
    expect(report.checks.find((c) => c.id === 'engine-memory')?.status).toBe('pass');
    expect(report.passed).toBe(true);
  });

  it('lets a VM between 2 and 4 GB through with a warning', async () => {
    const report = await runRequirementChecks({
      host: host(),
      engine: engine(),
      connectivity: reachable,
      container: {
        probe: runtime({
          engineResources: () => Promise.resolve({ osType: 'linux', memTotalBytes: 2.9 * GIB }),
        }),
        networkModes: ['host'],
      },
    });
    expect(report.checks.filter((c) => c.status === 'fail').map((c) => c.id)).toEqual([]);
    expect(report.checks.find((c) => c.id === 'engine-memory')?.status).toBe('warn');
    expect(report.passed).toBe(true);
  });

  it('blocks only a VM too small to start the assessment', async () => {
    const report = await runRequirementChecks({
      host: host(),
      engine: engine(),
      connectivity: reachable,
      container: {
        probe: runtime({
          engineResources: () => Promise.resolve({ osType: 'linux', memTotalBytes: 1.5 * GIB }),
        }),
        networkModes: ['host'],
      },
    });
    expect(report.checks.find((c) => c.id === 'engine-memory')?.status).toBe('fail');
    expect(report.passed).toBe(false);
  });

  it('fails the gate for a missing display, no network or a container-only /data', async () => {
    const report = await runRequirementChecks({
      host: host(),
      engine: engine(),
      connectivity: reachable,
      container: {
        probe: runtime({
          display: () => Promise.resolve({ status: 'missing', detail: 'DISPLAY is not set' }),
          networkMode: () => Promise.resolve('none'),
          dataVolume: () => Promise.resolve({ mounted: false, writable: true }),
        }),
        networkModes: ['host'],
      },
    });
    expect(report.passed).toBe(false);
    expect(report.checks.filter((c) => c.status === 'fail').map((c) => c.id)).toEqual([
      'display',
      'network-mode',
      'data-volume',
    ]);
  });

  it('reports a slow engine query as "still starting" (skipped, never pass or fail)', async () => {
    const report = await runRequirementChecks({
      host: host(),
      engine: engine(),
      connectivity: reachable,
      container: {
        probe: runtime({
          engineResources: () => Promise.reject(new PortError('timeout', 'slow')),
        }),
        networkModes: ['host'],
      },
    });
    for (const id of ['engine-os-type', 'engine-memory'] as const) {
      const check = report.checks.find((c) => c.id === id);
      expect(check?.status).toBe('skipped');
      expect(check?.detail).toMatch(/todavía está iniciando/i);
      expect(check?.remediation).toMatch(/volvé a revisar/i);
    }
    expect(report.passed).toBe(false);
  });

  it('skips the engine-dependent checks when Docker is not reachable, and never crashes on a probe that throws', async () => {
    const report = await runRequirementChecks({
      host: host(),
      engine: engine(false),
      connectivity: reachable,
      container: {
        probe: runtime({
          engineResources: vi.fn(() => Promise.reject(new Error('no daemon'))),
          display: () => {
            throw new Error('sync boom');
          },
          dataFreeBytes: () => Promise.reject(new Error('statfs')),
        }),
        networkModes: ['host'],
      },
    });
    const status = Object.fromEntries(report.checks.map((c) => [c.id, c.status]));
    expect(status).toMatchObject({
      'docker-running': 'fail',
      'docker-version': 'skipped',
      'engine-os-type': 'skipped',
      'engine-memory': 'skipped',
      'network-mode': 'skipped',
      display: 'fail',
      disk: 'fail',
    });
    expect(report.passed).toBe(false);
  });
});
