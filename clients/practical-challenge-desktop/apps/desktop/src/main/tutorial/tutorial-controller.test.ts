import { describe, expect, it, vi } from 'vitest';
import {
  provisionFailure,
  type ImageProvisionerPort,
  type PreparedWorkspace,
  type ProvisionOutcome,
} from '@tpi/core';
import type { Digest, RunEvent } from '@tpi/contracts';
import type { ImageLock, ImageLockEntry } from '../image-lock';
import type { IdeController, IdeLaunchResult, IdePrepareResult } from '../ide-controller';
import type { TutorialCleaner, TutorialCleanupReport } from './tutorial-cleanup';
import { isTutorialSessionId, newTutorialIds, type TutorialIds } from './tutorial-ids';
import { ToolchainCatalogError, type ToolchainCatalogResult } from './toolchain-catalog';
import {
  createTutorialController,
  type TutorialControllerDeps,
  type TutorialSessionKind,
} from './tutorial-controller';
import type { TutorialView } from './tutorial-view';

const HEX = '0123456789ab';
const SESSION = `tpi-tutorial-${HEX}`;
const ATTEMPT = `a-tutorial-${HEX}`;
const VOLUME = `tpi-ws-a-tutorial-${HEX}`;
const digest = (char: string): Digest => `sha256:${char.repeat(64)}`;

function lockOf(): ImageLock {
  const entry = (repository: string, char: string, sizeBytes?: number): ImageLockEntry => ({
    repository,
    digest: digest(char),
    platforms: ['linux/amd64'],
    ...(sizeBytes === undefined ? {} : { sizeBytes }),
  });
  return {
    schema: 1,
    lockId: 'test',
    stub: false,
    source: { commit: 'abc', run: 'https://ci.example.test/run/1' },
    images: {
      ide: entry('ghcr.io/org/ide', '1', 1_000_000_000),
      editorGateway: entry('ghcr.io/org/gateway', '2'),
      egressProxy: entry('ghcr.io/org/proxy', '3'),
    },
    mirrors: [],
    prefetch: [],
  };
}

function catalogOf(
  options: {
    node?: boolean;
    csharp?: boolean;
    javaReady?: boolean;
  } = {},
): ToolchainCatalogResult {
  return {
    source: 'backend',
    entries: {
      java:
        options.javaReady === false
          ? { family: 'java', status: 'not-configured' }
          : { family: 'java', status: 'ready', imageRef: `maven@${digest('4')}` },
      node: options.node
        ? { family: 'node', status: 'ready', imageRef: `node@${digest('5')}` }
        : { family: 'node', status: 'not-configured' },
      csharp: options.csharp
        ? { family: 'csharp', status: 'ready', imageRef: `dotnet@${digest('6')}` }
        : { family: 'csharp', status: 'not-configured' },
    },
  };
}

interface SessionState {
  kind: TutorialSessionKind;
  restored: Promise<void>;
}

const unpairedState = (): SessionState => ({ kind: 'unpaired', restored: Promise.resolve() });

function deferred<T = void>(): { promise: Promise<T>; resolve: (value: T) => void } {
  let resolve: (value: T) => void = () => undefined;
  const promise = new Promise<T>((done) => {
    resolve = done;
  });
  return { promise, resolve };
}

/** The final view of a run in which nobody ran the sample's tests. */
const finishedOf = (
  families: readonly ('java' | 'node' | 'csharp')[],
  omitted: readonly ('java' | 'node' | 'csharp')[],
  extra: { javaAvailable?: boolean; testsVerified?: boolean } = {},
): TutorialView => ({
  kind: 'finished',
  families: [...families],
  omitted: [...omitted],
  javaAvailable: extra.javaAvailable ?? true,
  testsVerified: extra.testsVerified ?? false,
});

const tick = (): Promise<void> => new Promise((done) => setTimeout(done, 0));

const READY_PREPARE: IdePrepareResult = {
  status: { state: 'starting', step: 'workspace' },
  workspace: {} as PreparedWorkspace,
};
const RUNNING_LAUNCH: IdeLaunchResult = {
  status: { state: 'running', url: 'http://127.0.0.1:1', port: 1 },
};
const cleanupReport = (sessionId: string): TutorialCleanupReport => ({
  sessionId,
  removed: { containers: 0, networks: 0, volumes: 0 },
  failures: [],
});
const NOTHING_RECOVERED = {
  sessionsCleaned: 0,
  removed: { containers: 0, networks: 0, volumes: 0 },
  failures: [],
};
/** An ensure that waits until the run aborts, then reports the cancellation. */
const waitsForAbort: ImageProvisionerPort['ensure'] = (_images, { signal }) =>
  new Promise((resolve) => {
    signal.onAbort(() => {
      resolve({ kind: 'failed', failure: { reason: 'cancelled' }, ensured: [] });
    });
  });

interface Overrides {
  catalog?: () => Promise<ToolchainCatalogResult>;
  lock?: TutorialControllerDeps['lock'];
  ensure?: ImageProvisionerPort['ensure'];
  prepare?: IdeController['prepare'];
  launch?: IdeController['launch'];
  close?: IdeController['close'];
  sample?: TutorialControllerDeps['provisionSample'];
  cleanup?: TutorialCleaner['cleanup'];
  recover?: TutorialCleaner['recoverLeftovers'];
  newIds?: () => TutorialIds;
}

