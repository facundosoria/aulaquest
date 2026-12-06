import { fileURLToPath } from 'node:url';
import { describe, expect, it, vi } from 'vitest';
import * as core from '@tpi/core';
import type { Digest, SessionLifecycleStatus, Stack } from '@tpi/contracts';
import {
  PortError,
  SessionEndedError,
  createSessionStateStore,
  dockerPermissionRemediation,
  workspaceVolumeLabels,
  type ContainerEnginePort,
  type HostOs,
  type ImageSourcePort,
  type PreparedWorkspace,
  type SessionState,
  type SessionTokenAccessor,
  type SetupView,
} from '@tpi/core';
import { createRecordingAppEventSink } from '../../../../packages/core/src/testing/app-event-fakes';
import {
  createFakeTime,
  exchangeResponse,
  flushPromises,
  storedSession,
} from '../../../../packages/core/src/testing/fakes';
import {
  createFakeDiskHost,
  createFakeImageEngine,
} from '../../../../packages/core/src/testing/image-fakes';
import { createMemorySetupStore } from '../../../../packages/core/src/testing/setup-fakes';
import { createFakeWorkspaceEngine } from './adapters/testing/fake-workspace-engine';
import type { ScriptedFailure } from './adapters/fixture-repository-provisioner';
import { createAppSetup } from './app-setup';
import { recoverLeftoverSessions, awaitStartupRecovery } from './startup-recovery';
import { loadExampleStack } from './example-stack';
import type {
  IdeController,
  IdeLaunch,
  IdeLaunchResult,
  IdePrepare,
  IdePrepareResult,
} from './ide-controller';
import { selectRepositoryProvisioner } from './repository-provider';
import type { SessionLifecycleApi } from './adapters/session-api-http';

const SESSION = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';
const NEXT_SESSION = '9c1d3e5f-7a2b-4c6d-8e0f-1a2b3c4d5e6f';
const d = (char: string): Digest => `sha256:${char.repeat(64)}`;
const IDE = `ghcr.io/org/tpi-ide@${d('1')}`;
const GATEWAY = `ghcr.io/org/tpi-editor-gateway@${d('2')}`;
const PROXY = `ghcr.io/org/tpi-egress-proxy@${d('3')}`;
const BACKEND = 'http://localhost:8080';
const TOKEN = 'a-very-secret-session-token';
const FIXTURE_DIR = fileURLToPath(
  new URL('../../../../mock-server/fixtures/repository/default', import.meta.url),
);

const registrySource = (reference: string): ImageSourcePort => ({
  resolve: () =>
    Promise.resolve({
      reference,
      digest: reference.slice(reference.indexOf('@') + 1) as Digest,
      origin: 'registry',
    }),
});

const active = (sessionId = SESSION): SessionState => ({
  kind: 'active',
  sessionId,
  expiresAt: '2026-10-03T12:30:00.000Z',
  renewal: 'ok',
});

const MAVEN_FIXTURE =
  'maven@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320';
const PLACEHOLDER_MAVEN = 'maven@sha256:0123' + '0'.repeat(60);

/** A session whose stack names an image that does not exist (the backend mock's placeholder digest). */
function placeholderSession() {
  const wire = JSON.parse(JSON.stringify(exchangeResponse().stackWire)) as {
    toolchains: { image: string }[];
  };
  const first = wire.toolchains[0];
  if (first !== undefined) first.image = PLACEHOLDER_MAVEN;
  return storedSession({ sessionId: SESSION, stackWire: wire });
}

/**
 * What survives the app: the clock, the setup record, the Docker daemon (its images and its volumes)
 * and the machine's event sink. A second `boot` over the same world is the app started again.
 */
function createWorld() {
  const time = createFakeTime();
  const images = createFakeImageEngine();
  const workspace = createFakeWorkspaceEngine();
  const engine = {
    ...workspace,
    hasImage: images.hasImage,
    pullByDigest: images.pullByDigest,
    inspectImage: images.inspectImage,
    dataRoot: images.dataRoot,
    version: () =>
      Promise.resolve({ engineVersion: '29.8.0', apiVersion: '1.51', os: 'linux', arch: 'amd64' }),
  } as unknown as ContainerEnginePort;
  return {
    time,
    images,
    workspace,
    engine,
    store: createMemorySetupStore(),
    sink: createRecordingAppEventSink(),
  };
}
type World = ReturnType<typeof createWorld>;

interface BootOptions {
  runtime?: 'docker' | 'vm';
  session?: SessionState;
  checks?: boolean;
  substitute?: boolean;
  substituteExample?: 'maven' | 'node';
  packaged?: boolean;
  /** `null`: the build has no repository provisioner (a packaged build). */
  provisioner?: 'fixture' | null;
  script?: readonly ScriptedFailure[];
  tokens?: SessionTokenAccessor;
  verify?: 'active' | 'ended';
  /** What the app does when the provisioner learned the session ended (default: nothing). */
  markSessionLost?: () => Promise<void>;
  repositoryTimeoutMs?: number;
  stored?: ReturnType<typeof storedSession>;
  /** The host system the app runs on (default: Windows). */
  hostOs?: HostOs;
  /** The host does not know its OS: the group fix of the setup is the generic one. */
  hostWithoutOs?: boolean;
  /** Lifecycle client: `false` (default here) disables heartbeat/status; a fake exercises them. */
  lifecycle?: SessionLifecycleApi | false;
  /** The deadline coordinator's input: every successful status read of the current session. */
  onLifecycleStatus?: (status: SessionLifecycleStatus, serverDateMs?: number) => void;
  /** Whether the deadline coordinator already locked the session (no fresh IDE after the cutoff). */
  isDeadlineLocked?: (sessionId: string) => boolean;
}

function boot(world: World, options: BootOptions = {}) {
  const session = createSessionStateStore(options.session ?? { kind: 'unpaired' });
  const launches: IdeLaunch[] = [];
  const prepares: IdePrepare[] = [];
  const events: string[] = [];
  const ide = {
    prepare: async (request: IdePrepare): Promise<IdePrepareResult> => {
      prepares.push(request);
      if (ide.prepareError !== undefined) {
        return { status: { state: 'error', message: 'x' }, error: ide.prepareError };
      }
      const volume = `tpi-ws-${request.attemptKey}`;
      const known = await world.engine.listVolumes({
        labels: { 'tpi.attempt': request.attemptKey },
      });
      if (!known.some((v) => v.name === volume)) {
        await world.engine.createVolume({
          name: volume,
          labels: workspaceVolumeLabels(request.sessionId, request.attemptKey),
        });
      }
      const workspace: PreparedWorkspace = {
        sessionId: request.sessionId,
        attemptKey: request.attemptKey,
        volume,
        ideImage: IDE,
        ideEgress: { network: 'tpi-egd-x', proxyUrl: 'http://tpi-egide-x:3128' },
      };
      return { status: { state: 'starting', step: 'workspace' }, workspace };
    },
    launch: (request: IdeLaunch): Promise<IdeLaunchResult> => {
      launches.push(request);
      request.onStep?.('workspace');
      return Promise.resolve(ide.nextResult);
    },
    shutdown: () => {
      events.push('shutdown');
      return Promise.resolve();
    },
    prepareError: undefined as Error | undefined,
    nextResult: {
      status: { state: 'running', url: 'http://127.0.0.1:1/', port: 1 },
    } as IdeLaunchResult,
  };
  const warnings: string[] = [];
  const checks = { passed: options.checks ?? true };
  const startup = { scan: Promise.resolve() as Promise<unknown> };
  const stored = {
    value: (options.stored ?? storedSession({ sessionId: SESSION })) as
      ReturnType<typeof storedSession> | undefined,
  };
  const tokenAsks: number[] = [];
  const credentials: SessionTokenAccessor = options.tokens ?? {
    token: (minValidityMs) => {
      tokenAsks.push(minValidityMs);
      return Promise.resolve(TOKEN);
    },
  };
  const provisioner =
    options.provisioner === null
      ? undefined
      : selectRepositoryProvisioner({
          packaged: false,
          demoBuild: true,
          fixtureDir: FIXTURE_DIR,
          ...(options.script === undefined ? {} : { failureScript: options.script }),
        });
  const setup = createAppSetup({
    ...(options.runtime === undefined ? {} : { runtime: options.runtime }),
    ...(options.runtime === 'vm' ? { vmGuestImageDigest: d('4') } : {}),
    session,
    paired: { load: () => Promise.resolve(stored.value) },
    checksPassed: () => checks.passed,
    startupReady: () => startup.scan,
    ide: ide as unknown as IdeController,
    store: world.store,
    engine: world.engine,
    host: {
      ...createFakeDiskHost(),
      ...(options.hostWithoutOs === true ? {} : { os: () => options.hostOs ?? 'windows' }),
    },
    imageSources: {
      ide: registrySource(IDE),
      editorGateway: registrySource(GATEWAY),
      egressProxy: registrySource(PROXY),
    },
    events: world.sink,
    provisioner,
    credentials,
    lifecycle: options.lifecycle ?? false,
    ...(options.onLifecycleStatus === undefined
      ? {}
      : { onLifecycleStatus: options.onLifecycleStatus }),
    ...(options.isDeadlineLocked === undefined
      ? {}
      : { isDeadlineLocked: options.isDeadlineLocked }),
    verifySession: () => Promise.resolve(options.verify ?? 'active'),
    ...(options.markSessionLost === undefined ? {} : { markSessionLost: options.markSessionLost }),
    apiGatewayUrl: BACKEND,
    appVersion: '1.2.3',
    os: 'Windows 10 (10.0.19045)',
    devStackSubstitute: options.substitute === true,
    ...(options.substituteExample === undefined
      ? {}
      : { devStackExample: options.substituteExample }),
    packaged: options.packaged === true,
    ...(options.repositoryTimeoutMs === undefined
      ? {}
      : { repositoryTimeoutMs: options.repositoryTimeoutMs }),
    onWarning: (message) => warnings.push(message),
    schedule: world.time.schedule,
    now: () => world.time.clock.nowMs(),
    random: () => 0.5,
  });
  const views: SetupView[] = [];
  setup.subscribe((view) => views.push(view));
  return {
    setup,
    session,
    ide,
    launches,
    prepares,
    events,
    world,
    engine: world.images,
    sink: world.sink,
    store: world.store,
    warnings,
    checks,
    startup,
    stored,
    views,
    time: world.time,
    tokenAsks,
  };
}
type Boot = ReturnType<typeof boot>;

