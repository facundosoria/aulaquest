import { describe, expect, it } from 'vitest';
import type { GuestVmPort } from '@tpi/core';
import { createVmRepositoryProvisioner } from './adapters/vm-repository-provisioner';
import {
  describeRepositoryProvider,
  selectRepositoryProvisioner,
  selectRuntimeRepositoryProvisioner,
} from './repository-provider';

const FIXTURE_DIR = 'mock-server/fixtures/repository/default';

describe('selectRepositoryProvisioner (DSK-018)', () => {
  it('uses the real Git proxy adapter in a non-demo development build, with no fixture notice', () => {
    const provisioner = selectRepositoryProvisioner({ packaged: false, fixtureDir: FIXTURE_DIR });
    expect(provisioner.kind).toBe('git-proxy');
    expect(describeRepositoryProvider(provisioner)).toBeUndefined();
  });

  it('uses the real Git proxy adapter in a packaged build too (no more undefined provider)', () => {
    const provisioner = selectRepositoryProvisioner({ packaged: true, fixtureDir: FIXTURE_DIR });
    expect(provisioner.kind).toBe('git-proxy');
    expect(describeRepositoryProvider(provisioner)).toBeUndefined();
  });

  it('hands the failure script to the real adapter of a development build', () => {
    const provisioner = selectRepositoryProvisioner({
      packaged: false,
      fixtureDir: FIXTURE_DIR,
      failureScript: [{ reason: 'network' }],
    });
    expect(provisioner.kind).toBe('git-proxy');
    expect((provisioner as unknown as { remainingScript(): number }).remainingScript()).toBe(1);
  });

  it('only seeds the fixture in an explicitly labelled demo build, and says so', () => {
    const provisioner = selectRepositoryProvisioner({
      packaged: false,
      demoBuild: true,
      fixtureDir: FIXTURE_DIR,
    });
    expect(provisioner.kind).toBe('fixture-mock');
    expect(describeRepositoryProvider(provisioner)).toMatch(/de prueba/);
  });

  it('never lets a packaged build use a failure script, demo or real', () => {
    expect(() =>
      selectRepositoryProvisioner({
        packaged: true,
        demoBuild: true,
        fixtureDir: FIXTURE_DIR,
        failureScript: [{ reason: 'network' }],
      }),
    ).toThrow(/not allowed in a packaged build/);
    expect(() =>
      selectRepositoryProvisioner({
        packaged: true,
        fixtureDir: FIXTURE_DIR,
        failureScript: [{ reason: 'network' }],
      }),
    ).toThrow(/not allowed in a packaged build/);
  });

  it('says nothing about the real adapter, which is not the mock', () => {
    expect(
      describeRepositoryProvider({
        kind: 'git-proxy',
        requiredImages: () => [],
        provision: () => Promise.resolve({ kind: 'provisioned' }),
      }),
    ).toBeUndefined();
  });
});

describe('selectRuntimeRepositoryProvisioner', () => {
  it('uses the guest provisioner for VM and the existing provisioner for Docker', () => {
    const guestVm = {} as GuestVmPort;
    const options = { packaged: false, fixtureDir: FIXTURE_DIR };
    expect(
      selectRuntimeRepositoryProvisioner('vm', guestVm, createVmRepositoryProvisioner, options)
        .kind,
    ).toBe('vm-provisioner');
    expect(
      selectRuntimeRepositoryProvisioner('docker', guestVm, createVmRepositoryProvisioner, options)
        .kind,
    ).toBe('git-proxy');
    expect(
      selectRuntimeRepositoryProvisioner('docker', guestVm, createVmRepositoryProvisioner, {
        ...options,
        demoBuild: true,
      }).kind,
    ).toBe('fixture-mock');
  });

  it('throws for VM without a guest channel instead of falling back to Docker', () => {
    const options = { packaged: false, fixtureDir: FIXTURE_DIR };
    expect(() =>
      selectRuntimeRepositoryProvisioner('vm', undefined, createVmRepositoryProvisioner, options),
    ).toThrow('no guest channel');
  });
});
