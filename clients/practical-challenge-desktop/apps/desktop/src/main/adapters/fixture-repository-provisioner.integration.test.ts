/**
 * Integration test of the fixture repository provisioner against a REAL Docker daemon and the REAL
 * `tpi-ide:dev` image (DSK-018). It runs the same conformance suite as the unit test (which uses a
 * fake engine), seeds a real overlay workspace volume (the kind the IDE mounts, `nosuid,nodev`) and
 * proves what a fake cannot: that `base64`, `tar` and `git` exist in the image, that the renames
 * into place work on overlayfs, that files end up owned by the student (uid 1000) and that a second
 * call leaves existing work alone. It skips cleanly when no daemon answers or the image is not built
 * (`npm run ide:build`).
 *
 * Run it with `npm run test:integration`. Safety: every session id starts with `tpiw8a` plus a
 * per-run id, every resource carries it, and teardown removes only what carries it or was created by
 * name here. Nothing else on the daemon is listed for removal.
 */
import { createHash, randomBytes } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { afterAll, describe, expect, it } from 'vitest';
import { parsePinnedImage } from '@tpi/contracts';
import {
  attemptLabels,
  createCancellationToken,
  sessionLabels,
  workspaceVolumeLabels,
  type ContainerEnginePort,
  type ProvisionRequest,
  type WorkspaceRef,
} from '@tpi/core';
import {
  describeRepositoryProvisionerContract,
  type ContractEnvironment,
  type WorkspaceEntry,
  type WorkspaceProbe,
} from '../../../../../packages/core/src/testing/repository-provisioner.contract';
import { createDevIdeImageSource } from './dev-ide-image';
import { createDockerEngine } from './docker-engine';
import { createDockerProbe } from './docker-probe';
import { createFixtureRepositoryProvisioner } from './fixture-repository-provisioner';
import { readFixtureFiles } from './fixture-tar';
import { runCommand } from './exec';
import { docker } from '../../../scripts/support/docker-cli';

const FIXTURE_DIR = fileURLToPath(
  new URL('../../../../../mock-server/fixtures/repository/default', import.meta.url),
);

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const imageSource = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/ide',
  buildIfMissing: false,
});
const imageRef = reachable ? await imageSource.resolve().catch(() => undefined) : undefined;
const parsed = imageRef === undefined ? undefined : parsePinnedImage(imageRef);
const ideImage = parsed?.ok === true ? parsed.value : undefined;
if (ideImage === undefined) {
  console.warn(
    '[integration] No Docker daemon or no tpi-ide:dev image (run "npm run ide:build"): skipping the repository provisioner tests.',
  );
}

const engine: ContainerEnginePort = createDockerEngine(deps);
const run = `tpiw8a${randomBytes(3).toString('hex')}`;
const everyVolume = new Set<string>();
const everySession = new Set<string>();
let counter = 0;

/** Runs one command in a throw-away, hardened container that mounts the workspace; returns its output. */
async function helper(
  sessionId: string,
  volume: string,
  script: string,
  ...args: string[]
): Promise<{ exitCode: number; stdout: string }> {
  counter += 1;
  const id = await engine.createContainer({
    name: `${run}-probe-${String(counter)}`,
    image: `${ideImage?.repository ?? ''}@${ideImage?.digest ?? ''}`,
    user: '1000:1000',
    entrypoint: '/bin/sh',
    command: ['-c', script, 'sh', ...args],
    network: 'none',
    mounts: [{ volume, target: '/workspace' }],
    tmpfs: [{ target: '/tmp', sizeMb: 16, mode: '1777' }],
    limits: { cpus: 0.5, memoryMb: 128, pids: 64 },
    labels: sessionLabels(sessionId, { 'tpi.role': 'test-probe' }),
    readOnlyRootFs: true,
    dropAllCapabilities: true,
    noNewPrivileges: true,
  });
  try {
    await engine.startContainer(id);
    const exitCode = await engine.waitContainer(id);
    return { exitCode, stdout: (await engine.containerLogs(id)).stdout };
  } finally {
    await engine.removeContainer(id, { force: true }).catch(() => undefined);
  }
}