/**
 * Lets the fakes work, including the one real thing in the fixture provisioner (reading the fixture
 * directory from disk takes a macrotask): a short real wait and the pending promises.
 */
async function turn(): Promise<void> {
  await new Promise<void>((resolve) => {
    setTimeout(resolve, 2);
  });
  await flushPromises();
}

/** Real turns until `condition` holds (or a real-time budget runs out): robust under a loaded machine. */
async function until(condition: () => boolean, budgetMs = 8_000): Promise<void> {
  const end = performance.now() + budgetMs;
  while (!condition() && performance.now() < end) await turn();
  if (!condition()) throw new Error(`Wait condition did not become true within ${budgetMs} ms.`);
}

const streaming = (world: World): boolean =>
  world.workspace.execLog.some((a) => a.some((x) => x.includes('tar -x')));

/** Moves the fake clock until the run has nothing left to wait for (the backoff of in-step retries). */
async function drive(h: Boot): Promise<void> {
  // The clock moves only when the run is waiting for it (a backoff, a Retry-After): while the fakes
  // still work, nothing changes, so a provisioning call never meets its own deadline by accident.
  const progress = (): string =>
    [h.views.length, h.world.workspace.execLog.length, h.launches.length, h.prepares.length].join(
      '/',
    );
  let last = progress();
  let idle = 0;
  for (let i = 0; i < 4_000 && h.setup.view().state === 'running'; i += 1) {
    await turn();
    const now = progress();
    idle = now === last ? idle + 1 : 0;
    last = now;
    if (idle >= 3) {
      h.time.advance(5_000);
      idle = 0;
    }
  }
  await h.setup.whenSettled();
}

const stepStatuses = (h: Boot): Record<string, string> =>
  Object.fromEntries(h.setup.view().steps.map((s) => [s.id, s.status]));

const volumeOf = (key: string): string => `tpi-ws-${key}`;

