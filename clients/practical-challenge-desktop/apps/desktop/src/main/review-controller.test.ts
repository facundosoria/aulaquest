import { describe, expect, it, vi } from 'vitest';
import {
  err,
  ok,
  parseStack,
  REVIEW_LIMITS,
  type Result,
  type ReviewExchange,
} from '@tpi/contracts';
import type { ComponentReport, CompositionPreview, CompositionRejection } from '@tpi/core';
import type { ReviewView } from '../shared/ipc';
import {
  componentViewsOf,
  createReviewController,
  describeExchangeFailure,
  reviewEngineAcceptance,
  reviewPreviewOf,
  type ReviewEngineFacts,
  type ReviewExchangeFailure,
  type ReviewExchangePort,
} from './review-controller';
import type { ReviewAuthoringPort } from '../shared/review-authoring';
import type { ReviewRunnerStartResult } from './review-runner';
import type {
  ReviewWorkspace,
  ReviewWorkspaceFailure,
  ReviewWorkspaceHandle,
  ReviewWorkspacePrepareRequest,
} from './review-workspace';

const NOW = Date.parse('2026-11-15T17:00:00Z');
const CODE = '7KQ2-M9XP';
const DIGEST = `sha256:${'a'.repeat(64)}`;

/** The same composition fixture the contracts test uses: a v2 stack with persisted RUN commands. */
function wireStack(): Record<string, unknown> {
  return {
    schemaVersion: 2,
    toolchains: [
      {
        alias: 'api',
        image: `maven@${DIGEST}`,
        workdir: '/workspace/components/api',
        kinds: ['RUN'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 },
        runnerProfile: 'maven',
        component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
        readiness: { kind: 'TCP', timeoutSec: 30 },
        command: ['mvn', '-q', '-B', 'spring-boot:run'],
      },
      {
        alias: 'web',
        image: `node@${DIGEST}`,
        workdir: '/workspace/components/web',
        kinds: ['RUN'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 },
        runnerProfile: 'node',
        component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
        previewPath: '/',
        dependsOn: [{ componentId: 'api' }],
        command: ['npx', 'ng', 'serve'],
      },
    ],
    ports: [
      { name: 'api', containerPort: 8080, hostPort: 18080, protocol: 'tcp', toolchain: 'api' },
      {
        name: 'web',
        containerPort: 4200,
        hostPort: 14200,
        protocol: 'tcp',
        toolchain: 'web',
        preview: true,
      },
    ],
    network: { egress: 'NONE', hosts: [] },
  };
}

function fixtureStack() {
  const parsed = parseStack(wireStack());
  if (!parsed.ok) throw new Error('fixture stack is invalid');
  return parsed.value;
}

function exchangeOf(overrides: Partial<ReviewExchange> = {}): ReviewExchange {
  return {
    token: 'review-token-value',
    expiresAt: new Date(NOW + 30 * 60 * 1000).toISOString(),
    reviewPackage: {
      attemptId: 'a-1001',
      submittedSha: 'abcdef0123456789abcdef0123456789abcdef01',
      stack: fixtureStack(),
      archive: { url: 'https://backend.example/a.zip', sha256: 'b'.repeat(64), bytes: 2048 },
      extractionImage: `maven@${DIGEST}`,
    },
    ...overrides,
  };
}

const COMPONENTS: readonly ComponentReport[] = [
  { alias: 'api', outcome: 'ready', ports: [{ containerPort: 8080, hostPort: 18080 }] },
  { alias: 'web', outcome: 'ready', ports: [{ containerPort: 4200, hostPort: 14200 }] },
];
const PREVIEWS: readonly CompositionPreview[] = [{ alias: 'web', containerPort: 4200 }];

const flush = async (): Promise<void> => {
  for (let index = 0; index < 50; index += 1) await Promise.resolve();
};