/** The workspace the way setup makes it (IDE-018): an overlay volume over a plain backing volume. */
async function createWorkspace(
  identity: { sessionId: string; attemptKey: string },
  created: Set<string> = everyVolume,
): Promise<WorkspaceRef> {
  counter += 1;
  const base = `${identity.sessionId}-ws${String(counter)}`;
  const backing = `${base}-data`;
  const labels = attemptLabels(
    identity.sessionId,
    identity.attemptKey,
    workspaceVolumeLabels(identity.sessionId),
  );
  everySession.add(identity.sessionId);
  everyVolume.add(base).add(backing);
  created.add(base).add(backing);
  await engine.createVolume({ name: backing, labels });
  const init = await helperInit(identity.sessionId, backing);
  expect(init.exitCode).toBe(0);
  await engine.createVolume({ name: base, labels, overlayOver: backing });
  return { volume: base, mountPath: '/workspace', owner: { uid: 1000, gid: 1000 } };
}

/** Prepares the overlay directories in the backing volume, like `ensureWorkspace` of the provider. */
function helperInit(sessionId: string, backing: string) {
  return helper(sessionId, backing, 'mkdir -p /workspace/lower /workspace/upper /workspace/work');
}

function sessionOf(workspace: WorkspaceRef): string {
  const found = [...everySession].find((s) => workspace.volume.startsWith(`${s}-ws`));
  if (found === undefined) throw new Error(`unknown workspace ${workspace.volume}`);
  return found;
}

