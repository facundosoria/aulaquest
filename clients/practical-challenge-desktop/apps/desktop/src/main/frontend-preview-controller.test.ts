import { afterEach, describe, expect, it, vi, type Mock } from 'vitest';
import {
  m,
  type EditorGatewayPort,
  type EditorGatewayRequest,
  type FrontendRunSnapshot,
} from '@tpi/core';
import { parseStack } from '@tpi/contracts';
import {
  createFrontendPreviewController,
  probeFrontendApplication,
} from './frontend-preview-controller';
import type { IntegratedEditorWindow } from './integrated-editor-window';
import type { PreviewHandle } from './ide-controller';
import type { PreviewStatus } from '../shared/ipc';
import type { RunnerAwareIdeProvider } from './runner-session';
import { createIdeController } from './ide-controller';
import { loadExampleStack } from './example-stack';
import type { IdeProviderPort } from '@tpi/core';

/** The fixture mock takes no arguments; the two-run tests answer per run id. */
const discover = (f: { provider: { discoverFrontendListener: unknown } }) =>
  f.provider.discoverFrontendListener as Mock<RunnerAwareIdeProvider['discoverFrontendListener']>;
function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((r) => {
    resolve = r;
  });
  return { promise, resolve };
}
const flush = async () => {
  for (let i = 0; i < 30; i++) await Promise.resolve();
};
/** The tab id of the default dev server the fixture reports (component alias `node`). */
const NODE = 'preview:node';
/** What the fake editor reports; `hasPreview` is the `node` frontend tab only. */
interface FakeEditorState {
  selected: string;
  hasPreview: boolean;
  status: 'idle' | 'starting' | 'available' | 'error';
  error: string | null;
}
function fixture(
  monitor = false,
  deadlineMs: number | undefined = 5_000,
  omitDeadline = false,
  warn?: (message: string) => void,
) {
  const listeners = new Set<(run: FrontendRunSnapshot) => void>();
  const timers = new Set<() => void>();
  let state: FakeEditorState = { selected: 'ide', hasPreview: false, status: 'idle', error: null };
  const shown = new Set<string>();
  const editor = {
    open: vi.fn(() => Promise.resolve()),
    close: vi.fn(),
    state: () => state,
    setStatus: vi.fn(
      (status: FakeEditorState['status'], error: string | null | undefined, id: string) => {
        if (id === NODE) state = { ...state, status, error: error ?? null };
      },
    ),
    removePreview: vi.fn((key: string) => {
      shown.delete(key);
      state =
        key === NODE
          ? { selected: 'ide', hasPreview: false, status: 'idle', error: null }
          : { ...state, selected: state.selected === key ? 'ide' : state.selected };
    }),
    showPreview: vi.fn((handle: PreviewHandle, activate?: boolean) => {
      const id = handle.tab.id;
      shown.add(id);
      state = {
        ...state,
        ...((activate ?? true) ? { selected: id } : {}),
        ...(id === NODE ? { hasPreview: true, status: 'available' as const } : {}),
      };
      return Promise.resolve();
    }),
  };
  const dispose = vi.fn(() => Promise.resolve());
  const provider = {
    subscribeFrontendRuns: vi.fn<RunnerAwareIdeProvider['subscribeFrontendRuns']>(
      (_id, listener) => {
        listeners.add(listener);
        return () => {
          listeners.delete(listener);
        };
      },
    ),
    cancelFrontendRun: vi.fn<RunnerAwareIdeProvider['cancelFrontendRun']>(() => false),
    discoverFrontendListener: vi.fn(() =>
      Promise.resolve({
        host: '172.18.0.3',
        port: 4201,
        internalNetwork: 'owned',
        sessionId: 's',
        runId: 'r',
        containerId: 'private',
      }),
    ),
  };
  const gateway = {
    start: vi.fn<EditorGatewayPort['start']>(() =>
      Promise.resolve({ containerId: 'gateway', port: 4500, dispose }),
    ),
  };
  const probe = vi.fn<(url: string, signal: AbortSignal) => Promise<boolean>>(() =>
    Promise.resolve(true),
  );
  const published: PreviewStatus[] = [];
  const controller = createFrontendPreviewController({
    provider,
    editor: editor as unknown as IntegratedEditorWindow,
    gateway,
    probe,
    attempts: 2,
    publish: (status) => published.push(status),
    ...(warn === undefined ? {} : { warn }),
    ...(omitDeadline ? {} : { deadlineMs }),
    sleep: () => Promise.resolve(),
    ...(monitor
      ? {
          schedule: (callback: () => void) => {
            timers.add(callback);
            return () => {
              timers.delete(callback);
            };
          },
        }
      : {}),
  });
  controller.start('s');
  const emit = (patch: Partial<FrontendRunSnapshot> = {}) => {
    const snapshot: FrontendRunSnapshot = {
      sessionId: 's',
      attemptKey: 'a',
      runId: 'r',
      generation: 1,
      alias: 'node',
      command: ['npm', 'start'],
      workdir: '/workspace',
      status: 'running',
      intentionalStop: false,
      toolchain: {} as FrontendRunSnapshot['toolchain'],
      ...patch,
    };
    for (const receive of [...listeners]) receive(snapshot);
  };
  provider.cancelFrontendRun.mockImplementation((sessionId, runId, generation) => {
    emit({
      sessionId,
      runId,
      generation,
      status: 'finished',
      intentionalStop: true,
      terminatedBy: 'CANCELLED',
    });
    return true;
  });
  return {
    controller,
    published,
    provider,
    gateway,
    editor,
    probe,
    dispose,
    emit,
    listeners,
    tick: () => {
      const due = [...timers];
      timers.clear();
      for (const callback of due) callback();
    },
    selectIde: () => {
      state = { ...state, selected: 'ide' };
    },
  };
}
const API = {
  alias: 'api',
  order: 0,
  host: 'api',
  port: 8080,
  internalNetwork: 'tpi-egt-s',
};
const JAVA = { ...API, alias: 'java-backend', order: 1, host: 'java-backend' };
const SWAGGER = '/swagger-ui/index.html';
describe('frontend preview coordinator', () => {
  afterEach(() => {
    vi.useRealTimers();
  });
  it('hands the preview the gateway port and the port the dev server listens on', async () => {
    const f = fixture();
    f.emit();
    await flush();
    expect(f.editor.showPreview).toHaveBeenCalledWith(
      {
        sessionId: 's',
        url: 'http://127.0.0.1:4500/',
        port: 4500,
        serverPort: 4201,
        tab: {
          id: NODE,
          alias: 'node',
          kind: 'frontend',
          order: Number.MAX_SAFE_INTEGER,
          swagger: false,
        },
      },
      true,
    );
  });

  it('opens the route the component declares for its preview', async () => {
    const f = fixture();
    f.controller.start('s', [{ alias: 'node', order: 0, path: '/app' }]);
    f.emit();
    await flush();
    expect(f.editor.showPreview).toHaveBeenCalledWith(
      expect.objectContaining({ port: 4500, serverPort: 4201, path: '/app' }),
      true,
    );
  });

  it('opens the preview a composition declares, with the route it declares', async () => {
    const f = fixture();
    await f.controller.showDeclared([
      { ...API, internalNetwork: 'tpi-egt-s', path: '/swagger-ui/index.html' },
    ]);
    expect(f.gateway.start).toHaveBeenCalledWith({
      sessionId: 's',
      upstream: { host: 'api', port: 8080 },
      internalNetwork: 'tpi-egt-s',
      preferredPort: 0,
      instance: 'api',
    });
    expect(f.editor.showPreview).toHaveBeenCalledWith(
      {
        sessionId: 's',
        url: 'http://127.0.0.1:4500/',
        port: 4500,
        path: '/swagger-ui/index.html',
        tab: { id: 'preview:api', alias: 'api', kind: 'backend', order: 0, swagger: true },
      },
      true,
    );
    expect(f.controller.statuses()[0]).toMatchObject({ state: 'ready' });
  });

  it('opens the component root when the composition declares no route', async () => {
    const f = fixture();
    await f.controller.showDeclared([API]);
    expect(f.editor.showPreview).toHaveBeenCalledWith(
      {
        sessionId: 's',
        url: 'http://127.0.0.1:4500/',
        port: 4500,
        tab: { id: 'preview:api', alias: 'api', kind: 'backend', order: 0, swagger: false },
      },
      true,
    );
    expect(f.probe).toHaveBeenCalledWith('http://127.0.0.1:4500/', expect.anything());
  });

  it('opens nothing without a session', async () => {
    const f = fixture();
    await f.controller.stop();
    await f.controller.showDeclared([API]);
    expect(f.editor.showPreview).not.toHaveBeenCalled();
  });

  it('recovers after gateway creation times out and disposes only its late handle', async () => {
    vi.useFakeTimers();
    const f = fixture(false, 100);
    const lateDispose = vi.fn(() => Promise.resolve());
    const old = deferred<{ containerId: string; port: number; dispose: typeof lateDispose }>();
    f.gateway.start.mockReturnValueOnce(old.promise);
    f.emit();
    await flush();
    await vi.advanceTimersByTimeAsync(101);
    f.emit({ runId: 'recovery', generation: 2 });
    await flush();
    expect(f.editor.showPreview).toHaveBeenCalledOnce();
    old.resolve({ containerId: 'old', port: 4400, dispose: lateDispose });
    await flush();
    expect(lateDispose).toHaveBeenCalledOnce();
    expect(f.dispose).not.toHaveBeenCalled();
    expect(f.controller.statuses()[0]).toMatchObject({ state: 'ready' });
    await f.controller.stop();
    expect(f.dispose).toHaveBeenCalledOnce();
  });
  it('bounds a stalled release internally so stop and subsequent startup cannot deadlock', async () => {
    vi.useFakeTimers();
    const f = fixture(false, 100);
    const disposal = deferred<undefined>();
    f.dispose.mockReturnValueOnce(disposal.promise);
    f.emit();
    await flush();
    const stopping = f.controller.stop();
    await vi.advanceTimersByTimeAsync(101);
    await stopping;
    f.controller.start('s');
    f.emit({ runId: 'recovery', generation: 2 });
    await flush();
    expect(f.editor.showPreview).toHaveBeenCalledTimes(2);
    disposal.resolve(undefined);
    await flush();
    expect(f.controller.statuses()[0]).toMatchObject({ state: 'ready' });
    expect(f.dispose).toHaveBeenCalledOnce();
    await f.controller.stop();
    expect(f.dispose).toHaveBeenCalledTimes(2);
  });
  function ideFor(f: ReturnType<typeof fixture>) {
    return createIdeController({
      provider: {
        start: () =>
          Promise.resolve({
            sessionId: 's',
            containerId: 'ide',
            url: 'http://127.0.0.1:8443/',
            port: 8443,
            secret: 'secret',
          }),
      } as unknown as IdeProviderPort,
      editor: f.editor,
      frontendPreview: f.controller,
      publish: vi.fn(),
    });
  }
  it('rearms frontend observation after the editor close callback stops it and the IDE is reopened', async () => {
    const f = fixture();
    const ide = ideFor(f);
    await ide.launch({ sessionId: 's', stack: loadExampleStack('composed') });
    // Productive onClosed callback stops observation without stopping the IDE session.
    await f.controller.stop();
    expect(f.listeners.size).toBe(0);
    await ide.open();
    f.emit();
    await flush();
    expect(f.editor.showPreview).toHaveBeenCalledOnce();
    expect(f.listeners.size).toBe(1);
  });
  it('does not restart observers, reload the page or change selection when opening only focuses the live window', async () => {
    const f = fixture();
    const ide = ideFor(f);
    await ide.launch({ sessionId: 's', stack: loadExampleStack('composed') });
    f.emit();
    await flush();
    f.selectIde();
    const subscriptions = f.provider.subscribeFrontendRuns.mock.calls.length;
    await ide.open();
    await flush();
    expect(f.provider.subscribeFrontendRuns).toHaveBeenCalledTimes(subscriptions);
    expect(f.editor.showPreview).toHaveBeenCalledOnce();
    expect(f.editor.state().selected).toBe('ide');
  });
  it('opens the preview of a composition that declares one, with its route', async () => {
    const f = fixture();
    const ide = ideFor(f);
    const stack = parseStack({
      schemaVersion: 2,
      toolchains: [
        {
          alias: 'api',
          image: `maven@sha256:${'f'.repeat(64)}`,
          workdir: '/workspace/components/api',
          kinds: ['RUN'],
          runnerProfile: 'maven',
          component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
          limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 },
          previewPath: '/swagger-ui/index.html',
        },
      ],
      ports: [
        { name: 'api', containerPort: 8080, hostPort: 18_080, protocol: 'tcp', toolchain: 'api' },
      ],
    });
    if (!stack.ok) throw new Error(JSON.stringify(stack.error));
    await ide.launch({ sessionId: 's', stack: stack.value });
    await ide.openCompositionPreview({
      status: 'ready',
      components: [],
      internal: [],
      previews: [{ alias: 'api', containerPort: 8080 }],
    });
    await flush();
    expect(f.editor.showPreview).toHaveBeenCalledWith(
      {
        sessionId: 's',
        url: 'http://127.0.0.1:4500/',
        port: 4500,
        path: '/swagger-ui/index.html',
        tab: { id: 'preview:api', alias: 'api', kind: 'backend', order: 0, swagger: true },
      },
      true,
    );
  });

  it('recovers transient application transport loss without reload or focus theft', async () => {
    const f = fixture(true);
    f.emit();
    await flush();
    f.selectIde();
    f.probe.mockResolvedValue(false);
    f.tick();
    await flush();
    expect(f.editor.state()).toMatchObject({
      selected: 'ide',
      hasPreview: true,
      status: 'starting',
    });
    f.probe.mockResolvedValue(true);
    f.tick();
    await flush();
    expect(f.editor.state()).toMatchObject({
      selected: 'ide',
      hasPreview: true,
      status: 'available',
    });
    expect(f.editor.showPreview).toHaveBeenCalledOnce();
    await f.controller.stop();
    expect(f.listeners.size).toBe(0);
  });
  it('shows starting before discovery and opens only the owned application route', async () => {
    const f = fixture();
    const ready = deferred<boolean>();
    f.probe.mockReturnValue(ready.promise);
    f.emit();
    expect(f.editor.setStatus).toHaveBeenCalledWith('starting', undefined, NODE);
    expect(f.editor.showPreview).not.toHaveBeenCalled();
    await flush();
    expect(f.probe.mock.calls[0]?.[0]).toBe('http://127.0.0.1:4500/');
    ready.resolve(true);
    await flush();
    expect(f.editor.showPreview).toHaveBeenCalledTimes(1);
    expect(f.gateway.start).toHaveBeenCalledWith(
      expect.objectContaining({ upstream: { host: '172.18.0.3', port: 4201 } }),
    );
  });
  it('allows a slow Docker Desktop gateway creation inside the default operation bound', async () => {
    vi.useFakeTimers();
    const f = fixture(false, undefined, true);
    f.gateway.start.mockImplementation(
      () =>
        new Promise((resolve) => {
          setTimeout(() => {
            resolve({ containerId: 'gateway', port: 4500, dispose: f.dispose });
          }, 20_000);
        }),
    );
    try {
      f.emit();
      await flush();
      await vi.advanceTimersByTimeAsync(20_001);
      await flush();
      expect(f.editor.showPreview).toHaveBeenCalledOnce();
    } finally {
      vi.useRealTimers();
    }
  });
  it('invalidates before exact cancellation and disposes a late route without opening it', async () => {
    const f = fixture();
    const pending = deferred<{ containerId: string; port: number; dispose: typeof f.dispose }>();
    f.gateway.start.mockReturnValue(pending.promise);
    f.emit();
    await flush();
    const closing = f.controller.closePreview(NODE);
    expect(f.provider.cancelFrontendRun).toHaveBeenCalledWith('s', 'r', 1);
    pending.resolve({ containerId: 'gateway', port: 4500, dispose: f.dispose });
    await closing;
    await flush();
    expect(f.editor.showPreview).not.toHaveBeenCalled();
    expect(f.dispose).toHaveBeenCalledOnce();
    expect(f.editor.state().hasPreview).toBe(false);
  });
  it('serves the preview again when the dev server is stopped and started anew', async () => {
    const f = fixture();
    f.emit();
    await flush();
    expect(f.gateway.start).toHaveBeenCalledTimes(1);
    // Stop the first run: its gateway goes away with it.
    f.emit({ intentionalStop: true });
    await flush();
    expect(f.dispose).toHaveBeenCalledOnce();
    // The next run gets its own gateway; the first run's late terminal snapshot changes nothing.
    f.emit({ runId: 'r2', generation: 2, status: 'starting' });
    f.emit({ intentionalStop: true, status: 'finished', terminatedBy: 'CANCELLED' });
    f.emit({ runId: 'r2', generation: 2 });
    await flush();
    expect(f.gateway.start).toHaveBeenCalledTimes(2);
    expect(f.editor.showPreview).toHaveBeenCalledTimes(2);
    expect(f.editor.state()).toMatchObject({ hasPreview: true, status: 'available' });
    expect(f.controller.statuses()[0]).toMatchObject({ state: 'ready' });
  });
  it('waits for a dev server whose run is still starting instead of failing the preview', async () => {
    const warn = vi.fn<(message: string) => void>();
    const f = fixture(false, 5_000, false, warn);
    let holderRunning = false;
    discover(f).mockImplementation((_session, runId) =>
      holderRunning
        ? Promise.resolve({
            host: '172.18.0.3',
            port: 4201,
            internalNetwork: 'owned',
            sessionId: 's',
            runId,
            containerId: 'private',
          })
        : Promise.reject(new Error('Frontend execution is stale.')),
    );
    f.emit({ runId: 'r1', generation: 1, status: 'starting' });
    f.emit({ runId: 'r2', generation: 2, status: 'starting' });
    await flush();
    expect(f.editor.state().status).not.toBe('error');
    expect(f.controller.statuses()[0]).toMatchObject({ state: 'starting' });
    holderRunning = true;
    f.emit({ runId: 'r2', generation: 2, status: 'running' });
    await flush();
    expect(warn).not.toHaveBeenCalled();
    expect(f.editor.showPreview).toHaveBeenCalledTimes(1);
    expect(f.controller.statuses()[0]).toMatchObject({ state: 'ready' });
    await f.controller.stop();
  });
  it('follows the run that takes the slot while an earlier discovery is still pending, with no error', async () => {
    const f = fixture();
    let failFirst!: (error: Error) => void;
    const first = new Promise<never>((_resolve, reject) => {
      failFirst = reject as (error: Error) => void;
    });
    discover(f).mockImplementation((_session, runId) =>
      runId === 'r1'
        ? first
        : Promise.resolve({
            host: '172.18.0.4',
            port: 4200,
            internalNetwork: 'owned',
            sessionId: 's',
            runId,
            containerId: 'private',
          }),
    );
    f.emit({ runId: 'r1', generation: 1 });
    await flush();
    f.emit({ runId: 'r2', generation: 2 });
    await flush();
    f.editor.setStatus.mockClear();
    failFirst(new Error('Frontend execution is stale.'));
    await flush();
    expect(f.editor.setStatus).not.toHaveBeenCalledWith('error', expect.anything());
    expect(f.editor.showPreview).toHaveBeenCalledTimes(1);
    expect(f.editor.showPreview).toHaveBeenCalledWith(
      expect.objectContaining({ serverPort: 4200 }),
      true,
    );
    expect(f.controller.statuses()[0]).toMatchObject({ state: 'ready' });
  });
  it('warns why the preview could not be shown instead of failing silently', async () => {
    const warn = vi.fn<(message: string) => void>();
    const f = fixture(false, 5_000, false, warn);
    f.provider.discoverFrontendListener.mockRejectedValue(new Error('2 candidate listener(s)'));
    f.emit();
    await flush();
    expect(f.editor.state()).toMatchObject({ status: 'error' });
    expect(warn).toHaveBeenCalledOnce();
    expect(warn.mock.calls[0]?.[0]).toMatch(/run r failed at discovery: 2 candidate/);
  });
  it('keeps initial failure outside a nonexistent tab and preserves a crashed tab during failed recovery', async () => {
    const f = fixture();
    f.probe.mockResolvedValue(false);
    f.emit();
    await flush();
    expect(f.editor.state()).toMatchObject({ selected: 'ide', hasPreview: false, status: 'error' });
    expect(f.editor.state().error).toContain('terminal');
    f.probe.mockResolvedValue(true);
    f.emit({ runId: 'r2', generation: 2 });
    await flush();
    f.selectIde();
    f.emit({ runId: 'r2', generation: 2, status: 'finished', terminatedBy: 'EXIT' });
    await flush();
    expect(f.editor.state()).toMatchObject({ selected: 'ide', hasPreview: true, status: 'error' });
    f.probe.mockResolvedValue(false);
    f.emit({ runId: 'r3', generation: 3 });
    await flush();
    expect(f.editor.state()).toMatchObject({ selected: 'ide', hasPreview: true, status: 'error' });
    expect(f.editor.showPreview).toHaveBeenCalledTimes(1);
  });
  it('converges authoritative Ctrl+C without a redundant cancellation and never reloads on repeated snapshots', async () => {
    const f = fixture();
    f.emit();
    await flush();
    f.selectIde();
    f.emit();
    await flush();
    expect(f.editor.showPreview).toHaveBeenCalledOnce();
    expect(f.editor.state().selected).toBe('ide');
    f.emit({ intentionalStop: true });
    await flush();
    f.emit({ intentionalStop: true, status: 'finished', terminatedBy: 'CANCELLED' });
    await flush();
    expect(f.provider.cancelFrontendRun).not.toHaveBeenCalled();
    expect(f.editor.state()).toMatchObject({ selected: 'ide', hasPreview: false, status: 'idle' });
    expect(f.dispose).toHaveBeenCalledOnce();
  });
});