interface SetupOptions {
  readonly exchange?: ReviewExchangePort;
  readonly docker?: () => Promise<Result<ReviewEngineFacts, string>>;
  readonly prepared?: Result<ReviewWorkspaceHandle, ReviewWorkspaceFailure>;
  readonly started?: Result<ReviewRunnerStartResult, CompositionRejection>;
  readonly previewOpens?: boolean;
  readonly reviewIds?: () => string;
  readonly authoring?: (input: {
    readonly token: string;
    readonly attemptId: string;
  }) => ReviewAuthoringPort;
  readonly code?: {
    open(): Promise<void>;
    flush(): Promise<void>;
    close(): Promise<void>;
  };
}

function setup(options: SetupOptions = {}) {
  const views: ReviewView[] = [];
  const timers: { callback: () => void; cancel: () => void }[] = [];
  const exchange = vi.fn<ReviewExchangePort>(
    options.exchange ?? (() => Promise.resolve(ok(exchangeOf()))),
  );
  const workspace = {
    prepare: vi.fn<ReviewWorkspace['prepare']>(() =>
      Promise.resolve<Result<ReviewWorkspaceHandle, ReviewWorkspaceFailure>>(
        options.prepared ?? {
          ok: true,
          value: {
            sessionId: 'review-1',
            attemptKey: 'a-review-1',
            volume: 'tpi-ws-a-review-1',
            files: 12,
            bytes: 2048,
            entries: [],
          },
        },
      ),
    ),
    cleanup: vi.fn(() => Promise.resolve()),
  };
  const runner = {
    start: vi.fn(() =>
      Promise.resolve<Result<ReviewRunnerStartResult, CompositionRejection>>(
        options.started ?? {
          ok: true,
          value: { status: 'ready', components: COMPONENTS, previews: PREVIEWS },
        },
      ),
    ),
    stop: vi.fn(() => Promise.resolve()),
  };
  const previewOpen = vi.fn(() =>
    Promise.resolve(
      options.previewOpens === false
        ? { ok: false as const, error: { message: 'no preview' } }
        : { ok: true as const, value: undefined },
    ),
  );
  const preview = { open: previewOpen, close: vi.fn(() => Promise.resolve()) };
  const controller = createReviewController({
    exchange,
    docker: options.docker ?? (() => Promise.resolve(ok({ osType: 'windows', rootless: false }))),
    workspace,
    runner,
    preview,
    ...(options.authoring === undefined ? {} : { authoring: options.authoring }),
    ...(options.code === undefined ? {} : { code: options.code }),
    clock: { nowMs: () => NOW },
    schedule: (callback, delayMs) => {
      expect(delayMs).toBeGreaterThan(0);
      const timer = { callback, cancel: vi.fn() };
      timers.push(timer);
      return timer.cancel;
    },
    newReviewId: options.reviewIds ?? (() => 'review-1'),
    onWarning: () => undefined,
  });
  controller.onChange((view) => views.push(view));
  return { controller, exchange, workspace, runner, preview, previewOpen, views, timers };
}

async function readySetup() {
  const context = setup();
  const view = await context.controller.launch(CODE);
  expect(view.kind).toBe('ready');
  return context;
}

