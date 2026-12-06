import { describe, expect, it } from 'vitest';
import {
  DEFAULT_THRESHOLDS,
  GIB,
  HOST_ISOLATION_MIN_DOCKER_MAJOR,
  allRequirementsPassed,
  dockerPermissionRemediation,
  evaluateThresholds,
  parseDockerMajor,
  type HostFacts,
  type RequirementCheck,
  type RequirementCheckId,
} from './requirements';

const capable: HostFacts = {
  totalRamBytes: 16 * GIB,
  freeDiskBytes: 100 * GIB,
  dockerRunning: true,
  dockerVersion: '27.1.0',
  wsl2: 'ok',
};

function failing(facts: HostFacts, overrides = {}): RequirementCheckId[] {
  return evaluateThresholds(facts, overrides)
    .filter((c) => c.status === 'fail')
    .map((c) => c.id);
}

describe('DEFAULT_THRESHOLDS (DSK-002)', () => {
  it('uses 8 GB RAM, 15 GB recommended disk, a 4 GB floor, Docker 24 and 2 / 4 GB of engine memory', () => {
    expect(DEFAULT_THRESHOLDS).toEqual({
      minRamBytes: 8 * GIB,
      minFreeDiskBytes: 15 * GIB,
      minHostFreeDiskBytes: 4 * GIB,
      diskHeadroomBytes: 2 * GIB,
      minDockerMajor: 24,
      minEngineMemoryBytes: 2 * GIB,
      recommendedEngineMemoryBytes: 4 * GIB,
    });
  });
});

describe('parseDockerMajor', () => {
  it.each([
    ['24.0.7', 24],
    ['v27.1.0-rc1', 27],
    [' 25 ', 25],
  ])('parses %j', (input, expected) => {
    expect(parseDockerMajor(input)).toBe(expected);
  });

  it.each(['', 'abc', 'x24.0'])('returns undefined for %j', (input) => {
    expect(parseDockerMajor(input)).toBeUndefined();
  });
});

