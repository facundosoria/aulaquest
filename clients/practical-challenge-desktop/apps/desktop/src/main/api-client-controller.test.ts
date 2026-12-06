import { describe, expect, it, vi } from 'vitest';
import { createApiClientController, type ApiClientDeps } from './api-client-controller';
import type { ScanResult, ScannedRoute, SourceFile } from './api-scanner/route-types';
import type { ApiBackendProbe, BackendListener } from './api-backend-probe';
import type { ApiHttp, ApiHttpResponse } from './api-http';
import type { ApiState } from '../shared/api';
import type { ApiAssociation, ApiTargetSpec } from './api-target';

const flush = async () => {
  for (let i = 0; i < 60; i += 1) await Promise.resolve();
};
const okResponse = (body = '{"ok":true}'): ApiHttpResponse => ({
  status: 200,
  statusText: 'OK',
  headers: [{ name: 'content-type', value: 'application/json' }],
  body,
  truncated: false,
});
const listener = (port: number, host = '172.20.0.5'): BackendListener => ({
  id: `c1:${String(port)}`,
  host,
  port,
});

/** Un backend del desafío tal como lo arma resolveApiAssociation. */
const spec = (id: string, extra: Partial<ApiTargetSpec> = {}): ApiTargetSpec => ({
  id,
  name: id,
  role: 'backend',
  language: 'java',
  framework: undefined,
  workdir: `/workspace/${id}`,
  image: 'maven@sha256:abc',
  excludedPorts: [],
  ...extra,
});
const association = (targets: readonly ApiTargetSpec[]): ApiAssociation => ({
  sessionId: 's',
  attemptKey: 'a',
  internalNetwork: 'tpi-egt-s',
  targets,
});

const declaredApi: ApiAssociation = association([
  spec('api', { declared: { host: 'api', port: 8080 }, excludedPorts: [4200] }),
]);
const consoleJava: ApiAssociation = association([spec('app')]);

function fixture(withBackend = true, extra: Partial<ApiClientDeps> = {}) {
  const timers = new Set<() => void>();
  const made: { dispose: ReturnType<typeof vi.fn> }[] = [];
  const gateway = {
    start: vi.fn(() => {
      const dispose = vi.fn(() => Promise.resolve());
      made.push({ dispose });
      return Promise.resolve({
        containerId: `g${String(made.length)}`,
        port: 4500 + made.length,
        dispose,
      });
    }),
  };
  const request = vi.fn<ApiHttp>(() => Promise.resolve(okResponse()));
  const probe = vi.fn<(url: string, signal: AbortSignal) => Promise<boolean>>(() =>
    Promise.resolve(true),
  );
  const state = { listeners: [] as BackendListener[] };
  const backend: ApiBackendProbe = { listeners: vi.fn(() => Promise.resolve(state.listeners)) };
  const published: ApiState[] = [];
  const controller = createApiClientController({
    gateway,
    request,
    probe,
    ...(withBackend ? { backend } : {}),
    ...extra,
    deadlineMs: 5_000,
    probeIntervalMs: 1,
    schedule: (callback: () => void) => {
      timers.add(callback);
      return () => {
        timers.delete(callback);
      };
    },
    publish: (next: ApiState) => {
      published.push(next);
    },
    now: () => 0,
  });
  return {
    controller,
    gateway,
    request,
    probe,
    state,
    backend,
    published,
    made,
    tick: async () => {
      const due = [...timers];
      timers.clear();
      for (const callback of due) callback();
      await flush();
    },
    pendingTimers: () => timers.size,
    last: () => published.at(-1),
  };
}

type Fixture = ReturnType<typeof fixture>;
async function attach(f: Fixture, association: ApiAssociation = declaredApi) {
  f.controller.setAssociation(association);
  await flush();
}

