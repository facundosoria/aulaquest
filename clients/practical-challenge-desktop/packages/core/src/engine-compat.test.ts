import { describe, expect, it } from 'vitest';
import {
  ENGINE_MEMORY_REPORTING_MARGIN,
  classifyEngine,
  evaluateEngineCompat,
  describeEngine,
  describeEngineForLog,
  type EngineInfo,
} from './engine-compat';
import { GIB } from './requirements';

const base: EngineInfo = {
  osType: 'linux',
  memTotalBytes: 15 * GIB,
  ncpu: 8,
  serverVersion: '27.3.1',
  operatingSystem: 'Ubuntu 22.04.5 LTS',
  name: 'host',
  kernelVersion: '5.15.0-122-generic',
  rootless: false,
  contextName: 'default',
  endpoint: 'unix:///var/run/docker.sock',
  platformName: '',
  components: ['Engine', 'containerd', 'runc', 'docker-init'],
};
const with_ = (patch: Partial<EngineInfo>): EngineInfo => ({ ...base, ...patch });

describe('classifyEngine', () => {
  it('Docker Engine on Linux is tier 1', () => {
    expect(classifyEngine(base, 'linux')).toMatchObject({ flavour: 'docker-engine', tier: 1 });
  });

  it('Docker Desktop is tier 1 on every OS', () => {
    const dd = with_({
      operatingSystem: 'Docker Desktop (containerized)',
      name: 'docker-desktop',
      contextName: 'desktop-linux',
      endpoint: 'npipe:////./pipe/dockerDesktopLinuxEngine',
      platformName: 'Docker Desktop 4.92.0 (240144)',
    });
    for (const os of ['windows', 'macos', 'linux'] as const) {
      expect(classifyEngine(dd, os)).toMatchObject({ flavour: 'docker-desktop', tier: 1 });
    }
  });

  it('Colima by context name is tier 2', () => {
    const colima = with_({
      contextName: 'colima',
      endpoint: 'unix:///Users/ana/.colima/default/docker.sock',
      name: 'colima',
      operatingSystem: 'Ubuntu 24.04.1 LTS',
    });
    expect(classifyEngine(colima, 'macos')).toMatchObject({ flavour: 'colima', tier: 2 });
  });

  it('Colima by endpoint when the context was renamed', () => {
    const colima = with_({
      contextName: 'work',
      endpoint: 'unix:///Users/ana/.colima/work/docker.sock',
    });
    expect(classifyEngine(colima, 'macos').flavour).toBe('colima');
  });

  it('Rancher Desktop (dockerd) is tier 2', () => {
    const rd = with_({
      contextName: 'rancher-desktop',
      endpoint: 'unix:///Users/ana/.rd/docker.sock',
      name: 'lima-rancher-desktop',
    });
    expect(classifyEngine(rd, 'macos')).toMatchObject({ flavour: 'rancher-desktop', tier: 2 });
  });

  it('Rancher Desktop on Windows is recognised by the engine OS string', () => {
    const rd = with_({
      contextName: 'default',
      endpoint: 'npipe:////./pipe/docker_engine',
      operatingSystem: 'Rancher Desktop WSL Distribution',
      kernelVersion: '5.15.167.4-microsoft-standard-WSL2',
    });
    expect(classifyEngine(rd, 'windows').flavour).toBe('rancher-desktop');
  });

  it('Docker Engine inside WSL2 reached from Windows is tier 2', () => {
    const wsl = with_({
      kernelVersion: '5.15.167.4-microsoft-standard-WSL2',
      endpoint: 'tcp://localhost:2375',
      contextName: 'default',
    });
    expect(classifyEngine(wsl, 'windows')).toMatchObject({ flavour: 'wsl2-engine', tier: 2 });
  });

  it('also recognises legacy WSL 2 kernels without the WSL2 suffix', () => {
    const wsl = with_({
      kernelVersion: '4.19.128-microsoft-standard',
      endpoint: 'tcp://localhost:2375',
      contextName: 'default',
    });
    expect(classifyEngine(wsl, 'windows')).toMatchObject({ flavour: 'wsl2-engine', tier: 2 });
  });

  it('does not take a WSL 1 kernel for a WSL 2 engine', () => {
    expect(
      classifyEngine(with_({ kernelVersion: '4.4.0-19041-Microsoft' }), 'windows').flavour,
    ).toBe('unknown');
  });

  it('rootless Docker is refused (tier 3)', () => {
    expect(classifyEngine(with_({ rootless: true }), 'linux')).toMatchObject({
      flavour: 'docker-engine',
      tier: 3,
    });
  });

  it('Podman is tier 3', () => {
    const podman = with_({ components: ['Podman Engine', 'Conmon'] });
    expect(classifyEngine(podman, 'linux')).toMatchObject({ flavour: 'podman', tier: 3 });
  });

  it('a remote engine is tier 3', () => {
    const remote = with_({ endpoint: 'ssh://deploy@build.example.org' });
    expect(classifyEngine(remote, 'linux')).toMatchObject({ flavour: 'remote', tier: 3 });
    expect(classifyEngine(with_({ endpoint: 'tcp://10.0.0.5:2376' }), 'linux').flavour).toBe(
      'remote',
    );
  });

  it('an unrecognised engine on a desktop OS is unknown (tier 3)', () => {
    const odd = with_({
      contextName: 'weird',
      endpoint: 'unix:///Users/ana/odd.sock',
      operatingSystem: 'Alpine Linux v3.20',
    });
    expect(classifyEngine(odd, 'macos')).toMatchObject({ flavour: 'unknown', tier: 3 });
  });

  it('a bare Linux socket on Windows or macOS is not Docker Engine on Linux', () => {
    expect(classifyEngine(base, 'macos').flavour).toBe('unknown');
  });
});