function harness(over: Overrides = {}, state: SessionState = unpairedState()) {
  const views: TutorialView[] = [];
  const logs: string[] = [];
  const calls: string[] = [];

  const mocks = {
    catalog: vi.fn(
      over.catalog ??
        (() => {
          calls.push('catalog');
          return Promise.resolve(catalogOf());
        }),
    ),
    ensure: vi.fn<ImageProvisionerPort['ensure']>(
      over.ensure ??
        ((_images, options) => {
          calls.push('ensure');
          options.onProgress({ done: 0, total: 4 });
          options.onProgress({ done: 1, total: 4, current: 'ide' });
          return Promise.resolve({ kind: 'ensured' as const, images: [] });
        }),
    ),
    prepare: vi.fn<IdeController['prepare']>(
      over.prepare ??
        (() => {
          calls.push('prepare');
          return Promise.resolve(READY_PREPARE);
        }),
    ),
    launch: vi.fn<IdeController['launch']>(
      over.launch ??
        (() => {
          calls.push('launch');
          return Promise.resolve(RUNNING_LAUNCH);
        }),
    ),
    close: vi.fn<IdeController['close']>(
      over.close ??
        (() => {
          calls.push('close');
          return Promise.resolve({ state: 'idle' as const });
        }),
    ),
    sample: vi.fn<TutorialControllerDeps['provisionSample']>(
      over.sample ??
        (() => {
          calls.push('sample');
          return Promise.resolve<ProvisionOutcome>({ kind: 'provisioned' });
        }),
    ),
    cleanup: vi.fn<TutorialCleaner['cleanup']>(
      over.cleanup ??
        ((sessionId) => {
          calls.push('cleanup');
          return Promise.resolve(cleanupReport(sessionId));
        }),
    ),
    recover: vi.fn<TutorialCleaner['recoverLeftovers']>(
      over.recover ??
        (() => {
          calls.push('recover');
          return Promise.resolve(NOTHING_RECOVERED);
        }),
    ),
  };

  const deps: TutorialControllerDeps = {
    session: {
      restored: () => {
        calls.push('restored');
        return state.restored;
      },
      kind: () => state.kind,
    },
    catalog: mocks.catalog,
    lock: over.lock ?? lockOf(),
    imageProvisioner: { ensure: mocks.ensure },
    ide: { prepare: mocks.prepare, launch: mocks.launch, close: mocks.close },
    provisionSample: mocks.sample,
    cleaner: {
      cleanup: mocks.cleanup,
      recoverLeftovers: mocks.recover,
      scanLeftovers: vi.fn(),
    } as unknown as TutorialCleaner,
    newIds: over.newIds ?? (() => newTutorialIds(() => HEX)),
    publish: (view) => {
      views.push(view);
    },
    log: (message) => {
      logs.push(message);
    },
    quit: () => {
      calls.push('quit');
    },
  };

  return { deps, state, views, logs, calls, mocks, controller: createTutorialController(deps) };
}

describe('tutorial controller: happy path', () => {
  it('runs the whole tutorial in order and ends finished with the plan families', async () => {
    const h = harness();
    const c = h.controller;

    await c.open();
    expect(c.view()).toMatchObject({
      kind: 'review',
      plan: { javaAvailable: true, includeNodeAndCsharp: true, omitted: ['node', 'csharp'] },
    });
    await c.accept();
    expect(c.view()).toEqual({ kind: 'editor', testsPassed: false });
    await c.finishEditor();
    expect(c.view()).toEqual(finishedOf(['java'], ['node', 'csharp']));

    expect(h.calls).toEqual([
      'restored',
      'recover',
      'catalog',
      'restored',
      'ensure',
      'prepare',
      'sample',
      'launch',
      'close',
      'cleanup',
    ]);
    expect(h.mocks.prepare.mock.calls[0]?.[0]).toMatchObject({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
    });
    expect(h.mocks.sample.mock.calls[0]?.[0]).toMatchObject({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
      workspaceVolume: VOLUME,
    });
    expect(h.mocks.launch.mock.calls[0]?.[0]).toMatchObject({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
    });
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
    for (const [sessionId] of h.mocks.cleanup.mock.calls) {
      expect(isTutorialSessionId(sessionId)).toBe(true);
    }
    expect(h.views.map((view) => view.kind)).toEqual([
      'unavailable',
      'review',
      'unavailable',
      'downloading',
      'downloading',
      'downloading',
      'preparing',
      'preparing',
      'preparing',
      'editor',
      'cleaning',
      'finished',
    ]);
    expect(h.views).toContainEqual({
      kind: 'downloading',
      done: 1,
      total: 4,
      current: 'ide',
      cancelling: false,
    });
  });

  it('lists the review images by role and sums their sizes', async () => {
    const h = harness();
    await h.controller.open();
    const view = h.controller.view();
    if (view.kind !== 'review') throw new Error('expected review');
    expect(view.plan.images.map((image) => image.role)).toEqual([
      'ide',
      'editor-gateway',
      'egress-proxy',
      'toolchain',
    ]);
    expect(view.plan.totalBytes).toBe(
      view.plan.images.reduce((sum, image) => sum + image.sizeBytes, 0),
    );
  });
});