describe('the app setup (W8-b, W8-c)', () => {
  it.each(['vm', 'docker'] as const)(
    'selects the image provisioner for the %s runtime',
    async (runtime) => {
      const provisioner = vi.spyOn(core, 'createImageProvisioner');
      const world = createWorld();
      const hasImage = vi.spyOn(world.engine, 'hasImage');
      const pull = vi.spyOn(world.engine, 'pullByDigest');
      const inspectImage = vi.spyOn(world.engine, 'inspectImage');
      const dataRoot = vi.spyOn(world.engine, 'dataRoot');
      try {
        const h = boot(world, { runtime });
        expect(provisioner).toHaveBeenCalledTimes(runtime === 'vm' ? 0 : 1);
        h.session.set(active());
        await h.setup.whenSettled();
        expect(stepStatuses(h).images).toBe('done');
        if (runtime === 'vm') {
          expect(hasImage).not.toHaveBeenCalled();
          expect(pull).not.toHaveBeenCalled();
          expect(inspectImage).not.toHaveBeenCalled();
          expect(dataRoot).not.toHaveBeenCalled();
        } else {
          expect(hasImage).toHaveBeenCalled();
          expect(pull).toHaveBeenCalled();
        }
      } finally {
        provisioner.mockRestore();
      }
    },
  );

  it('starts by itself when the session becomes active and launches the IDE of the paired session', async () => {
    const h = boot(createWorld());
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view().state).toBe('ready');
    expect(h.launches).toHaveLength(1);
    // The labels follow the PAIRED session, never a locally generated id.
    expect(h.launches[0]?.sessionId).toBe(SESSION);
  });

  it('hands the IDE the stack the exchange delivered, parsed from the wire form', async () => {
    const h = boot(createWorld());
    h.session.set(active());
    await h.setup.whenSettled();
    const stack = h.launches[0]?.stack;
    expect(stack?.toolchains[0]?.alias).toBe('maven');
    expect(stack?.toolchains[0]?.limits.memoryMb).toBe(1536);
    expect(stack?.network.egress).toBe('ALLOWLIST');
  });

  it('records the attempt-keyed workspace volume the provider uses (session-keyed while the exchange has no attempt id)', async () => {
    const h = boot(createWorld());
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.store.current()).toMatchObject({
      sessionId: SESSION,
      attemptKey: `s-${SESSION}`,
      workspaceVolume: `tpi-ws-s-${SESSION}`,
    });
    expect(h.store.current()?.stackHash).toMatch(/^[0-9a-f]{64}$/);
  });

  it('does not start without passed checks, and starts when they pass later', async () => {
    const h = boot(createWorld(), { checks: false });
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.launches).toHaveLength(0);
    expect(h.setup.canStart()).toBe('checks-not-passed');

    h.checks.passed = true;
    h.setup.checksChanged();
    await h.setup.whenSettled();
    expect(h.setup.view().state).toBe('ready');
  });

  it('never starts without an active session, however it is asked', async () => {
    const h = boot(createWorld());
    await h.setup.start();
    await h.setup.retry();
    expect(h.launches).toHaveLength(0);
    expect(h.setup.view().state).toBe('idle');
  });

  it('waits for the startup scan before it launches anything', async () => {
    const h = boot(createWorld());
    let finish!: () => void;
    h.startup.scan = new Promise<void>((resolve) => {
      finish = resolve;
    });
    h.session.set(active());
    await flushPromises();
    expect(h.prepares).toHaveLength(0);
    expect(h.launches).toHaveLength(0);
    expect(h.engine.pulls).toEqual([]);
    finish();
    await h.setup.whenSettled();
    expect(h.launches).toHaveLength(1);
  });

  it('fails with the configuration class when the delivered stack is invalid, and launches nothing', async () => {
    const h = boot(createWorld());
    h.stored.value = storedSession({
      sessionId: SESSION,
      stackWire: { schema_version: 1, toolchains: [{ alias: 'maven', image: 'maven:3.9' }] },
    });
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'validate', class: 'CHALLENGE_CONFIG', retryable: false },
    });
    expect(h.launches).toHaveLength(0);
  });

  it('classifies an IDE start that fails and removes the session containers', async () => {
    const h = boot(createWorld());
    h.ide.nextResult = {
      status: { state: 'error', message: 'x' },
      error: new PortError('unavailable', 'no daemon'),
    };
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'editor', class: 'START_DOCKER' },
      canRetry: true,
    });
    expect(h.events).toEqual(['shutdown']);

    // Retry runs the sequence again and the second launch works.
    h.ide.nextResult = { status: { state: 'running', url: 'http://127.0.0.1:1/', port: 1 } };
    await h.setup.retry();
    await h.setup.whenSettled();
    expect(h.setup.view().state).toBe('ready');
    expect(h.launches).toHaveLength(2);
  });

  it('removes the session containers and goes idle when the session ends', async () => {
    const h = boot(createWorld());
    h.session.set(active());
    await h.setup.whenSettled();
    h.session.set({ kind: 'unpaired' });
    await h.setup.whenSettled();
    expect(h.setup.view().state).toBe('idle');
    expect(h.events).toEqual(['shutdown']);
  });

  it('cancels a setup that is still starting the IDE when the session is lost', async () => {
    const h = boot(createWorld());
    let release!: (result: IdeLaunchResult) => void;
    h.ide.launch = (request) => {
      h.launches.push(request);
      return new Promise<IdeLaunchResult>((resolve) => {
        release = resolve;
      });
    };
    h.session.set(active());
    // The images, the workspace and the repository run first: wait until the editor launch is reached.
    await until(() => h.launches.length > 0);
    expect(h.launches).toHaveLength(1);
    expect(h.setup.view().state).toBe('running');
    h.session.set({ kind: 'lost', reason: 'revoked', sessionId: SESSION });
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({ state: 'cancelled', cancelCause: 'session-ended' });
    expect(h.events).toEqual(['shutdown']);
    release({ status: { state: 'running', url: 'http://127.0.0.1:1/', port: 1 } });
    await flushPromises();
    expect(h.setup.view().state).toBe('cancelled');
  });

  it('runs the example stack behind the development flag only when a delivered image does not exist, and says so', async () => {
    const h = boot(createWorld(), { substitute: true });
    h.stored.value = placeholderSession();
    h.engine.script(PLACEHOLDER_MAVEN, new PortError('not-found', 'manifest unknown'));
    h.session.set(active());
    await h.setup.whenSettled();
    const run: Stack | undefined = h.launches[0]?.stack;
    expect(run).toEqual(loadExampleStack());
    expect(h.setup.view().notice).toMatch(/stack de ejemplo/i);
    // The hash still covers what was delivered, and the report says what actually ran.
    expect(h.store.current()?.stackHash).toMatch(/^[0-9a-f]{64}$/);
    expect(h.sink.ofType('ENV_REPORTED')[0]?.payload.toolchainImageDigests).toEqual([
      loadExampleStack().toolchains[0]?.image.split('@')[1],
    ]);
  });

  it('keeps the delivered stack behind the development flag when every image of it exists', async () => {
    const h = boot(createWorld(), { substitute: true });
    h.stored.value = placeholderSession();
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.launches[0]?.stack.toolchains[0]?.image).toBe(PLACEHOLDER_MAVEN);
    expect(h.setup.view().notice ?? '').not.toMatch(/stack de ejemplo/i);
  });

  it('fails with the configuration class when an image does not exist and there is no development flag', async () => {
    const h = boot(createWorld());
    h.stored.value = placeholderSession();
    h.engine.script(PLACEHOLDER_MAVEN, new PortError('not-found', 'manifest unknown'));
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'images', class: 'CHALLENGE_CONFIG', retryable: false },
    });
    expect(h.launches).toHaveLength(0);
  });

  it('fails a digest mismatch as a configuration error, never retried, even behind the development flag', async () => {
    const h = boot(createWorld(), { substitute: true });
    h.engine.script(MAVEN_FIXTURE, new PortError('integrity', 'does not match'));
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'images', class: 'CHALLENGE_CONFIG', retryable: false },
    });
    expect(h.engine.pulls.filter((p) => p === MAVEN_FIXTURE)).toHaveLength(1);
    expect(h.launches).toHaveLength(0);
  });

  it('recovers from a registry that was unreachable: it retries inside the step and goes on without a click', async () => {
    const h = boot(createWorld());
    h.engine.script(MAVEN_FIXTURE, new PortError('network', 'no such host'), 'ok');
    h.session.set(active());
    await flushPromises();
    await flushPromises();
    expect(h.setup.view().retrying).toMatchObject({ step: 'images', attempt: 2, of: 3 });
    h.time.advance(60_000);
    await h.setup.whenSettled();
    expect(h.setup.view().state).toBe('ready');
    // The images that were pulled before the failure are not pulled again.
    expect(h.engine.pulls.filter((p) => p === IDE)).toHaveLength(1);
  });

  it('hands ENV_REPORTED with the digests of what runs and a stackHash that is the SHA-256 of the JCS of the delivered stack', async () => {
    const h = boot(createWorld());
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.sink.ofType('ENV_REPORTED')).toEqual([
      {
        type: 'ENV_REPORTED',
        typeVersion: 1,
        source: 'APP',
        payload: {
          appVersion: '1.2.3',
          os: 'Windows 10 (10.0.19045)',
          dockerVersion: '29.8.0',
          ideImageDigest: d('1'),
          toolchainImageDigests: [MAVEN_FIXTURE.split('@')[1]],
          // Independently computed: the RFC 8785 text of the fixture stack, hashed with sha256sum.
          stackHash: 'cedea2d1ad785e4527cd6fb92b875249ab4d1a3532ae469cadf1d3488045c11d',
        },
        annotations: { ideImageOrigin: 'registry' },
      },
    ]);
    expect(h.store.current()?.stackHash).toBe(
      'cedea2d1ad785e4527cd6fb92b875249ab4d1a3532ae469cadf1d3488045c11d',
    );
  });

  it('does not hand the same report twice when the setup runs again for the same session', async () => {
    const h = boot(createWorld());
    h.session.set(active());
    await h.setup.whenSettled();
    await h.setup.release();
    await h.setup.retry();
    await h.setup.whenSettled();
    expect(h.setup.view().state).toBe('ready');
    expect(h.sink.ofType('ENV_REPORTED')).toHaveLength(1);
    // The IDE did restart in the same run of the app: that is a marker of its own.
    expect(h.sink.ofType('IDE_RESTARTED')[0]?.payload.reason).toBe('USER_RESTART');
  });

  it('is READY even while the transport is not ready: the report waits in the queue', async () => {
    const h = boot(createWorld());
    h.sink.receipt = 'queued';
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view().state).toBe('ready');
    expect(h.sink.ofType('ENV_REPORTED')).toHaveLength(1);
    // Queued is not handed: the record does not claim it, so a restart would report again.
    expect(h.store.current()?.reportedHash).toBeUndefined();
  });

  it('is READY and reports nothing when the sink is broken', async () => {
    const h = boot(createWorld());
    h.sink.failing = true;
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view().state).toBe('ready');
    expect(h.setup.view().steps.find((s) => s.id === 'report')?.status).toBe('skipped');
  });

  it('asks to start Docker and reports ENV_DEGRADED when the daemon stops while pulling', async () => {
    const h = boot(createWorld());
    h.engine.breakWith(new PortError('unavailable', 'Cannot connect to the Docker daemon'));
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'images', class: 'START_DOCKER' },
    });
    expect(h.sink.ofType('ENV_DEGRADED').map((e) => e.payload.component)).toEqual(['DOCKER']);
    expect(h.launches).toHaveLength(0);
  });

  it('runs the Node example stack when the flag asks for it, and reports the Node digest', async () => {
    const h = boot(createWorld(), { substitute: true, substituteExample: 'node' });
    h.stored.value = placeholderSession();
    h.engine.script(PLACEHOLDER_MAVEN, new PortError('not-found', 'manifest unknown'));
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.launches[0]?.stack).toEqual(loadExampleStack('node'));
    expect(h.launches[0]?.stack.toolchains.map((t) => t.alias)).toEqual(['node']);
    expect(h.setup.view().notice).toMatch(/stack de ejemplo/i);
    expect(h.sink.ofType('ENV_REPORTED')[0]?.payload.toolchainImageDigests).toEqual([
      loadExampleStack('node').toolchains[0]?.image.split('@')[1],
    ]);
  });

  it('never lets a packaged build substitute the stack, even when the flag reaches it', async () => {
    const h = boot(createWorld(), { substitute: true, packaged: true, provisioner: null });
    h.stored.value = {
      ...placeholderSession(),
      repo: { url: 'https://localhost:8080/git/repo.git', branch: 'main' },
    };
    h.engine.script(PLACEHOLDER_MAVEN, new PortError('not-found', 'manifest unknown'));
    h.session.set(active());
    await h.setup.whenSettled();
    // The repository address is refused first in a packaged build (plain http is development only):
    // either way the delivered stack never runs substituted.
    expect(h.setup.view().state).toBe('failed');
    expect(h.launches).toHaveLength(0);
    expect(h.engine.pulls).not.toContain(loadExampleStack().toolchains[0]?.image);
  });

  it('never leaks the paired session to the view beyond what the steps need', async () => {
    const h = boot(createWorld());
    h.session.set(active());
    await h.setup.whenSettled();
    const text = JSON.stringify(h.views);
    expect(text).not.toContain('token');
    expect(text).not.toContain(SESSION);
    expect(text).not.toContain('http');
  });
});