describe('evaluateThresholds', () => {
  it('passes everything on a capable machine', () => {
    const checks = evaluateThresholds(capable);
    expect(allRequirementsPassed(checks)).toBe(true);
    expect(checks.every((c) => c.remediation === undefined)).toBe(true);
  });

  it('passes exactly at the thresholds', () => {
    const facts = {
      ...capable,
      totalRamBytes: 8 * GIB,
      freeDiskBytes: 15 * GIB,
      dockerVersion: '24.0.0',
    };
    expect(failing(facts)).toEqual([]);
  });

  it('fails Docker checks with remediation when the daemon is down', () => {
    const checks = evaluateThresholds({
      totalRamBytes: capable.totalRamBytes,
      freeDiskBytes: capable.freeDiskBytes,
      wsl2: capable.wsl2,
      dockerRunning: false,
    });
    const failed = checks.filter((c) => c.status === 'fail');
    expect(failed.map((c) => c.id)).toEqual(['docker-running', 'docker-version']);
    expect(failed.every((c) => (c.remediation ?? '') !== '')).toBe(true);
  });

  it('passes Docker access when the daemon answers and skips it when the daemon is down', () => {
    const passing = evaluateThresholds(capable).find((c) => c.id === 'docker-access');
    expect(passing).toEqual({ id: 'docker-access', status: 'pass' });
    const down = evaluateThresholds({ ...capable, dockerRunning: false }).find(
      (c) => c.id === 'docker-access',
    );
    expect(down?.status).toBe('skipped');
  });

  it('fails Docker access with the docker group remediation and skips the engine checks (DSK-031)', () => {
    const checks = evaluateThresholds({
      totalRamBytes: capable.totalRamBytes,
      freeDiskBytes: capable.freeDiskBytes,
      wsl2: capable.wsl2,
      dockerRunning: false,
      dockerPermissionDenied: true,
      os: 'linux',
    });
    expect(checks.filter((c) => c.status === 'fail').map((c) => c.id)).toEqual(['docker-access']);
    const access = checks.find((c) => c.id === 'docker-access');
    expect(access?.remediation).toMatch(/grupo docker/);
    expect(access?.remediation).toMatch(/cerrá sesión y volvé a entrar/);
    expect(access?.remediation).toMatch(/equivalente a root/);
    // Docker is not reported as stopped: the checks that need the engine could not run.
    for (const id of ['docker-running', 'docker-version'] as const) {
      const check = checks.find((c) => c.id === id);
      expect(check?.status).toBe('skipped');
      expect(check?.remediation).toBeUndefined();
    }
    expect(allRequirementsPassed(checks)).toBe(false);
  });

  it('gives Windows users the docker-users group fix, never sudo (DSK-031)', () => {
    const access = evaluateThresholds({
      ...capable,
      dockerRunning: false,
      dockerPermissionDenied: true,
      os: 'windows',
    }).find((c) => c.id === 'docker-access');
    expect(access?.status).toBe('fail');
    expect(access?.remediation).toMatch(/grupo local docker-users/);
    expect(access?.remediation).toMatch(/net localgroup docker-users/);
    expect(access?.remediation).toMatch(/cerrá sesión y volvé a entrar/);
    expect(access?.remediation).toMatch(/equivalente a administrador/);
    expect(access?.remediation).not.toMatch(/sudo|usermod/);
  });

  it('gives a generic Docker Desktop access message on other systems (DSK-031)', () => {
    for (const os of ['macos', undefined] as const) {
      const remediation = dockerPermissionRemediation(os);
      expect(remediation).toMatch(/Docker Desktop esté corriendo/);
      expect(remediation).not.toMatch(/sudo|usermod|localgroup/);
    }
  });

  it('keeps the Linux docker group remediation for Linux (DSK-031)', () => {
    expect(dockerPermissionRemediation('linux')).toMatch(/sudo usermod -aG docker \$USER/);
  });

  it('fails an old Docker version', () => {
    expect(failing({ ...capable, dockerVersion: '23.0.6' })).toEqual(['docker-version']);
  });

  it('fails an unparseable Docker version', () => {
    expect(failing({ ...capable, dockerVersion: 'weird' })).toEqual(['docker-version']);
  });

  it('fails missing WSL2 and ignores not-applicable', () => {
    expect(failing({ ...capable, wsl2: 'missing' })).toEqual(['wsl2']);
    expect(failing({ ...capable, wsl2: 'not-applicable' })).toEqual([]);
  });

  it('fails a WSL2 whose virtual machine cannot start, keeping the raw cause', () => {
    const checks = evaluateThresholds({ ...capable, wsl2: 'broken', wsl2Detail: 'HCS error' });
    const wsl = checks.find((c) => c.id === 'wsl2');
    expect(wsl?.status).toBe('fail');
    expect(wsl?.detail).toBe('HCS error');
    expect(wsl?.remediation).toContain('wsl --shutdown');
  });

  it('does not count a skipped check as passed', () => {
    expect(allRequirementsPassed([{ id: 'docker-version', status: 'skipped' }])).toBe(false);
  });

  it('fails low RAM and warns about low disk, naming the detected values', () => {
    const checks = evaluateThresholds({
      ...capable,
      totalRamBytes: 4 * GIB,
      freeDiskBytes: 5 * GIB,
    });
    const ram = checks.find((c) => c.id === 'ram');
    const disk = checks.find((c) => c.id === 'disk');
    expect(ram?.status).toBe('fail');
    expect(ram?.remediation).toContain('8.0 GB');
    expect(ram?.remediation).toContain('4.0 GB');
    // 5 GiB has room for the work: it is advice, not a block (option A).
    expect(disk?.status).toBe('warn');
    expect(disk?.remediation).toContain('15.0 GB');
    expect(allRequirementsPassed(checks)).toBe(false);
  });

  it('blocks when the free space cannot hold the missing images plus the headroom', () => {
    const checks = evaluateThresholds({
      ...capable,
      freeDiskBytes: 2 * GIB,
      missingImageBytes: GIB,
    });
    const disk = checks.find((c) => c.id === 'disk');
    expect(disk?.status).toBe('fail');
    // max(4 GiB floor, 1 GiB missing + 2 GiB headroom) = 4 GiB.
    expect(disk?.remediation).toContain('4.0 GB');
    expect(disk?.remediation).toContain('2.0 GB');
  });

  it('keeps the Docker floor above the first engine with host-isolated networks', () => {
    expect(DEFAULT_THRESHOLDS.minDockerMajor).toBeGreaterThan(HOST_ISOLATION_MIN_DOCKER_MAJOR);
  });

  it('explains in the remediation why an old engine is refused', () => {
    const check = evaluateThresholds({ ...capable, dockerVersion: '19.3.0' }).find(
      (c) => c.id === 'docker-version',
    );
    expect(check?.status).toBe('fail');
    expect(check?.remediation).toMatch(/aislamiento de red/);
    expect(check?.remediation).toContain('19.3.0');
  });

  it('honours overrides', () => {
    const facts = { ...capable, totalRamBytes: 4 * GIB, dockerVersion: '23.0.0' };
    expect(failing(facts)).toEqual(['docker-version', 'ram']);
    expect(failing(facts, { minRamBytes: 2 * GIB, minDockerMajor: 20 })).toEqual([]);
    // The recommended size only warns; the floor is what blocks.
    const warned = evaluateThresholds(capable, { minFreeDiskBytes: 200 * GIB }).find(
      (check) => check.id === 'disk',
    );
    expect(warned?.status).toBe('warn');
    expect(failing(capable, { minHostFreeDiskBytes: 200 * GIB })).toEqual(['disk']);
  });

  describe('disk rule by missing images (option A, audit 2026-11-10)', () => {
    // The matrix is written in decimal GB (what the student sees); the facts use bytes.
    const gb = (value: number): number => (value * 1_000_000_000) / GIB;
    const diskOf = (free: number, missingImageBytes: number): RequirementCheck | undefined =>
      evaluateThresholds({ ...capable, freeDiskBytes: free, missingImageBytes }).find(
        (check) => check.id === 'disk',
      );

    it.each([
      // free GB, missing bytes, expected status: every image present
      [4, 0, 'fail'],
      [8, 0, 'warn'],
      [10, 0, 'warn'],
      [14, 0, 'warn'],
      [20, 0, 'pass'],
      // One known toolchain missing (Maven default 0.9 GB): 0.9 + 2 GiB of headroom.
      [4, 0.9 * GIB, 'fail'],
      [8, 0.9 * GIB, 'warn'],
      [10, 0.9 * GIB, 'warn'],
      [14, 0.9 * GIB, 'warn'],
      [20, 0.9 * GIB, 'pass'],
      // Every known image missing: ~10 GiB + 2 GiB headroom.
      [4, 10 * GIB, 'fail'],
      [8, 10 * GIB, 'fail'],
      [10, 10 * GIB, 'fail'],
      [14, 10 * GIB, 'warn'],
      [20, 10 * GIB, 'pass'],
    ] as const)('free %d GB with %d bytes missing is %s', (free, missing, status) => {
      expect(diskOf(gb(free) * GIB, missing)?.status).toBe(status);
    });

    it('demands exactly the missing images plus the headroom when that is above the floor', () => {
      const disk = diskOf(6 * GIB, 5 * GIB);
      expect(disk?.status).toBe('fail');
      expect(disk?.remediation).toContain('7.0 GB'); // 5 GiB + 2 GiB headroom
      expect(disk?.remediation).toContain('6.0 GB'); // the detected free space
    });

    it('does not demand pull room when every image is already present', () => {
      const disk = diskOf(10 * GIB, 0);
      expect(disk?.status).toBe('warn');
      expect(disk?.remediation).not.toContain('No hay espacio libre suficiente');
    });

    it('never blocks a warned machine', () => {
      const checks = evaluateThresholds({ ...capable, freeDiskBytes: 10 * GIB });
      expect(checks.find((check) => check.id === 'disk')?.status).toBe('warn');
      expect(allRequirementsPassed(checks)).toBe(true);
    });
  });
});