describe('tutorial controller: Node and C# checkbox', () => {
  it('adds Node and C# when the backend declares them and the box is ticked', async () => {
    const h = harness({ catalog: () => Promise.resolve(catalogOf({ node: true, csharp: true })) });
    const c = h.controller;
    await c.open();
    expect(c.view()).toMatchObject({
      kind: 'review',
      plan: { omitted: [], includeNodeAndCsharp: true },
    });
    await c.accept();
    await c.finishEditor();
    expect(c.view()).toEqual(finishedOf(['java', 'node', 'csharp'], []));
  });

  it('pulls only the Java toolchain when the student unticks the box', async () => {
    const h = harness({ catalog: () => Promise.resolve(catalogOf({ node: true, csharp: true })) });
    const c = h.controller;
    await c.open();
    await c.setIncludeNodeAndCsharp(false);
    expect(c.view()).toMatchObject({
      kind: 'review',
      plan: { includeNodeAndCsharp: false, omitted: [] },
    });
    const view = c.view();
    if (view.kind !== 'review') throw new Error('expected review');
    expect(view.plan.images).toHaveLength(4);
    await c.accept();
    await c.finishEditor();
    expect(c.view()).toEqual(finishedOf(['java'], []));
  });

  it('tells each toolchain image apart by its family, in the order of the plan', async () => {
    const h = harness({ catalog: () => Promise.resolve(catalogOf({ node: true, csharp: true })) });
    await h.controller.open();
    const view = h.controller.view();
    if (view.kind !== 'review') throw new Error('expected review');
    expect(view.plan.images.map((image) => image.family)).toEqual([
      undefined,
      undefined,
      undefined,
      'java',
      'node',
      'csharp',
    ]);
  });

  it('ignores the checkbox outside the review screen', async () => {
    const h = harness();
    await h.controller.setIncludeNodeAndCsharp(false);
    expect(h.controller.view()).toEqual({ kind: 'idle' });
    expect(h.mocks.catalog).not.toHaveBeenCalled();
  });
});