describe('api client controller: availability and the declared port (v2)', () => {
  it('stays idle and unavailable without an association', () => {
    const f = fixture();
    f.controller.setAssociation(undefined);
    expect(f.controller.status()).toEqual({ state: 'idle', available: false, targets: [] });
    expect(f.gateway.start).not.toHaveBeenCalled();
  });

  it('opens the route to the declared port, from the association only', async () => {
    const f = fixture();
    await attach(f);
    expect(f.gateway.start).toHaveBeenCalledWith({
      sessionId: 's',
      upstream: { host: 'api', port: 8080 },
      internalNetwork: 'tpi-egt-s',
      preferredPort: 0,
    });
    expect(f.controller.status()).toMatchObject({
      state: 'ready',
      available: true,
      selected: 'api',
      targets: [expect.objectContaining({ id: 'api', language: 'java', state: 'ready' })],
    });
    expect(f.request.mock.calls[0]?.[0]).toBe('http://127.0.0.1:4501/v3/api-docs');
  });

  it('waits for the backend until it answers, then becomes ready', async () => {
    const f = fixture();
    f.probe.mockResolvedValue(false);
    await attach(f);
    expect(f.controller.status().state).toBe('waiting-backend');
    f.probe.mockResolvedValue(true);
    await f.tick();
    expect(f.controller.status().state).toBe('ready');
  });

  it('works with the declared port alone when there is no way to inspect listeners', async () => {
    const f = fixture(false);
    await attach(f);
    expect(f.gateway.start).toHaveBeenCalledOnce();
    expect(f.controller.status().state).toBe('ready');
  });

  it('keeps the declared route while nothing listens yet', async () => {
    const f = fixture();
    f.probe.mockResolvedValue(false);
    await attach(f);
    expect(f.gateway.start).toHaveBeenCalledOnce();
    expect(f.controller.status().state).toBe('waiting-backend');
  });

  it('uses the declared port when it is one of the listeners', async () => {
    const f = fixture();
    f.state.listeners = [listener(9000), listener(8080)];
    await attach(f);
    expect(f.gateway.start).toHaveBeenLastCalledWith(
      expect.objectContaining({ upstream: { host: 'api', port: 8080 } }),
    );
  });

  it('falls back to the program listener when the declared port is not the one listening', async () => {
    const f = fixture();
    f.state.listeners = [listener(9090)];
    await attach(f);
    expect(f.gateway.start).toHaveBeenLastCalledWith(
      expect.objectContaining({ upstream: { host: '172.20.0.5', port: 9090 } }),
    );
  });
});