describe('review controller: exchange and state machine', () => {
  it('walks idle -> launching -> preparing -> starting -> ready and reports the package', async () => {
    const { controller, views } = setup();
    const view = await controller.launch(CODE);
    expect(views.map((entry) => entry.kind)).toEqual([
      'launching',
      'preparing',
      'starting',
      'ready',
    ]);
    expect(view).toMatchObject({
      kind: 'ready',
      attemptId: 'a-1001',
      submittedSha: 'abcdef0123456789abcdef0123456789abcdef01',
      files: 12,
      bytes: 2048,
      previewAvailable: true,
    });
    if (view.kind !== 'ready') return;
    expect(Date.parse(view.expiresAt)).toBe(NOW + 30 * 60 * 1000);
    expect(controller.logs().lines.some((line) => line.includes('a-1001'))).toBe(true);
  });

  it('never puts the review token in a view, a log or a run', async () => {
    const { controller, views } = await readySetup();
    controller.recordRun({
      runId: 'rr-1',
      alias: 'web',
      kind: 'RUN',
      command: 'npx ng serve',
      status: 'running',
    });
    const serialized = JSON.stringify({ views, logs: controller.logs(), view: controller.view() });
    expect(serialized).not.toContain('review-token-value');
  });

  it('presents a code to the server once, whatever happens to the review', async () => {
    const { controller, exchange } = setup();
    await controller.launch(CODE);
    await controller.stop();
    const second = await controller.launch(CODE);
    expect(second.kind).toBe('failed');
    if (second.kind !== 'failed') return;
    expect(second.reason).toBe('code-used');
    expect(exchange).toHaveBeenCalledTimes(1);
  });

  it('refuses a malformed code without calling the server', async () => {
    const { controller, exchange } = setup();
    const view = await controller.launch('not-a-code');
    expect(view.kind).toBe('failed');
    if (view.kind !== 'failed') return;
    expect(view.reason).toBe('invalid-code');
    expect(exchange).not.toHaveBeenCalled();
  });

  it('fails with an actionable message when Docker is not running, before exchanging', async () => {
    const { controller, exchange } = setup({
      docker: () =>
        Promise.resolve({
          ok: false,
          error:
            'Docker is not running. Start Docker Desktop (Windows or macOS) or the Docker service (Linux), wait until it reports it is running, and open the review link again.',
        }),
    });
    const view = await controller.launch(CODE);
    expect(view.kind).toBe('failed');
    if (view.kind !== 'failed') return;
    expect(view.reason).toBe('docker-unavailable');
    expect(view.message).toContain('Docker');
    expect(exchange).not.toHaveBeenCalled();
  });

  it('does not burn the code when Docker is not running', async () => {
    let dockerUp = false;
    const { controller, exchange } = setup({
      docker: () =>
        Promise.resolve(
          dockerUp
            ? ok({ osType: 'windows', rootless: false })
            : { ok: false, error: 'Docker is not running.' },
        ),
    });

    await controller.launch(CODE);
    dockerUp = true;
    const view = await controller.launch(CODE);

    expect(view.kind).toBe('ready');
    expect(exchange).toHaveBeenCalledTimes(1);
  });

  it('keeps one review at a time and never tears an open one down by a second link', async () => {
    const { controller, exchange, preview } = await readySetup();
    const second = await controller.launch('ABCD-EFGH');
    expect(second.kind).toBe('ready');
    expect(exchange).toHaveBeenCalledTimes(1);
    expect(preview.close).not.toHaveBeenCalled();
  });

  it('caps the TTL at four hours even when the server grants more', async () => {
    const { controller } = setup({
      exchange: () =>
        Promise.resolve(
          ok(exchangeOf({ expiresAt: new Date(NOW + 5 * 60 * 60 * 1000).toISOString() })),
        ),
    });
    const view = await controller.launch(CODE);
    if (view.kind !== 'ready') throw new Error('not ready');
    expect(Date.parse(view.expiresAt)).toBe(NOW + REVIEW_LIMITS.ttlMs);
  });

  it('stops the review by itself when the TTL is reached', async () => {
    const { controller, timers, workspace, runner, preview } = await readySetup();
    expect(timers).toHaveLength(2);
    timers[0]?.callback();
    await flush();
    expect(preview.close).toHaveBeenCalled();
    expect(runner.stop).toHaveBeenCalled();
    expect(workspace.cleanup).toHaveBeenCalledWith('review-1');
    expect(controller.view()).toEqual({ kind: 'stopped', reason: 'ttl' });
  });
});