describe('the attempt workspace and the repository through the port (W8-d)', () => {
  it('prepares the workspace of the attempt, provisions the fixture repository into it and then starts the IDE', async () => {
    const world = createWorld();
    const h = boot(world);
    h.session.set(active());
    await h.setup.whenSettled();

    expect(h.setup.view().state).toBe('ready');
    expect(stepStatuses(h)).toEqual({
      validate: 'done',
      images: 'done',
      workspace: 'done',
      repository: 'done',
      editor: 'done',
      report: 'done',
    });
    expect(h.prepares[0]).toMatchObject({ sessionId: SESSION, attemptKey: `s-${SESSION}` });
    // The IDE starts over the volume that was prepared and seeded, labelled with the same attempt.
    expect(h.launches[0]).toMatchObject({ sessionId: SESSION, attemptKey: `s-${SESSION}` });
    const files = world.workspace.files(volumeOf(`s-${SESSION}`));
    expect(files.get('/workspace/pom.xml')).toContain('<project');
    expect(files.has('/workspace/.git/tpi-fixture.json')).toBe(true);
    expect(h.store.current()?.provisionedAt).toBeDefined();
    // The notice names the stand-in; the student is never told the repository is the real one.
    expect(h.setup.view().notice).toMatch(/de prueba/);
    // The one-shot container is gone: nothing of the provisioner is left behind.
    expect(world.workspace.containerNames()).toEqual([]);
  });

  it('asks for a token valid for 10 minutes and never lets it near a command, a container or a view', async () => {
    const world = createWorld();
    const h = boot(world);
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.tokenAsks[0]).toBe(600_000);
    const everything = JSON.stringify([
      world.workspace.execLog,
      h.views,
      h.warnings,
      h.store.saves,
    ]);
    expect(everything).not.toContain(TOKEN);
  });

  it('seeds an empty workspace on the first setup and leaves the work alone on the next one (restart)', async () => {
    const world = createWorld();
    const first = boot(world);
    first.session.set(active());
    await first.setup.whenSettled();
    const volume = volumeOf(`s-${SESSION}`);

    // The student works: an edit, a new file, a file that is not the fixture's.
    world.workspace.plant(
      volume,
      '/workspace/src/main/java/com/example/Calculator.java',
      'MY WORK',
    );
    world.workspace.plant(volume, '/workspace/notes.txt', 'my notes');
    const before = new Map(world.workspace.files(volume));

    // The app is closed (containers go, volumes stay) and opened again an hour later.
    await first.setup.release();
    world.time.advance(3_600_000);
    const second = boot(world);
    second.session.set(active());
    await second.setup.whenSettled();

    expect(second.setup.view().state).toBe('ready');
    expect(world.workspace.files(volume)).toEqual(before);
    // No second seed: the fixture was not even streamed (one extract in all the runs).
    expect(
      world.workspace.execLog.filter((argv) => argv.some((arg) => arg.includes('tar -x'))),
    ).toHaveLength(1);
    // The IDE is a fresh container over the same volume, and that is reported as a restart.
    expect(second.launches[0]?.attemptKey).toBe(`s-${SESSION}`);
    expect(second.sink.ofType('IDE_RESTARTED').map((e) => e.payload.reason)).toEqual([
      'APP_RESTART',
    ]);
    expect(world.store.current()?.provisionedAt).toBe(first.store.current()?.provisionedAt);
  });

  it('tells the student when the volume was deleted behind the app and the repository had to be prepared again', async () => {
    const world = createWorld();
    const first = boot(world);
    first.session.set(active());
    await first.setup.whenSettled();
    await first.setup.release();
    await world.engine.removeVolume(volumeOf(`s-${SESSION}`));

    const second = boot(world);
    second.session.set(active());
    await second.setup.whenSettled();
    expect(second.setup.view().state).toBe('ready');
    expect(second.setup.view().notice).toMatch(/espacio de trabajo estaba vacío/i);
    expect(world.workspace.files(volumeOf(`s-${SESSION}`)).has('/workspace/pom.xml')).toBe(true);
  });

  it('reuses the workspace of the same attempt for a new session and does not touch the work', async () => {
    const world = createWorld();
    const first = boot(world, { stored: storedSession({ sessionId: SESSION, attemptId: '1001' }) });
    first.session.set(active());
    await first.setup.whenSettled();
    const volume = volumeOf('a-1001');
    world.workspace.plant(volume, '/workspace/notes.txt', 'my notes');
    const before = new Map(world.workspace.files(volume));
    await first.setup.release();

    // Re-pairing: a NEW session of the same attempt (the exchange carries the attempt id).
    const second = boot(world, {
      stored: storedSession({ sessionId: NEXT_SESSION, attemptId: '1001' }),
    });
    second.session.set(active(NEXT_SESSION));
    await second.setup.whenSettled();
    expect(second.setup.view().state).toBe('ready');
    expect(second.setup.view().notice ?? '').not.toMatch(/previous workspace/i);
    expect(world.workspace.files(volume)).toEqual(before);
    expect(second.launches[0]).toMatchObject({ sessionId: NEXT_SESSION, attemptKey: 'a-1001' });
    // The volume still carries the session that created it: the attempt is what matches.
    const labels = (await world.engine.listVolumes({ labels: { 'tpi.attempt': 'a-1001' } })).map(
      (v) => v.labels['tpi.session'],
    );
    expect(labels).toEqual([SESSION]);
  });

  it('opens a NEW workspace for a new session while the exchange has no attempt id, keeps the old one and says so', async () => {
    const world = createWorld();
    const first = boot(world);
    first.session.set(active());
    await first.setup.whenSettled();
    const oldVolume = volumeOf(`s-${SESSION}`);
    world.workspace.plant(oldVolume, '/workspace/notes.txt', 'my notes');
    const before = new Map(world.workspace.files(oldVolume));
    await first.setup.release();

    const second = boot(world, { stored: storedSession({ sessionId: NEXT_SESSION }) });
    second.session.set(active(NEXT_SESSION));
    await second.setup.whenSettled();
    expect(second.setup.view().state).toBe('ready');
    expect(second.setup.view().notice).toMatch(/espacio de trabajo anterior/i);
    expect(world.workspace.files(oldVolume)).toEqual(before);
    expect(world.workspace.files(volumeOf(`s-${NEXT_SESSION}`)).has('/workspace/pom.xml')).toBe(
      true,
    );
  });

  it('refuses a different repository branch than the one in the workspace, with a clear message, and deletes nothing', async () => {
    const world = createWorld();
    const first = boot(world);
    first.session.set(active());
    await first.setup.whenSettled();
    const volume = volumeOf(`s-${SESSION}`);
    world.workspace.plant(volume, '/workspace/notes.txt', 'my notes');
    const before = new Map(world.workspace.files(volume));
    await first.setup.release();

    const base = storedSession({ sessionId: SESSION });
    const second = boot(world, {
      stored: { ...base, repo: { ...base.repo, branch: 'another-branch' } },
    });
    second.session.set(active());
    await second.setup.whenSettled();

    expect(second.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'repository', class: 'WORKSPACE_CONFLICT', retryable: false },
    });
    expect(second.setup.view().failure?.message).toMatch(/no se borró nada/i);
    expect(world.workspace.files(volume)).toEqual(before);
    expect(second.launches).toHaveLength(0);
    // The failed run removed its containers, and only those.
    expect(second.events).toEqual(['shutdown']);
    expect(world.workspace.containerNames()).toEqual([]);
  });

  it('refuses unknown content in the workspace instead of seeding over it', async () => {
    const world = createWorld();
    const h = boot(world);
    // The volume exists (a student put something in it) before the setup ever provisioned it.
    await world.engine.createVolume({
      name: volumeOf(`s-${SESSION}`),
      labels: workspaceVolumeLabels(SESSION, `s-${SESSION}`),
    });
    world.workspace.plant(volumeOf(`s-${SESSION}`), '/workspace/homework.txt', 'unrelated');
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'repository', class: 'WORKSPACE_CONFLICT' },
    });
    expect([...world.workspace.files(volumeOf(`s-${SESSION}`)).keys()]).toEqual([
      '/workspace/homework.txt',
    ]);
  });

  it('converges after a provisioning that was cut in the middle (a crash between two steps)', async () => {
    const world = createWorld();
    const first = boot(world);
    // The app dies while the fixture is committed: the archive is extracted but never moved in place.
    world.workspace.intercept((argv) =>
      argv.some((arg) => arg.includes('$GIT init'))
        ? { exitCode: 137, stderr: 'killed' }
        : undefined,
    );
    first.session.set(active());
    await first.setup.whenSettled();
    expect(first.setup.view().state).toBe('failed');
    world.workspace.intercept(undefined);
    await first.setup.release();

    const second = boot(world);
    second.session.set(active());
    await second.setup.whenSettled();
    expect(second.setup.view().state).toBe('ready');
    const files = world.workspace.files(volumeOf(`s-${SESSION}`));
    expect(files.has('/workspace/pom.xml')).toBe(true);
    expect(files.has('/workspace/.git/tpi-fixture.json')).toBe(true);
    // No staging directory is left in the student's workspace.
    expect([...files.keys()].some((path) => path.includes('.tpi-fixture-'))).toBe(false);
  });
});