describe('api client controller: destination by behaviour (v1, no declared port)', () => {
  it('says there is no server and opens no route while nothing listens', async () => {
    const f = fixture();
    await attach(f, consoleJava);
    expect(f.controller.status()).toMatchObject({
      state: 'no-server',
      available: true,
      selected: 'app',
      targets: [expect.objectContaining({ id: 'app', language: 'java', state: 'no-server' })],
    });
    expect(f.gateway.start).not.toHaveBeenCalled();
  });

  it('connects to the only listener, through the container IP, once it appears', async () => {
    const f = fixture();
    await attach(f, consoleJava);
    f.state.listeners = [listener(8080)];
    await f.tick();
    expect(f.gateway.start).toHaveBeenCalledWith({
      sessionId: 's',
      upstream: { host: '172.20.0.5', port: 8080 },
      internalNetwork: 'tpi-egt-s',
      preferredPort: 0,
    });
    expect(f.controller.status().state).toBe('ready');
  });

  it('shows connecting while the listener does not answer yet', async () => {
    const f = fixture();
    f.probe.mockResolvedValue(false);
    await attach(f, consoleJava);
    f.state.listeners = [listener(8080)];
    await f.tick();
    expect(f.controller.status().state).toBe('connecting');
  });

  it('goes back to no server, and releases its route, when the program ends', async () => {
    const f = fixture();
    f.state.listeners = [listener(8080)];
    await attach(f, consoleJava);
    expect(f.controller.status().state).toBe('ready');
    f.state.listeners = [];
    await f.tick();
    expect(f.controller.status().state).toBe('no-server');
    expect(f.controller.status().available).toBe(true);
    expect(f.made[0]?.dispose).toHaveBeenCalledOnce();
    expect(
      await f.controller.send({ method: 'GET', path: '/', query: [], headers: [], body: '' }),
    ).toMatchObject({
      ok: false,
      error: 'no-backend',
    });
  });

  it('reopens the route when the program restarts on another port', async () => {
    const f = fixture();
    f.state.listeners = [listener(8080)];
    await attach(f, consoleJava);
    f.state.listeners = [listener(9090)];
    await f.tick();
    expect(f.gateway.start).toHaveBeenCalledTimes(2);
    expect(f.made[0]?.dispose).toHaveBeenCalledOnce();
    expect(f.gateway.start).toHaveBeenLastCalledWith(
      expect.objectContaining({ upstream: { host: '172.20.0.5', port: 9090 } }),
    );
  });

  it('does not recreate the route on every cycle while the listener stays the same', async () => {
    const f = fixture();
    f.state.listeners = [listener(8080)];
    await attach(f, consoleJava);
    await f.tick();
    await f.tick();
    expect(f.gateway.start).toHaveBeenCalledOnce();
  });

  it('fails closed with several listeners until the student picks one', async () => {
    const f = fixture();
    f.state.listeners = [listener(8080), listener(9090)];
    await attach(f, consoleJava);
    expect(f.gateway.start).not.toHaveBeenCalled();
    expect(f.controller.status().choices).toEqual([
      { id: 'c1:8080', port: 8080 },
      { id: 'c1:9090', port: 9090 },
    ]);
    await f.controller.choose('c1:9090');
    expect(f.gateway.start).toHaveBeenCalledWith(
      expect.objectContaining({ upstream: { host: '172.20.0.5', port: 9090 } }),
    );
    expect(f.controller.status().state).toBe('ready');
  });

  it('ignores a choice that was never offered', async () => {
    const f = fixture();
    f.state.listeners = [listener(8080), listener(9090)];
    await attach(f, consoleJava);
    await f.controller.choose('c1:1234');
    await f.controller.choose(8080);
    await f.controller.choose({ port: 8080 });
    expect(f.gateway.start).not.toHaveBeenCalled();
  });

  it('publishes only when something changed', async () => {
    const f = fixture();
    await attach(f, consoleJava);
    const before = f.published.length;
    await f.tick();
    await f.tick();
    expect(f.published.length).toBe(before);
  });
});

describe('api client controller: route lifecycle', () => {
  it('keeps waiting and retries when the route cannot be created yet', async () => {
    const f = fixture();
    // La red interna del toolchain todavía no existe: dos fallos y después funciona.
    f.gateway.start
      .mockRejectedValueOnce(new Error('Network "tpi-egt-s" does not exist.'))
      .mockRejectedValueOnce(new Error('Network "tpi-egt-s" does not exist.'));
    await attach(f);
    expect(f.controller.status()).toMatchObject({ state: 'waiting-backend', available: true });
    await f.tick();
    expect(f.controller.status().state).toBe('waiting-backend');
    await f.tick();
    expect(f.gateway.start).toHaveBeenCalledTimes(3);
    expect(f.controller.status().state).toBe('ready');
  });

  it('cancels the cycle on teardown and does not leak a handle', async () => {
    const f = fixture();
    f.gateway.start.mockRejectedValue(new Error('Network "tpi-egt-s" does not exist.'));
    await attach(f);
    await f.controller.stop();
    await f.tick();
    expect(f.gateway.start).toHaveBeenCalledTimes(1);
    expect(f.made).toHaveLength(0);
    expect(f.controller.status()).toEqual({ state: 'idle', available: false, targets: [] });
    expect(f.pendingTimers()).toBe(0);
  });

  it('tears down once and closes only its own route, also when stopped twice', async () => {
    const f = fixture();
    await attach(f);
    await f.controller.stop();
    await f.controller.stop();
    expect(f.made[0]?.dispose).toHaveBeenCalledOnce();
    expect(f.controller.status()).toEqual({ state: 'idle', available: false, targets: [] });
  });

  it('ignores a late cycle of a previous association', async () => {
    const f = fixture();
    f.state.listeners = [listener(8080)];
    await attach(f, consoleJava);
    f.controller.setAssociation({ ...consoleJava, sessionId: 's2', internalNetwork: 'tpi-egt-s2' });
    await flush();
    await f.tick();
    expect(f.gateway.start).toHaveBeenLastCalledWith(
      expect.objectContaining({ sessionId: 's2', internalNetwork: 'tpi-egt-s2' }),
    );
    // La ruta de la sesión anterior se liberó.
    expect(f.made[0]?.dispose).toHaveBeenCalled();
  });

  it('invalidates a late readiness answer after a generation change', async () => {
    const f = fixture();
    let finish: (value: boolean) => void = () => undefined;
    f.probe.mockReturnValueOnce(
      new Promise<boolean>((resolve) => {
        finish = resolve;
      }),
    );
    f.controller.setAssociation(declaredApi);
    await flush();
    f.controller.setAssociation({ ...declaredApi, sessionId: 's2' });
    await flush();
    finish(true);
    await flush();
    expect(f.controller.status().state).toBe('ready');
    expect(f.gateway.start).toHaveBeenCalledTimes(2);
  });
});