describe('review controller: failures clean up', () => {
  it.each<[string, ReviewExchangeFailure, string]>([
    ['a used or expired code', { kind: 'problem', status: 410 }, 'exchange'],
    ['an unreachable server', { kind: 'network', timedOut: false }, 'network'],
    [
      'an unsupported stack',
      { kind: 'unsupported-stack', message: 'no runner' },
      'unsupported-stack',
    ],
  ])('reports %s and creates nothing', async (_label, failure, reason) => {
    const { controller, workspace, runner } = setup({
      exchange: () => Promise.resolve({ ok: false, error: failure }),
    });
    const view = await controller.launch(CODE);
    expect(view.kind).toBe('failed');
    if (view.kind !== 'failed') return;
    expect(view.reason).toBe(reason);
    expect(workspace.prepare).not.toHaveBeenCalled();
    expect(runner.start).not.toHaveBeenCalled();
  });

  it('cleans the workspace when the package cannot be extracted', async () => {
    const { controller, workspace, runner } = setup({
      prepared: {
        ok: false,
        error: { reason: 'integrity', message: 'The submission does not match the SHA-256.' },
      },
    });
    const view = await controller.launch(CODE);
    expect(view.kind).toBe('failed');
    if (view.kind !== 'failed') return;
    expect(view.reason).toBe('workspace');
    expect(runner.start).not.toHaveBeenCalled();
    expect(workspace.cleanup).toHaveBeenCalledWith('review-1');
  });

  it('stops what it started when a component does not become ready, and keeps their report', async () => {
    const { controller, workspace, runner, preview } = setup({
      started: {
        ok: true,
        value: {
          status: 'partial',
          components: [
            { alias: 'api', outcome: 'ready', ports: [{ containerPort: 8080, hostPort: 18080 }] },
            {
              alias: 'web',
              outcome: 'failed',
              reasonCode: 'not-ready',
              reason: 'The component did not become ready.',
              ports: [],
            },
          ],
          previews: [],
        },
      },
    });
    const view = await controller.launch(CODE);
    expect(view.kind).toBe('failed');
    if (view.kind !== 'failed') return;
    expect(view.reason).toBe('composition');
    expect(view.components?.map((component) => component.outcome)).toEqual(['ready', 'failed']);
    expect(runner.stop).toHaveBeenCalled();
    expect(preview.close).toHaveBeenCalled();
    expect(workspace.cleanup).toHaveBeenCalledWith('review-1');
  });

  it('reports a refused composition', async () => {
    const { controller } = setup({
      started: {
        ok: false,
        error: {
          code: 'missing-command',
          message: 'Component "api" has no persisted RUN command.',
        },
      },
    });
    const view = await controller.launch(CODE);
    expect(view.kind).toBe('failed');
    if (view.kind !== 'failed') return;
    expect(view.reason).toBe('composition');
  });

  it('does not fail the review when only the preview cannot be opened', async () => {
    const { controller } = setup({ previewOpens: false });
    const view = await controller.launch(CODE);
    expect(view.kind).toBe('ready');
  });
});

describe('review controller: preview and stop', () => {
  it('opens the preview of the declared route through the session network', async () => {
    const { previewOpen } = await readySetup();
    expect(previewOpen).toHaveBeenCalledWith(
      'review-1',
      [
        {
          alias: 'web',
          containerPort: 4200,
          internalNetwork: 'tpi-egi-review-1',
          path: '/',
          mode: 'BROWSER_DEV_SERVER',
          technology: 'Node',
        },
      ],
      { apiOrigin: 'http://127.0.0.1:18080' },
    );
  });

  it('reopens the preview on demand only while the review is ready', async () => {
    const { controller, previewOpen } = await readySetup();
    const calls = previewOpen.mock.calls.length;
    await controller.openPreview();
    expect(previewOpen).toHaveBeenCalledTimes(calls + 1);
    await controller.stop();
    await controller.openPreview();
    expect(previewOpen).toHaveBeenCalledTimes(calls + 1);
  });

  it('stops the composition and removes the labelled resources on close', async () => {
    const { controller, runner, preview, workspace } = await readySetup();
    const view = await controller.close();
    expect(view).toEqual({ kind: 'stopped', reason: 'user' });
    expect(preview.close).toHaveBeenCalled();
    expect(runner.stop).toHaveBeenCalled();
    expect(workspace.cleanup).toHaveBeenCalledWith('review-1');
  });

  it('is a no-op to stop a review that never started', async () => {
    const { controller, workspace } = setup();
    expect(await controller.stop()).toEqual({ kind: 'idle' });
    expect(workspace.cleanup).not.toHaveBeenCalled();
  });
});