describe('the repository failures through the sequence (design section 8)', () => {
  it('retries a network failure inside the step and goes on without a click', async () => {
    const h = boot(createWorld(), { script: [{ reason: 'network' }] });
    h.session.set(active());
    await until(() => h.setup.view().retrying !== undefined);
    expect(h.setup.view().retrying).toMatchObject({ step: 'repository', attempt: 2, of: 3 });
    await drive(h);
    expect(h.setup.view().state).toBe('ready');
    expect(h.launches).toHaveLength(1);
    // The workspace was prepared once: only the repository call was retried.
    expect(h.prepares).toHaveLength(1);
  });

  it('shows "repository not ready, retrying" and then succeeds when the repository appears', async () => {
    const h = boot(createWorld(), {
      script: [{ reason: 'repo-not-ready' }, { reason: 'repo-not-ready' }],
    });
    h.session.set(active());
    await drive(h);
    const seen = new Set<string>();
    for (const view of h.views) {
      if (view.retrying !== undefined) {
        seen.add(`${view.retrying.step}:${String(view.retrying.attempt)}`);
      }
    }
    expect([...seen]).toEqual(['repository:2', 'repository:3']);
    expect(h.setup.view().state).toBe('ready');
  });

  it('waits what the backend asked for before it retries a throttled provisioning', async () => {
    const h = boot(createWorld(), { script: [{ reason: 'unavailable', retryAfterSec: 30 }] });
    h.session.set(active());
    await until(() => h.setup.view().retrying !== undefined);
    expect(h.setup.view().retrying).toMatchObject({ step: 'repository' });
    h.time.advance(29_000);
    await flushPromises();
    expect(h.setup.view().state).toBe('running');
    expect(h.setup.view().retrying).toBeDefined();
    h.time.advance(2_000);
    await drive(h);
    expect(h.setup.view().state).toBe('ready');
  });

  it('gives up after three attempts of a repository that never appears and asks to try again later', async () => {
    const h = boot(createWorld(), {
      script: [
        { reason: 'repo-not-ready' },
        { reason: 'repo-not-ready' },
        { reason: 'repo-not-ready' },
      ],
    });
    h.session.set(active());
    await drive(h);
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'repository', class: 'RETRY_LATER', retryable: true },
      canRetry: true,
    });
    expect(h.launches).toHaveLength(0);
    expect(h.events).toEqual(['shutdown']);
    // A manual retry runs the sequence again and now it works.
    await h.setup.retry();
    await drive(h);
    expect(h.setup.view().state).toBe('ready');
  });

  it.each([
    ['disk-full', 'FREE_DISK'],
    ['access-denied', 'ENVIRONMENT_BROKEN'],
    ['egress-blocked', 'ENVIRONMENT_BROKEN'],
    ['attempt-not-active', 'ATTEMPT_CLOSED'],
    ['workspace-conflict', 'WORKSPACE_CONFLICT'],
    ['internal', 'ENVIRONMENT_BROKEN'],
    ['daemon-unavailable', 'START_DOCKER'],
  ] as const)(
    'stops at a %s failure as %s, never retried by itself',
    async (reason, failureClass) => {
      const h = boot(createWorld(), { script: [{ reason }] });
      h.session.set(active());
      await h.setup.whenSettled();
      expect(h.setup.view()).toMatchObject({
        state: 'failed',
        failure: { step: 'repository', class: failureClass, retryable: false },
      });
      expect(h.launches).toHaveLength(0);
      expect(h.events).toEqual(['shutdown']);
      // The student reads the sentence of the class, never the reason or any engine text.
      expect(h.setup.view().failure?.message).not.toContain(reason);
    },
  );

  it.each(['linux', 'windows'] as const)(
    'explains a Docker permission lost midway with the %s group fix, without ENV_DEGRADED (DSK-031)',
    async (hostOs) => {
      const h = boot(createWorld(), { script: [{ reason: 'docker-permission' }], hostOs });
      h.session.set(active());
      await h.setup.whenSettled();
      expect(h.setup.view()).toMatchObject({
        state: 'failed',
        failure: {
          step: 'repository',
          class: 'DOCKER_PERMISSION',
          message: dockerPermissionRemediation(hostOs),
          code: 'repository/docker-permission',
          retryable: false,
        },
      });
      expect(h.sink.ofType('ENV_DEGRADED')).toEqual([]);
    },
  );

  it('reports ENV_DEGRADED when the daemon stops during the provisioning', async () => {
    const h = boot(createWorld(), { script: [{ reason: 'daemon-unavailable' }] });
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.sink.ofType('ENV_DEGRADED').map((e) => e.payload.component)).toEqual(['DOCKER']);
  });

  it('ends the setup as session-ended when the provisioner says so', async () => {
    const h = boot(createWorld(), { script: [{ reason: 'session-ended' }] });
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({ state: 'cancelled', cancelCause: 'session-ended' });
    expect(h.launches).toHaveLength(0);
    expect(h.events).toEqual(['shutdown']);
  });

  it('marks the session lost, hides Retry and leaves the web as the way back when the provisioner says it ended (M3, DSK-018)', async () => {
    const holder: { h?: Boot } = {};
    const h = boot(createWorld(), {
      script: [{ reason: 'session-ended' }],
      markSessionLost: () => {
        holder.h?.session.set({ kind: 'lost', reason: 'token-invalid', sessionId: SESSION });
        return Promise.resolve();
      },
    });
    holder.h = h;
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.session.get()).toMatchObject({ kind: 'lost', reason: 'token-invalid' });
    expect(h.setup.view().canRetry).toBe(false);
    expect(h.launches).toHaveLength(0);
    expect(h.events).toEqual(['shutdown']);
  });

  it('ends the setup as session-ended when the token accessor says the session is gone', async () => {
    const h = boot(createWorld(), {
      tokens: { token: () => Promise.reject(new SessionEndedError()) },
    });
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({ state: 'cancelled', cancelCause: 'session-ended' });
    // The provisioner was never reached: no container ran in the workspace.
    expect(h.world.workspace.execLog).toEqual([]);
  });

  it('verifies the session after a rejected token: a lost one ends the setup, a standing one retries once', async () => {
    const lost = boot(createWorld(), { script: [{ reason: 'auth-rejected' }], verify: 'ended' });
    lost.session.set(active());
    await lost.setup.whenSettled();
    expect(lost.setup.view()).toMatchObject({ state: 'cancelled', cancelCause: 'session-ended' });

    const standing = boot(createWorld(), {
      script: [{ reason: 'auth-rejected' }],
      verify: 'active',
    });
    standing.session.set(active());
    await drive(standing);
    expect(standing.setup.view().state).toBe('ready');

    const twice = boot(createWorld(), {
      script: [{ reason: 'auth-rejected' }, { reason: 'auth-rejected' }],
      verify: 'active',
    });
    twice.session.set(active());
    await drive(twice);
    expect(twice.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'repository', class: 'RETRY_LATER' },
    });
  });

  it('fails clearly, and does nothing, in a build that has no repository provisioner (never a silent skip)', async () => {
    const world = createWorld();
    const h = boot(world, { packaged: true, provisioner: null });
    h.stored.value = storedSession({
      sessionId: SESSION,
      repo: { url: `${BACKEND.replace('http', 'https')}/git/repo.git`, branch: 'main' },
    });
    h.session.set(active());
    await h.setup.whenSettled();
    // In a packaged build the backend must be https: this repository belongs to another origin.
    expect(h.setup.view().state).toBe('failed');
    expect(h.launches).toHaveLength(0);
    expect(world.workspace.execLog).toEqual([]);
  });

  it('fails the repository step with the typed provider-missing failure when a packaged build has none', async () => {
    const world = createWorld();
    const h = boot(world, { provisioner: null });
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'repository', class: 'ENVIRONMENT_BROKEN', retryable: false },
    });
    expect(stepStatuses(h).repository).toBe('failed');
    expect(h.launches).toHaveLength(0);
    // Nothing was seeded into anybody's workspace.
    expect(world.workspace.execLog).toEqual([]);
    expect(h.store.current()?.failure).toMatchObject({
      step: 'repository',
      reason: 'repository-provider-missing',
    });
  });

  it('refuses in VALIDATING a repository that is not on the backend, before anything is downloaded', async () => {
    const h = boot(createWorld());
    h.stored.value = storedSession({
      sessionId: SESSION,
      repo: { url: 'https://github.com/org/repo.git', branch: 'main' },
    });
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'validate', class: 'CHALLENGE_CONFIG' },
    });
    expect(h.engine.pulls).toEqual([]);
    expect(h.prepares).toHaveLength(0);
  });

  it('refuses plain http to the loopback backend in a packaged build', async () => {
    const h = boot(createWorld(), { packaged: true, provisioner: null });
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'validate', class: 'CHALLENGE_CONFIG' },
    });
  });

  it('fails the workspace step as the student can act on it when the daemon stops while preparing', async () => {
    const h = boot(createWorld());
    h.ide.prepareError = new PortError('unavailable', 'Cannot connect');
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'workspace', class: 'START_DOCKER' },
    });
    expect(h.sink.ofType('ENV_DEGRADED').map((e) => e.payload.component)).toEqual(['DOCKER']);
    expect(h.launches).toHaveLength(0);
  });

  it('asks to wait when another session still holds the workspace and could not be stopped', async () => {
    const h = boot(createWorld());
    h.ide.prepareError = new PortError('conflict', 'in use');
    h.session.set(active());
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'workspace', class: 'RETRY_LATER' },
    });
  });

  it('aborts a provisioning that does not end within its deadline and retries it', async () => {
    const world = createWorld();
    const h = boot(world, { repositoryTimeoutMs: 60_000 });
    // The streaming of the fixture hangs until it is stopped.
    world.workspace.intercept((argv) =>
      argv.some((arg) => arg.includes('tar -x')) ? 'hang' : undefined,
    );
    h.session.set(active());
    await until(() => streaming(world));
    await turn();
    h.time.advance(60_000);
    await until(() => h.setup.view().retrying !== undefined);
    // The deadline is a timeout (retried inside the step), not a cancel of the student.
    expect(h.setup.view().retrying).toMatchObject({ step: 'repository', attempt: 2 });
    world.workspace.intercept(undefined);
    await drive(h);
    expect(h.setup.view().state).toBe('ready');
  });
});