describe('api client controller: sending', () => {
  const validRequest = () => ({
    method: 'GET',
    path: '/students',
    query: [{ name: 'prefix', value: 'a' }],
    headers: [],
    body: '',
  });

  it('refuses to send without an association or without a route', async () => {
    const f = fixture();
    expect(await f.controller.send(validRequest())).toMatchObject({
      ok: false,
      error: 'no-backend',
    });
    await attach(f, consoleJava);
    expect(await f.controller.send(validRequest())).toMatchObject({
      ok: false,
      error: 'no-backend',
    });
  });

  it('rejects what the policy rejects and never reaches the network', async () => {
    const f = fixture();
    await attach(f);
    f.request.mockClear();
    expect(
      await f.controller.send({ ...validRequest(), path: 'http://evil.example/x' }),
    ).toMatchObject({ ok: false, error: 'absolute-url' });
    expect(
      await f.controller.send({ ...validRequest(), headers: [{ name: 'Host', value: 'evil' }] }),
    ).toMatchObject({ ok: false, error: 'forbidden-header' });
    expect(
      await f.controller.send({ ...validRequest(), body: 'x'.repeat(1024 * 1024 + 1) }),
    ).toMatchObject({ ok: false, error: 'body-too-large' });
    expect(f.request).not.toHaveBeenCalled();
  });

  it('sends a validated request to the loopback origin and returns the response as data', async () => {
    const f = fixture();
    await attach(f);
    const result = await f.controller.send(validRequest());
    expect(result).toMatchObject({ ok: true, status: 200, body: '{"ok":true}', truncated: false });
    expect(f.request).toHaveBeenLastCalledWith(
      'http://127.0.0.1:4501/students?prefix=a',
      expect.objectContaining({ method: 'GET', body: null }),
    );
  });

  it('sends a body as JSON unless the student chose another content type', async () => {
    const f = fixture();
    await attach(f);
    await f.controller.send({ ...validRequest(), method: 'POST', body: '{"name":"Ana"}' });
    expect(f.request).toHaveBeenLastCalledWith(
      'http://127.0.0.1:4501/students?prefix=a',
      expect.objectContaining({
        method: 'POST',
        headers: [{ name: 'Content-Type', value: 'application/json' }],
        body: '{"name":"Ana"}',
      }),
    );
    await f.controller.send({
      ...validRequest(),
      method: 'POST',
      headers: [{ name: 'content-type', value: 'text/plain' }],
      body: 'hola',
    });
    expect(f.request).toHaveBeenLastCalledWith(
      'http://127.0.0.1:4501/students?prefix=a',
      expect.objectContaining({ headers: [{ name: 'content-type', value: 'text/plain' }] }),
    );
    await f.controller.send(validRequest());
    expect(f.request).toHaveBeenLastCalledWith(
      'http://127.0.0.1:4501/students?prefix=a',
      expect.objectContaining({ headers: [] }),
    );
  });

  it('does not take the gateway 502 for a live backend', async () => {
    const f = fixture();
    await attach(f);
    f.request.mockResolvedValueOnce({
      status: 502,
      statusText: 'Bad Gateway',
      headers: [],
      body: 'The editor is not answering.\n',
      truncated: false,
    });
    expect(await f.controller.send(validRequest())).toMatchObject({
      ok: false,
      error: 'backend-unreachable',
    });
    // Un 502 propio del backend del alumno sí es una respuesta suya.
    f.request.mockResolvedValueOnce({
      status: 502,
      statusText: 'Bad Gateway',
      headers: [],
      body: 'upstream of the student',
      truncated: false,
    });
    expect(await f.controller.send(validRequest())).toMatchObject({ ok: true, status: 502 });
  });

  it('propagates truncation and turns transport failures into data', async () => {
    const f = fixture();
    await attach(f);
    f.request.mockResolvedValueOnce({ ...okResponse('x'), truncated: true });
    expect(await f.controller.send(validRequest())).toMatchObject({ ok: true, truncated: true });
    f.request.mockRejectedValueOnce(new Error('boom'));
    expect(await f.controller.send(validRequest())).toMatchObject({
      ok: false,
      error: 'network-error',
    });
  });

  it('cancels the request in flight', async () => {
    const f = fixture();
    await attach(f);
    f.request.mockImplementationOnce(
      (_url, init) =>
        new Promise((_resolve, reject) => {
          init.signal?.addEventListener('abort', () => {
            reject(new Error('aborted'));
          });
        }),
    );
    const pending = f.controller.send(validRequest());
    await flush();
    f.controller.cancel();
    expect(await pending).toMatchObject({ ok: false, error: 'network-error' });
  });
});