describe('tutorial controller: session exclusion', () => {
  it.each(['pairing', 'blocked', 'active', 'lost'] as const)(
    'refuses open while the session is %s, without doing anything else',
    async (kind) => {
      const h = harness({}, { kind, restored: Promise.resolve() });
      await h.controller.open();
      expect(h.controller.view()).toEqual({ kind: 'unavailable', reason: 'session' });
      expect(h.mocks.recover).not.toHaveBeenCalled();
      expect(h.mocks.catalog).not.toHaveBeenCalled();
      expect(h.mocks.ensure).not.toHaveBeenCalled();
    },
  );

  it('refuses accept when the session becomes active after the review', async () => {
    const state = unpairedState();
    const h = harness({}, state);
    await h.controller.open();
    state.kind = 'active';
    await h.controller.accept();
    expect(h.controller.view()).toEqual({ kind: 'unavailable', reason: 'session' });
    expect(h.mocks.ensure).not.toHaveBeenCalled();
    expect(h.mocks.prepare).not.toHaveBeenCalled();
    expect(h.mocks.cleanup).not.toHaveBeenCalled();
  });

  it('does nothing on accept outside the review screen', async () => {
    const h = harness();
    await h.controller.accept();
    expect(h.controller.view()).toEqual({ kind: 'idle' });
    expect(h.mocks.ensure).not.toHaveBeenCalled();
  });

  it('waits for the saved session to be restored before deciding', async () => {
    const restored = deferred();
    const h = harness({}, { kind: 'unpaired', restored: restored.promise });
    const opening = h.controller.open();
    expect(h.controller.view()).toEqual({ kind: 'unavailable', reason: 'restoring' });
    expect(h.mocks.recover).not.toHaveBeenCalled();
    restored.resolve();
    await opening;
    expect(h.controller.view().kind).toBe('review');
  });

  it('aborts a download when the session changes, cleans only its own session and never closes the IDE', async () => {
    const state = unpairedState();
    const ensure = vi.fn<ImageProvisionerPort['ensure']>(waitsForAbort);
    const h = harness({ ensure }, state);
    const c = h.controller;
    await c.open();
    const accepted = c.accept();
    await vi.waitFor(() => {
      expect(ensure).toHaveBeenCalled();
    });

    state.kind = 'pairing';
    await c.onSessionChanged();
    await accepted;

    expect(c.view()).toEqual({ kind: 'unavailable', reason: 'session' });
    expect(ensure.mock.calls[0]?.[1].signal.aborted).toBe(true);
    expect(h.mocks.prepare).not.toHaveBeenCalled();
    expect(h.mocks.launch).not.toHaveBeenCalled();
    expect(h.mocks.close).not.toHaveBeenCalled();
    expect(h.mocks.cleanup).toHaveBeenCalledTimes(1);
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
  });

  it('notices a session change between stages even without a notification', async () => {
    const state = unpairedState();
    const ensure = vi.fn<ImageProvisionerPort['ensure']>(() => {
      state.kind = 'active';
      return Promise.resolve({ kind: 'ensured' as const, images: [] });
    });
    const h = harness({ ensure }, state);
    await h.controller.open();
    await h.controller.accept();
    expect(h.controller.view()).toEqual({ kind: 'unavailable', reason: 'session' });
    expect(h.mocks.prepare).not.toHaveBeenCalled();
    expect(h.mocks.close).not.toHaveBeenCalled();
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
  });

  it('closes the IDE it launched when the session changes while the editor is open', async () => {
    const state = unpairedState();
    const h = harness({}, state);
    const c = h.controller;
    await c.open();
    await c.accept();
    expect(c.view()).toEqual({ kind: 'editor', testsPassed: false });

    state.kind = 'active';
    await c.onSessionChanged();

    expect(c.view()).toEqual({ kind: 'unavailable', reason: 'session' });
    expect(h.mocks.close).toHaveBeenCalledTimes(1);
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
  });

  it('waits for a launch in progress, then closes the IDE it started', async () => {
    const state = unpairedState();
    const gate = deferred<IdeLaunchResult>();
    const h = harness({ launch: vi.fn(() => gate.promise) }, state);
    const c = h.controller;
    await c.open();
    const accepted = c.accept();
    await vi.waitFor(() => {
      expect(h.mocks.launch).toHaveBeenCalled();
    });

    state.kind = 'lost';
    const changed = c.onSessionChanged();
    expect(h.mocks.close).not.toHaveBeenCalled();
    gate.resolve(RUNNING_LAUNCH);
    await changed;
    await accepted;

    expect(h.mocks.close).toHaveBeenCalledTimes(1);
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
    expect(c.view()).toEqual({ kind: 'unavailable', reason: 'session' });
  });

  it('does not launch the IDE when the session changes during the sample', async () => {
    const state = unpairedState();
    const gate = deferred<ProvisionOutcome>();
    const h = harness({ sample: vi.fn(() => gate.promise) }, state);
    const c = h.controller;
    await c.open();
    const accepted = c.accept();
    await vi.waitFor(() => {
      expect(h.mocks.sample).toHaveBeenCalled();
    });

    state.kind = 'pairing';
    const changed = c.onSessionChanged();
    gate.resolve({ kind: 'provisioned' });
    await changed;
    await accepted;

    expect(h.mocks.launch).not.toHaveBeenCalled();
    expect(h.mocks.close).toHaveBeenCalled();
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
    expect(c.view()).toEqual({ kind: 'unavailable', reason: 'session' });
  });

  it('whenIdle resolves only after the teardown has finished', async () => {
    const state = unpairedState();
    const cleanupGate = deferred<TutorialCleanupReport>();
    const ensure = vi.fn<ImageProvisionerPort['ensure']>(waitsForAbort);
    const h = harness({ ensure, cleanup: vi.fn(() => cleanupGate.promise) }, state);
    const c = h.controller;
    await c.open();
    const accepted = c.accept();
    await vi.waitFor(() => {
      expect(ensure).toHaveBeenCalled();
    });

    state.kind = 'pairing';
    void c.onSessionChanged();
    let idle = false;
    const waiting = c.whenIdle().then(() => {
      idle = true;
    });
    await tick();
    expect(idle).toBe(false);
    cleanupGate.resolve(cleanupReport(SESSION));
    await waiting;
    await accepted;
    expect(idle).toBe(true);
    expect(c.view()).toEqual({ kind: 'unavailable', reason: 'session' });
  });

  it('shows the session notice when the session changes on the review screen', async () => {
    const state = unpairedState();
    const h = harness({}, state);
    await h.controller.open();
    state.kind = 'pairing';
    await h.controller.onSessionChanged();
    expect(h.controller.view()).toEqual({ kind: 'unavailable', reason: 'session' });
    expect(h.mocks.cleanup).not.toHaveBeenCalled();
  });
});

