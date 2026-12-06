import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it, vi } from 'vitest';
import {
  createCancellationToken,
  repositoryProvisionerLabels,
  workspaceVolumeLabels,
  type ProvisionProgress,
  type ProvisionRequest,
  type WorkspaceRef,
} from '@tpi/core';
import type { PinnedImage } from '@tpi/contracts';
import { EXTRACT_SCRIPT } from '../adapters/fixture-repository-provisioner';
import { readTar } from '../adapters/testing/tar-reader';
import {
  createFakeWorkspaceEngine,
  type FakeWorkspaceEngine,
} from '../adapters/testing/fake-workspace-engine';
import {
  SAMPLE_FILES,
  SAMPLE_MARKER,
  SAMPLE_PROVISIONER_KIND,
  createSampleRepositoryProvisioner,
} from './sample-provisioner';

const IDE_IMAGE: PinnedImage = { repository: 'tpi-ide', digest: `sha256:${'a'.repeat(64)}` };
const SESSION_ID = 'tpi-tutorial-0123456789ab';
const ATTEMPT_KEY = 'a-tutorial-0123456789ab';
const VOLUME = 'tpi-ws-a-tutorial-0123456789ab';
const MARKER_PATH = `/workspace/${SAMPLE_MARKER}`;

const WORKSPACE: WorkspaceRef = {
  volume: VOLUME,
  mountPath: '/workspace',
  owner: { uid: 1000, gid: 1000 },
};

interface Rig {
  readonly engine: FakeWorkspaceEngine;
  readonly token: ReturnType<typeof vi.fn>;
  readonly progress: ProvisionProgress[];
  readonly call: (over?: Partial<ProvisionRequest>) => ProvisionRequest;
  readonly options: (signal?: ReturnType<typeof createCancellationToken>) => {
    signal: ReturnType<typeof createCancellationToken>;
    onProgress: (p: ProvisionProgress) => void;
  };
}

/** A fake engine whose tutorial volume exists, labelled as the orchestrator labels it (P4). */
async function rig(
  overrides: { sessionId?: string; attemptKey?: string; volume?: string } = {},
): Promise<Rig> {
  const engine = createFakeWorkspaceEngine();
  const sessionId = overrides.sessionId ?? SESSION_ID;
  const attemptKey = overrides.attemptKey ?? ATTEMPT_KEY;
  const volume = overrides.volume ?? VOLUME;
  await engine.createVolume({ name: volume, labels: workspaceVolumeLabels(sessionId, attemptKey) });
  const token = vi.fn(() => Promise.resolve('secret-token'));
  const progress: ProvisionProgress[] = [];
  return {
    engine,
    token,
    progress,
    call: (over = {}) => ({
      sessionId,
      attemptKey,
      repo: { url: 'https://example.invalid/git/repo.git', branch: 'main' },
      workspace: { ...WORKSPACE, volume },
      credentials: { token },
      context: {
        engine,
        ideImage: IDE_IMAGE,
        backendOrigin: 'http://127.0.0.1:18080',
        packaged: false,
      },
      ...over,
    }),
    options: (signal = createCancellationToken()) => ({
      signal,
      onProgress: (p) => {
        progress.push(p);
      },
    }),
  };
}

