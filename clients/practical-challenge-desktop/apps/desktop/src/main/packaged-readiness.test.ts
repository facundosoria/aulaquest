import { describe, expect, it, vi } from 'vitest';
import { GIB, type RepositoryProvisioner, type RunRequirementChecksDeps } from '@tpi/core';
import { parseImageLock } from './image-lock';
import { bundledImageLock } from './bundled-image-lock';
import { selectRepositoryProvisioner } from './repository-provider';
import {
  assertPackagedBuildReady,
  packagedReadinessIssue,
  runAppRequirementChecks,
} from './packaged-readiness';
const provider: RepositoryProvisioner = {
  kind: 'git-proxy',
  requiredImages: () => [],
  provision: () => Promise.resolve({ kind: 'already-present' }),
};
const rawLock = () => ({
  schema: 1,
  lockId: 'release-1',
  source: { commit: 'a'.repeat(40), run: 'https://example.org/build/1' },
  images: {
    ide: {
      repository: 'ghcr.io/org/ide',
      digest: `sha256:${'1'.repeat(64)}`,
      platforms: ['linux/amd64'],
      sizeBytes: 0,
    },
    editorGateway: {
      repository: 'ghcr.io/org/gateway',
      digest: `sha256:${'2'.repeat(64)}`,
      platforms: ['linux/amd64'],
    },
    egressProxy: {
      repository: 'ghcr.io/org/proxy',
      digest: `sha256:${'3'.repeat(64)}`,
      platforms: ['linux/amd64'],
    },
  },
});
const stubLock = () => parseImageLock({ ...rawLock(), lockId: 'stub-unpublished' });
const assets = () => ({ packaged: true, lock: parseImageLock(rawLock()), provisioner: provider });
describe('packaged build readiness', () => {
  it('allows development even without published assets', () => {
    expect(
      packagedReadinessIssue({ packaged: false, lock: bundledImageLock, provisioner: undefined }),
    ).toBeUndefined();
  });
  it('allows valid release inputs; an unknown size is not a stub', () => {
    expect(packagedReadinessIssue(assets())).toBeUndefined();
  });
  it('rejects malformed or stub lockfiles', () => {
    expect(packagedReadinessIssue({ ...assets(), lock: parseImageLock({}) })).toMatch(
      /image lock/i,
    );
    expect(packagedReadinessIssue({ ...assets(), lock: stubLock() })).toMatch(/image lock/i);
  });
  it('rejects zero digests even after renaming the stub', () => {
    const raw = rawLock();
    raw.images.ide.digest = `sha256:${'0'.repeat(64)}`;
    expect(packagedReadinessIssue({ ...assets(), lock: parseImageLock(raw) })).toMatch(
      /image lock/i,
    );
  });
  it('accepts the real provider a packaged build now selects, and rejects the fixture and none', () => {
    const real = selectRepositoryProvisioner({ packaged: true, fixtureDir: 'unused' });
    expect(packagedReadinessIssue({ ...assets(), provisioner: real })).toBeUndefined();
    // A packaged demo build may seed the fixture, but it is not a release-ready provider.
    const fixture = selectRepositoryProvisioner({
      packaged: false,
      demoBuild: true,
      fixtureDir: 'unused',
    });
    expect(packagedReadinessIssue({ ...assets(), provisioner: fixture })).toMatch(
      /repository provider/i,
    );
    expect(packagedReadinessIssue({ ...assets(), provisioner: undefined })).toMatch(
      /repository provider/i,
    );
  });
  it('says a container image was built without published platform images', () => {
    expect(packagedReadinessIssue({ ...assets(), lock: stubLock(), label: 'container' })).toBe(
      'This container image cannot run an assessment: it was built before the platform images were published (its image lock is a stub). Use the image your course announced.',
    );
    expect(
      packagedReadinessIssue({ ...assets(), provisioner: undefined, label: 'container' }),
    ).toMatch(/^This container image cannot run an assessment: .*repository provider/);
  });
  it('makes the build assertion fail for the committed release inputs', () => {
    expect(() => {
      assertPackagedBuildReady({ packaged: true, lock: bundledImageLock, provisioner: undefined });
    }).toThrow(/not ready/i);
  });
  it('fails the app-build gate before any host, Docker or backend probe', async () => {
    const probe = vi.fn(() => Promise.resolve());
    const deps = {
      host: {
        os: vi.fn(() => 'linux'),
        totalRamBytes: vi.fn(() => Promise.resolve(16 * GIB)),
        freeDiskBytes: vi.fn(() => Promise.resolve(100 * GIB)),
        wsl2Status: vi.fn(() => Promise.resolve({ status: 'not-applicable' })),
        findFreePort: probe,
      },
      engine: {
        ping: vi.fn(() => Promise.resolve(true)),
        version: vi.fn(() => Promise.resolve({ engineVersion: '27.1.0' })),
        dataRoot: vi.fn(() => Promise.resolve(undefined)),
      },
      connectivity: { check: vi.fn(() => Promise.resolve({ reachable: true })) },
    };
    const report = await runAppRequirementChecks(deps as unknown as RunRequirementChecksDeps, {
      packaged: true,
      lock: bundledImageLock,
      provisioner: undefined,
    });
    expect(report.passed).toBe(false);
    expect(report.checks).toMatchObject([{ id: 'app-build', status: 'fail' }]);
    expect(deps.host.os).not.toHaveBeenCalled();
    expect(deps.host.totalRamBytes).not.toHaveBeenCalled();
    expect(deps.engine.ping).not.toHaveBeenCalled();
    expect(deps.connectivity.check).not.toHaveBeenCalled();
    const development = await runAppRequirementChecks(deps as unknown as RunRequirementChecksDeps, {
      packaged: false,
      lock: bundledImageLock,
      provisioner: undefined,
    });
    expect(development.passed).toBe(true);
    expect(deps.engine.ping).toHaveBeenCalledOnce();
  });
});