describe('tutorial controller: failures', () => {
  it.each([
    ['network', true],
    ['pull-timeout', true],
    ['registry-unavailable', true],
    ['daemon-unavailable', true],
    ['disk-full', true],
    ['image-not-found', false],
    ['digest-mismatch', false],
    ['docker-permission', false],
    ['internal', false],
  ] as const)(
    'a download failure (%s) ends failed with retry=%s and never touches the IDE',
    async (reason, retry) => {
      const ensure = vi.fn<ImageProvisionerPort['ensure']>(() =>
        Promise.resolve({
          kind: 'failed' as const,
          failure: { reason: reason },
          ensured: [],
        }),
      );
      const h = harness({ ensure });
      await h.controller.open();
      await h.controller.accept();
      expect(h.controller.view()).toEqual({ kind: 'failed', reason, retry });
      expect(h.mocks.prepare).not.toHaveBeenCalled();
      expect(h.mocks.launch).not.toHaveBeenCalled();
      expect(h.mocks.close).not.toHaveBeenCalled();
      expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
    },
  );

  it('a sample failure ends failed with its own reason and no IDE close', async () => {
    const h = harness({ sample: () => Promise.resolve(provisionFailure('workspace-conflict')) });
    await h.controller.open();
    await h.controller.accept();
    expect(h.controller.view()).toEqual({
      kind: 'failed',
      reason: 'workspace-conflict',
      retry: false,
    });
    expect(h.mocks.launch).not.toHaveBeenCalled();
    expect(h.mocks.close).toHaveBeenCalled();
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
  });

  it('treats an already-present sample as success', async () => {
    const h = harness({ sample: () => Promise.resolve({ kind: 'already-present' as const }) });
    await h.controller.open();
    await h.controller.accept();
    expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: false });
  });

  it('a failed workspace prepare ends failed and closes its private IDE', async () => {
    const h = harness({
      prepare: () => Promise.resolve({ status: { state: 'error' as const, message: 'x' } }),
    });
    await h.controller.open();
    await h.controller.accept();
    expect(h.controller.view()).toEqual({
      kind: 'failed',
      reason: 'ide-prepare-failed',
      retry: true,
    });
    expect(h.mocks.launch).not.toHaveBeenCalled();
    expect(h.mocks.close).toHaveBeenCalled();
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
  });

  it('a failed launch ends failed and closes the IDE it started', async () => {
    const h = harness({
      launch: () => Promise.resolve({ status: { state: 'error' as const, message: 'x' } }),
    });
    await h.controller.open();
    await h.controller.accept();
    expect(h.controller.view()).toEqual({
      kind: 'failed',
      reason: 'ide-launch-failed',
      retry: true,
    });
    expect(h.mocks.close).toHaveBeenCalledTimes(1);
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
  });

  it('a lock that cannot be used fails open without retry', async () => {
    const h = harness({ lock: { ok: false, error: ['bad lock'] } });
    await h.controller.open();
    expect(h.controller.view()).toEqual({ kind: 'failed', reason: 'lock-unusable', retry: false });
  });

  it('a catalog that cannot be read fails open with a retry, and nothing is downloaded', async () => {
    const h = harness({
      catalog: () => Promise.reject(new ToolchainCatalogError('status', 'no answer')),
    });
    await h.controller.open();
    expect(h.controller.view()).toEqual({
      kind: 'failed',
      reason: 'catalog-unavailable',
      retry: true,
    });
    expect(h.logs.some((line) => line.includes('(status)'))).toBe(true);
    expect(h.mocks.ensure).not.toHaveBeenCalled();
  });

  it('retrying a failed catalog reads it again and reaches the review', async () => {
    let attempts = 0;
    const h = harness({
      catalog: () => {
        attempts += 1;
        return attempts === 1
          ? Promise.reject(new ToolchainCatalogError('timeout', 'slow'))
          : Promise.resolve(catalogOf());
      },
    });
    await h.controller.open();
    expect(h.controller.view().kind).toBe('failed');
    await h.controller.open();
    expect(h.controller.view().kind).toBe('review');
    expect(attempts).toBe(2);
  });

  it('without Java the review says so, and accepting downloads the images but runs no sample', async () => {
    const h = harness({
      catalog: () => Promise.resolve(catalogOf({ javaReady: false, node: true })),
    });
    await h.controller.open();
    expect(h.controller.view()).toMatchObject({
      kind: 'review',
      plan: { javaAvailable: false, omitted: ['csharp'] },
    });
    await h.controller.accept();
    expect(h.mocks.ensure).toHaveBeenCalledTimes(1);
    const pulled = h.mocks.ensure.mock.calls[0]?.[0].map((image) => image.reference) ?? [];
    expect(pulled.some((reference) => reference.startsWith('maven@'))).toBe(false);
    expect(pulled).toContain(`node@${digest('5')}`);
    expect(h.mocks.prepare).not.toHaveBeenCalled();
    expect(h.mocks.sample).not.toHaveBeenCalled();
    expect(h.mocks.launch).not.toHaveBeenCalled();
    expect(h.controller.view()).toEqual(
      finishedOf(['node'], ['csharp'], { javaAvailable: false, testsVerified: false }),
    );
  });

  it('a Docker cleanup failure never ends as finished: it ends as cleanup pending', async () => {
    const h = harness({
      cleanup: () => Promise.reject(new Error('docker said: secret stack trace')),
    });
    await h.controller.open();
    await h.controller.accept();
    await h.controller.finishEditor();
    expect(h.controller.view()).toEqual({
      kind: 'cleanup-pending',
      summary: {
        families: ['java'],
        omitted: ['node', 'csharp'],
        javaAvailable: true,
        testsVerified: false,
      },
    });
    expect(h.views.some((view) => view.kind === 'finished')).toBe(false);
    expect(h.logs.some((line) => line.includes('tutorial cleanup'))).toBe(true);
    expect(JSON.stringify(h.controller.view())).not.toContain('secret');
  });

  it('a cleanup report with failures ends as cleanup pending and logs them', async () => {
    const h = harness({
      cleanup: (sessionId) =>
        Promise.resolve({
          ...cleanupReport(sessionId),
          failures: [{ sessionId, kind: 'volume', name: VOLUME, message: 'busy' }],
        }),
    });
    await h.controller.open();
    await h.controller.accept();
    await h.controller.finishEditor();
    expect(h.controller.view().kind).toBe('cleanup-pending');
    expect(h.logs.some((line) => line.includes('1 failure'))).toBe(true);
  });

  it('an IDE that does not close ends as cleanup pending even if the cleanup went well', async () => {
    const h = harness({
      close: () => Promise.resolve({ state: 'error', message: 'stuck' } as never),
    });
    await h.controller.open();
    await h.controller.accept();
    await h.controller.finishEditor();
    expect(h.controller.view().kind).toBe('cleanup-pending');
  });

  it('retrying the cleanup shows the final screen only once it worked', async () => {
    let failing = true;
    const h = harness({
      cleanup: (sessionId) =>
        failing ? Promise.reject(new Error('busy')) : Promise.resolve(cleanupReport(sessionId)),
    });
    await h.controller.open();
    await h.controller.accept();
    await h.controller.finishEditor();
    await h.controller.retryCleanup();
    expect(h.controller.view().kind).toBe('cleanup-pending');
    failing = false;
    await h.controller.retryCleanup();
    expect(h.controller.view()).toEqual(finishedOf(['java'], ['node', 'csharp']));
    // The IDE had closed the first time: it is not closed again.
    expect(h.mocks.close).toHaveBeenCalledTimes(1);
  });

  it('a real session is held back while the cleanup is pending and goes on once it worked', async () => {
    let failing = true;
    const h = harness({
      close: () =>
        Promise.resolve(
          failing ? ({ state: 'error', message: 'stuck' } as never) : { state: 'idle' as const },
        ),
      cleanup: (sessionId) =>
        failing ? Promise.reject(new Error('busy')) : Promise.resolve(cleanupReport(sessionId)),
    });
    await h.controller.open();
    await h.controller.accept();
    await h.controller.finishEditor();
    expect(h.controller.view().kind).toBe('cleanup-pending');
    // whenIdle only waits for work in flight: it does not hold the real session back.
    await h.controller.whenIdle();

    let released = false;
    const ready = h.controller.whenReadyForSession().then(() => {
      released = true;
    });
    // It retried the cleanup by itself, it still fails, so the real session keeps waiting.
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(released).toBe(false);
    expect(h.mocks.cleanup.mock.calls.length).toBeGreaterThan(1);

    failing = false;
    await h.controller.retryCleanup();
    await ready;
    expect(released).toBe(true);
    expect(h.controller.view().kind).toBe('finished');
  });

  it('a real session is released when the student leaves a pending cleanup with the IDE closed', async () => {
    const h = harness({ cleanup: () => Promise.reject(new Error('busy')) });
    await h.controller.open();
    await h.controller.accept();
    await h.controller.finishEditor();
    let released = false;
    const ready = h.controller.whenReadyForSession().then(() => {
      released = true;
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(released).toBe(false);
    await h.controller.leave();
    await ready;
    expect(released).toBe(true);
    expect(h.controller.view()).toEqual({ kind: 'idle' });
  });

  it('leaving does not release a real session while the tutorial IDE could not be closed', async () => {
    let stuck = true;
    const h = harness({
      close: () =>
        Promise.resolve(
          stuck ? ({ state: 'error', message: 'stuck' } as never) : { state: 'idle' as const },
        ),
    });
    await h.controller.open();
    await h.controller.accept();
    await h.controller.finishEditor();
    let released = false;
    const ready = h.controller.whenReadyForSession().then(() => {
      released = true;
    });
    await h.controller.leave();
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(h.controller.view().kind).toBe('cleanup-pending');
    expect(released).toBe(false);

    stuck = false;
    await h.controller.leave();
    await ready;
    expect(released).toBe(true);
    expect(h.controller.view()).toEqual({ kind: 'idle' });
  });

  it('retrying the cleanup does nothing outside cleanup pending', async () => {
    const h = harness();
    await h.controller.open();
    await h.controller.retryCleanup();
    expect(h.controller.view().kind).toBe('review');
    expect(h.mocks.cleanup).not.toHaveBeenCalled();
  });

  it('a foreign session id is refused before any port or cleaner sees it', async () => {
    const h = harness({
      newIds: () => ({ sessionId: 's-abc', attemptKey: 'a-1', workspaceVolume: 'tpi-ws-a-1' }),
    });
    await h.controller.open();
    await h.controller.accept();
    expect(h.controller.view()).toEqual({ kind: 'failed', reason: 'internal', retry: false });
    expect(h.mocks.ensure).not.toHaveBeenCalled();
    expect(h.mocks.cleanup).not.toHaveBeenCalled();
  });
});