describe('describeEngine', () => {
  it('labels tier 2 as best effort', () => {
    const text = describeEngine(classifyEngine(with_({ contextName: 'colima' }), 'macos'));
    expect(text).toMatch(/Colima/);
    expect(text).toMatch(/sin garantía/i);
  });
});

describe('describeEngineForLog', () => {
  it('labels a tolerated and a refused engine for the diagnostics file', () => {
    expect(describeEngineForLog(classifyEngine(with_({ contextName: 'colima' }), 'macos'))).toBe(
      'Colima (tolerated, best effort: not part of the validated set)',
    );
    expect(
      describeEngineForLog(classifyEngine(with_({ components: ['Podman Engine'] }), 'linux')),
    ).toBe('Podman (not supported)');
  });
});

describe('evaluateEngineCompat', () => {
  const ids = (checks: readonly { id: string }[]) => checks.map((c) => c.id);

  it('passes a supported engine with enough memory', () => {
    const checks = evaluateEngineCompat(base, 'linux');
    expect(ids(checks)).toEqual(['engine-os-type', 'engine-memory', 'engine-supported']);
    expect(checks.every((c) => c.status === 'pass')).toBe(true);
  });

  it('Windows containers mode fails with the switch instruction', () => {
    const checks = evaluateEngineCompat(
      with_({
        osType: 'windows',
        operatingSystem: 'Docker Desktop',
        name: 'docker-desktop',
        contextName: 'desktop-windows',
      }),
      'windows',
    );
    const os = checks.find((c) => c.id === 'engine-os-type');
    expect(os?.status).toBe('fail');
    expect(os?.remediation).toMatch(/Switch to Linux containers/);
    expect(checks.find((c) => c.id === 'engine-memory')?.status).toBe('skipped');
  });

  it('a non-Docker-Desktop engine with OSType windows gets a generic message', () => {
    const os = evaluateEngineCompat(with_({ osType: 'windows' }), 'windows').find(
      (c) => c.id === 'engine-os-type',
    );
    expect(os?.remediation).toMatch(/contenedores Linux/);
  });

  it('low engine memory fails with the engine specific fix (Docker Desktop on Windows)', () => {
    const dd = with_({
      operatingSystem: 'Docker Desktop',
      name: 'docker-desktop',
      contextName: 'desktop-linux',
      memTotalBytes: 1.5 * GIB,
    });
    const memory = evaluateEngineCompat(dd, 'windows').find((c) => c.id === 'engine-memory');
    expect(memory?.status).toBe('fail');
    expect(memory?.detail).toBe('1.5 GB');
    expect(memory?.remediation).toMatch(/memory=4GB/);
    expect(memory?.remediation).not.toMatch(/memory=5GB/);
    expect(memory?.remediation).toMatch(/\.wslconfig/);
    expect(memory?.remediation).toMatch(/wsl --shutdown/);
  });

  it('low engine memory on Docker Desktop for Mac points at Settings > Resources', () => {
    const dd = with_({ operatingSystem: 'Docker Desktop', memTotalBytes: 1.5 * GIB });
    const memory = evaluateEngineCompat(dd, 'macos').find((c) => c.id === 'engine-memory');
    expect(memory?.remediation).toMatch(/Settings > Resources/);
  });

  it('low engine memory on Colima names the colima command', () => {
    const colima = with_({ contextName: 'colima', memTotalBytes: 1.5 * GIB });
    const memory = evaluateEngineCompat(colima, 'macos').find((c) => c.id === 'engine-memory');
    expect(memory?.remediation).toMatch(/colima stop/);
    expect(memory?.remediation).toMatch(/--memory 4/);
  });

  it('low engine memory on Rancher Desktop points at the VM preferences', () => {
    const rd = with_({ contextName: 'rancher-desktop', memTotalBytes: 1.5 * GIB });
    const memory = evaluateEngineCompat(rd, 'macos').find((c) => c.id === 'engine-memory');
    expect(memory?.remediation).toMatch(/Virtual Machine/);
  });

  it('low engine memory on Rancher Desktop for Windows points at .wslconfig', () => {
    const rd = with_({ contextName: 'rancher-desktop', memTotalBytes: 1.5 * GIB });
    const memory = evaluateEngineCompat(rd, 'windows').find((c) => c.id === 'engine-memory');
    expect(memory?.remediation).toMatch(/\.wslconfig/);
  });

  it('low engine memory on a WSL2 engine points at .wslconfig', () => {
    const wsl = with_({
      kernelVersion: '5.15.167.4-microsoft-standard-WSL2',
      endpoint: 'unix:///var/run/docker.sock',
      memTotalBytes: 1.5 * GIB,
    });
    const memory = evaluateEngineCompat(wsl, 'windows').find((c) => c.id === 'engine-memory');
    expect(memory?.status).toBe('fail');
    expect(memory?.remediation).toMatch(/\.wslconfig/);
  });

  it('low memory on Docker Engine for Linux is a host problem', () => {
    const memory = evaluateEngineCompat(with_({ memTotalBytes: 1.5 * GIB }), 'linux').find(
      (c) => c.id === 'engine-memory',
    );
    expect(memory?.remediation).toMatch(/more memory|RAM/i);
  });

  it('fails below 2 GB, warns below 4 GB and passes from 4 GB, with the reporting margin', () => {
    const status = (bytes: number): string | undefined =>
      evaluateEngineCompat(with_({ memTotalBytes: bytes }), 'linux').find(
        (c) => c.id === 'engine-memory',
      )?.status;
    const floor = Math.ceil(2 * GIB * ENGINE_MEMORY_REPORTING_MARGIN);
    const recommended = Math.ceil(4 * GIB * ENGINE_MEMORY_REPORTING_MARGIN);
    expect(status(floor - 1)).toBe('fail');
    expect(status(floor)).toBe('warn');
    expect(status(recommended - 1)).toBe('warn');
    expect(status(recommended)).toBe('pass');
    // The memory=8GB MemTotal measured on Docker Desktop, and a big VM: no upper bound.
    expect(status(8_133_396 * 1024)).toBe('pass');
    expect(status(32 * GIB)).toBe('pass');
  });

  it('the warning says the student can go on and what to close', () => {
    const memory = evaluateEngineCompat(with_({ memTotalBytes: 3 * GIB }), 'linux').find(
      (c) => c.id === 'engine-memory',
    );
    expect(memory).toMatchObject({ status: 'warn', detail: '3.0 GB' });
    expect(memory?.remediation).toMatch(/Podés seguir/);
    expect(memory?.remediation).toMatch(/cerrá los programas/);
  });

  it('pins the measured margin', () => {
    expect(ENGINE_MEMORY_REPORTING_MARGIN).toBe(0.93);
  });

  it('the minimum and the recommendation are configurable', () => {
    const checks = evaluateEngineCompat(with_({ memTotalBytes: 3 * GIB }), 'linux', {
      minEngineMemoryBytes: 2 * GIB,
      recommendedEngineMemoryBytes: 2 * GIB,
    });
    expect(checks.find((c) => c.id === 'engine-memory')?.status).toBe('pass');
    const strict = evaluateEngineCompat(with_({ memTotalBytes: 3 * GIB }), 'linux', {
      minEngineMemoryBytes: 4 * GIB,
    });
    expect(strict.find((c) => c.id === 'engine-memory')?.status).toBe('fail');
  });

  it('an unsupported engine is refused with the supported list', () => {
    const checks = evaluateEngineCompat(with_({ components: ['Podman Engine'] }), 'linux');
    const supported = checks.find((c) => c.id === 'engine-supported');
    expect(supported?.status).toBe('fail');
    expect(supported?.remediation).toMatch(/Docker Desktop/);
    expect(supported?.remediation).toMatch(/Docker Engine en Linux/);
    expect(supported?.remediation).toMatch(/Rancher Desktop/);
    expect(supported?.remediation).toMatch(/Colima/);
  });

  it('rootless Docker is refused with an explanation', () => {
    const supported = evaluateEngineCompat(with_({ rootless: true }), 'linux').find(
      (c) => c.id === 'engine-supported',
    );
    expect(supported?.status).toBe('fail');
    expect(supported?.remediation).toMatch(/rootless/i);
  });

  it('a tier 2 engine passes and is labelled as best effort', () => {
    const supported = evaluateEngineCompat(
      with_({ contextName: 'colima', endpoint: 'unix:///Users/a/.colima/default/docker.sock' }),
      'macos',
    ).find((c) => c.id === 'engine-supported');
    expect(supported?.status).toBe('pass');
    expect(supported?.detail).toMatch(/Colima/);
    expect(supported?.detail).toMatch(/sin garantía/i);
  });
});