describe('review controller: session lifecycle', () => {
  const SERVER_SESSION = {
    active: true,
    expiresAt: new Date(NOW + 2 * 60 * 60 * 1000).toISOString(),
    extendableAt: new Date(NOW + 105 * 60 * 1000).toISOString(),
    canExtend: false,
    maxExpiresAt: new Date(NOW + 4 * 60 * 60 * 1000).toISOString(),
  };
  const EXTENDED_SESSION = {
    ...SERVER_SESSION,
    expiresAt: new Date(NOW + 3 * 60 * 60 * 1000).toISOString(),
    extendableAt: new Date(NOW + 165 * 60 * 1000).toISOString(),
  };

  const authoringWith = (overrides: Partial<ReviewAuthoringPort> = {}): ReviewAuthoringPort => ({
    state: vi.fn(),
    session: vi.fn(() => Promise.resolve(SERVER_SESSION)),
    extend: vi.fn(() => Promise.resolve(EXTENDED_SESSION)),
    revoke: vi.fn(() => Promise.resolve()),
    addComment: vi.fn(),
    editComment: vi.fn(),
    deleteComment: vi.fn(),
    saveDraft: vi.fn(),
    ...overrides,
  });

  it('publishes the server lifecycle and keeps the token out of it', async () => {
    const session = vi.fn(() => Promise.resolve(SERVER_SESSION));
    const authoring = authoringWith({ session });
    const { controller } = setup({ authoring: () => authoring });
    await controller.launch(CODE);
    await flush();

    expect(session).toHaveBeenCalledTimes(1);
    expect(controller.session()).toEqual(SERVER_SESSION);
    expect(JSON.stringify(controller.session())).not.toContain('review-token');
  });

  it('extends the token and tells every listener', async () => {
    const extend = vi.fn(() => Promise.resolve(EXTENDED_SESSION));
    const authoring = authoringWith({ extend });
    const { controller } = setup({ authoring: () => authoring });
    await controller.launch(CODE);
    await flush();
    const seen: string[] = [];
    controller.onSessionChange((status) => seen.push(status.expiresAt ?? ''));

    const extended = await controller.extendSession();

    expect(extend).toHaveBeenCalledTimes(1);
    expect(extended).toEqual(EXTENDED_SESSION);
    expect(seen.at(-1)).toBe(EXTENDED_SESSION.expiresAt);
  });

  it('flushes the draft and revokes the token when the teacher stops the review', async () => {
    const order: string[] = [];
    const revoke = vi.fn(() => {
      order.push('revoke');
      return Promise.resolve();
    });
    const authoring = authoringWith({ revoke });
    const code = {
      open: vi.fn(() => Promise.resolve()),
      flush: vi.fn(() => {
        order.push('flush');
        return Promise.resolve();
      }),
      close: vi.fn(() => Promise.resolve()),
    };
    const { controller } = setup({ authoring: () => authoring, code });
    await controller.launch(CODE);
    await flush();

    await controller.stop('user');

    expect(order).toEqual(['flush', 'revoke']);
    expect(revoke).toHaveBeenCalledTimes(1);
    expect(controller.session().active).toBe(false);
  });
});

