/**
 * "Remove app data" against a REAL Docker daemon (DSK-009, U9): throwaway session resources are
 * created, the command removes the labelled container and network, keeps the workspace volume unless
 * it is chosen and confirmed, and never touches an unlabelled container. It skips cleanly without a
 * daemon (CI has none): run it with `TPI_SKIP_IMAGE_BUILD=1 npm run test:integration -- data-removal`.
 *
 * Safety: everything is named `tpirs<random>-...`. The engine handed to the code under test is wrapped
 * so it can only SEE resources with that prefix: the command removes every `tpi.session` resource it
 * is shown, and this test must never reach anything that belongs to a real session.
 */
import { randomBytes } from 'node:crypto';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { sessionLabels, workspaceVolumeLabels, type ContainerEnginePort } from '@tpi/core';
import { createDockerEngine } from './adapters/docker-engine';
import { createDockerProbe } from './adapters/docker-probe';
import { runCommand } from './adapters/exec';
import { docker } from '../../scripts/support/docker-cli';
import { createCleanupCommand } from './cleanup-command';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
/** A small image that is already on the machine: the test never pulls. */
const IMAGE = 'alpine:latest';
const hasImage =
  reachable && (await runCommand('docker', ['image', 'inspect', IMAGE])).exitCode === 0;
if (!reachable) console.warn('[integration] No Docker daemon reachable: skipping data removal.');
else if (!hasImage) console.warn(`[integration] ${IMAGE} is not local: skipping data removal.`);

const run = `tpirs${randomBytes(3).toString('hex')}`;
const sessionId = `${run}-s`;
const attemptKey = `${run}-attempt-4242`;
const names = {
  labelled: `${run}-ide`,
  unlabelled: `${run}-plain`,
  network: `${run}-net`,
  workspace: `${run}-ws`,
  /** A workspace is TWO volumes: the overlay above and its backing volume (same labels). */
  backing: `${run}-ws.data`,
};
const realEngine = createDockerEngine(deps);

/** Only resources of this run are visible: the code under test cannot reach anything else. */
const scoped: ContainerEnginePort = {
  ...realEngine,
  listContainers: async (filter) =>
    (await realEngine.listContainers(filter)).filter((c) => c.name.startsWith(run)),
  listNetworks: async (filter) =>
    (await realEngine.listNetworks(filter)).filter((n) => n.name.startsWith(run)),
  listVolumes: async (filter) =>
    (await realEngine.listVolumes(filter)).filter((v) => v.name.startsWith(run)),
};

const labelArgs = (labels: Record<string, string>): string[] =>
  Object.entries(labels).flatMap(([key, value]) => ['--label', `${key}=${value}`]);

async function exists(kind: 'container' | 'network' | 'volume', name: string): Promise<boolean> {
  return (await runCommand('docker', [kind, 'inspect', name])).exitCode === 0;
}

async function removeEverything(): Promise<void> {
  await runCommand('docker', ['rm', '-f', names.labelled, names.unlabelled]);
  await runCommand('docker', ['network', 'rm', names.network]);
  await runCommand('docker', ['volume', 'rm', '-f', names.workspace, names.backing]);
}

async function createResources(): Promise<void> {
  await removeEverything();
  await docker('network', 'create', ...labelArgs({ ...sessionLabels(sessionId) }), names.network);
  for (const volume of [names.workspace, names.backing]) {
    await docker(
      'volume',
      'create',
      ...labelArgs({ ...workspaceVolumeLabels(sessionId, attemptKey) }),
      volume,
    );
  }
  await docker(
    'run',
    '-d',
    '--name',
    names.labelled,
    ...labelArgs({ ...sessionLabels(sessionId) }),
    IMAGE,
    'sleep',
    '600',
  );
  await docker('run', '-d', '--name', names.unlabelled, IMAGE, 'sleep', '600');
}

describe.skipIf(!reachable || !hasImage)('remove app data against Docker', () => {
  const command = (sessionActive: boolean) =>
    createCleanupCommand({
      engine: scoped,
      localData: { list: () => Promise.resolve([]), remove: () => Promise.resolve() },
      imageRefs: [],
      sessionActive: () => sessionActive,
      log: {
        info: () => undefined,
        warn: () => undefined,
      },
      quit: () => undefined,
    });

  beforeAll(createResources, 120_000);
  afterAll(removeEverything, 120_000);

  it('refuses while a session is active and changes nothing', async () => {
    const outcome = await command(true).run({ workspaceVolumes: [] });
    expect(outcome.kind).toBe('refused');
    expect(await exists('container', names.labelled)).toBe(true);
    expect(await exists('volume', names.workspace)).toBe(true);
  }, 120_000);

  it('lists the workspace pair as one unit in the dry run', async () => {
    const inventory = await command(false).inventory();
    expect(inventory.workspaces.map((workspace) => workspace.name)).toEqual([names.workspace]);
    expect(inventory.containers).toBe(1);
    expect(inventory.networks).toBe(1);
  }, 120_000);

  it('keeps a workspace whose confirmation is wrong and removes the session resources', async () => {
    const outcome = await command(false).run({
      workspaceVolumes: [{ name: names.workspace, confirmation: '0000' }],
    });
    expect(outcome.kind).toBe('done');
    expect(await exists('container', names.labelled)).toBe(false);
    expect(await exists('network', names.network)).toBe(false);
    expect(await exists('container', names.unlabelled)).toBe(true);
    expect(await exists('volume', names.workspace)).toBe(true);
  }, 120_000);

  it('removes the workspace only when it is chosen and the last 4 characters match', async () => {
    const outcome = await command(false).run({
      workspaceVolumes: [{ name: names.workspace, confirmation: '4242' }],
    });
    expect(outcome.kind).toBe('done');
    expect(await exists('volume', names.workspace)).toBe(false);
    expect(await exists('volume', names.backing)).toBe(false);
    expect(await exists('container', names.unlabelled)).toBe(true);
  }, 120_000);
});