const route = (method: ScannedRoute['method'], path: string, line = 5): ScannedRoute => ({
  method,
  path,
  file: 'src/Main.java',
  line,
  partial: false,
});
const NO_FILES: readonly SourceFile[] = [{ path: 'src/Main.java', content: 'x' }];

function withCode(initial: ScanResult['routes'], openapi?: string) {
  const code = { signature: 'v1', routes: initial };
  const sources = {
    signature: vi.fn(() => Promise.resolve(code.signature)),
    read: vi.fn(() => Promise.resolve(NO_FILES)),
  };
  const scanner = {
    scan: vi.fn(() => Promise.resolve({ routes: code.routes, skipped: [] }) as Promise<ScanResult>),
  };
  const f = fixture(true, { sources, scanner });
  if (openapi === undefined) {
    f.request.mockImplementation(() => Promise.resolve({ ...okResponse(''), status: 404 }));
  } else {
    f.request.mockImplementation((url) =>
      Promise.resolve(
        url.endsWith('/v3/api-docs') ? okResponse(openapi) : { ...okResponse(''), status: 404 },
      ),
    );
  }
  return { f, code, sources, scanner };
}

describe('api client controller: endpoints from the code and from the API', () => {
  it('lists the endpoints of the code when the backend publishes no OpenAPI', async () => {
    const { f } = withCode([route('GET', '/ping')]);
    await attach(f);
    const discovery = f.last()?.discovery;
    expect(discovery).toMatchObject({ kind: 'code' });
    expect(discovery?.kind === 'code' ? discovery.endpoints[0] : undefined).toMatchObject({
      method: 'GET',
      path: '/ping',
      source: 'code',
      location: { file: 'src/Main.java', line: 5 },
    });
    expect(discovery?.kind === 'code' ? discovery.endpoints[0]?.needsRestart : 1).toBeUndefined();
  });

  it('lists the code even before the program runs (no server)', async () => {
    const { f } = withCode([route('GET', '/ping')]);
    await attach(f, consoleJava);
    expect(f.controller.status().state).toBe('no-server');
    expect(f.last()?.discovery.kind).toBe('code');
    expect(f.gateway.start).not.toHaveBeenCalled();
  });

  it('merges the OpenAPI with the code and asks for a restart for what is only in the code', async () => {
    const openapi = JSON.stringify({
      paths: { '/students': { get: { tags: ['s'], summary: 'List' } } },
    });
    const { f } = withCode([route('GET', '/students', 12), route('GET', '/new', 20)], openapi);
    await attach(f);
    const discovery = f.last()?.discovery;
    expect(discovery?.kind).toBe('document');
    const endpoints = discovery?.kind === 'document' ? discovery.endpoints : [];
    expect(
      endpoints.map(
        (e) => `${e.method} ${e.path} ${e.source ?? ''} ${String(e.needsRestart ?? false)}`,
      ),
    ).toEqual(['GET /students both false', 'GET /new code true']);
    expect(endpoints[0]?.location).toEqual({ file: 'src/Main.java', line: 12 });
  });

  it('rescans only when the files changed, and a change makes the OpenAPI stale', async () => {
    const openapi = JSON.stringify({ paths: { '/students': { get: {} } } });
    const { f, code, scanner } = withCode([route('GET', '/students')], openapi);
    await attach(f);
    expect(scanner.scan).toHaveBeenCalledTimes(1);
    await f.tick();
    expect(scanner.scan).toHaveBeenCalledTimes(1);

    code.signature = 'v2';
    code.routes = [route('GET', '/students'), route('POST', '/students', 30)];
    await f.tick();
    expect(scanner.scan).toHaveBeenCalledTimes(2);
    const discovery = f.last()?.discovery;
    const added =
      discovery?.kind === 'document'
        ? discovery.endpoints.find((e) => e.method === 'POST')
        : undefined;
    expect(added).toMatchObject({ source: 'code', needsRestart: true });
  });

  it('forces a rescan when the endpoints are asked for (opening the tab, refresh)', async () => {
    const { f, scanner } = withCode([route('GET', '/ping')]);
    await attach(f);
    await f.controller.endpoints();
    expect(scanner.scan).toHaveBeenCalledTimes(2);
  });

  it('keeps working when the code cannot be read or scanned', async () => {
    const sources = { signature: vi.fn(() => Promise.reject(new Error('x'))), read: vi.fn() };
    const scanner = { scan: vi.fn() };
    const f = fixture(true, { sources, scanner });
    await attach(f);
    expect(f.controller.status().state).toBe('ready');
    expect(scanner.scan).not.toHaveBeenCalled();

    const broken = {
      signature: vi.fn(() => Promise.resolve('v1')),
      read: vi.fn(() => Promise.resolve(NO_FILES)),
    };
    const failing = { scan: vi.fn(() => Promise.reject(new Error('parse'))) };
    const g = fixture(true, { sources: broken, scanner: failing });
    await attach(g);
    expect(g.controller.status().state).toBe('ready');
  });

  it('forgets the code of a previous association', async () => {
    const { f, code } = withCode([route('GET', '/ping')]);
    await attach(f);
    expect(f.last()?.discovery.kind).toBe('code');
    code.routes = [];
    code.signature = 'other';
    f.controller.setAssociation({ ...declaredApi, sessionId: 's2', internalNetwork: 'tpi-egt-s2' });
    await flush();
    expect(f.last()?.discovery.kind).toBe('none');
  });
});