describe('cancel and session loss while the repository is provisioned', () => {
  async function untilStreaming(world: World): Promise<void> {
    await until(() => streaming(world));
  }

  it('cancels a provisioning in flight, removes its container and keeps the volume', async () => {
    const world = createWorld();
    const h = boot(world);
    world.workspace.intercept((argv) =>
      argv.some((arg) => arg.includes('tar -x')) ? 'hang' : undefined,
    );
    h.session.set(active());
    await untilStreaming(world);
    expect(h.setup.view().steps.find((s) => s.id === 'repository')?.status).toBe('active');
    const view = await h.setup.cancel('user');
    expect(view).toMatchObject({ state: 'cancelled', cancelCause: 'user' });
    expect(world.workspace.containerNames()).toEqual([]);
    const volumes = await world.engine.listVolumes({ labels: { 'tpi.attempt': `s-${SESSION}` } });
    expect(volumes).toHaveLength(1);
    expect(h.launches).toHaveLength(0);
    expect(h.events).toEqual(['shutdown']);

    // Retry after a cancel: the workspace holds a half seeded staging directory that converges.
    world.workspace.intercept(undefined);
    await h.setup.retry();
    await h.setup.whenSettled();
    expect(h.setup.view().state).toBe('ready');
    expect(world.workspace.files(volumeOf(`s-${SESSION}`)).has('/workspace/pom.xml')).toBe(true);
  });

  it('cancels with session-ended when the session is lost while the repository is provisioned', async () => {
    const world = createWorld();
    const h = boot(world);
    world.workspace.intercept((argv) =>
      argv.some((arg) => arg.includes('tar -x')) ? 'hang' : undefined,
    );
    h.session.set(active());
    await untilStreaming(world);
    h.session.set({ kind: 'lost', reason: 'revoked', sessionId: SESSION });
    await h.setup.whenSettled();
    expect(h.setup.view()).toMatchObject({ state: 'cancelled', cancelCause: 'session-ended' });
    expect(world.workspace.containerNames()).toEqual([]);
    expect(h.launches).toHaveLength(0);
  });
});

it('fails loudly when the async wait budget expires', async () => {
  await expect(until(() => false, 0)).rejects.toThrow(/condition.*0 ms/i);
});

it('cleans cold-start leftovers by the own session label before checking images after a failed scan', async () => {
  const world = createWorld();
  const listed: unknown[] = [];
  const list = world.engine.listContainers.bind(world.engine);
  world.engine.listContainers = (filter) => {
    listed.push(filter);
    return list(filter);
  };
  const hasImage = world.engine.hasImage.bind(world.engine);
  world.engine.hasImage = (image) => {
    expect(listed).toContainEqual({ labels: { 'tpi.session': SESSION } });
    return hasImage(image);
  };
  const h = boot(world);
  h.startup.scan = awaitStartupRecovery(
    recoverLeftoverSessions({
      scanLeftovers: () => Promise.reject(new Error('startup scan failed')),
      cleanup: () =>
        Promise.reject(new Error('global scan must not clean a session after failing')),
    }),
  );
  h.session.set(active());
  await h.setup.whenSettled();
  expect(h.setup.view().state).toBe('ready');
  expect(listed).toContainEqual({ labels: { 'tpi.session': SESSION } });
});

describe('the leftovers of the session and the host of the app', () => {
  it('warns the student when the leftovers of the session could not be removed', async () => {
    const world = createWorld();
    world.engine.listContainers = () =>
      Promise.resolve([
        {
          id: 'c1',
          name: 'tpi-ide-s1',
          image: 'registry.example/tpi-ide',
          state: 'running' as const,
          labels: { 'tpi.session': SESSION },
        },
      ]);
    world.engine.removeContainer = () => Promise.reject(new Error('the container is busy'));
    const h = boot(world, { script: [{ reason: 'docker-permission' }] });

    h.session.set(active());
    await h.setup.whenSettled();

    expect(h.warnings).toContain('Some session leftovers could not be removed.');
  });

  it('explains a Docker permission loss with the generic message when the host OS is unknown', async () => {
    const h = boot(createWorld(), {
      script: [{ reason: 'docker-permission' }],
      hostWithoutOs: true,
    });

    h.session.set(active());
    await h.setup.whenSettled();

    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: {
        step: 'repository',
        class: 'DOCKER_PERMISSION',
        message: dockerPermissionRemediation(undefined),
      },
    });
  });
});

// ---------------------------------------------------------------------------------------------
// Activation contract (revision 1): heartbeat before clone and the READY/desktop wait
// ---------------------------------------------------------------------------------------------

function lifecycleStatus(overrides: Partial<SessionLifecycleStatus> = {}): SessionLifecycleStatus {
  return {
    sessionId: SESSION,
    attemptId: 'att-1',
    sessionState: 'ACTIVE',
    connection: 'ONLINE',
    workspaceStatus: 'READY',
    activationSupported: true,
    activationRequired: true,
    activationState: 'PENDING',
    ...overrides,
  };
}

type ReadyAnswer = 'ok' | 'network' | 'route-not-found';

/** `Date` header the fake status answers carry, so the coordinator's clock correction is observable. */
const SERVER_DATE_MS = Date.UTC(2026, 9, 3, 11, 59, 30);

