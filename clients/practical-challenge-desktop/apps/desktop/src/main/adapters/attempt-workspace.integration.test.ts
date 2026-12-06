/**
 * Integration test of the ATTEMPT workspace against a REAL Docker daemon and the REAL `tpi-ide:dev`
 * image (DSK-005, DSK-012, DSK-017, DSK-018, IDE-018; design `environment-setup`, sections 3, 6 and 7).
 * The workspace volume belongs to the attempt: a second session of the same attempt finds the same
 * work, another attempt gets another volume, cleanup never removes a workspace volume, and a
 * repository of another branch is refused without touching the files. It skips cleanly when no daemon
 * answers or the image is not built (`npm run ide:build`).
 *
 * Run it with `npm run test:integration`. Safety: every session id and attempt key starts with
 * `tpiw8d` plus a per-run id, every resource carries it, and teardown removes only what carries it.
 */
import { randomBytes } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { afterAll, describe, expect, it } from 'vitest';
import { parsePinnedImage, type PinnedImage } from '@tpi/contracts';
import {
  attemptLabels,
  createCancellationToken,
  createSessionResourceCleaner,
  deriveIdeEgressPolicy,
  type IdeHandle,
  type ProvisionOutcome,
  type ProvisionRequest,
} from '@tpi/core';
import { createDevIdeImageSource } from './dev-ide-image';
import { createDockerEditorGateway } from './docker-editor-gateway';
import { createDockerEngine } from './docker-engine';
import { createDockerIdeEgress } from './docker-ide-egress';
import { createDockerIdeProvider, ideResourceNames } from './docker-ide-provider';
import { createDockerProbe } from './docker-probe';
import { createFixtureRepositoryProvisioner } from './fixture-repository-provisioner';
import { runCommand } from './exec';
import { probeHttp } from './http-probe';
import { findFreeLoopbackPort } from './loopback-port';
import { docker } from '../../../scripts/support/docker-cli';

const FIXTURE_DIR = fileURLToPath(
  new URL('../../../../../mock-server/fixtures/repository/default', import.meta.url),
);
const CALCULATOR = '/workspace/src/main/java/com/example/Calculator.java';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const dev = (contextDir: string, tag: string, label: string, buildCommand: string) =>
  createDevIdeImageSource({
    run: runCommand,
    contextDir,
    tag,
    label,
    buildCommand,
    buildIfMissing: false,
  });
const image = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/ide',
  buildIfMissing: false,
});
const proxyImage = dev(
  'images/egress-proxy',
  'tpi-egress-proxy:dev',
  'egress proxy',
  'npm run egress:build',
);
const gatewayImage = dev(
  'images/editor-gateway',
  'tpi-editor-gateway:dev',
  'editor gateway',
  'npm run editor-gateway:build',
);
const resolves = async (source: { resolve(): Promise<string> }): Promise<string | undefined> =>
  source.resolve().then(
    (reference) => reference,
    () => undefined,
  );
const ideReference = reachable ? await resolves(image) : undefined;
const imageReady =
  ideReference !== undefined &&
  (await resolves(proxyImage)) !== undefined &&
  (await resolves(gatewayImage)) !== undefined;
const parsed = ideReference === undefined ? undefined : parsePinnedImage(ideReference);
const ideImage: PinnedImage | undefined = parsed?.ok === true ? parsed.value : undefined;
if (!imageReady || ideImage === undefined) {
  console.warn(
    '[integration] No Docker daemon or no dev images (run "npm run ide:build", "npm run egress:build" and "npm run editor-gateway:build"): skipping the attempt workspace tests.',
  );
}

const engine = createDockerEngine(deps);
const cleaner = createSessionResourceCleaner(engine);
const run = `tpiw8d${randomBytes(3).toString('hex')}`;
const attemptA = `a-${run}A`;
const attemptB = `a-${run}B`;
const session = (n: number): string => `${run}s${String(n)}`;
const volumesOf = (attemptKey: string) => ideResourceNames(session(0), attemptKey);

const lines = async (...args: string[]): Promise<string[]> =>
  (await docker(...args)).split('\n').filter((line) => line !== '');
const labelsOf = async (volume: string): Promise<Record<string, string>> =>
  (JSON.parse(await docker('volume', 'inspect', volume)) as { Labels: Record<string, string> }[])[0]
    ?.Labels ?? {};
const workspaceVolumes = (attemptKey: string): Promise<string[]> =>
  lines('volume', 'ls', '--filter', `label=tpi.attempt=${attemptKey}`, '--format', '{{.Name}}');

function makeProvider() {
  return createDockerIdeProvider({
    engine,
    cleaner,
    image,
    egress: createDockerIdeEgress({
      engine,
      image: proxyImage,
      schedule: (callback, delayMs) => {
        const timer = setTimeout(callback, delayMs);
        return () => {
          clearTimeout(timer);
        };
      },
      onEvent: () => undefined,
    }),
    egressPolicy: deriveIdeEgressPolicy({
      apiGatewayUrl: 'https://api.example.org',
      developmentException: false,
    }),
    gateway: createDockerEditorGateway({
      engine,
      image: gatewayImage,
      findPort: findFreeLoopbackPort,
    }),
    probe: (url) => probeHttp(url),
    generateSecret: () => randomBytes(24).toString('base64url'),
    sleep: (ms) => new Promise((done) => setTimeout(done, ms)),
    now: () => Date.now(),
  });
}

