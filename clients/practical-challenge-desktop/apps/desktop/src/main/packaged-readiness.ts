import {
  runRequirementChecks,
  type RepositoryProvisioner,
  type RequirementsReport,
  type RunRequirementChecksDeps,
} from '@tpi/core';
import type { Result } from '@tpi/contracts';
import { FIXTURE_PROVISIONER_KIND } from './adapters/fixture-repository-provisioner';
import type { ImageLock } from './image-lock';
export interface PackagedAssets {
  readonly packaged: boolean;
  readonly lock: Result<ImageLock, readonly string[]>;
  readonly provisioner: RepositoryProvisioner | undefined;
  /**
   * Who reads the message: the developer of a packaged build (default), or the student who started
   * a container image (`container`), who can only use another image.
   */
  readonly label?: 'packaged' | 'container';
}
const CONTAINER_NOT_READY = 'This container image cannot run an assessment:';
export function packagedReadinessIssue(assets: PackagedAssets): string | undefined {
  if (!assets.packaged) return undefined;
  const container = assets.label === 'container';
  if (
    !assets.lock.ok ||
    assets.lock.value.stub ||
    Object.values(assets.lock.value.images).some(
      (image) => image.digest === `sha256:${'0'.repeat(64)}`,
    )
  ) {
    return container
      ? `${CONTAINER_NOT_READY} it was built before the platform images were published (its image lock is a stub). Use the image your course announced.`
      : 'Packaged app is not ready: publish a valid, non-placeholder image lock before release.';
  }
  if (assets.provisioner === undefined || assets.provisioner.kind === FIXTURE_PROVISIONER_KIND) {
    return container
      ? `${CONTAINER_NOT_READY} it has no repository provider yet. Use the image your course announced.`
      : 'Packaged app is not ready: install the production repository provider before release.';
  }
  return undefined;
}
export function assertPackagedBuildReady(assets: PackagedAssets): void {
  const issue = packagedReadinessIssue(assets);
  if (issue !== undefined) throw new Error(issue);
}
export async function runAppRequirementChecks(
  deps: RunRequirementChecksDeps,
  assets: PackagedAssets,
): Promise<RequirementsReport> {
  const issue = packagedReadinessIssue(assets);
  if (issue !== undefined) {
    return {
      passed: false,
      checks: [{ id: 'app-build', status: 'fail', remediation: issue }],
      system: {
        os:
          process.platform === 'win32'
            ? 'windows'
            : process.platform === 'darwin'
              ? 'macos'
              : 'linux',
      },
    };
  }
  return runRequirementChecks(deps);
}