function fakeLifecycle(
  sequence: readonly (SessionLifecycleStatus | 'network')[],
  readyAnswers: readonly ReadyAnswer[] = ['ok'],
) {
  let heartbeatCalls = 0;
  let statusCalls = 0;
  let heartbeatsAtActivation = -1;
  let readyCalls = 0;
  let statusCallsAtFirstReady = -1;
  const api: SessionLifecycleApi = {
    heartbeat: () => {
      heartbeatCalls += 1;
      return Promise.resolve({ ok: true, value: null });
    },
    ready: () => {
      const answer = readyAnswers[Math.min(readyCalls, readyAnswers.length - 1)];
      if (readyCalls === 0) statusCallsAtFirstReady = statusCalls;
      readyCalls += 1;
      if (answer === 'network') {
        return Promise.resolve({ ok: false, error: { kind: 'network' as const, timedOut: true } });
      }
      if (answer === 'route-not-found') {
        return Promise.resolve({
          ok: false,
          error: { kind: 'problem' as const, status: 404, slug: 'route-not-found' },
        });
      }
      return Promise.resolve({ ok: true as const, value: null });
    },
    status: () => {
      const next = sequence[Math.min(statusCalls, sequence.length - 1)];
      statusCalls += 1;
      if (next === 'network') {
        return Promise.resolve({
          ok: false,
          error: { kind: 'network' as const, timedOut: false },
        });
      }
      if (next !== undefined && next.activationState === 'ACTIVE' && heartbeatsAtActivation < 0) {
        heartbeatsAtActivation = heartbeatCalls;
      }
      return Promise.resolve({
        ok: true as const,
        value: next ?? lifecycleStatus(),
        serverDateMs: SERVER_DATE_MS,
      });
    },
  };
  return {
    api,
    counts: () => ({
      heartbeatCalls,
      statusCalls,
      heartbeatsAtActivation,
      readyCalls,
      statusCallsAtFirstReady,
    }),
  };
}