describe('frontend preview coordinator with several backend previews', () => {
  afterEach(() => {
    vi.useRealTimers();
  });
  /** One gateway per instance, each with its own port and its own disposal. */
  function instanced(f: ReturnType<typeof fixture>) {
    const disposals = new Map<string, ReturnType<typeof vi.fn<() => Promise<void>>>>();
    const ports: Record<string, number> = { api: 4601, 'java-backend': 4602 };
    f.gateway.start.mockImplementation((request: EditorGatewayRequest) => {
      const instance = request.instance ?? 'none';
      const instanceDispose = vi.fn<() => Promise<void>>(() => Promise.resolve());
      disposals.set(instance, instanceDispose);
      return Promise.resolve({
        containerId: instance,
        port: ports[instance] ?? 4500,
        dispose: instanceDispose,
      });
    });
    return disposals;
  }
  const activations = (f: ReturnType<typeof fixture>) =>
    f.editor.showPreview.mock.calls.map(
      ([handle, activate]): [string | undefined, boolean | undefined] => [handle.tab.id, activate],
    );

  it('opens every declared backend through its own gateway instance', async () => {
    const f = fixture();
    instanced(f);
    await f.controller.showDeclared([API, { ...JAVA, path: SWAGGER }]);
    expect(f.gateway.start.mock.calls.map(([request]) => request.instance)).toEqual([
      'api',
      'java-backend',
    ]);
    expect(f.editor.showPreview).toHaveBeenCalledTimes(2);
    expect(f.editor.showPreview).toHaveBeenCalledWith(
      expect.objectContaining({
        port: 4602,
        path: SWAGGER,
        tab: {
          id: 'preview:java-backend',
          alias: 'java-backend',
          kind: 'backend',
          order: 1,
          swagger: true,
        },
      }),
      false,
    );
    expect(f.controller.statuses().map((s) => [s.id, s.state])).toEqual([
      ['preview:api', 'ready'],
      ['preview:java-backend', 'ready'],
    ]);
  });

  it('opens declared backends while a dev server preview is live, without touching it', async () => {
    const f = fixture();
    const disposals = instanced(f);
    f.emit();
    await flush();
    await f.controller.showDeclared([API, JAVA]);
    expect(f.gateway.start).toHaveBeenCalledTimes(3);
    expect(f.gateway.start.mock.calls[0]?.[0]).toHaveProperty('instance', 'node');
    expect(disposals.get('node')).not.toHaveBeenCalled();
    expect(f.editor.removePreview).not.toHaveBeenCalled();
    expect(f.editor.state().selected).toBe(NODE);
    expect(f.controller.statuses().map((s) => s.id)).toEqual([
      NODE,
      'preview:api',
      'preview:java-backend',
    ]);
  });

  it('activates only the first declared preview, and none when a frontend preview exists', async () => {
    const f = fixture();
    instanced(f);
    await f.controller.showDeclared([JAVA, API]);
    expect(activations(f)).toEqual(
      expect.arrayContaining([
        ['preview:api', true],
        ['preview:java-backend', false],
      ]),
    );
    const withFrontend = fixture();
    instanced(withFrontend);
    withFrontend.emit();
    await flush();
    await withFrontend.controller.showDeclared([API, JAVA]);
    expect(activations(withFrontend).slice(1)).toEqual(
      expect.arrayContaining([
        ['preview:api', false],
        ['preview:java-backend', false],
      ]),
    );
    const selected = fixture();
    instanced(selected);
    await selected.editor.showPreview(
      {
        sessionId: 's',
        url: 'http://127.0.0.1:4700/',
        port: 4700,
        tab: { id: 'preview:other', alias: 'other', kind: 'backend', order: 5, swagger: false },
      },
      true,
    );
    await selected.controller.showDeclared([API]);
    expect(selected.editor.showPreview).toHaveBeenLastCalledWith(expect.anything(), false);
  });

  it('a backend that never answers fails alone, and its error names the component', async () => {
    const f = fixture();
    const disposals = instanced(f);
    f.probe.mockImplementation((url) => Promise.resolve(!url.includes(':4602')));
    await f.controller.showDeclared([API, JAVA]);
    await flush();
    const failed = f.controller.statuses().find((s) => s.id === 'preview:java-backend');
    expect(failed).toMatchObject({ state: 'error' });
    expect(failed?.message).toContain('java-backend');
    expect(failed?.message).not.toMatch(/terminal/i);
    expect(f.controller.statuses().find((s) => s.id === 'preview:api')).toMatchObject({
      state: 'ready',
    });
    expect(disposals.get('java-backend')).toHaveBeenCalledOnce();
    expect(disposals.get('api')).not.toHaveBeenCalled();
    expect(f.editor.showPreview).toHaveBeenCalledOnce();
  });

  it('backends that become ready in reverse order keep their declared order', async () => {
    const f = fixture();
    instanced(f);
    const api = deferred<boolean>();
    f.probe.mockImplementation((url) =>
      url.includes(':4601') ? api.promise : Promise.resolve(true),
    );
    const opening = f.controller.showDeclared([API, JAVA]);
    await flush();
    expect(activations(f)).toEqual([['preview:java-backend', false]]);
    api.resolve(true);
    await opening;
    expect(activations(f)).toEqual([
      ['preview:java-backend', false],
      ['preview:api', true],
    ]);
    expect(f.editor.showPreview.mock.calls.map(([handle]) => handle.tab.order)).toEqual([1, 0]);
    expect(f.controller.statuses().map((s) => s.id)).toEqual([
      'preview:api',
      'preview:java-backend',
    ]);
  });

  it('closing a backend preview disposes only its route and cancels no run', async () => {
    const f = fixture();
    const disposals = instanced(f);
    f.emit();
    await flush();
    await f.controller.showDeclared([API, JAVA]);
    await f.controller.closePreview('preview:api');
    expect(disposals.get('api')).toHaveBeenCalledOnce();
    expect(disposals.get('java-backend')).not.toHaveBeenCalled();
    expect(disposals.get('node')).not.toHaveBeenCalled();
    expect(f.provider.cancelFrontendRun).not.toHaveBeenCalled();
    expect(f.editor.removePreview).toHaveBeenCalledOnce();
    expect(f.editor.removePreview).toHaveBeenCalledWith('preview:api');
    expect(f.controller.statuses().map((s) => s.id)).toEqual([NODE, 'preview:java-backend']);
  });

  it('closing the frontend preview cancels its run and leaves the backend previews open', async () => {
    const f = fixture();
    const disposals = instanced(f);
    f.emit();
    await flush();
    await f.controller.showDeclared([API, JAVA]);
    await f.controller.closePreview(NODE);
    expect(f.provider.cancelFrontendRun).toHaveBeenCalledWith('s', 'r', 1);
    expect(disposals.get('node')).toHaveBeenCalledOnce();
    expect(disposals.get('api')).not.toHaveBeenCalled();
    expect(disposals.get('java-backend')).not.toHaveBeenCalled();
    expect(f.controller.statuses().map((s) => s.id)).toEqual([
      'preview:api',
      'preview:java-backend',
    ]);
    await f.controller.closeDeclared();
    expect(disposals.get('api')).toHaveBeenCalledOnce();
    expect(disposals.get('java-backend')).toHaveBeenCalledOnce();
    expect(f.controller.statuses()).toEqual([]);
  });

  it('declaring an alias again replaces its route and reuses its tab, whatever its case', async () => {
    const f = fixture();
    const first = vi.fn<() => Promise<void>>(() => Promise.resolve());
    f.gateway.start.mockResolvedValueOnce({ containerId: 'one', port: 4601, dispose: first });
    await f.controller.showDeclared([API]);
    await f.controller.showDeclared([{ ...API, alias: 'API' }]);
    expect(first).toHaveBeenCalledOnce();
    expect(f.gateway.start.mock.calls.map(([request]) => request.instance)).toEqual(['api', 'api']);
    expect(f.editor.showPreview.mock.calls.map(([handle]) => handle.tab.id)).toEqual([
      'preview:api',
      'preview:api',
    ]);
    expect(f.controller.statuses()).toHaveLength(1);
  });

  it('a late gateway handle of a closed entry is disposed and never shown', async () => {
    const f = fixture();
    const pending = deferred<{ containerId: string; port: number; dispose: typeof f.dispose }>();
    f.gateway.start.mockReturnValue(pending.promise);
    const opening = f.controller.showDeclared([API]);
    await flush();
    const closing = f.controller.closePreview('preview:api');
    pending.resolve({ containerId: 'late', port: 4601, dispose: f.dispose });
    await closing;
    await opening;
    expect(f.dispose).toHaveBeenCalledOnce();
    expect(f.editor.showPreview).not.toHaveBeenCalled();
    expect(f.controller.statuses()).toEqual([]);
  });

  it('stop() tears every entry down inside the bound, even with one stalled release', async () => {
    vi.useFakeTimers();
    const f = fixture(false, 100);
    const disposals = instanced(f);
    f.emit();
    await flush();
    await f.controller.showDeclared([API, JAVA]);
    disposals.get('api')?.mockReturnValueOnce(new Promise<void>(() => undefined));
    const stopping = f.controller.stop();
    await vi.advanceTimersByTimeAsync(101);
    await stopping;
    expect(disposals.get('java-backend')).toHaveBeenCalledOnce();
    expect(disposals.get('node')).toHaveBeenCalledOnce();
    expect(f.editor.removePreview).toHaveBeenCalledWith('preview:api');
    expect(f.editor.removePreview).toHaveBeenCalledWith('preview:java-backend');
    expect(f.provider.cancelFrontendRun).toHaveBeenCalledOnce();
  });

  it('words the release failure from the catalog', async () => {
    const f = fixture();
    f.probe.mockResolvedValue(false);
    f.dispose.mockRejectedValue(new Error('daemon gone'));
    await f.controller.showDeclared([API]);
    await flush();
    expect(f.editor.setStatus).toHaveBeenLastCalledWith(
      'error',
      m('frontendPreviewController.no-se-pudo-liberar-la'),
      'preview:api',
    );
  });

  it('publishes one status per entry', async () => {
    const f = fixture();
    instanced(f);
    f.emit();
    await flush();
    await f.controller.showDeclared([API, JAVA]);
    expect(f.controller.statuses()).toEqual([
      { id: NODE, alias: 'node', kind: 'frontend', state: 'ready' },
      { id: 'preview:api', alias: 'api', kind: 'backend', state: 'ready' },
      { id: 'preview:java-backend', alias: 'java-backend', kind: 'backend', state: 'ready' },
    ]);
    expect(f.published.at(-1)).toEqual({ previews: f.controller.statuses() });
  });
});