describe('tutorial controller: cancel', () => {
  it('cancelling a download shows cancelling, then goes idle after cleaning', async () => {
    const ensure = vi.fn<ImageProvisionerPort['ensure']>((images, options) => {
      options.onProgress({ done: 1, total: 4, current: 'ide' });
      return waitsForAbort(images, options);
    });
    const h = harness({ ensure });
    const c = h.controller;
    await c.open();
    const accepted = c.accept();
    await vi.waitFor(() => {
      expect(ensure).toHaveBeenCalled();
    });

    const cancelled = c.cancel();
    expect(c.view()).toEqual({
      kind: 'downloading',
      done: 1,
      total: 4,
      current: 'ide',
      cancelling: true,
    });
    await cancelled;
    await accepted;

    expect(c.view()).toEqual({ kind: 'idle' });
    expect(h.mocks.prepare).not.toHaveBeenCalled();
    expect(h.mocks.close).not.toHaveBeenCalled();
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
  });

  it('cancelling during preparing goes idle without launching the IDE', async () => {
    const gate = deferred<ProvisionOutcome>();
    const h = harness({ sample: () => gate.promise });
    const c = h.controller;
    await c.open();
    const accepted = c.accept();
    await vi.waitFor(() => {
      expect(h.mocks.sample).toHaveBeenCalled();
    });

    const cancelled = c.cancel();
    gate.resolve(provisionFailure('cancelled'));
    await cancelled;
    await accepted;

    expect(c.view()).toEqual({ kind: 'idle' });
    expect(h.mocks.launch).not.toHaveBeenCalled();
    expect(h.mocks.close).toHaveBeenCalled();
    expect(h.mocks.cleanup).toHaveBeenCalledWith(SESSION);
  });

  it('cancel does nothing on the review screen', async () => {
    const h = harness();
    await h.controller.open();
    await h.controller.cancel();
    expect(h.controller.view().kind).toBe('review');
    expect(h.mocks.cleanup).not.toHaveBeenCalled();
  });

  it('cancel does nothing once the editor is open', async () => {
    const h = harness();
    await h.controller.open();
    await h.controller.accept();
    await h.controller.cancel();
    expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: false });
    expect(h.mocks.close).not.toHaveBeenCalled();
  });

  it('a second accept while the first runs does not duplicate the work', async () => {
    const h = harness();
    await h.controller.open();
    await Promise.all([h.controller.accept(), h.controller.accept()]);
    expect(h.mocks.ensure).toHaveBeenCalledTimes(1);
    expect(h.mocks.prepare).toHaveBeenCalledTimes(1);
    expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: false });
  });

  it('open is ignored while a run is in progress', async () => {
    const gate = deferred<ProvisionOutcome>();
    const h = harness({ sample: () => gate.promise });
    const c = h.controller;
    await c.open();
    const accepted = c.accept();
    await vi.waitFor(() => {
      expect(h.mocks.sample).toHaveBeenCalled();
    });

    await c.open();
    expect(h.mocks.recover).toHaveBeenCalledTimes(1);
    expect(h.mocks.ensure).toHaveBeenCalledTimes(1);

    gate.resolve({ kind: 'provisioned' });
    await accepted;
    expect(c.view()).toEqual({ kind: 'editor', testsPassed: false });
  });
});

