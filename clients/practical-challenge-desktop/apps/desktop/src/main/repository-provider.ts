import type { DeviceProofBridge, GuestVmPort, RepositoryProvisioner } from '@tpi/core';
import {
  createFixtureRepositoryProvisioner,
  FIXTURE_PROVISIONER_KIND,
  type ScriptedFailure,
} from './adapters/fixture-repository-provisioner';
import { createGitProxyRepositoryProvisioner } from './adapters/git-proxy-repository-provisioner';
import { m } from '@tpi/core';

export interface RepositoryProviderOptions {
  /** The app is a packaged build. */
  readonly packaged: boolean;
  /**
   * An explicitly labelled demo build: the only build that may seed the workspace from a fixture. A
   * build-time decision, never an environment variable: a student cannot turn it on.
   */
  readonly demoBuild?: boolean;
  /** Directory the fixture seeds the workspace from (`mock-server/fixtures/repository/default/`). */
  readonly fixtureDir: string;
  /** Development failure script (`TPI_DEV_PROVISIONER_SCRIPT`); refused by the config when packaged. */
  readonly failureScript?: readonly ScriptedFailure[];
  /**
   * Corte D1 credential bridge of the real adapter: it issues the device-proof headers the Git proxy
   * demands. A runtime build always wires it; a unit test may pass a deterministic fake.
   */
  readonly proof?: DeviceProofBridge;
}

/**
 * Chooses the repository provisioner of this build (design `environment-setup`, section 6.8; DSK-018).
 *
 * - Every NON-demo build (packaged or not) uses the real adapter: it clones the attempt's repository
 *   from the backend Git proxy, applies the delivered identity to the repository LOCAL config,
 *   resumes, cancels and cleans up. It needs the D1 credential bridge, so one is passed in.
 * - An explicitly labelled DEMO build uses the fixture mock: the workspace is seeded from a local
 *   directory, with no Git server. A packaged demo is the only packaged build allowed to do that.
 */
export function selectRepositoryProvisioner(
  options: RepositoryProviderOptions,
): RepositoryProvisioner {
  if (options.demoBuild === true) {
    return createFixtureRepositoryProvisioner({
      fixtureDir: options.fixtureDir,
      ...(options.failureScript === undefined ? {} : { failureScript: options.failureScript }),
      packaged: options.packaged,
      demoBuild: true,
    });
  }
  return createGitProxyRepositoryProvisioner({
    ...(options.proof === undefined ? {} : { proof: options.proof }),
    ...(options.failureScript === undefined ? {} : { failureScript: options.failureScript }),
    packaged: options.packaged,
  });
}

/** What the setup tells the student when the repository is not the real one. Names the mock (6.8). */
export function describeRepositoryProvider(
  provisioner: RepositoryProvisioner | undefined,
): string | undefined {
  return provisioner?.kind === FIXTURE_PROVISIONER_KIND
    ? m('repositoryProvider.version-de-desarrollo-el-repositorio')
    : undefined;
}

/**
 * Select the guest adapter for a VM runtime. A VM build never falls back to the host/Docker
 * provisioner: without a guest channel it fails loudly instead.
 */
export function selectRuntimeRepositoryProvisioner(
  runtime: 'docker' | 'vm',
  guestVm: GuestVmPort | undefined,
  createVm: (options: { guestVm: GuestVmPort }) => RepositoryProvisioner,
  options: RepositoryProviderOptions,
): RepositoryProvisioner {
  if (runtime === 'vm') {
    if (guestVm === undefined) {
      throw new Error('The VM runtime has no guest channel; refusing to fall back to Docker.');
    }
    return createVm({ guestVm });
  }
  return selectRepositoryProvisioner(options);
}