const probe: WorkspaceProbe = {
  async list(workspace) {
    const out = await helper(
      sessionOf(workspace),
      workspace.volume,
      "cd /workspace && find . -mindepth 1 -printf 'E\\t%P\\t%y\\t%U\\t%G\\n' && find . -type f -exec sha256sum {} +",
    );
    const digests = new Map<string, string>();
    const entries: WorkspaceEntry[] = [];
    for (const line of out.stdout.split('\n')) {
      if (line.startsWith('E\t')) {
        const [, path = '', type = '', uid = '', gid = ''] = line.split('\t');
        entries.push({
          path,
          kind: type === 'd' ? 'dir' : type === 'l' ? 'symlink' : 'file',
          uid: Number(uid),
          gid: Number(gid),
        });
      } else {
        const match = /^([0-9a-f]{64}) {2}\.\/(.+)$/.exec(line);
        if (match?.[1] !== undefined && match[2] !== undefined) digests.set(match[2], match[1]);
      }
    }
    return entries.map((e) => {
      const digest = digests.get(e.path);
      return digest === undefined ? e : { ...e, digest };
    });
  },
  async write(workspace, path, content) {
    const out = await helper(
      sessionOf(workspace),
      workspace.volume,
      'mkdir -p "$(dirname "/workspace/$1")" && printf %s "$2" > "/workspace/$1"',
      path,
      content,
    );
    expect(out.exitCode).toBe(0);
  },
  async read(workspace, path) {
    const out = await helper(sessionOf(workspace), workspace.volume, 'cat "/workspace/$1"', path);
    return out.exitCode === 0 ? out.stdout : undefined;
  },
  async filesContaining(workspace, needle) {
    const out = await helper(
      sessionOf(workspace),
      workspace.volume,
      'grep -rlF -- "$1" /workspace || true',
      needle,
    );
    return out.stdout
      .split('\n')
      .filter((l) => l !== '')
      .map((l) => l.replace(/^\/workspace\//, ''));
  },
};

async function removeSession(sessionId: string): Promise<void> {
  const filter = { labels: sessionLabels(sessionId) };
  for (const c of await engine.listContainers(filter)) {
    await engine.removeContainer(c.id, { force: true }).catch(() => undefined);
  }
  for (const n of await engine.listNetworks(filter)) {
    await engine.removeNetwork(n.id).catch(() => undefined);
  }
}

/** Overlay volumes first, their backing volumes after: a backing volume in use cannot go. */
const overlayFirst = (names: Iterable<string>): string[] =>
  [...names].sort((a, b) => Number(a.endsWith('-data')) - Number(b.endsWith('-data')));

async function removeVolumes(volumes: Iterable<string>): Promise<void> {
  for (const name of overlayFirst(volumes)) {
    await engine.removeVolume(name).catch(() => undefined);
  }
}

describe.skipIf(ideImage === undefined)('fixture provisioner on a real Docker daemon', () => {
  afterAll(async () => {
    for (const session of everySession) await removeSession(session);
    await removeVolumes(everyVolume);
  });

  describeRepositoryProvisionerContract(
    'fixture mock on Docker',
    (): ContractEnvironment => {
      if (ideImage === undefined) throw new Error('unreachable: the suite is skipped');
      const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
      const sessions = new Set<string>();
      const volumes = new Set<string>();
      return {
        provisioner,
        engine,
        ideImage,
        createWorkspace: (identity) => {
          sessions.add(identity.sessionId);
          return createWorkspace(identity, volumes);
        },
        workspace: probe,
        scriptFailure: (reason, extra) => {
          provisioner.scriptFailure(reason, extra);
        },
        dispose: async () => {
          for (const session of sessions) await removeSession(session);
          await removeVolumes(volumes);
        },
      };
    },
    { idPrefix: run, crashPoints: 4, timeoutMs: 120_000 },
  );

  describe('what only a real daemon proves', () => {
    async function seeded() {
      if (ideImage === undefined) throw new Error('unreachable');
      const sessionId = `${run}-real`;
      const attemptKey = `a-${run}`;
      everySession.add(sessionId);
      const workspace = await createWorkspace({ sessionId, attemptKey });
      const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
      const request: ProvisionRequest = {
        sessionId,
        attemptKey,
        repo: { url: 'http://127.0.0.1:18080/git/repo.git', branch: 'main' },
        workspace,
        credentials: { token: () => Promise.resolve('never-used') },
        context: {
          engine,
          ideImage,
          backendOrigin: 'http://127.0.0.1:18080',
          packaged: false,
        },
      };
      const call = () =>
        provisioner.provision(request, {
          signal: createCancellationToken(),
          onProgress: () => undefined,
        });
      return { sessionId, workspace, call };
    }

    it('seeds the fixture byte for byte, as one commit on main with no remote', async () => {
      const { sessionId, workspace, call } = await seeded();
      const first = await call();
      expect(first.kind).toBe('provisioned');

      const entries = await probe.list(workspace);
      const fixture = await readFixtureFiles(FIXTURE_DIR);
      for (const file of fixture) {
        const entry = entries.find((e) => e.path === file.path);
        expect(entry?.digest, file.path).toBe(createHash('sha256').update(file.data).digest('hex'));
      }

      const git = await helper(
        sessionId,
        workspace.volume,
        'cd /workspace && export HOME=/tmp GIT_CONFIG_GLOBAL=/dev/null && git log --format="%an|%s" && echo -- && git remote -v && echo -- && git status --porcelain && echo -- && git rev-parse --abbrev-ref HEAD',
      );
      expect(git.exitCode).toBe(0);
      expect(git.stdout.split('--\n').map((part) => part.trim())).toEqual([
        'TPI Fixture|Seed the workspace from the fixture',
        '', // no remote
        '', // clean working tree
        'main',
      ]);
      if (first.kind === 'provisioned') {
        expect(first.headCommit).toMatch(/^[0-9a-f]{40}$/);
      }
    });

    it('answers already-present with the same head and leaves existing work alone', async () => {
      const { workspace, call } = await seeded();
      const first = await call();
      expect(first.kind).toBe('provisioned');
      await probe.write(workspace, 'src/main/java/com/example/Calculator.java', '// my work\n');
      await probe.write(workspace, 'scratch.txt', 'untracked\n');
      const second = await call();
      expect(second).toEqual({
        kind: 'already-present',
        ...(first.kind === 'provisioned' && first.headCommit !== undefined
          ? { headCommit: first.headCommit }
          : {}),
      });
      expect(await probe.read(workspace, 'src/main/java/com/example/Calculator.java')).toBe(
        '// my work\n',
      );
      expect(await probe.read(workspace, 'scratch.txt')).toBe('untracked\n');
    });

    it('leaves nothing behind but the workspace volumes', async () => {
      const { sessionId, call } = await seeded();
      await call();
      await call();
      const lines = async (...args: string[]) =>
        (await docker(...args)).split('\n').filter((line) => line !== '');
      const filter = `label=tpi.session=${sessionId}`;
      expect(await lines('ps', '-a', '--filter', filter, '--format', '{{.Names}}')).toEqual([]);
      expect(await lines('network', 'ls', '--filter', filter, '--format', '{{.Name}}')).toEqual([]);
      const volumes = await lines('volume', 'ls', '--filter', filter, '--format', '{{.Name}}');
      expect(volumes.length).toBeGreaterThan(0);
      for (const name of volumes) {
        const labels = (
          JSON.parse(await docker('volume', 'inspect', name)) as {
            Labels: Record<string, string>;
          }[]
        )[0]?.Labels;
        expect(labels?.['tpi.role'], name).toBe('workspace');
      }
    });
  });
});