describe('tutorial controller: recovery', () => {
  it('a failure of the recovery scan does not stop open', async () => {
    const h = harness({
      recover: () => Promise.reject(new Error('engine down')),
    });
    await h.controller.open();
    expect(h.controller.view().kind).toBe('review');
    expect(h.logs.some((line) => line.includes('tutorial recovery failed'))).toBe(true);
  });

  it('recovery failures reported by the cleaner are logged and open still reviews', async () => {
    const h = harness({
      recover: () =>
        Promise.resolve({
          ...NOTHING_RECOVERED,
          sessionsCleaned: 1,
          failures: [{ kind: 'container', name: 'c1', message: 'busy' }],
        }),
    });
    await h.controller.open();
    expect(h.controller.view().kind).toBe('review');
    expect(h.logs.some((line) => line.includes('1 failure'))).toBe(true);
  });

  it('recover is ignored while a run is in progress, so it never touches a live tutorial session', async () => {
    const h = harness();
    await h.controller.open();
    await h.controller.accept();
    await h.controller.recover();
    expect(h.mocks.recover).toHaveBeenCalledTimes(1);
  });

  it('recover cleans leftovers when nothing is running', async () => {
    const h = harness();
    await h.controller.recover();
    expect(h.mocks.recover).toHaveBeenCalledTimes(1);
    expect(h.controller.view()).toEqual({ kind: 'idle' });
  });
});

describe('tutorial controller: leave and whenIdle', () => {
  it('leave goes back to idle from review', async () => {
    const h = harness();
    await h.controller.open();
    await h.controller.leave();
    expect(h.controller.view()).toEqual({ kind: 'idle' });
  });

  it('leave goes back to idle from finished, failed and unavailable', async () => {
    const finished = harness();
    await finished.controller.open();
    await finished.controller.accept();
    await finished.controller.finishEditor();
    await finished.controller.leave();
    expect(finished.controller.view()).toEqual({ kind: 'idle' });

    const failed = harness({ lock: { ok: false, error: [] } });
    await failed.controller.open();
    await failed.controller.leave();
    expect(failed.controller.view()).toEqual({ kind: 'idle' });

    const unavailable = harness({}, { kind: 'active', restored: Promise.resolve() });
    await unavailable.controller.open();
    await unavailable.controller.leave();
    expect(unavailable.controller.view()).toEqual({ kind: 'idle' });
  });

  it('leave does nothing while the editor is open', async () => {
    const h = harness();
    await h.controller.open();
    await h.controller.accept();
    await h.controller.leave();
    expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: false });
  });

  it('whenIdle resolves at once when nothing is running', async () => {
    const h = harness();
    await h.controller.whenIdle();
    expect(h.controller.view()).toEqual({ kind: 'idle' });
  });

  it('finishEditor does nothing outside the editor', async () => {
    const h = harness();
    await h.controller.open();
    await h.controller.finishEditor();
    expect(h.controller.view().kind).toBe('review');
    expect(h.mocks.close).not.toHaveBeenCalled();
  });
});