describe('api client controller: a backend that never answers', () => {
  it('bounds the default readiness probe and aborts its request, so probes do not pile up', async () => {
    const timeout = new AbortController();
    const spy = vi.spyOn(AbortSignal, 'timeout').mockReturnValue(timeout.signal);
    let seen: AbortSignal | undefined;
    const request = vi.fn<ApiHttp>((url, init) => {
      if (url.endsWith('/')) seen = init.signal;
      return new Promise<ApiHttpResponse>(() => undefined);
    });
    const controller = createApiClientController({
      gateway: {
        start: () =>
          Promise.resolve({ containerId: 'g', port: 4501, dispose: () => Promise.resolve() }),
      },
      request,
      deadlineMs: 5_000,
    });
    controller.setAssociation(declaredApi);
    await flush();
    expect(seen?.aborted).toBe(false);
    timeout.abort();
    expect(seen?.aborted).toBe(true);
    expect(spy).toHaveBeenCalledWith(5_000);
    await controller.stop();
    vi.restoreAllMocks();
  });
});

describe('api client controller: polling follows whether the tab is open', () => {
  function polling() {
    const scheduled: { callback: () => void; ms: number; cancelled: boolean }[] = [];
    const backend = { listeners: vi.fn(() => Promise.resolve([] as BackendListener[])) };
    const controller = createApiClientController({
      gateway: {
        start: () =>
          Promise.resolve({ containerId: 'g', port: 4501, dispose: () => Promise.resolve() }),
      },
      request: vi.fn<ApiHttp>(() => Promise.resolve(okResponse())),
      probe: () => Promise.resolve(true),
      backend,
      probeIntervalMs: 2_000,
      idleIntervalMs: 10_000,
      deadlineMs: 5_000,
      schedule: (callback, ms) => {
        const entry = { callback, ms, cancelled: false };
        scheduled.push(entry);
        return () => {
          entry.cancelled = true;
        };
      },
    });
    const pending = () => scheduled.filter((entry) => !entry.cancelled);
    const fire = async () => {
      const entry = pending().at(-1);
      // Un temporizador que se dispara se consume: ya no cuenta como pendiente.
      if (entry !== undefined) entry.cancelled = true;
      entry?.callback();
      await flush();
    };
    return { controller, backend, scheduled, pending, fire };
  }

  it('polls slowly while the tab is closed and at the normal rate once it is open', async () => {
    const p = polling();
    p.controller.setAssociation(consoleJava);
    await flush();
    expect(p.pending().map((entry) => entry.ms)).toEqual([10_000]);

    p.controller.setVisible(true);
    await flush();
    expect(p.pending().map((entry) => entry.ms)).toEqual([2_000]);

    // Al cerrar la pestaña el siguiente ciclo ya vuelve al ritmo lento.
    p.controller.setVisible(false);
    await p.fire();
    expect(p.pending().map((entry) => entry.ms)).toEqual([10_000]);
  });

  it('opening the tab runs a cycle at once and leaves a single loop', async () => {
    const p = polling();
    p.controller.setAssociation(consoleJava);
    await flush();
    const before = p.backend.listeners.mock.calls.length;
    p.controller.setVisible(true);
    await flush();
    expect(p.backend.listeners.mock.calls.length).toBe(before + 1);
    expect(p.pending()).toHaveLength(1);
    await p.fire();
    expect(p.pending()).toHaveLength(1);
  });

  it('a slow cycle still in flight does not schedule behind the one that replaced it', async () => {
    const p = polling();
    let release: (value: BackendListener[]) => void = () => undefined;
    p.backend.listeners.mockReturnValueOnce(
      new Promise<BackendListener[]>((resolve) => {
        release = resolve;
      }),
    );
    p.controller.setAssociation(consoleJava);
    await flush();
    p.controller.setVisible(true);
    await flush();
    release([]);
    await flush();
    expect(p.pending()).toHaveLength(1);
    expect(p.pending()[0]?.ms).toBe(2_000);
  });

  it('showing or hiding the tab without an association does nothing', async () => {
    const p = polling();
    p.controller.setVisible(true);
    p.controller.setVisible(false);
    await flush();
    expect(p.backend.listeners).not.toHaveBeenCalled();
    expect(p.scheduled).toHaveLength(0);
  });

  it('asking for the same visibility twice does not run another cycle', async () => {
    const p = polling();
    p.controller.setAssociation(consoleJava);
    p.controller.setVisible(true);
    await flush();
    const calls = p.backend.listeners.mock.calls.length;
    p.controller.setVisible(true);
    await flush();
    expect(p.backend.listeners.mock.calls.length).toBe(calls);
  });

  it('keeps backing off when the route cannot be created, from the slow rate', async () => {
    const p = polling();
    p.controller.setAssociation(declaredApi);
    await flush();
    expect(p.pending()[0]?.ms).toBe(10_000);
  });
});
