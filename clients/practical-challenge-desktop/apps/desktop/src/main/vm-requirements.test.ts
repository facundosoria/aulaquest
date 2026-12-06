import { afterEach, describe, expect, it, vi } from 'vitest';
import type { BackendConnectivityPort, HostSystemPort } from '@tpi/core';
import { runVmRequirementChecks } from './vm-requirements';

afterEach(() => vi.restoreAllMocks());

function host(): HostSystemPort {
  return {
    os: () => 'linux',
    totalRamBytes: () => Promise.resolve(8 * 1024 ** 3),
    freeDiskBytes: () => Promise.resolve(20 * 1024 ** 3),
    wsl2Status: () => Promise.resolve({ status: 'not-applicable' }),
    findFreePort: (preferred) => Promise.resolve(preferred ?? 0),
  };
}

describe('VM requirements', () => {
  it('reports VM checks without requiring a container engine', async () => {
    const connectivity: BackendConnectivityPort = {
      check: () => Promise.resolve({ reachable: true }),
    };
    const report = await runVmRequirementChecks(host(), connectivity);

    expect(report.system.runtime).toBe('vm');
    expect(report.checks.map((check) => check.id)).toEqual([
      'vm-accelerator',
      'vm-engine',
      'ram',
      'disk',
      'connectivity',
    ]);
  });

  it('still reaches the connectivity check when the VM preflight fails', async () => {
    const check = vi.fn(() => Promise.resolve({ reachable: true }));
    const connectivity: BackendConnectivityPort = {
      check,
    };
    const report = await runVmRequirementChecks(
      {
        ...host(),
        totalRamBytes: () => Promise.reject(new Error('unreadable')),
      },
      connectivity,
    );

    expect(check).toHaveBeenCalledOnce();
    expect(report.checks.find((check) => check.id === 'ram')?.status).toBe('fail');
  });

  it('fails the VM accelerator and engine checks closed on a non-macOS host', async () => {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('linux');
    const connectivity: BackendConnectivityPort = {
      check: () => Promise.resolve({ reachable: true }),
    };
    const report = await runVmRequirementChecks(host(), connectivity);

    for (const id of ['vm-accelerator', 'vm-engine']) {
      const check = report.checks.find((candidate) => candidate.id === id);
      expect(check?.status).toBe('fail');
      expect(check?.detail).toContain('supported only on macOS; received linux.');
    }
    expect(report.passed).toBe(false);
  });

  it.each([
    [12.5, 'pass'],
    [2, 'fail'],
  ])('judges %s GB of free disk against the 3 GB the microVM needs', async (gib, status) => {
    const connectivity: BackendConnectivityPort = {
      check: () => Promise.resolve({ reachable: true }),
    };
    const report = await runVmRequirementChecks(
      { ...host(), freeDiskBytes: () => Promise.resolve(gib * 1024 ** 3) },
      connectivity,
    );

    expect(report.checks.find((check) => check.id === 'disk')?.status).toBe(status);
  });
});