describe('activation before the clone (revision 1)', () => {
  const activeStored = storedSession({
    sessionId: SESSION,
    activationSupported: true,
    activationRequired: true,
    activationState: 'PENDING',
    attemptDeadline: undefined,
    // A short interval so the fake clock reaches a heartbeat before activation in this test.
    heartbeatIntervalSec: 1,
  });

  it('keeps the session heartbeating and waits for activation before cloning', async () => {
    const world = createWorld();
    const { api, counts } = fakeLifecycle([
      lifecycleStatus(),
      lifecycleStatus(),
      lifecycleStatus({
        activationState: 'ACTIVE',
        activatedAt: '2026-11-02T13:01:00Z',
        deadline: '2026-11-02T13:31:00Z',
      }),
    ]);
    const h = boot(world, { lifecycle: api, stored: activeStored });
    h.session.set(active());
    await drive(h);

    expect(h.setup.view().state).toBe('ready');
    // The heartbeat ran before the status said ACTIVE, so the app-first session is connected while
    // the repository is prepared; the clone happened only after activation.
    expect(counts().heartbeatsAtActivation).toBeGreaterThan(0);
    expect(counts().heartbeatCalls).toBeGreaterThan(0);
    expect(h.setup.view().activation).toMatchObject({
      state: 'ACTIVE',
      deadline: '2026-11-02T13:31:00Z',
    });
    expect(streaming(world)).toBe(true);
  });

  it('carries acceptsLateDelivery of an activated status into the activation view', async () => {
    const world = createWorld();
    const { api } = fakeLifecycle([
      lifecycleStatus({
        activationState: 'ACTIVE',
        activatedAt: '2026-11-02T13:01:00Z',
        deadline: '2026-11-02T13:31:00Z',
        acceptsLateDelivery: true,
      }),
    ]);
    const h = boot(world, { lifecycle: api, stored: activeStored });
    h.session.set(active());
    await drive(h);

    expect(h.setup.view().activation).toMatchObject({ state: 'ACTIVE', acceptsLateDelivery: true });
  });

  it('stops before the clone when the server recorded a technical abort', async () => {
    const world = createWorld();
    const { api } = fakeLifecycle([
      lifecycleStatus({
        activationState: 'ABORTED',
        sessionState: 'REVOKED',
        technicalAbortReason: 'PREPARATION_TIMEOUT',
        technicalAbortedAt: '2026-11-02T13:05:00Z',
        cleanupState: 'PENDING',
        cleanupReason: 'CLEANUP_RETRY_PENDING',
      }),
    ]);
    const h = boot(world, { lifecycle: api, stored: activeStored });
    h.session.set(active());
    await drive(h);

    const view = h.setup.view();
    expect(view.state).toBe('failed');
    expect(view.failure).toMatchObject({
      step: 'repository',
      class: 'ATTEMPT_CLOSED',
      code: 'repository/preparation-timeout',
    });
    expect(view.activation).toMatchObject({
      state: 'ABORTED',
      technicalAbortReason: 'PREPARATION_TIMEOUT',
      cleanupState: 'PENDING',
    });
    expect(view.failure?.retryable).toBe(false);
    expect(streaming(world)).toBe(false);
  });

  it('does not fail the replacement session with the abort of the attempt it replaced', async () => {
    const world = createWorld();
    // The first attempt failed provisioning on the server and its session was revoked; the server
    // then created a new attempt, paired a new session and its workspace became READY.
    let replacementReads = 0;
    const api: SessionLifecycleApi = {
      heartbeat: () => Promise.resolve({ ok: true, value: null }),
      ready: () => Promise.resolve({ ok: true, value: null }),
      status: (credentials) => {
        if (credentials.sessionId === SESSION) {
          return Promise.resolve({
            ok: true,
            value: lifecycleStatus({
              activationState: 'ABORTED',
              sessionState: 'REVOKED',
              technicalAbortReason: 'PROVIDER_TERMINAL_FAILURE',
              technicalAbortedAt: '2026-11-11T06:38:01Z',
            }),
          });
        }
        replacementReads += 1;
        return Promise.resolve({
          ok: true,
          value: lifecycleStatus({
            sessionId: NEXT_SESSION,
            attemptId: 'att-2',
            activationState: replacementReads > 1 ? 'ACTIVE' : 'PENDING',
          }),
        });
      },
    };
    const h = boot(world, { lifecycle: api, stored: activeStored });
    h.session.set(active());
    await drive(h);
    expect(h.setup.view().failure).toMatchObject({
      class: 'ATTEMPT_CLOSED',
      code: 'repository/provider-terminal-failure',
    });

    h.session.set({ kind: 'lost', reason: 'revoked', sessionId: SESSION });
    await flushPromises();
    h.session.set({ kind: 'pairing', phase: 'exchanging' });
    h.stored.value = { ...activeStored, sessionId: NEXT_SESSION, attemptId: 'att-2' };
    h.session.set(active(NEXT_SESSION));
    await drive(h);

    expect(h.setup.view().state).toBe('ready');
    expect(h.setup.view().failure).toBeUndefined();
    expect(replacementReads).toBeGreaterThan(1);
    expect(streaming(world)).toBe(true);
    const record = await world.store.load();
    expect(record?.failure).toBeUndefined();
  });

  it('ignores an old-session abort that resolves after the session was replaced', async () => {
    const world = createWorld();
    let releaseOld: (() => void) | undefined;
    const api: SessionLifecycleApi = {
      heartbeat: () => Promise.resolve({ ok: true, value: null }),
      ready: () => Promise.resolve({ ok: true, value: null }),
      status: (credentials) => {
        if (credentials.sessionId === SESSION) {
          return new Promise((resolve) => {
            releaseOld = () => {
              resolve({
                ok: true,
                value: lifecycleStatus({
                  activationState: 'ABORTED',
                  technicalAbortReason: 'PROVIDER_TERMINAL_FAILURE',
                }),
              });
            };
          });
        }
        return Promise.resolve({
          ok: true,
          value: lifecycleStatus({
            sessionId: NEXT_SESSION,
            attemptId: 'att-2',
            activationState: 'ACTIVE',
          }),
        });
      },
    };
    const h = boot(world, { lifecycle: api, stored: activeStored });
    h.session.set(active());
    for (let i = 0; i < 50 && releaseOld === undefined; i += 1) await turn();
    expect(releaseOld).toBeDefined();

    h.stored.value = { ...activeStored, sessionId: NEXT_SESSION, attemptId: 'att-2' };
    h.session.set(active(NEXT_SESSION));
    releaseOld?.();
    await drive(h);

    expect(h.setup.view().failure).toBeUndefined();
    expect(h.setup.view().state).toBe('ready');
  });

  it('re-reads the server status on Retry in the same session after an abort', async () => {
    const world = createWorld();
    let reads = 0;
    const api: SessionLifecycleApi = {
      heartbeat: () => Promise.resolve({ ok: true, value: null }),
      ready: () => Promise.resolve({ ok: true, value: null }),
      status: () => {
        reads += 1;
        return Promise.resolve({
          ok: true,
          value: lifecycleStatus(
            reads === 1
              ? { activationState: 'ABORTED', technicalAbortReason: 'PROVIDER_TERMINAL_FAILURE' }
              : { activationState: 'ACTIVE' },
          ),
        });
      },
    };
    const h = boot(world, { lifecycle: api, stored: activeStored });
    h.session.set(active());
    await drive(h);
    expect(h.setup.view().failure).toMatchObject({ class: 'ATTEMPT_CLOSED' });

    await h.setup.retry();
    await drive(h);

    expect(reads).toBeGreaterThan(1);
    expect(h.setup.view().failure).toBeUndefined();
    expect(h.setup.view().state).toBe('ready');
  });

  it('does not poll the lifecycle status for a legacy session', async () => {
    const world = createWorld();
    const { api, counts } = fakeLifecycle([lifecycleStatus()]);
    const h = boot(world, { lifecycle: api, stored: storedSession({ sessionId: SESSION }) });
    h.session.set(active());
    await drive(h);

    expect(h.setup.view().state).toBe('ready');
    expect(counts().statusCalls).toBe(0);
    expect(counts().readyCalls).toBe(0);
  });

  it('says it is ready before the first status read, once the server takes it', async () => {
    const world = createWorld();
    const { api, counts } = fakeLifecycle([
      lifecycleStatus(),
      lifecycleStatus(),
      lifecycleStatus({ activationState: 'ACTIVE', activatedAt: '2026-11-02T13:01:00Z' }),
    ]);
    const h = boot(world, { lifecycle: api, stored: activeStored });
    h.session.set(active());
    await drive(h);

    expect(h.setup.view().state).toBe('ready');
    // Images and workspace were prepared before the wait: the signal went before the status reads,
    // and an accepted signal is not repeated on every poll.
    expect(counts().statusCallsAtFirstReady).toBe(0);
    expect(counts().readyCalls).toBe(1);
    expect(streaming(world)).toBe(true);
  });

  it('tries the readiness signal again on the next poll after a network failure', async () => {
    const world = createWorld();
    const { api, counts } = fakeLifecycle(
      [
        lifecycleStatus(),
        lifecycleStatus(),
        lifecycleStatus({ activationState: 'ACTIVE', activatedAt: '2026-11-02T13:01:00Z' }),
      ],
      ['network', 'ok'],
    );
    const h = boot(world, { lifecycle: api, stored: activeStored });
    h.session.set(active());
    await drive(h);

    expect(h.setup.view().state).toBe('ready');
    expect(counts().readyCalls).toBe(2);
  });

  it('stops sending the readiness signal to a backend without the route and still activates', async () => {
    const world = createWorld();
    const { api, counts } = fakeLifecycle(
      [
        lifecycleStatus(),
        lifecycleStatus(),
        lifecycleStatus({ activationState: 'ACTIVE', activatedAt: '2026-11-02T13:01:00Z' }),
      ],
      ['route-not-found'],
    );
    const h = boot(world, { lifecycle: api, stored: activeStored });
    h.session.set(active());
    await drive(h);

    expect(h.setup.view().state).toBe('ready');
    expect(counts().readyCalls).toBe(1);
    expect(h.warnings).toContain(
      'The desktop readiness route is not available behind the gateway.',
    );
  });

  it('keeps waiting across a transient status failure instead of aborting', async () => {
    const world = createWorld();
    const { api, counts } = fakeLifecycle([
      'network',
      lifecycleStatus(),
      lifecycleStatus({ activationState: 'ACTIVE', activatedAt: '2026-11-02T13:01:00Z' }),
    ]);
    const h = boot(world, { lifecycle: api, stored: activeStored });
    h.session.set(active());
    await drive(h);

    expect(h.setup.view().state).toBe('ready');
    expect(counts().statusCalls).toBeGreaterThanOrEqual(2);
  });

  it('forwards the status of a capable session that needs no activation, before the IDE', async () => {
    const world = createWorld();
    const statuses: { status: SessionLifecycleStatus; serverDateMs?: number | undefined }[] = [];
    let launched = 0;
    let launchesAtStatus: number | undefined;
    const { api, counts } = fakeLifecycle([
      lifecycleStatus({
        activationRequired: false,
        activationState: 'ACTIVE',
        activatedAt: '2026-10-03T12:00:00Z',
        deadline: '2026-10-03T12:30:00Z',
      }),
    ]);
    const h = boot(world, {
      lifecycle: api,
      stored: storedSession({
        sessionId: SESSION,
        activationSupported: true,
        activationRequired: false,
        activationState: 'ACTIVE',
        attemptDeadline: '2026-10-03T12:30:00Z',
      }),
      onLifecycleStatus: (status, serverDateMs) => {
        statuses.push({ status, serverDateMs });
        launchesAtStatus ??= launched;
      },
    });
    // The IDE launch is the step this probe must precede.
    const launch = h.ide.launch;
    h.ide.launch = (request) => {
      launched += 1;
      return launch(request);
    };
    h.session.set(active());
    await drive(h);

    expect(h.setup.view().state).toBe('ready');
    expect(counts().statusCalls).toBeGreaterThanOrEqual(1);
    expect(statuses.length).toBeGreaterThanOrEqual(1);
    expect(statuses[0]?.status.activationState).toBe('ACTIVE');
    expect(statuses[0]?.status.deadline).toBe('2026-10-03T12:30:00Z');
    expect(statuses[0]?.serverDateMs).toBe(SERVER_DATE_MS);
    expect(launchesAtStatus).toBe(0);
    expect(h.launches).toHaveLength(1);
  });

  it('forwards a status after every successful heartbeat', async () => {
    const world = createWorld();
    const statuses: SessionLifecycleStatus[] = [];
    const { api, counts } = fakeLifecycle([
      lifecycleStatus(),
      lifecycleStatus(),
      lifecycleStatus({ activationState: 'ACTIVE', activatedAt: '2026-11-02T13:01:00Z' }),
    ]);
    const h = boot(world, {
      lifecycle: api,
      stored: activeStored,
      onLifecycleStatus: (status) => statuses.push(status),
    });
    h.session.set(active());
    await drive(h);

    expect(h.setup.view().state).toBe('ready');
    expect(counts().heartbeatCalls).toBeGreaterThan(0);
    // One status read per successful heartbeat, plus the probe and the activation polls.
    expect(counts().statusCalls).toBeGreaterThanOrEqual(counts().heartbeatCalls);
    expect(statuses).toHaveLength(counts().statusCalls);
  });

  it('does not start a fresh IDE when the deadline coordinator locked the session', async () => {
    const world = createWorld();
    const { api } = fakeLifecycle([
      lifecycleStatus({
        activationState: 'ACTIVE',
        activatedAt: '2026-10-03T12:00:00Z',
        deadline: '2026-10-03T12:30:00Z',
        deadlineUploadUntil: '2026-10-03T12:33:00Z',
      }),
    ]);
    const h = boot(world, {
      lifecycle: api,
      stored: activeStored,
      isDeadlineLocked: () => true,
    });
    h.session.set(active());
    await drive(h);

    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'repository', class: 'ATTEMPT_CLOSED', code: 'repository/deadline-locked' },
    });
    expect(h.launches).toEqual([]);
    // The sealed work can still be delivered: the session is not marked lost by this refusal.
    expect(h.session.get().kind).toBe('active');
  });

  it('does not start a fresh IDE for a locked session that needs no activation', async () => {
    const world = createWorld();
    const { api, counts } = fakeLifecycle([
      lifecycleStatus({
        activationRequired: false,
        activationState: 'ACTIVE',
        activatedAt: '2026-10-03T12:00:00Z',
        deadline: '2026-10-03T12:30:00Z',
      }),
    ]);
    const h = boot(world, {
      lifecycle: api,
      stored: storedSession({
        sessionId: SESSION,
        activationSupported: true,
        activationRequired: false,
        activationState: 'ACTIVE',
      }),
      isDeadlineLocked: () => true,
    });
    h.session.set(active());
    await drive(h);

    expect(h.setup.view()).toMatchObject({
      state: 'failed',
      failure: { step: 'repository', code: 'repository/deadline-locked' },
    });
    expect(counts().statusCalls).toBeGreaterThanOrEqual(1);
    expect(h.launches).toEqual([]);
  });

  it('does not probe a legacy peer for the deadline coordinator', async () => {
    const world = createWorld();
    const { api, counts } = fakeLifecycle([lifecycleStatus()]);
    const probes: SessionLifecycleStatus[] = [];
    const h = boot(world, {
      lifecycle: api,
      stored: storedSession({ sessionId: SESSION }),
      onLifecycleStatus: (status) => probes.push(status),
      isDeadlineLocked: () => true,
    });
    h.session.set(active());
    await drive(h);

    // No lifecycle capability: the setup keeps the legacy flow, and the coordinator gets no status.
    expect(h.setup.view().state).toBe('ready');
    expect(counts().statusCalls).toBe(0);
    expect(probes).toEqual([]);
    expect(h.launches).toHaveLength(1);
  });
});