describe('tutorial sample provisioner', () => {
  it('identifies itself and needs no extra images', () => {
    const provisioner = createSampleRepositoryProvisioner();
    expect(provisioner.kind).toBe(SAMPLE_PROVISIONER_KIND);
    expect(provisioner.requiredImages()).toEqual([]);
  });

  it('hides the marker from the explorer with a workspace files.exclude', () => {
    const settings = SAMPLE_FILES.find((file) => file.path === '.vscode/settings.json');
    expect(JSON.parse(settings?.content ?? '{}')).toEqual({
      'files.exclude': { [SAMPLE_MARKER]: true },
    });
  });

  it('seeds the sample files and the marker, owned by the student user', async () => {
    const { engine, call, options, progress, token } = await rig();
    const streamed: string[] = [];
    engine.intercept((argv, stdin) => {
      if (argv.includes(EXTRACT_SCRIPT)) streamed.push(stdin);
      return undefined;
    });

    const outcome = await createSampleRepositoryProvisioner().provision(call(), options());

    expect(outcome).toEqual({ kind: 'provisioned' });
    const files = engine.files(VOLUME);
    for (const file of SAMPLE_FILES) {
      expect(files.get(`/workspace/${file.path}`)).toBe(file.content);
    }
    expect(files.get(MARKER_PATH)).toBe('v1\n');

    // The archive that travelled to the container holds exactly the sample plus the marker.
    const archive = Buffer.from(streamed.join('').replace(/\s+/g, ''), 'base64');
    const entries = readTar(new Uint8Array(archive));
    expect(entries.map((e) => e.path).sort()).toEqual(
      [...SAMPLE_FILES.map((f) => f.path), SAMPLE_MARKER].sort(),
    );
    expect(entries.every((e) => e.mode === 0o644)).toBe(true);

    expect(token).not.toHaveBeenCalled();
    expect(progress.length).toBeGreaterThan(0);
    expect(progress.length).toBeLessThanOrEqual(4);
    expect(progress[0]).toEqual({ phase: 'connecting' });
    expect(progress.at(-1)).toEqual({ phase: 'finalizing' });
  });

  it('answers already-present and touches nothing when the marker is there', async () => {
    const { engine, call, options, token } = await rig();
    engine.plant(VOLUME, MARKER_PATH, 'v1\n');
    engine.plant(VOLUME, '/workspace/notes.txt', 'mi trabajo');
    const extracted: string[] = [];
    engine.intercept((argv) => {
      if (argv.includes(EXTRACT_SCRIPT)) extracted.push(argv.join(' '));
      return undefined;
    });
    const before = engine.files(VOLUME);

    const outcome = await createSampleRepositoryProvisioner().provision(call(), options());

    expect(outcome).toEqual({ kind: 'already-present' });
    expect(extracted).toEqual([]);
    expect(engine.files(VOLUME)).toEqual(before);
    expect(token).not.toHaveBeenCalled();
  });

  it('reports workspace-conflict and removes nothing when foreign content is present', async () => {
    const { engine, call, options } = await rig();
    engine.plant(VOLUME, '/workspace/README.md', 'de otro');
    const before = engine.files(VOLUME);

    const outcome = await createSampleRepositoryProvisioner().provision(call(), options());

    expect(outcome).toMatchObject({
      kind: 'failed',
      reason: 'workspace-conflict',
      retryable: false,
    });
    expect(engine.files(VOLUME)).toEqual(before);
    expect(engine.containerNames()).toEqual([]);
  });

  it('reports workspace-conflict when the marker holds other content', async () => {
    const { engine, call, options } = await rig();
    engine.plant(VOLUME, MARKER_PATH, 'v2\n');

    const outcome = await createSampleRepositoryProvisioner().provision(call(), options());

    expect(outcome).toMatchObject({ kind: 'failed', reason: 'workspace-conflict' });
  });

  it('reports workspace-conflict before any container when the volume belongs to another attempt', async () => {
    const { engine, call, options } = await rig();
    const created = vi.spyOn(engine, 'createContainer');
    await engine.removeVolume(VOLUME);
    await engine.createVolume({
      name: VOLUME,
      labels: workspaceVolumeLabels(SESSION_ID, 'a-tutorial-ffffffffffff'),
    });

    const outcome = await createSampleRepositoryProvisioner().provision(call(), options());

    expect(outcome).toMatchObject({ kind: 'failed', reason: 'workspace-conflict' });
    expect(created).not.toHaveBeenCalled();
  });

  it('refuses a real assessment session without creating a container', async () => {
    const { engine, call, options, token } = await rig({ sessionId: 'sess-1', attemptKey: 'a-1' });
    const created = vi.spyOn(engine, 'createContainer');

    const outcome = await createSampleRepositoryProvisioner().provision(
      call({ sessionId: 'sess-1', attemptKey: 'a-1' }),
      options(),
    );

    expect(outcome).toMatchObject({ kind: 'failed', reason: 'internal' });
    expect(created).not.toHaveBeenCalled();
    expect(engine.containerNames()).toEqual([]);
    expect(engine.execLog).toEqual([]);
    expect(token).not.toHaveBeenCalled();
  });

  it('refuses a tutorial session with a non-tutorial attempt key', async () => {
    const { engine, call, options } = await rig();
    const created = vi.spyOn(engine, 'createContainer');

    const outcome = await createSampleRepositoryProvisioner().provision(
      call({ attemptKey: 'a-1' }),
      options(),
    );

    expect(outcome).toMatchObject({ kind: 'failed', reason: 'internal' });
    expect(created).not.toHaveBeenCalled();
  });

  it('refuses a volume that is not the tutorial workspace, even with valid ids', async () => {
    const { engine, call, options } = await rig({ volume: 'tpi-ws-a-1-1' });
    const created = vi.spyOn(engine, 'createContainer');

    const outcome = await createSampleRepositoryProvisioner().provision(
      call({ workspace: { ...WORKSPACE, volume: 'tpi-ws-a-1-1' } }),
      options(),
    );

    expect(outcome).toMatchObject({ kind: 'failed', reason: 'internal' });
    expect(created).not.toHaveBeenCalled();
    expect(engine.execLog).toEqual([]);
  });

  it('answers cancelled without a container when the signal is already aborted', async () => {
    const { engine, call, options } = await rig();
    const signal = createCancellationToken();
    signal.abort();
    const created = vi.spyOn(engine, 'createContainer');

    const outcome = await createSampleRepositoryProvisioner().provision(call(), options(signal));

    expect(outcome).toMatchObject({ kind: 'failed', reason: 'cancelled' });
    expect(created).not.toHaveBeenCalled();
  });

  it('stops a hanging seed on abort, answers cancelled and removes the container', async () => {
    const { engine, call, options } = await rig();
    const signal = createCancellationToken();
    engine.intercept((argv) => {
      if (argv.includes(EXTRACT_SCRIPT)) {
        signal.abort();
        return 'hang';
      }
      return undefined;
    });

    const outcome = await createSampleRepositoryProvisioner().provision(call(), options(signal));

    expect(outcome).toMatchObject({ kind: 'failed', reason: 'cancelled' });
    expect(engine.containerNames()).toEqual([]);
  });

  it('removes the container on success and on a failed extraction', async () => {
    const ok = await rig();
    await createSampleRepositoryProvisioner().provision(ok.call(), ok.options());
    expect(ok.engine.containerNames()).toEqual([]);

    const failed = await rig();
    failed.engine.intercept((argv) =>
      argv.includes(EXTRACT_SCRIPT) ? { exitCode: 1, stderr: 'tar: broken' } : undefined,
    );
    const outcome = await createSampleRepositoryProvisioner().provision(
      failed.call(),
      failed.options(),
    );
    expect(outcome).toMatchObject({ kind: 'failed', reason: 'internal', retryable: false });
    expect(failed.engine.containerNames()).toEqual([]);
  });

  it('classifies a full disk as disk-full', async () => {
    const { engine, call, options } = await rig();
    engine.intercept((argv) =>
      argv.includes(EXTRACT_SCRIPT)
        ? { exitCode: 1, stderr: 'tar: write error: No space left on device' }
        : undefined,
    );

    const outcome = await createSampleRepositoryProvisioner().provision(call(), options());

    expect(outcome).toMatchObject({ kind: 'failed', reason: 'disk-full' });
    expect(engine.containerNames()).toEqual([]);
  });

  it('starts the one-shot container hardened, on the workspace, with the A5 labels', async () => {
    const { engine, call, options } = await rig();
    const specs: unknown[] = [];
    const original = engine.createContainer.bind(engine);
    engine.createContainer = (spec) => {
      specs.push(spec);
      return original(spec);
    };

    await createSampleRepositoryProvisioner().provision(call(), options());

    expect(specs).toHaveLength(1);
    expect(specs[0]).toMatchObject({
      image: `tpi-ide@${IDE_IMAGE.digest}`,
      user: '1000:1000',
      network: 'none',
      entrypoint: '/bin/sleep',
      mounts: [{ volume: VOLUME, target: '/workspace' }],
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
      labels: repositoryProvisionerLabels(SESSION_ID, ATTEMPT_KEY),
    });
  });

  it('never reads the session token, on any path', async () => {
    const seeded = await rig();
    await createSampleRepositoryProvisioner().provision(seeded.call(), seeded.options());
    const again = await rig();
    again.engine.plant(VOLUME, MARKER_PATH, 'v1\n');
    await createSampleRepositoryProvisioner().provision(again.call(), again.options());
    const refused = await rig({ sessionId: 'sess-1', attemptKey: 'a-1' });
    await createSampleRepositoryProvisioner().provision(
      refused.call({ sessionId: 'sess-1', attemptKey: 'a-1' }),
      refused.options(),
    );

    expect(seeded.token).not.toHaveBeenCalled();
    expect(again.token).not.toHaveBeenCalled();
    expect(refused.token).not.toHaveBeenCalled();
  });
});

describe('the sample reaches the main bundle through `?raw`', () => {
  // The sample is inlined at build time, so the container build stage must hold its sources.
  it('the desktop Dockerfile copies the hello-maven sources into its build stage', () => {
    const dockerfile = readFileSync(
      fileURLToPath(new URL('../../../../../docker/desktop/Dockerfile', import.meta.url)),
      'utf8',
    );
    expect(dockerfile).toContain('COPY images/ide/samples/hello-maven ');
    const copy = dockerfile.indexOf('COPY images/ide/samples/hello-maven');
    expect(copy).toBeGreaterThan(-1);
    expect(copy).toBeLessThan(dockerfile.indexOf('npm run build'));
  });
});
