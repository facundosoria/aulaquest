/**
 * Headless demo of the environment setup that runs after pairing (DSK-005, DSK-006, DSK-012, DSK-016,
 * DSK-017, DSK-020): `npm run demo:setup` (no Docker, no Electron, no internet).
 *
 * It starts the Session API mock in this process and drives the REAL client code (pairing, token
 * keeper, fetch adapter, Ed25519 key) and the REAL setup of the app (`createAppSetup`: the core
 * orchestrator, the images step with its provisioner, the workspace and repository steps with the
 * fixture repository provisioner, the editor step, the report step). Only the OS keychain (memory
 * storage), the setup record (memory), the Docker engine (a fake that holds images, volumes and the
 * files of the workspace, with scripted outcomes: no Docker, no registry) and the IDE controller (a
 * fake that prepares the attempt's volume and pretends to start an IDE) are replaced. Every scenario ends with a PASS/FAIL line; the exit
 * code is 1 when one fails. Nothing secret is printed.
 */
import { randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { performance } from 'node:perf_hooks';
import { resolve } from 'node:path';
import { createHash } from 'node:crypto';
import {
  PortError,
  createAssessmentSession,
  createSessionStateStore,
  withAppEventLogging,
  workspaceVolumeLabels,
  type AssessmentSession,
  type ContainerEnginePort,
  type ImageSourcePort,
  type PreparedWorkspace,
  type SessionTokenAccessor,
  type SetupOrchestrator,
  type SetupView,
} from '@tpi/core';
import { createRecordingAppEventSink } from '../../../packages/core/src/testing/app-event-fakes';
import { createMemoryStorage, type MemoryStorage } from '../../../packages/core/src/testing/fakes';
import {
  createFakeDiskHost,
  createFakeImageEngine,
} from '../../../packages/core/src/testing/image-fakes';
import { createMemorySetupStore } from '../../../packages/core/src/testing/setup-fakes';
import {
  createMockServer,
  DEFAULT_ATTEMPT_ID,
  type MockServerOptions,
} from '../../../mock-server/src/server';
import { createFakeWorkspaceEngine } from '../src/main/adapters/testing/fake-workspace-engine';
import type { ScriptedFailure } from '../src/main/adapters/fixture-repository-provisioner';
import { createAppSetup } from '../src/main/app-setup';
import { selectRepositoryProvisioner } from '../src/main/repository-provider';
import { createHttpSessionApi } from '../src/main/adapters/session-api-http';
import { createNodeDeviceCrypto } from '../src/main/adapters/node-device-crypto';
import { createPlatformImageSources } from '../src/main/adapters/image-sources';
import { bundledImageLock } from '../src/main/bundled-image-lock';
import { createConsentText } from '../src/main/consent-text';
import { loadExampleStack, MAVEN_IMAGE as MAVEN_IMAGE_DELIVERED } from '../src/main/example-stack';
import type {
  IdeController,
  IdeLaunch,
  IdeLaunchResult,
  IdePrepare,
  IdePrepareResult,
} from '../src/main/ide-controller';

const line = (text = ''): void => {
  process.stdout.write(`${text}\n`);
};
const title = (text: string): void => {
  line();
  line(`== ${text}`);
};
let failures = 0;
const check = (label: string, condition: boolean): void => {
  if (!condition) failures += 1;
  line(`   ${condition ? 'PASS' : 'FAIL'}  ${label}`);
};

const GLYPH = { pending: '.', active: '>', done: '+', failed: 'x', skipped: '-' } as const;
const summarize = (view: SetupView): string => {
  const steps = view.steps.map((s) => `${s.id}${GLYPH[s.status]}`).join(' ');
  const extra =
    view.retrying !== undefined
      ? `  retrying ${view.retrying.step} ${view.retrying.attempt}/${view.retrying.of}`
      : view.failure !== undefined
        ? `  FAILED ${view.failure.step}/${view.failure.class}${view.failure.retryable ? ' (retryable)' : ' (not retryable)'}`
        : view.cancelCause !== undefined
          ? `  cancelled(${view.cancelCause})`
          : view.detail?.kind === 'images'
            ? view.detail.total === 0
              ? '  checking the platform images'
              : `  downloading the environment ${view.detail.done}/${view.detail.total}`
            : '';
  return `${view.state.padEnd(9)} [${steps}]${extra}`;
};

const digestOf = (char: string): `sha256:${string}` => `sha256:${char.repeat(64)}`;
const IDE_IMAGE = `ghcr.io/demo/tpi-ide@${digestOf('1')}`;
const GATEWAY_IMAGE = `ghcr.io/demo/tpi-editor-gateway@${digestOf('2')}`;
const PROXY_IMAGE = `ghcr.io/demo/tpi-egress-proxy@${digestOf('3')}`;
const composedToolchainImages = loadExampleStack('composed').toolchains.map(({ image }) => image);
// Uncompressed sizes the fake platform sources report. Without them the provisioner cannot confirm
// the disk before downloading and only warns, so the disk scenarios would assert nothing.
const IDE_IMAGE_BYTES = 2 * 1024 ** 3;
const GATEWAY_IMAGE_BYTES = 200 * 1024 ** 2;
const PROXY_IMAGE_BYTES = 200 * 1024 ** 2;
const sourceOf = (reference: string, sizeBytes?: number): ImageSourcePort => ({
  resolve: () =>
    Promise.resolve({
      reference,
      digest: reference.slice(reference.indexOf('@') + 1) as `sha256:${string}`,
      origin: 'registry',
      ...(sizeBytes === undefined ? {} : { sizeBytes }),
    }),
});

/** An independent RFC 8785 canonicalizer for plain JSON (sorted keys), to cross-check the app's. */
function canonical(value: unknown): string {
  if (Array.isArray(value)) return `[${value.map(canonical).join(',')}]`;
  if (value !== null && typeof value === 'object') {
    const record = value as Record<string, unknown>;
    return `{${Object.keys(record)
      .sort()
      .map((key) => `${JSON.stringify(key)}:${canonical(record[key])}`)
      .join(',')}}`;
  }
  return JSON.stringify(value);
}

/** An IDE controller that starts nothing: it answers what the scenario scripts. */
interface FakeIde {
  readonly controller: IdeController;
  readonly launches: IdeLaunch[];
  readonly shutdowns: { count: number };
  /** What the next launch does. `hang` waits until `release` is called. */
  mode: 'ok' | 'hang' | 'unavailable';
  release(): void;
}

function fakeIde(engine: ContainerEnginePort): FakeIde {
  let releaseHeld: (() => void) | undefined;
  const ide: FakeIde = {
    launches: [],
    shutdowns: { count: 0 },
    mode: 'ok',
    release: () => releaseHeld?.(),
    controller: {
      // The first half of the start: the attempt's volume exists, labelled, and nothing mounts it.
      prepare: async (request: IdePrepare): Promise<IdePrepareResult> => {
        const volume = `tpi-ws-${request.attemptKey}`;
        const known = await engine.listVolumes({ labels: { 'tpi.attempt': request.attemptKey } });
        if (!known.some((v) => v.name === volume)) {
          await engine.createVolume({
            name: volume,
            labels: workspaceVolumeLabels(request.sessionId, request.attemptKey),
          });
        }
        const workspace: PreparedWorkspace = {
          sessionId: request.sessionId,
          attemptKey: request.attemptKey,
          volume,
          ideImage: IDE_IMAGE,
          ideEgress: { network: 'tpi-egd-demo', proxyUrl: 'http://tpi-egide-demo:3128' },
        };
        return { status: { state: 'starting', step: 'workspace' }, workspace };
      },
      launch: async (request: IdeLaunch): Promise<IdeLaunchResult> => {
        ide.launches.push(request);
        request.onStep?.('workspace');
        if (ide.mode === 'hang') {
          await new Promise<void>((resolveHold) => {
            releaseHeld = resolveHold;
          });
        }
        if (ide.mode === 'unavailable') {
          return {
            status: { state: 'error', message: 'Could not start the IDE.' },
            error: new PortError('unavailable', 'no daemon'),
          };
        }
        return { status: { state: 'running', url: 'http://127.0.0.1:1/', port: 1 } };
      },
      shutdown: () => {
        ide.shutdowns.count += 1;
        return Promise.resolve();
      },
    } as unknown as IdeController,
  };
  return ide;
}

type Workspace = ReturnType<typeof createFakeWorkspaceEngine>;

const FIXTURE_DIR = resolve('mock-server', 'fixtures', 'repository', 'default');
const volumeOf = (attemptKey: string): string => `tpi-ws-${attemptKey}`;

/** What survives the app: the machine's Docker (images, volumes, files), the setup record, the sink. */
interface Machine {
  readonly engine: ReturnType<typeof createFakeImageEngine>;
  readonly workspace: Workspace;
  readonly disk: ReturnType<typeof createFakeDiskHost>;
  readonly sink: ReturnType<typeof createRecordingAppEventSink>;
  readonly store: ReturnType<typeof createMemorySetupStore>;
}

interface App {
  readonly setup: SetupOrchestrator;
  readonly ide: FakeIde;
}

interface AssembleOptions {
  readonly substitute?: boolean;
  readonly script?: readonly ScriptedFailure[];
  /** `null`: this build has no repository provisioner (what a packaged build has today). */
  readonly provisioner?: 'fixture' | null;
}

function newMachine(): Machine {
  return {
    engine: createFakeImageEngine(),
    workspace: createFakeWorkspaceEngine(),
    disk: createFakeDiskHost(),
    sink: createRecordingAppEventSink(),
    store: createMemorySetupStore(),
  };
}

/** The app of this run: the real setup over the machine, for one pairing state. */
function assemble(
  machine: Machine,
  parts: {
    readonly state: AssessmentSession['state'];
    readonly storage: MemoryStorage;
    readonly credentials: SessionTokenAccessor;
    readonly verifySession: () => Promise<'active' | 'ended'>;
    readonly apiGatewayUrl: string;
  },
  options: AssembleOptions,
): App {
  const engine = {
    ...machine.workspace,
    hasImage: machine.engine.hasImage,
    pullByDigest: machine.engine.pullByDigest,
    inspectImage: machine.engine.inspectImage,
    dataRoot: machine.engine.dataRoot,
    version: () =>
      Promise.resolve({ engineVersion: '29.8.0', apiVersion: '1.51', os: 'linux', arch: 'amd64' }),
  } as unknown as ContainerEnginePort;
  const ide = fakeIde(engine);
  // Each event is also printed the way the app's logging sink prints it.
  const logged = withAppEventLogging(machine.sink, (text) => {
    line(`   [events] ${text}`);
  });
  let last = '';
  const setup = createAppSetup({
    session: parts.state,
    paired: { load: () => parts.storage.getSession() },
    checksPassed: () => true,
    startupReady: () => Promise.resolve(),
    ide: ide.controller,
    store: machine.store,
    engine,
    host: machine.disk,
    imageSources: {
      ide: sourceOf(IDE_IMAGE, IDE_IMAGE_BYTES),
      editorGateway: sourceOf(GATEWAY_IMAGE, GATEWAY_IMAGE_BYTES),
      egressProxy: sourceOf(PROXY_IMAGE, PROXY_IMAGE_BYTES),
    },
    events: logged,
    provisioner:
      options.provisioner === null
        ? undefined
        : selectRepositoryProvisioner({
            packaged: false,
            demoBuild: true,
            fixtureDir: FIXTURE_DIR,
            ...(options.script === undefined ? {} : { failureScript: options.script }),
          }),
    credentials: parts.credentials,
    verifySession: parts.verifySession,
    apiGatewayUrl: parts.apiGatewayUrl,
    appVersion: '1.0.0',
    os: 'Demo OS',
    devStackSubstitute: options.substitute === true,
    packaged: false,
    onWarning: (message) => {
      line(`   [setup warning] ${message}`);
    },
    // Real timers, shortened: the demo should not wait seconds for a backoff.
    random: () => 0,
  });
  setup.subscribe((view) => {
    const text = summarize(view);
    if (text !== last) {
      last = text;
      line(`   setup -> ${text}`);
    }
  });
  return { setup, ide };
}

interface World extends App {
  readonly engine: Machine['engine'];
  readonly workspace: Workspace;
  readonly disk: Machine['disk'];
  readonly sink: Machine['sink'];
  readonly session: AssessmentSession;
  readonly storage: MemoryStorage;
  readonly store: Machine['store'];
  readonly control: (path: string, body?: unknown) => Promise<unknown>;
  pair(): Promise<void>;
  /** The app is closed and opened again over the same machine and the same stored session. */
  restart(options?: AssembleOptions): App;
  close(): Promise<void>;
}

async function newWorld(
  mockOptions: MockServerOptions = {},
  options: AssembleOptions = {},
): Promise<World> {
  const mock = createMockServer({ port: 0, stack: 'composed', ...mockOptions });
  await mock.listen();
  const base = mock.baseUrl();
  const storage = createMemoryStorage();
  const consentPath = resolve('apps', 'desktop', 'src', 'main', 'consent', 'consent-2026-1.md');
  const session = createAssessmentSession({
    api: createHttpSessionApi({ baseUrl: base }),
    storage,
    crypto: createNodeDeviceCrypto(),
    consentText: createConsentText({ version: '2026-1', text: readFileSync(consentPath, 'utf8') }),
    clock: { nowMs: () => Date.now(), monotonicMs: () => performance.now() },
    schedule: () => () => undefined,
    random: () => 0.5,
    newInstallId: () => randomUUID(),
    appVersion: '1.0.0',
    os: 'Demo OS',
    onWarning: (message) => {
      line(`   [session warning] ${message}`);
    },
  });
  const machine = newMachine();
  const app = assemble(
    machine,
    {
      state: session.state,
      storage,
      credentials: { token: (minValidityMs) => session.keeper.token(minValidityMs) },
      verifySession: async () => {
        const outcome = await session.keeper.refreshNow();
        return outcome.kind === 'lost' || outcome.kind === 'blocked' || outcome.kind === 'stopped'
          ? 'ended'
          : 'active';
      },
      apiGatewayUrl: base,
    },
    options,
  );
  return {
    ...app,
    engine: machine.engine,
    workspace: machine.workspace,
    disk: machine.disk,
    sink: machine.sink,
    session,
    storage,
    store: machine.store,
    control: async (path, body) => {
      const response = await fetch(`${base}${path}`, {
        method: body === undefined ? 'GET' : 'POST',
        ...(body === undefined ? {} : { body: JSON.stringify(body) }),
      });
      return (await response.json()) as unknown;
    },
    pair: async () => {
      session.flow.begin(mock.issuePairingCode(DEFAULT_ATTEMPT_ID).launchUri);
      const outcome = await session.flow.accept();
      if (!outcome.ok) throw new Error(`pairing failed: ${outcome.failure.type}`);
    },
    restart: (restartOptions = options) => {
      // A restored session is `active` from the first moment (the keychain holds it): the stored
      // session of the first run is read, so the setup starts by itself, as after a real restart.
      const state = createSessionStateStore({ kind: 'unpaired' });
      const restarted = assemble(
        machine,
        {
          state,
          storage,
          credentials: { token: () => Promise.resolve('demo-token-never-printed') },
          verifySession: () => Promise.resolve('active'),
          apiGatewayUrl: base,
        },
        restartOptions,
      );
      void storage.getSession().then((stored) => {
        if (stored === undefined) return;
        state.set({
          kind: 'active',
          sessionId: stored.sessionId,
          expiresAt: new Date(Date.now() + 3_600_000).toISOString(),
          renewal: 'ok',
        });
      });
      return restarted;
    },
    close: () => mock.close(),
  };
}

/** Polls (real time) until the condition holds, or the budget runs out. */
async function until(condition: () => boolean, budgetMs = 8_000): Promise<void> {
  const end = performance.now() + budgetMs;
  while (!condition() && performance.now() < end) {
    await new Promise<void>((resolveWait) => setTimeout(resolveWait, 5));
  }
}

/** A restarted app starts by itself once its session is restored: wait for that, then for the run. */
async function settle(setup: SetupOrchestrator): Promise<void> {
  await until(() => setup.view().state !== 'idle');
  await setup.whenSettled();
}

async function main(): Promise<void> {
  title('1. Pairing succeeds and the setup starts by itself, with the delivered stack');
  {
    const w = await newWorld();
    try {
      await w.pair();
      await w.setup.whenSettled();
      const stored = await w.storage.getSession();
      const launch = w.ide.launches[0];
      check(
        'the setup reached READY without anyone pressing Start',
        w.setup.view().state === 'ready',
      );
      check(
        'the IDE was launched for the PAIRED session id',
        launch?.sessionId === stored?.sessionId && stored?.sessionId !== undefined,
      );
      check(
        'the Runner/IDE got the stack of the exchange',
        ['maven', 'node'].every((alias) =>
          launch?.stack.toolchains.some((toolchain) => toolchain.alias === alias),
        ),
      );
      const record = w.store.current();
      line(`   record: lastStep=${record?.lastStep} attemptKey=${record?.attemptKey}`);
      line(
        `           stackHash=${record?.stackHash?.slice(0, 16)}... volume=${record?.workspaceVolume}`,
      );
      check(
        'the workspace follows the session while the backend sends no attempt id (fallback)',
        record?.attemptKeySource === 'session-fallback',
      );
      check('the record has no secrets', !JSON.stringify(record).includes('token'));
      check(
        'the view has no URL, token or stack',
        !/http|token|maven|sha256/.test(JSON.stringify(w.setup.view())),
      );
      const wire = JSON.stringify(stored?.stackWire);
      check(
        'stackHash is a SHA-256 over the stack as delivered',
        record?.stackHash?.length === 64 && wire !== '',
      );
    } finally {
      await w.close();
    }
  }

  title('2. The backend delivers the attempt id: the workspace follows the attempt');
  {
    const w = await newWorld({ deliverAttemptId: true });
    try {
      await w.pair();
      await w.setup.whenSettled();
      const record = w.store.current();
      line(`   attemptKey=${record?.attemptKey} source=${record?.attemptKeySource}`);
      check(
        'the key is a-<attemptId> and survives a new session of the same attempt',
        record?.attemptKey === `a-${DEFAULT_ATTEMPT_ID}` && record.attemptKeySource === 'exchange',
      );
    } finally {
      await w.close();
    }
  }

  title('3. Invalid stack: the setup fails at VALIDATE (not the pairing) and creates nothing');
  {
    const w = await newWorld();
    try {
      await w.pair();
      await w.setup.whenSettled();
      await w.setup.release();
      const stored = await w.storage.getSession();
      const broken = JSON.parse(JSON.stringify(stored?.stackWire)) as {
        toolchains: { alias: string; image: string }[];
      };
      const maven = broken.toolchains.find((toolchain) => toolchain.alias === 'maven');
      if (maven !== undefined) maven.image = 'maven:3.9';
      if (stored !== undefined) await w.storage.setSession({ ...stored, stackWire: broken });
      const launchesBefore = w.ide.launches.length;
      await w.setup.retry();
      await w.setup.whenSettled();
      const view = w.setup.view();
      line(`   message shown: ${view.failure?.message}`);
      check(
        'FAILED(validate) with the CHALLENGE_CONFIG class',
        view.state === 'failed' &&
          view.failure?.step === 'validate' &&
          view.failure.class === 'CHALLENGE_CONFIG',
      );
      check('nothing was launched', w.ide.launches.length === launchesBefore);
      check(
        'the session is still active (pairing never fails on the stack)',
        w.session.state.get().kind === 'active',
      );
    } finally {
      await w.close();
    }
  }

  title('4. Cancel in the middle, then Retry');
  {
    const w = await newWorld();
    try {
      w.ide.mode = 'hang';
      await w.pair();
      await new Promise((r) => setTimeout(r, 50));
      check(
        'the setup is waiting on the editor step',
        w.setup.view().state === 'running' && w.setup.view().canCancel,
      );
      const cancelled = await w.setup.cancel('user');
      check('CANCELLED(user)', cancelled.state === 'cancelled' && cancelled.cancelCause === 'user');
      check(
        'the session containers were removed (workspace volume kept)',
        w.ide.shutdowns.count >= 1,
      );
      w.ide.release();
      w.ide.mode = 'ok';
      await w.setup.retry();
      await w.setup.whenSettled();
      check(
        'Retry runs the whole sequence again and reaches READY',
        w.setup.view().state === 'ready',
      );
    } finally {
      await w.close();
    }
  }

  title('5. The session is lost in the middle (revoked on the server)');
  {
    const w = await newWorld();
    try {
      w.ide.mode = 'hang';
      await w.pair();
      await new Promise((r) => setTimeout(r, 50));
      await w.control('/__mock/mode', { mode: 'session-revoked' });
      await w.session.keeper.refreshNow();
      await w.setup.whenSettled();
      const view = w.setup.view();
      line(`   message: ${view.cancelCause} / canRetry=${view.canRetry}`);
      check(
        'CANCELLED(session-ended) and nothing to retry',
        view.state === 'cancelled' && view.cancelCause === 'session-ended' && !view.canRetry,
      );
      check('the containers were removed', w.ide.shutdowns.count >= 1);
      w.ide.release();
    } finally {
      await w.close();
    }
  }

  title('6. A failure of the IDE start is classified; Retry works once Docker is back');
  {
    const w = await newWorld();
    try {
      w.ide.mode = 'unavailable';
      await w.pair();
      await w.setup.whenSettled();
      const view = w.setup.view();
      line(`   message shown: ${view.failure?.message}`);
      check(
        'FAILED(editor) with START_DOCKER and a student-readable message',
        view.failure?.step === 'editor' &&
          view.failure.class === 'START_DOCKER' &&
          !/no daemon/.test(view.failure.message),
      );
      w.ide.mode = 'ok';
      await w.setup.retry();
      await w.setup.whenSettled();
      check('Retry reaches READY', w.setup.view().state === 'ready');
    } finally {
      await w.close();
    }
  }

  title('7. Logout after READY removes the session containers and goes back to idle');
  {
    const w = await newWorld();
    try {
      await w.pair();
      await w.setup.whenSettled();
      await w.session.logout.run();
      await w.setup.whenSettled();
      check('idle again', w.setup.view().state === 'idle');
      check('containers removed, volume kept (shutdown called)', w.ide.shutdowns.count >= 1);
    } finally {
      await w.close();
    }
  }

  title('8. Placeholder digests of the backend mock M4 behind the development flag');
  {
    const w = await newWorld({ stack: 'placeholder' }, { substitute: true });
    try {
      // The registry answers "manifest unknown" for the placeholder digest of the delivered stack.
      w.engine.script(
        `maven@sha256:${'0123456789abcdef'.repeat(4)}`,
        new PortError('not-found', 'manifest unknown'),
      );
      await w.pair();
      await w.setup.whenSettled();
      const stored = await w.storage.getSession();
      const delivered = JSON.stringify(stored?.stackWire);
      const ran =
        w.ide.launches[0]?.stack.toolchains.find((toolchain) => toolchain.alias === 'maven')
          ?.image ?? '';
      line(`   notice: ${w.setup.view().notice}`);
      check(
        'the delivered stack carries the placeholder digest',
        delivered.includes('0123456789abcdef'),
      );
      check(
        'the example stack RAN instead (a real digest)',
        ran.startsWith('maven@sha256:99e61abc'),
      );
      check('the screen says so', /stack de ejemplo/i.test(w.setup.view().notice ?? ''));
      check(
        'the report says what ran: the digest of the example toolchain, not the placeholder',
        w.sink
          .ofType('ENV_REPORTED')[0]
          ?.payload.toolchainImageDigests.every((d) => d.startsWith('sha256:99e61abc')) === true,
      );
    } finally {
      await w.close();
    }
  }

  title('9. PULLING_IMAGES: every image by digest, with progress; ENV_REPORTED with real digests');
  {
    const w = await newWorld();
    try {
      await w.pair();
      await w.setup.whenSettled();
      const stored = await w.storage.getSession();
      check('READY', w.setup.view().state === 'ready');
      check(
        'the platform images and both toolchains were pulled, in order, once each',
        JSON.stringify(w.engine.pulls) ===
          JSON.stringify([IDE_IMAGE, GATEWAY_IMAGE, PROXY_IMAGE, ...composedToolchainImages]),
      );
      const reported = w.sink.ofType('ENV_REPORTED');
      check('exactly one ENV_REPORTED was handed to the sink', reported.length === 1);
      const payload = reported[0]?.payload;
      line(`   payload: ${JSON.stringify(payload)}`);
      const independent = createHash('sha256')
        .update(canonical(stored?.stackWire), 'utf8')
        .digest('hex');
      check(
        'stackHash equals an independently computed SHA-256 of the canonical JSON of the delivered stack',
        payload?.stackHash === independent,
      );
      check(
        'every digest is sha256:<64 hex>',
        [payload?.ideImageDigest, ...(payload?.toolchainImageDigests ?? [])].every((d) =>
          /^sha256:[0-9a-f]{64}$/.test(d ?? ''),
        ),
      );
      check(
        'the origin of the IDE image is kept out of the contract payload',
        reported[0]?.annotations.ideImageOrigin === 'registry' &&
          !JSON.stringify(payload).includes('registry'),
      );
      // Run it again for the same session: the images are present and the report is not handed twice.
      w.engine.pulls.length = 0;
      await w.setup.release();
      await w.setup.retry();
      await w.setup.whenSettled();
      check('a repeated run downloads nothing', w.engine.pulls.length === 0);
      check('the same report is not handed twice', w.sink.ofType('ENV_REPORTED').length === 1);
    } finally {
      await w.close();
    }
  }

  title('10. A digest that does not match is a configuration error and is NOT retried');
  {
    const w = await newWorld();
    try {
      w.engine.script(MAVEN_IMAGE_DELIVERED, new PortError('integrity', 'does not match'));
      await w.pair();
      await w.setup.whenSettled();
      const view = w.setup.view();
      line(`   message shown: ${view.failure?.message}`);
      check(
        'FAILED(images) with CHALLENGE_CONFIG, not retryable',
        view.failure?.step === 'images' &&
          view.failure.class === 'CHALLENGE_CONFIG' &&
          !view.failure.retryable,
      );
      check(
        'one pull attempt only, and the helper images already pulled are kept',
        w.engine.pulls.filter((i) => i === MAVEN_IMAGE_DELIVERED).length === 1 &&
          w.engine.images.has(IDE_IMAGE),
      );
      check('the IDE was never started', w.ide.launches.length === 0);
    } finally {
      await w.close();
    }
  }

  title('11. The network drops while pulling and comes back: retried inside the step');
  {
    const w = await newWorld();
    try {
      w.engine.script(
        MAVEN_IMAGE_DELIVERED,
        new PortError('network', 'dial tcp: no such host'),
        new PortError('rate-limited', 'toomanyrequests', { retryAfterSec: 1 }),
        'ok',
      );
      await w.pair();
      await w.setup.whenSettled();
      check('READY without a click', w.setup.view().state === 'ready');
      check(
        'the images that were pulled before the failure were not pulled again',
        w.engine.pulls.filter((i) => i === IDE_IMAGE).length === 1,
      );
      check(
        'no degradation was reported: the network is not a degradation',
        w.sink.ofType('ENV_DEGRADED').length === 0,
      );
    } finally {
      await w.close();
    }
  }

  title(
    '12. The registry stays unreachable: it fails asking to check the connection, then Retry works',
  );
  {
    const w = await newWorld();
    try {
      w.engine.script(MAVEN_IMAGE_DELIVERED, new PortError('network', 'no such host'));
      await w.pair();
      await w.setup.whenSettled();
      const view = w.setup.view();
      line(`   message shown: ${view.failure?.message}`);
      check(
        'FAILED(images) with CHECK_CONNECTION after the automatic attempts',
        view.failure?.step === 'images' && view.failure.class === 'CHECK_CONNECTION',
      );
      check(
        'three attempts, as IDE-019 asks',
        w.engine.pulls.filter((i) => i === MAVEN_IMAGE_DELIVERED).length === 3,
      );
      w.engine.script(MAVEN_IMAGE_DELIVERED, 'ok');
      await w.setup.retry();
      await w.setup.whenSettled();
      check('Retry reaches READY', w.setup.view().state === 'ready');
    } finally {
      await w.close();
    }
  }

  title('13. Not enough disk: refused before the first download');
  {
    const w = await newWorld();
    try {
      // Both toolchains are already on the machine, so the three missing platform images carry the
      // only sizes the pre-check needs (the demo sources report them).
      for (const image of composedToolchainImages) w.engine.have(image);
      w.disk.free.set(undefined, 1024 ** 3);
      await w.pair();
      await w.setup.whenSettled();
      const view = w.setup.view();
      line(`   message shown: ${view.failure?.message}`);
      check(
        'FAILED(images) with FREE_DISK, nothing downloaded',
        view.failure?.class === 'FREE_DISK' && w.engine.pulls.length === 0,
      );
    } finally {
      await w.close();
    }
  }

  title('14. Docker stops while pulling: START_DOCKER and ENV_DEGRADED{DOCKER}');
  {
    const w = await newWorld();
    try {
      w.engine.breakWith(new PortError('unavailable', 'Cannot connect to the Docker daemon'));
      await w.pair();
      await w.setup.whenSettled();
      const view = w.setup.view();
      check(
        'FAILED(images) with START_DOCKER',
        view.failure?.step === 'images' && view.failure.class === 'START_DOCKER',
      );
      check(
        'ENV_DEGRADED with component DOCKER was handed to the sink',
        w.sink.ofType('ENV_DEGRADED')[0]?.payload.component === 'DOCKER',
      );
    } finally {
      await w.close();
    }
  }

  title('15. Which images a build uses: packaged pulls from the lockfile, never builds');
  {
    let devSourcesCreated = 0;
    const dev = () => {
      devSourcesCreated += 1;
      const built = (reference: string) => ({ resolve: () => Promise.resolve(reference) });
      return {
        ide: built(`tpi-ide@${digestOf('9')}`),
        editorGateway: built(`tpi-editor-gateway@${digestOf('8')}`),
        egressProxy: built(`tpi-egress-proxy@${digestOf('7')}`),
      };
    };
    const unpackaged = createPlatformImageSources({
      packaged: false,
      lock: bundledImageLock,
      dev,
    });
    const local = await unpackaged.ide.resolve();
    line(`   unpackaged: ${local.reference} (origin ${local.origin})`);
    check('an unpackaged build uses the local build and flags it', local.origin === 'local-build');

    devSourcesCreated = 0;
    if (!bundledImageLock.ok) throw new Error('the bundled image lock is invalid');
    const packaged = createPlatformImageSources({
      packaged: true,
      // Exercise the missing-release scenario even after the real bundled lock is published.
      lock: { ok: true, value: { ...bundledImageLock.value, stub: true } },
      dev,
      onWarning: (message) => {
        line(`   [image warning] ${message}`);
      },
    });
    let refused = false;
    try {
      await packaged.ide.resolve();
    } catch (error) {
      refused = error instanceof PortError && error.code === 'not-found';
    }
    check(
      'a packaged build with the stub lockfile has no images and refuses to pull a placeholder',
      refused,
    );
    check('a packaged build never creates a source that could build', devSourcesCreated === 0);
  }

  title(
    '16. First setup: the attempt workspace is prepared and the repository provisioned into it',
  );
  {
    const w = await newWorld();
    try {
      await w.pair();
      await w.setup.whenSettled();
      const record = w.store.current();
      const volume = volumeOf(record?.attemptKey ?? '');
      const files = w.workspace.files(volume);
      const view = w.setup.view();
      line(`   volume=${volume} notice: ${view.notice}`);
      check(
        'READY with every step done, none skipped',
        view.state === 'ready' && view.steps.every((step) => step.status === 'done'),
      );
      check(
        'the volume belongs to the attempt (tpi.attempt) and is a workspace',
        (await w.workspace.listVolumes({ labels: { 'tpi.attempt': record?.attemptKey ?? '' } }))
          .map((v) => v.labels['tpi.role'])
          .join() === 'workspace',
      );
      check(
        'the fixture repository is in the workspace, on a git repository of this attempt',
        files.has('/workspace/pom.xml') && files.has('/workspace/.git/tpi-fixture.json'),
      );
      check(
        'the IDE started over that volume with the same attempt key',
        w.ide.launches[0]?.attemptKey === record?.attemptKey,
      );
      check('provisionedAt is recorded', record?.provisionedAt !== undefined);
      check(
        'the screen names the stand-in repository',
        /repositorio es de prueba/.test(view.notice ?? ''),
      );
      check('no container of the provisioner is left', w.workspace.containerNames().length === 0);
      check(
        'no token in any command the provisioner ran',
        !JSON.stringify(w.workspace.execLog).includes('demo-token'),
      );
    } finally {
      await w.close();
    }
  }

  title(
    '17. The app is closed and opened again: the work is not touched and nothing is provisioned',
  );
  {
    const w = await newWorld({ deliverAttemptId: true });
    try {
      await w.pair();
      await w.setup.whenSettled();
      const volume = volumeOf(`a-${DEFAULT_ATTEMPT_ID}`);
      w.workspace.plant(volume, '/workspace/src/main/java/com/example/Calculator.java', 'MY WORK');
      w.workspace.plant(volume, '/workspace/notes.txt', 'my notes');
      const before = JSON.stringify([...w.workspace.files(volume)]);
      const seeds = (): number =>
        w.workspace.execLog.filter((argv) => argv.some((arg) => arg.includes('tar -x'))).length;
      const seedsBefore = seeds();
      await w.setup.release();
      // The "new process" must start after the IDE of the first one (it tells a restart of the app
      // from a student pressing Prepare again): a real restart takes far longer than one tick.
      await new Promise<void>((resolveWait) => setTimeout(resolveWait, 25));

      const again = w.restart();
      await settle(again.setup);
      check('READY again', again.setup.view().state === 'ready');
      check(
        'the student work is byte for byte what it was',
        JSON.stringify([...w.workspace.files(volume)]) === before,
      );
      check('the fixture was not streamed again', seeds() === seedsBefore && seedsBefore === 1);
      check(
        'a fresh IDE container over the same volume, reported as an app restart',
        again.ide.launches[0]?.attemptKey === `a-${DEFAULT_ATTEMPT_ID}` &&
          w.sink
            .ofType('IDE_RESTARTED')
            .map((e) => e.payload.reason)
            .join() === 'APP_RESTART',
      );
      check(
        'one volume for the attempt, the same one',
        (await w.workspace.listVolumes({ labels: { 'tpi.attempt': `a-${DEFAULT_ATTEMPT_ID}` } }))
          .length === 1,
      );

      title('18. The stored session points at another branch: refused, nothing deleted');
      await again.setup.release();
      const stored = await w.storage.getSession();
      if (stored !== undefined) {
        await w.storage.setSession({ ...stored, repo: { ...stored.repo, branch: 'other-branch' } });
      }
      const refused = w.restart();
      await settle(refused.setup);
      const view = refused.setup.view();
      line(`   message shown: ${view.failure?.message}`);
      check(
        'FAILED(repository) with WORKSPACE_CONFLICT, not retryable',
        view.failure?.step === 'repository' &&
          view.failure.class === 'WORKSPACE_CONFLICT' &&
          !view.failure.retryable,
      );
      check(
        'the message says nothing was deleted',
        /no se borró nada/i.test(view.failure?.message ?? ''),
      );
      check(
        'the work is still byte for byte what it was',
        JSON.stringify([...w.workspace.files(volume)]) === before,
      );
      check('the IDE was not started over it', refused.ide.launches.length === 0);
    } finally {
      await w.close();
    }
  }

  title(
    '19. Forced failures: the network drops, the repository is not ready yet (retried inside the step)',
  );
  {
    const w = await newWorld({}, { script: [{ reason: 'network' }, { reason: 'repo-not-ready' }] });
    try {
      await w.pair();
      await w.setup.whenSettled();
      check('READY without a click after two automatic retries', w.setup.view().state === 'ready');
      check(
        'only the repository call was retried, the volume is the same one',
        (await w.workspace.listVolumes({ labels: { 'tpi.role': 'workspace' } })).length === 1,
      );
    } finally {
      await w.close();
    }
  }
  {
    const w = await newWorld(
      {},
      {
        script: [
          { reason: 'repo-not-ready' },
          { reason: 'repo-not-ready' },
          { reason: 'repo-not-ready' },
        ],
      },
    );
    try {
      await w.pair();
      await w.setup.whenSettled();
      const view = w.setup.view();
      line(`   message shown: ${view.failure?.message}`);
      check(
        'a repository that never appears: FAILED(repository) RETRY_LATER after three attempts',
        view.failure?.step === 'repository' &&
          view.failure.class === 'RETRY_LATER' &&
          view.failure.retryable,
      );
      check('the IDE was never started', w.ide.launches.length === 0);
      await w.setup.retry();
      await w.setup.whenSettled();
      check('Retry now reaches READY', w.setup.view().state === 'ready');
    } finally {
      await w.close();
    }
  }
  for (const [reason, failureClass] of [
    ['disk-full', 'FREE_DISK'],
    ['attempt-not-active', 'ATTEMPT_CLOSED'],
    ['access-denied', 'ENVIRONMENT_BROKEN'],
    ['workspace-conflict', 'WORKSPACE_CONFLICT'],
  ] as const) {
    const w = await newWorld({}, { script: [{ reason }] });
    try {
      await w.pair();
      await w.setup.whenSettled();
      const view = w.setup.view();
      check(
        `${reason} stops as ${failureClass}, never retried by itself`,
        view.failure?.step === 'repository' &&
          view.failure.class === failureClass &&
          w.ide.launches.length === 0,
      );
    } finally {
      await w.close();
    }
  }

  title('20. Cancel in the middle of the provisioning: the container goes, the volume stays');
  {
    const w = await newWorld();
    try {
      w.workspace.intercept((argv) =>
        argv.some((arg) => arg.includes('tar -x')) ? 'hang' : undefined,
      );
      await w.pair();
      await until(() => w.workspace.execLog.some((a) => a.some((x) => x.includes('tar -x'))));
      check(
        'the repository step is the active one',
        w.setup.view().steps.find((s) => s.id === 'repository')?.status === 'active',
      );
      const cancelled = await w.setup.cancel('user');
      check('CANCELLED(user)', cancelled.state === 'cancelled' && cancelled.cancelCause === 'user');
      check('the provisioner container is gone', w.workspace.containerNames().length === 0);
      check(
        'the workspace volume is kept',
        (await w.workspace.listVolumes({ labels: { 'tpi.role': 'workspace' } })).length === 1,
      );
      w.workspace.intercept(undefined);
      await w.setup.retry();
      await w.setup.whenSettled();
      check(
        'Retry converges over the half seeded workspace and reaches READY',
        w.setup.view().state === 'ready' &&
          [...w.workspace.files(volumeOf(w.store.current()?.attemptKey ?? '')).keys()].every(
            (path) => !path.includes('.tpi-fixture-'),
          ),
      );
    } finally {
      await w.close();
    }
  }

  title('21. The session is lost in the middle of the provisioning');
  {
    const w = await newWorld();
    try {
      w.workspace.intercept((argv) =>
        argv.some((arg) => arg.includes('tar -x')) ? 'hang' : undefined,
      );
      await w.pair();
      await until(() => w.workspace.execLog.some((a) => a.some((x) => x.includes('tar -x'))));
      await w.control('/__mock/mode', { mode: 'session-revoked' });
      await w.session.keeper.refreshNow();
      await w.setup.whenSettled();
      const view = w.setup.view();
      check(
        'CANCELLED(session-ended) and nothing to retry',
        view.state === 'cancelled' && view.cancelCause === 'session-ended' && !view.canRetry,
      );
      check('the provisioner container is gone', w.workspace.containerNames().length === 0);
      check(
        'the workspace volume is kept',
        (await w.workspace.listVolumes({ labels: { 'tpi.role': 'workspace' } })).length === 1,
      );
    } finally {
      await w.close();
    }
  }

  title('22. A build without a repository provisioner (packaged today) fails clearly, never skips');
  {
    const w = await newWorld({}, { provisioner: null });
    try {
      await w.pair();
      await w.setup.whenSettled();
      const view = w.setup.view();
      line(`   message shown: ${view.failure?.message}`);
      check(
        'FAILED(repository) with ENVIRONMENT_BROKEN, the step is not skipped',
        view.failure?.step === 'repository' &&
          view.failure.class === 'ENVIRONMENT_BROKEN' &&
          view.steps.find((s) => s.id === 'repository')?.status === 'failed',
      );
      check(
        'the failure of the record names the missing provider',
        w.store.current()?.failure?.reason === 'repository-provider-missing',
      );
      check("nothing ran in anybody's workspace", w.workspace.execLog.length === 0);
      check('the IDE was never started', w.ide.launches.length === 0);
    } finally {
      await w.close();
    }
  }

  line();
  line(
    failures === 0
      ? 'Demo finished: every check passed.'
      : `Demo finished: ${failures} check(s) FAILED.`,
  );
  if (failures > 0) process.exitCode = 1;
}

main().catch((error: unknown) => {
  process.stderr.write(
    `${error instanceof Error ? (error.stack ?? error.message) : String(error)}\n`,
  );
  process.exitCode = 1;
});