const started = (runId: string, kind: 'BUILD' | 'RUN' | 'TEST' = 'TEST'): RunEvent => ({
  type: 'RUN_STARTED',
  typeVersion: 1,
  payload: {
    runId,
    kind,
    toolchainAlias: 'maven',
    imageDigest: digest('4'),
    command: 'mvn test',
  },
});

const finishedRun = (
  runId: string,
  overrides: Partial<{
    kind: 'BUILD' | 'RUN' | 'TEST';
    exitCode: number | null;
    terminatedBy: 'EXIT' | 'TIMEOUT' | 'OOM' | 'CANCELLED' | 'DAEMON_ERROR';
  }> = {},
): RunEvent => ({
  type: 'RUN_FINISHED',
  typeVersion: 1,
  payload: {
    runId,
    kind: overrides.kind ?? 'TEST',
    toolchainAlias: 'maven',
    imageDigest: digest('4'),
    command: 'mvn test',
    exitCode: overrides.exitCode === undefined ? 0 : overrides.exitCode,
    durationMs: 1000,
    terminatedBy: overrides.terminatedBy ?? 'EXIT',
  },
});

async function inEditor() {
  const h = harness();
  await h.controller.open();
  await h.controller.accept();
  expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: false });
  return h;
}

describe('tutorial controller: the checklist', () => {
  it('ticks when a TEST run of this session ends with exit code 0', async () => {
    const h = await inEditor();
    h.controller.onRunEvent(started('r-1'));
    h.controller.onRunEvent(finishedRun('r-1'));
    expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: true });
    await h.controller.finishEditor();
    expect(h.controller.view()).toEqual(
      finishedOf(['java'], ['node', 'csharp'], { testsVerified: true }),
    );
  });

  it('a successful BUILD is not enough', async () => {
    const h = await inEditor();
    h.controller.onRunEvent(started('r-1', 'BUILD'));
    h.controller.onRunEvent(finishedRun('r-1', { kind: 'BUILD' }));
    expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: false });
  });

  it('a RUN is not enough either', async () => {
    const h = await inEditor();
    h.controller.onRunEvent(started('r-1', 'RUN'));
    h.controller.onRunEvent(finishedRun('r-1', { kind: 'RUN' }));
    expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: false });
  });

  it.each([
    ['a non-zero exit code', { exitCode: 1 }],
    ['no exit code', { exitCode: null }],
    ['a timeout', { terminatedBy: 'TIMEOUT' as const }],
    ['a cancellation', { terminatedBy: 'CANCELLED' as const }],
  ])('a TEST run that ends with %s does not tick it', async (_name, overrides) => {
    const h = await inEditor();
    h.controller.onRunEvent(started('r-1'));
    h.controller.onRunEvent(finishedRun('r-1', overrides));
    expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: false });
  });

  it('a run this tutorial never saw start does not tick it', async () => {
    const h = await inEditor();
    h.controller.onRunEvent(finishedRun('r-from-elsewhere'));
    expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: false });
  });

  it('ignores run events while there is no tutorial IDE open', () => {
    const h = harness();
    h.controller.onRunEvent(started('r-1'));
    h.controller.onRunEvent(finishedRun('r-1'));
    expect(h.controller.view()).toEqual({ kind: 'idle' });
  });

  it('a new tutorial starts with the checklist empty again', async () => {
    const h = await inEditor();
    h.controller.onRunEvent(started('r-1'));
    h.controller.onRunEvent(finishedRun('r-1'));
    await h.controller.finishEditor();
    await h.controller.leave();
    await h.controller.open();
    await h.controller.accept();
    expect(h.controller.view()).toEqual({ kind: 'editor', testsPassed: false });
  });
});

describe('tutorial controller: closing the app', () => {
  it('quits only from the finished screen', async () => {
    const h = await inEditor();
    await h.controller.quit();
    expect(h.calls).not.toContain('quit');
    await h.controller.finishEditor();
    await h.controller.quit();
    expect(h.calls.filter((call) => call === 'quit')).toHaveLength(1);
    // The cleanup had already run when the app was asked to quit.
    expect(h.calls.indexOf('cleanup')).toBeLessThan(h.calls.indexOf('quit'));
  });

  it('going back from the finished screen does not quit the app', async () => {
    const h = await inEditor();
    await h.controller.finishEditor();
    await h.controller.leave();
    expect(h.controller.view()).toEqual({ kind: 'idle' });
    expect(h.calls).not.toContain('quit');
  });

  it('does not quit from cleanup pending', async () => {
    const h = harness({ cleanup: () => Promise.reject(new Error('busy')) });
    await h.controller.open();
    await h.controller.accept();
    await h.controller.finishEditor();
    await h.controller.quit();
    expect(h.calls).not.toContain('quit');
  });
});