/** Overlay volumes first, their backing volumes after: a backing volume in use cannot go. */
async function removeWorkspace(attemptKey: string): Promise<void> {
  const names = volumesOf(attemptKey);
  await engine.removeVolume(names.workspace).catch(() => undefined);
  await engine.removeVolume(names.backing).catch(() => undefined);
}

describe.skipIf(!imageReady || ideImage === undefined)(
  'the attempt workspace (real daemon, real image)',
  () => {
    const provider = makeProvider();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    const handles: IdeHandle[] = [];

    function request(
      sessionId: string,
      attemptKey: string,
      branch = 'main',
    ): { request: ProvisionRequest; call: () => Promise<ProvisionOutcome> } {
      if (ideImage === undefined) throw new Error('unreachable: the suite is skipped');
      const built: ProvisionRequest = {
        sessionId,
        attemptKey,
        repo: { url: 'http://127.0.0.1:18080/git/repo.git', branch },
        workspace: {
          volume: `tpi-ws-${attemptKey}`,
          mountPath: '/workspace',
          owner: { uid: 1000, gid: 1000 },
        },
        credentials: { token: () => Promise.resolve('never-used-token') },
        context: { engine, ideImage, backendOrigin: 'http://127.0.0.1:18080', packaged: false },
      };
      return {
        request: built,
        call: () =>
          provisioner.provision(built, {
            signal: createCancellationToken(),
            onProgress: () => undefined,
          }),
      };
    }

    /** One command in a throw-away container that mounts the attempt's volume (the widened rule). */
    async function inVolume(
      sessionId: string,
      attemptKey: string,
      script: string,
    ): Promise<{ exitCode: number; stdout: string }> {
      if (ideImage === undefined) throw new Error('unreachable: the suite is skipped');
      const id = await engine.createContainer({
        name: `${sessionId}-probe-${randomBytes(2).toString('hex')}`,
        image: `${ideImage.repository}@${ideImage.digest}`,
        user: '1000:1000',
        entrypoint: '/bin/sh',
        command: ['-c', script],
        network: 'none',
        mounts: [{ volume: `tpi-ws-${attemptKey}`, target: '/workspace' }],
        tmpfs: [{ target: '/tmp', sizeMb: 16, mode: '1777' }],
        limits: { cpus: 0.5, memoryMb: 128, pids: 64 },
        labels: attemptLabels(sessionId, attemptKey, { 'tpi.role': 'test-probe' }),
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
      });
      try {
        await engine.startContainer(id);
        const exitCode = await engine.waitContainer(id);
        return { exitCode, stdout: (await engine.containerLogs(id)).stdout.trim() };
      } finally {
        await engine.removeContainer(id, { force: true }).catch(() => undefined);
      }
    }

    afterAll(async () => {
      for (let n = 0; n <= 4; n += 1) {
        await provider.shutdown(session(n)).catch(() => undefined);
        await cleaner.cleanup(session(n)).catch(() => undefined);
      }
      await removeWorkspace(attemptA);
      await removeWorkspace(attemptB);
    });

    it('prepares a workspace volume that belongs to the attempt, with the attempt labels', async () => {
      const prepared = await provider.prepare({ sessionId: session(1), attemptKey: attemptA });
      expect(prepared.volume).toBe(`tpi-ws-${attemptA}`);
      expect(prepared.attemptKey).toBe(attemptA);
      expect((await workspaceVolumes(attemptA)).sort()).toEqual(
        [volumesOf(attemptA).workspace, volumesOf(attemptA).backing].sort(),
      );
      expect(await labelsOf(volumesOf(attemptA).workspace)).toMatchObject({
        'tpi.role': 'workspace',
        'tpi.attempt': attemptA,
        'tpi.session': session(1),
      });
      // Nothing mounts it yet: the IDE has not started (P4).
      expect(
        await lines('ps', '-a', '--filter', `volume=tpi-ws-${attemptA}`, '--format', '{{.Names}}'),
      ).toEqual([]);
    });

    it('provisions the fixture repository into it and the IDE sees it as the student (uid 1000)', async () => {
      const first = await request(session(1), attemptA).call();
      expect(first.kind).toBe('provisioned');
      const handle = await provider.launch(session(1));
      handles.push(handle);

      expect(await docker('exec', handle.containerId, 'id', '-u')).toBe('1000');
      expect(
        await docker('exec', handle.containerId, 'stat', '-c', '%u:%g', '/workspace/pom.xml'),
      ).toBe('1000:1000');
      expect(await docker('exec', handle.containerId, 'cat', '/workspace/pom.xml')).toContain(
        '<project',
      );
      const branch = await docker('exec', handle.containerId, 'cat', '/workspace/.git/HEAD');
      expect(branch).toBe('ref: refs/heads/main');
      const mounts = await docker('exec', handle.containerId, 'cat', '/proc/mounts');
      const line = mounts.split('\n').find((l) => l.split(' ')[1] === '/workspace') ?? '';
      expect(line).toContain('nosuid');
      expect(line).toContain('nodev');

      // The student works.
      await docker(
        'exec',
        handle.containerId,
        'sh',
        '-c',
        `echo "// MY EDIT" >> ${CALCULATOR} && echo notes > /workspace/notes.txt`,
      );
    });

    it('cleans the session without removing the workspace volumes (DSK-012)', async () => {
      const report = await provider.shutdown(session(1));
      expect(report.failures).toEqual([]);
      expect([...report.preservedVolumes].sort()).toEqual(
        [volumesOf(attemptA).workspace, volumesOf(attemptA).backing].sort(),
      );
      // A second pass over the same session (the startup scan after a crash) removes nothing either.
      await cleaner.cleanup(session(1));
      expect((await workspaceVolumes(attemptA)).length).toBe(2);
      expect(
        await lines(
          'ps',
          '-a',
          '--filter',
          `label=tpi.session=${session(1)}`,
          '--format',
          '{{.Names}}',
        ),
      ).toEqual([]);
    });

    it('reuses the volume for a second session of the same attempt and the edit survives the resume', async () => {
      const prepared = await provider.prepare({ sessionId: session(2), attemptKey: attemptA });
      expect(prepared.volume).toBe(`tpi-ws-${attemptA}`);
      // The same two volumes: nothing was created, and they still say which session made them.
      expect((await workspaceVolumes(attemptA)).length).toBe(2);
      expect((await labelsOf(volumesOf(attemptA).workspace))['tpi.session']).toBe(session(1));

      const again = await request(session(2), attemptA).call();
      expect(again.kind).toBe('already-present');
      const handle = await provider.launch(session(2));
      handles.push(handle);
      expect(await docker('exec', handle.containerId, 'tail', '-n', '1', CALCULATOR)).toBe(
        '// MY EDIT',
      );
      expect(await docker('exec', handle.containerId, 'cat', '/workspace/notes.txt')).toBe('notes');
      await provider.shutdown(session(2));
    });

    it('refuses a repository of another branch over the work and deletes nothing', async () => {
      const refused = await request(session(3), attemptA, 'another-branch').call();
      expect(refused).toMatchObject({ kind: 'failed', reason: 'workspace-conflict' });
      expect(
        (await inVolume(session(3), attemptA, `tail -n 1 ${CALCULATOR}; cat /workspace/notes.txt`))
          .stdout,
      ).toBe('// MY EDIT\nnotes');
      expect(
        await lines(
          'ps',
          '-a',
          '--filter',
          `label=tpi.session=${session(3)}`,
          '--format',
          '{{.Names}}',
        ),
      ).toEqual([]);
    });

    it('gives another attempt its own volume, empty, and leaves the first one alone', async () => {
      await provider.prepare({ sessionId: session(4), attemptKey: attemptB });
      expect(volumesOf(attemptB).workspace).not.toBe(volumesOf(attemptA).workspace);
      expect((await workspaceVolumes(attemptB)).length).toBe(2);
      expect((await inVolume(session(4), attemptB, 'ls -A /workspace')).stdout).toBe('');

      const seeded = await request(session(4), attemptB).call();
      expect(seeded.kind).toBe('provisioned');
      // The other attempt's volume cannot be mounted by this one (the rule is attempt-scoped).
      await expect(
        engine.createContainer({
          name: `${session(4)}-intruder`,
          image: `${ideImage?.repository ?? ''}@${ideImage?.digest ?? ''}`,
          user: '1000:1000',
          network: 'none',
          mounts: [{ volume: volumesOf(attemptA).workspace, target: '/workspace' }],
          labels: attemptLabels(session(4), attemptB, { 'tpi.role': 'test-probe' }),
          readOnlyRootFs: true,
          dropAllCapabilities: true,
          noNewPrivileges: true,
          limits: { cpus: 0.5, memoryMb: 128, pids: 64 },
        }),
      ).rejects.toMatchObject({ code: 'denied' });
      expect((await inVolume(session(4), attemptA, `tail -n 1 ${CALCULATOR}`)).stdout).toBe(
        '// MY EDIT',
      );
      await provider.shutdown(session(4));
    });

    it('leaves only the two workspaces of the run after the teardown of every session', async () => {
      for (let n = 0; n <= 4; n += 1) await provider.shutdown(session(n));
      const left = await lines('volume', 'ls', '--filter', `name=${run}`, '--format', '{{.Name}}');
      // `tpi-ws-a-<run>A`, its backing volume, and the same for B: the cleanup removed nothing else.
      expect(left.sort()).toEqual(
        [
          volumesOf(attemptA).workspace,
          volumesOf(attemptA).backing,
          volumesOf(attemptB).workspace,
          volumesOf(attemptB).backing,
        ].sort(),
      );
      for (const name of left) {
        expect((await labelsOf(name))['tpi.role'], name).toBe('workspace');
      }
    });
  },
);