describe('review controller: boundaries', () => {
  it('exposes no submit, tutor or telemetry surface', () => {
    const { controller } = setup();
    expect(Object.keys(controller).sort()).toEqual([
      'close',
      'extendSession',
      'launch',
      'logs',
      'onChange',
      'onSessionChange',
      'onTestsChange',
      'openCode',
      'openPreview',
      'recordRun',
      'rejectLink',
      'session',
      'startTests',
      'stop',
      'tests',
      'view',
    ]);
  });

  it('stops a launch in flight at its next step and creates nothing after it', async () => {
    let resolveExchange!: (value: Awaited<ReturnType<ReviewExchangePort>>) => void;
    const exchange: ReviewExchangePort = () =>
      new Promise((resolve) => {
        resolveExchange = resolve;
      });
    const revoke = vi.fn(() => Promise.resolve());
    const authoring = {
      state: vi.fn(),
      session: vi.fn(),
      extend: vi.fn(),
      revoke,
      addComment: vi.fn(),
      editComment: vi.fn(),
      deleteComment: vi.fn(),
      saveDraft: vi.fn(),
    } satisfies ReviewAuthoringPort;
    const { controller, workspace, runner } = setup({
      exchange,
      authoring: () => authoring,
    });
    const launching = controller.launch(CODE);
    // Let the launch reach the exchange before stopping it.
    await flush();
    // The reviewer closes the app (or asks to stop) while the exchange is in flight.
    expect(await controller.stop()).toEqual({ kind: 'stopped', reason: 'user' });

    resolveExchange(ok(exchangeOf()));
    expect(await launching).toEqual({ kind: 'stopped', reason: 'user' });
    expect(workspace.prepare).not.toHaveBeenCalled();
    expect(runner.start).not.toHaveBeenCalled();
    // The token the server returned after the stop must not stay valid.
    expect(revoke).toHaveBeenCalledTimes(1);
  });

  it('allows a retry with the same code after a transient exchange failure', async () => {
    let attempt = 0;
    const exchange = vi.fn<ReviewExchangePort>(() => {
      attempt += 1;
      return Promise.resolve(
        attempt === 1 ? err({ kind: 'network', timedOut: true }) : ok(exchangeOf()),
      );
    });
    const { controller } = setup({ exchange });

    const first = await controller.launch(CODE);
    expect(first.kind).toBe('failed');
    if (first.kind === 'failed') expect(first.reason).toBe('network');

    const second = await controller.launch(CODE);
    expect(second.kind).toBe('ready');
    expect(exchange).toHaveBeenCalledTimes(2);
  });

  it('removes the workspace volume when the stop lands while it is being prepared', async () => {
    let resolvePrepare!: (value: Awaited<ReturnType<ReviewWorkspace['prepare']>>) => void;
    const context = setup();
    context.workspace.prepare.mockImplementation(
      () =>
        new Promise((resolve) => {
          resolvePrepare = resolve;
        }),
    );

    const launching = context.controller.launch(CODE);
    await flush();
    expect(context.workspace.prepare).toHaveBeenCalledTimes(1);

    expect(await context.controller.stop()).toEqual({ kind: 'stopped', reason: 'user' });
    // The first cleanup already ran with the session id; the stale branch has to clean again.
    expect(context.workspace.cleanup).toHaveBeenCalledWith('review-1');

    resolvePrepare({
      ok: true,
      value: {
        sessionId: 'review-1',
        attemptKey: 'a-review-1',
        volume: 'tpi-ws-a-review-1',
        files: 1,
        bytes: 2,
        entries: [],
      },
    });
    expect(await launching).toEqual({ kind: 'stopped', reason: 'user' });
    expect(context.workspace.cleanup).toHaveBeenCalledWith('review-1');
    expect(context.runner.start).not.toHaveBeenCalled();
  });

  it('does not fail a stopped review when its exchange fails afterwards', async () => {
    let resolveExchange!: (value: Awaited<ReturnType<ReviewExchangePort>>) => void;
    const exchange: ReviewExchangePort = () =>
      new Promise((resolve) => {
        resolveExchange = resolve;
      });
    const { controller } = setup({ exchange });
    const launching = controller.launch(CODE);
    await flush();
    await controller.stop();

    resolveExchange(err({ kind: 'network', timedOut: true }));
    expect(await launching).toEqual({ kind: 'stopped', reason: 'user' });
    expect(controller.view()).toEqual({ kind: 'stopped', reason: 'user' });
  });

  it('does not tear down a newer review when an older one finishes preparing', async () => {
    const ids = ['review-a', 'review-b'];
    let nextId = 0;
    let resolvePrepareA!: (value: Awaited<ReturnType<ReviewWorkspace['prepare']>>) => void;
    const exchange = vi.fn<ReviewExchangePort>((code) =>
      Promise.resolve(code === CODE ? ok(exchangeOf()) : ok(exchangeOf())),
    );
    const context = setup({ exchange, reviewIds: () => ids[nextId++] ?? 'review-b' });
    context.workspace.prepare.mockImplementation(
      (
        request: ReviewWorkspacePrepareRequest,
      ): Promise<Result<ReviewWorkspaceHandle, ReviewWorkspaceFailure>> =>
        request.sessionId === 'review-a'
          ? new Promise<Result<ReviewWorkspaceHandle, ReviewWorkspaceFailure>>((resolve) => {
              resolvePrepareA = resolve;
            })
          : Promise.resolve({
              ok: true,
              value: {
                sessionId: request.sessionId,
                attemptKey: request.attemptKey,
                volume: `tpi-ws-${request.sessionId}`,
                files: 1,
                bytes: 2,
                entries: [],
              },
            }),
    );

    const reviewA = context.controller.launch(CODE);
    await flush();
    await context.controller.stop();
    const reviewB = await context.controller.launch('ABCD-EFGH');
    expect(reviewB.kind).toBe('ready');
    const stopsBefore = context.runner.stop.mock.calls.length;

    resolvePrepareA({
      ok: true,
      value: {
        sessionId: 'review-a',
        attemptKey: 'a-review-a',
        volume: 'tpi-ws-a-review-a',
        files: 1,
        bytes: 2,
        entries: [],
      },
    });
    await reviewA;

    expect(context.controller.view().kind).toBe('ready');
    expect(context.workspace.cleanup).toHaveBeenCalledWith('review-a');
    expect(context.workspace.cleanup).not.toHaveBeenCalledWith('review-b');
    expect(context.runner.stop.mock.calls.length).toBe(stopsBefore);
  });

  it('reports a malformed link without touching an open review', async () => {
    const { controller, preview } = await readySetup();
    controller.rejectLink();
    expect(controller.view().kind).toBe('ready');
    expect(preview.close).not.toHaveBeenCalled();
  });

  it('keeps the runs of the review for the log panel', async () => {
    const { controller } = await readySetup();
    controller.recordRun({
      runId: 'rr-1',
      alias: 'api',
      kind: 'RUN',
      command: 'mvn spring-boot:run',
      status: 'finished',
      exitCode: 0,
      durationMs: 1200,
    });
    expect(controller.logs().runs).toEqual([
      {
        runId: 'rr-1',
        alias: 'api',
        command: 'mvn spring-boot:run',
        status: 'finished',
        exitCode: 0,
        durationMs: 1200,
      },
    ]);
  });

  it('stops even when a cleanup step fails, and warns instead of rejecting', async () => {
    const warnings: string[] = [];
    const timers: { callback: () => void; cancel: () => void }[] = [];
    const controller = createReviewController({
      exchange: () => Promise.resolve(ok(exchangeOf())),
      docker: () => Promise.resolve(ok({ osType: 'windows', rootless: false })),
      workspace: {
        prepare: () =>
          Promise.resolve({
            ok: true,
            value: {
              sessionId: 'review-1',
              attemptKey: 'a-review-1',
              volume: 'tpi-ws-a-review-1',
              files: 1,
              bytes: 2,
              entries: [],
            },
          }),
        cleanup: () =>
          // An engine that rejects with something that is not an Error: the controller's message
          // helper must still word a warning.
          // eslint-disable-next-line @typescript-eslint/prefer-promise-reject-errors
          Promise.reject('labels gone'),
      },
      runner: {
        start: () =>
          Promise.resolve({
            ok: true,
            value: { status: 'ready', components: COMPONENTS, previews: PREVIEWS },
          }),
        stop: () => Promise.reject(new Error('engine down')),
      },
      preview: {
        open: () => Promise.resolve({ ok: true, value: undefined }),
        close: () => Promise.reject(new Error('window gone')),
      },
      clock: { nowMs: () => NOW },
      schedule: (callback, delayMs) => {
        const timer = { callback, cancel: vi.fn() };
        timers.push(timer);
        expect(delayMs).toBeGreaterThan(0);
        return timer.cancel;
      },
      newReviewId: () => 'review-1',
      onWarning: (message) => warnings.push(message),
    });
    const unsubscribe = controller.onChange(() => undefined);
    await controller.launch(CODE);
    const closed = await controller.close();
    unsubscribe();
    expect(closed).toEqual({ kind: 'stopped', reason: 'user' });
    expect(warnings.join(' ')).toContain('engine down');
    expect(warnings.join(' ')).toContain('unknown error');
    expect(timers[0]?.cancel).toHaveBeenCalled();
  });

  it('records an update after a run and then forgets it when the review closes', async () => {
    const { controller } = await readySetup();
    controller.recordRun({
      runId: 'rr-1',
      alias: 'api',
      kind: 'RUN',
      command: 'mvn spring-boot:run',
      status: 'running',
    });
    expect(controller.logs().runs).toHaveLength(1);
    await controller.stop();
    expect(controller.logs().runs).toEqual([]);
  });

  it('closes a review whose preview was never opened, and reports a failed preview', async () => {
    const { controller, previewOpen } = await readySetup();
    previewOpen.mockResolvedValue({ ok: false, error: { message: 'preview refused' } });
    await controller.openPreview();
    expect(controller.logs().lines.some((line) => line.includes('preview refused'))).toBe(true);
  });
});