describe('frontend preview coordinator with several dev servers', () => {
  const WEB = 'preview:web';
  const ANGULAR = 'preview:angular-frontend';
  const devServers = [
    { alias: 'web', order: 0 },
    { alias: 'Angular-Frontend', order: 1 },
  ];
  /** One gateway handle per instance, with its own port and its own dispose. */
  function instanced(f: ReturnType<typeof fixture>) {
    const disposals = new Map<string, ReturnType<typeof vi.fn<() => Promise<void>>>>();
    const ports: Record<string, number> = { web: 4701, 'angular-frontend': 4702, api: 4703 };
    f.gateway.start.mockImplementation((request: EditorGatewayRequest) => {
      const instance = request.instance ?? 'none';
      const instanceDispose = vi.fn<() => Promise<void>>(() => Promise.resolve());
      disposals.set(instance, instanceDispose);
      return Promise.resolve({
        containerId: instance,
        port: ports[instance] ?? 4500,
        dispose: instanceDispose,
      });
    });
    return disposals;
  }
  const run = (alias: string, runId: string, generation = 1) => ({ alias, runId, generation });
  const shownIds = (f: ReturnType<typeof fixture>) =>
    f.editor.showPreview.mock.calls.map(([handle, activate]): [string, boolean | undefined] => [
      handle.tab.id,
      activate,
    ]);

  it('opens one preview per dev server, each through its own gateway instance', async () => {
    const f = fixture();
    instanced(f);
    f.controller.start('s', devServers);
    f.emit(run('web', 'rw'));
    f.emit(run('Angular-Frontend', 'ra'));
    await flush();
    expect(f.gateway.start.mock.calls.map(([request]) => request.instance).sort()).toEqual([
      'angular-frontend',
      'web',
    ]);
    expect(f.editor.showPreview).toHaveBeenCalledWith(
      expect.objectContaining({
        port: 4701,
        tab: { id: WEB, alias: 'web', kind: 'frontend', order: 0, swagger: false },
      }),
      expect.any(Boolean),
    );
    expect(f.editor.showPreview).toHaveBeenCalledWith(
      expect.objectContaining({
        port: 4702,
        tab: {
          id: ANGULAR,
          alias: 'Angular-Frontend',
          kind: 'frontend',
          order: 1,
          swagger: false,
        },
      }),
      expect.any(Boolean),
    );
    expect(f.controller.statuses().map((s) => [s.id, s.kind, s.state])).toEqual([
      [WEB, 'frontend', 'ready'],
      [ANGULAR, 'frontend', 'ready'],
    ]);
    expect(f.editor.removePreview).not.toHaveBeenCalled();
  });

  it('replaces only the entry of the alias whose run has a new generation', async () => {
    const f = fixture();
    const disposals = instanced(f);
    f.controller.start('s', devServers);
    f.emit(run('web', 'rw1'));
    f.emit(run('angular-frontend', 'ra'));
    await flush();
    const firstWeb = disposals.get('web');
    const angular = disposals.get('angular-frontend');
    f.emit(run('web', 'rw2', 2));
    await flush();
    expect(firstWeb).toHaveBeenCalledOnce();
    expect(angular).not.toHaveBeenCalled();
    expect(f.gateway.start.mock.calls.map(([request]) => request.instance)).toEqual([
      'web',
      'angular-frontend',
      'web',
    ]);
    expect(f.editor.removePreview).not.toHaveBeenCalled();
    expect(f.controller.statuses().map((s) => [s.id, s.state])).toEqual([
      [WEB, 'ready'],
      [ANGULAR, 'ready'],
    ]);
  });

  it('closing one frontend preview cancels only its own run', async () => {
    const f = fixture();
    const disposals = instanced(f);
    f.controller.start('s', devServers);
    f.emit(run('web', 'rw'));
    f.emit(run('angular-frontend', 'ra'));
    await flush();
    await f.controller.closePreview(WEB);
    expect(f.provider.cancelFrontendRun).toHaveBeenCalledOnce();
    expect(f.provider.cancelFrontendRun).toHaveBeenCalledWith('s', 'rw', 1);
    expect(f.editor.removePreview).toHaveBeenCalledOnce();
    expect(f.editor.removePreview).toHaveBeenCalledWith(WEB);
    expect(disposals.get('web')).toHaveBeenCalledOnce();
    expect(disposals.get('angular-frontend')).not.toHaveBeenCalled();
    expect(f.controller.statuses().map((s) => [s.id, s.state])).toEqual([[ANGULAR, 'ready']]);
  });

  it('gives the focus only to the first dev server in composition order', async () => {
    const f = fixture();
    instanced(f);
    f.controller.start('s', devServers);
    // The second dev server answers first: it must not take the focus from the first one.
    f.emit(run('angular-frontend', 'ra'));
    await flush();
    f.emit(run('web', 'rw'));
    await flush();
    expect(shownIds(f)).toEqual([
      [ANGULAR, false],
      [WEB, true],
    ]);
  });

  it('does not take the focus while a preview tab is already selected', async () => {
    const f = fixture();
    instanced(f);
    f.controller.start('s', devServers);
    await f.editor.showPreview({
      sessionId: 's',
      url: 'http://127.0.0.1:1/',
      port: 1,
      tab: { id: 'preview:other', alias: 'other', kind: 'backend', order: 9, swagger: false },
    });
    f.editor.showPreview.mockClear();
    f.emit(run('web', 'rw'));
    await flush();
    expect(shownIds(f)).toEqual([[WEB, false]]);
  });

  it('keeps a backend from taking the focus while any frontend entry exists', async () => {
    const f = fixture();
    instanced(f);
    f.controller.start('s', devServers);
    f.emit(run('Angular-Frontend', 'ra'));
    f.emit(run('web', 'rw'));
    await flush();
    f.editor.showPreview.mockClear();
    await f.controller.showDeclared([API]);
    expect(shownIds(f)).toEqual([['preview:api', false]]);
  });

  it('opens each dev server on its own declared route', async () => {
    const f = fixture();
    instanced(f);
    f.controller.start('s', [
      { alias: 'web', order: 0, path: '/app' },
      { alias: 'Angular-Frontend', order: 1 },
    ]);
    f.emit(run('web', 'rw'));
    f.emit(run('Angular-Frontend', 'ra'));
    await flush();
    const handles = f.editor.showPreview.mock.calls.map(([handle]) => [handle.tab.id, handle.path]);
    expect(handles).toContainEqual([WEB, '/app']);
    expect(handles).toContainEqual([ANGULAR, undefined]);
  });

  it('gives a terminal run of an undeclared alias an entry of its own', async () => {
    const f = fixture();
    instanced(f);
    f.controller.start('s', devServers);
    f.emit(run('web', 'rw'));
    f.emit(run('Shell-App', 'rs'));
    await flush();
    expect(f.controller.statuses().map((s) => s.id)).toEqual([WEB, 'preview:shell-app']);
    expect(f.gateway.start.mock.calls.map(([request]) => request.instance)).toEqual([
      'web',
      'shell-app',
    ]);
  });

  it('stop() tears every frontend entry down and cancels each run', async () => {
    const f = fixture();
    const disposals = instanced(f);
    f.controller.start('s', devServers);
    f.emit(run('web', 'rw'));
    f.emit(run('angular-frontend', 'ra'));
    await flush();
    await f.controller.stop();
    expect(f.provider.cancelFrontendRun.mock.calls.map(([, runId]) => runId).sort()).toEqual([
      'ra',
      'rw',
    ]);
    expect(f.editor.removePreview).toHaveBeenCalledWith(WEB);
    expect(f.editor.removePreview).toHaveBeenCalledWith(ANGULAR);
    expect(disposals.get('web')).toHaveBeenCalledOnce();
    expect(disposals.get('angular-frontend')).toHaveBeenCalledOnce();
    expect(f.controller.statuses()).toEqual([]);
    expect(f.listeners.size).toBe(0);
  });
});

describe('application-root readiness policy', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });
  it('accepts the root without requiring healthz and follows only same-origin redirects', async () => {
    const fetcher = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(new Response(null, { status: 302, headers: { location: '/app' } }))
      .mockResolvedValueOnce(new Response('app', { status: 200 }));
    vi.stubGlobal('fetch', fetcher);
    expect(
      await probeFrontendApplication('http://127.0.0.1:4500/', new AbortController().signal),
    ).toBe(true);
    expect(fetcher.mock.calls.map((call) => call[0])).toEqual([
      'http://127.0.0.1:4500/',
      'http://127.0.0.1:4500/app',
    ]);
  });
  it('refuses external redirects without fetching the foreign origin', async () => {
    const fetcher = vi
      .fn<typeof fetch>()
      .mockResolvedValue(
        new Response(null, { status: 302, headers: { location: 'http://foreign.example/' } }),
      );
    vi.stubGlobal('fetch', fetcher);
    expect(
      await probeFrontendApplication('http://127.0.0.1:4500/', new AbortController().signal),
    ).toBe(false);
    expect(fetcher).toHaveBeenCalledOnce();
  });
});