describe('review controller: engine acceptance', () => {
  it('refuses a rootless Linux engine until the gate passes', () => {
    const refused = reviewEngineAcceptance({ osType: 'linux', rootless: true });
    expect(refused.ok).toBe(false);
    if (refused.ok) return;
    expect(refused.error).toContain('rootless');
    expect(refused.error).toContain('not support');
  });

  it('accepts a rootful Linux engine', () => {
    expect(reviewEngineAcceptance({ osType: 'linux', rootless: false })).toEqual({
      ok: true,
      value: { osType: 'linux', rootless: false },
    });
  });

  it('accepts Docker Desktop, whose engine reports the Linux VM it runs (rootless false)', () => {
    // On Windows and macOS the engine is the Desktop VM: `osType: 'linux'`, never rootless.
    expect(reviewEngineAcceptance({ osType: 'linux', rootless: false })).toEqual({
      ok: true,
      value: { osType: 'linux', rootless: false },
    });
    expect(reviewEngineAcceptance({ osType: 'windows', rootless: false })).toEqual({
      ok: true,
      value: { osType: 'windows', rootless: false },
    });
  });

  it('accepts an engine that cannot say what it is, instead of refusing on a guess', () => {
    for (const osType of ['unknown', 'freebsd', '']) {
      const accepted = reviewEngineAcceptance({ osType, rootless: false });
      expect(accepted.ok, osType).toBe(true);
      if (accepted.ok) expect(accepted.value.osType).toBe(osType);
    }
  });
});

describe('review helpers', () => {
  it('maps the composition report to the component list of the screen', () => {
    expect(componentViewsOf(fixtureStack(), COMPONENTS)).toEqual([
      { alias: 'api', mode: 'HTTP_SERVICE', outcome: 'ready' },
      { alias: 'web', mode: 'BROWSER_DEV_SERVER', outcome: 'ready' },
    ]);
  });

  it('selects the declared preview route and the session internal network', () => {
    expect(reviewPreviewOf(fixtureStack(), PREVIEWS, 'review-1')).toEqual({
      alias: 'web',
      containerPort: 4200,
      internalNetwork: 'tpi-egi-review-1',
      path: '/',
      mode: 'BROWSER_DEV_SERVER',
      technology: 'Node',
    });
    // The composition may not report the preview (the backend omitted the flag in the port);
    // the declared dev server is the reviewer's preview target.
    expect(reviewPreviewOf(fixtureStack(), [], 'review-1')).toEqual({
      alias: 'web',
      containerPort: 4200,
      internalNetwork: 'tpi-egi-review-1',
      path: '/',
      mode: 'BROWSER_DEV_SERVER',
      technology: 'Node',
    });
  });

  it('prefers the frontend dev server when a backend is reported first', () => {
    expect(
      reviewPreviewOf(
        fixtureStack(),
        [
          { alias: 'api', containerPort: 8080 },
          { alias: 'web', containerPort: 4200 },
        ],
        'review-1',
      ),
    ).toEqual({
      alias: 'web',
      containerPort: 4200,
      internalNetwork: 'tpi-egi-review-1',
      path: '/',
      mode: 'BROWSER_DEV_SERVER',
      technology: 'Node',
    });
  });

  it('words the exchange failures without echoing the code', () => {
    const described = describeExchangeFailure({ kind: 'problem', status: 429, retryAfterSec: 20 });
    expect(described.reason).toBe('exchange');
    expect(described.message).toContain('20');
    expect(described.message).not.toContain(CODE);
  });
});
