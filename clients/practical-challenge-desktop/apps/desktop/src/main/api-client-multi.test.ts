import { describe, expect, it, vi } from 'vitest';
import { createApiClientController, type ApiClientDeps } from './api-client-controller';
import type { ApiBackendProbe, ApiBackendScope, BackendListener } from './api-backend-probe';
import type { ApiHttp, ApiHttpResponse } from './api-http';
import type { ScanResult, SourceFile } from './api-scanner/route-types';
import type { ApiState } from '../shared/api';
import type { ApiAssociation, ApiTargetSpec } from './api-target';

/**
 * Un desafío con varios componentes: dos backends (Java y C#) y un front. Cada backend tiene su propia
 * ruta, su propio estado y su propia lista; el alumno elige a cuál le pega y nada se elige solo.
 */

const flush = async () => {
  for (let i = 0; i < 80; i += 1) await Promise.resolve();
};
const okResponse = (body = '{"ok":true}'): ApiHttpResponse => ({
  status: 200,
  statusText: 'OK',
  headers: [],
  body,
  truncated: false,
});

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

const JAVA = spec('api-java', {
  name: 'API de alumnos',
  language: 'java',
  declared: { host: 'api-java', port: 8080 },
  excludedPorts: [8081, 4200],
});
const DOTNET = spec('api-dotnet', {
  name: 'Servicio de notas',
  language: 'csharp',
  image: 'dotnet@sha256:def',
  declared: { host: 'api-dotnet', port: 8081 },
  excludedPorts: [8080, 4200],
});
const WEB = spec('web', { role: 'frontend', language: 'node', workdir: '/workspace/web' });
const TWO_BACKENDS = association([JAVA, DOTNET, WEB]);

function fixture(extra: Partial<ApiClientDeps> = {}) {
  const timers = new Set<() => void>();
  const disposed: string[] = [];
  let made = 0;
  const gateway = {
    start: vi.fn((request: { instance?: string }) => {
      made += 1;
      const port = 4500 + made;
      const label = request.instance ?? 'single';
      return Promise.resolve({
        containerId: `g${String(made)}`,
        port,
        dispose: vi.fn(() => {
          disposed.push(label);
          return Promise.resolve();
        }),
      });
    }),
  };
  // Qué gateway (puerto local) responde: un backend caído no responde, el otro sí.
  const alive = new Map<number, boolean>();
  const request = vi.fn<ApiHttp>(() => Promise.resolve(okResponse()));
  const probe = vi.fn((url: string) => {
    const port = Number(new URL(url).port);
    return Promise.resolve(alive.get(port) ?? true);
  });
  const listeners: Record<string, BackendListener[]> = {};
  const scopes: ApiBackendScope[] = [];
  const backend: ApiBackendProbe = {
    listeners: vi.fn((scope: ApiBackendScope) => {
      scopes.push(scope);
      return Promise.resolve(listeners[scope.alias] ?? []);
    }),
  };
  const published: ApiState[] = [];
  const controller = createApiClientController({
    gateway,
    request,
    probe,
    backend,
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
    alive,
    listeners,
    scopes,
    disposed,
    published,
    tick: async () => {
      const due = [...timers];
      timers.clear();
      for (const callback of due) callback();
      await flush();
    },
    status: () => controller.status(),
    attach: async (value: ApiAssociation) => {
      controller.setAssociation(value);
      await flush();
    },
  };
}

const get = (path: string, target?: string) => ({
  ...(target === undefined ? {} : { target }),
  method: 'GET',
  path,
  query: [],
  headers: [],
  body: '',
});

describe('several backends: destinations', () => {
  it('lists every component with its name, language and state, the front without an API', async () => {
    const f = fixture();
    await f.attach(TWO_BACKENDS);
    expect(f.status().targets).toEqual([
      expect.objectContaining({
        id: 'api-java',
        name: 'API de alumnos',
        role: 'backend',
        language: 'java',
        port: 8080,
        selectable: true,
        state: 'ready',
      }),
      expect.objectContaining({
        id: 'api-dotnet',
        name: 'Servicio de notas',
        role: 'backend',
        language: 'csharp',
        port: 8081,
        selectable: true,
        state: 'ready',
      }),
      expect.objectContaining({
        id: 'web',
        role: 'frontend',
        selectable: false,
        disabledReason: 'no-api',
        state: 'idle',
      }),
    ]);
  });

  it('opens one gateway per backend, each to its own port and with its own instance', async () => {
    const f = fixture();
    await f.attach(TWO_BACKENDS);
    expect(f.gateway.start).toHaveBeenCalledTimes(2);
    expect(f.gateway.start).toHaveBeenCalledWith({
      sessionId: 's',
      upstream: { host: 'api-java', port: 8080 },
      internalNetwork: 'tpi-egt-s',
      preferredPort: 0,
      instance: 'api-java',
    });
    expect(f.gateway.start).toHaveBeenCalledWith({
      sessionId: 's',
      upstream: { host: 'api-dotnet', port: 8081 },
      internalNetwork: 'tpi-egt-s',
      preferredPort: 0,
      instance: 'api-dotnet',
    });
  });

  it('does not choose a backend for the student', async () => {
    const f = fixture();
    await f.attach(TWO_BACKENDS);
    expect(f.status().selected).toBeUndefined();
    expect(f.status().state).toBe('idle');
    expect(await f.controller.send(get('/students'))).toMatchObject({
      ok: false,
      error: 'no-target',
    });
    expect(f.request.mock.calls.every(([url]) => !url.endsWith('/students'))).toBe(true);
  });

  it('sends to the backend the student chose and to no other', async () => {
    const f = fixture();
    await f.attach(TWO_BACKENDS);
    await f.controller.select('api-dotnet');
    expect(f.status().selected).toBe('api-dotnet');
    await f.controller.send(get('/students'));
    const sent = f.request.mock.calls
      .map(([url]) => url)
      .filter((url) => url.endsWith('/students'));
    // El segundo gateway se abrió después: es el del backend C#.
    expect(sent).toEqual(['http://127.0.0.1:4502/students']);
  });

  it('can send to a backend that is not the selected one by naming it', async () => {
    const f = fixture();
    await f.attach(TWO_BACKENDS);
    await f.controller.select('api-dotnet');
    await f.controller.send(get('/ping', 'api-java'));
    const sent = f.request.mock.calls.map(([url]) => url).filter((url) => url.endsWith('/ping'));
    expect(sent).toEqual(['http://127.0.0.1:4501/ping']);
  });

  it('refuses to select a front or something that is not a component of the challenge', async () => {
    const f = fixture();
    await f.attach(TWO_BACKENDS);
    await f.controller.select('web');
    await f.controller.select('nope');
    await f.controller.select(42);
    expect(f.status().selected).toBeUndefined();
    expect(await f.controller.send(get('/x', 'web'))).toMatchObject({
      ok: false,
      error: 'invalid-target',
    });
  });

  it('keeps one single backend selected without asking, whatever fronts surround it', async () => {
    const f = fixture();
    await f.attach(association([JAVA, WEB]));
    expect(f.status().selected).toBe('api-java');
    expect(f.status().state).toBe('ready');
    // Con un solo backend el gateway es el de siempre: sin instancia.
    expect(f.gateway.start).toHaveBeenCalledWith(
      expect.not.objectContaining({ instance: expect.anything() as unknown }),
    );
  });
});

describe('several backends: one does not block the other', () => {
  it('a backend that is down does not stop the other one from being ready', async () => {
    const f = fixture();
    f.alive.set(4501, false);
    await f.attach(TWO_BACKENDS);
    const [java, dotnet] = f.status().targets;
    expect(java?.state).toBe('waiting-backend');
    expect(dotnet?.state).toBe('ready');
    await f.controller.select('api-dotnet');
    expect(f.status().state).toBe('ready');
    expect(await f.controller.send(get('/students'))).toMatchObject({ ok: true });
  });

  it('names the selected backend in what it can say when it is down', async () => {
    const f = fixture();
    f.alive.set(4501, false);
    await f.attach(TWO_BACKENDS);
    await f.controller.select('api-java');
    expect(f.status().state).toBe('waiting-backend');
    expect(f.status().targets[0]?.name).toBe('API de alumnos');
  });

  it('becomes ready when the backend that was down answers', async () => {
    const f = fixture();
    f.alive.set(4501, false);
    await f.attach(TWO_BACKENDS);
    f.alive.set(4501, true);
    await f.tick();
    expect(f.status().targets[0]?.state).toBe('ready');
  });
});

describe('several backends: listeners belong to their own component', () => {
  const consoleJava = spec('worker-java', { name: 'Worker Java' });
  const consoleDotnet = spec('worker-dotnet', { name: 'Worker C#', language: 'csharp' });
  const consoles = association([consoleJava, consoleDotnet]);

  it('asks the probe for each backend by its alias, never by the shared image', async () => {
    const f = fixture();
    await f.attach(consoles);
    const aliases = f.scopes.map((scope) => scope.alias).sort();
    expect(aliases).toEqual(['worker-dotnet', 'worker-java']);
    expect(f.scopes.every((scope) => !scope.matchByImage)).toBe(true);
  });

  it('keeps matching by image when there is only one backend, as before', async () => {
    const f = fixture();
    await f.attach(association([consoleJava]));
    expect(f.scopes[0]?.matchByImage).toBe(true);
  });

  it('gives each console backend the port of its own container', async () => {
    const f = fixture();
    f.listeners['worker-java'] = [{ id: 'c1:9000', host: '172.20.0.5', port: 9000 }];
    f.listeners['worker-dotnet'] = [{ id: 'c2:9100', host: '172.20.0.6', port: 9100 }];
    await f.attach(consoles);
    expect(f.gateway.start).toHaveBeenCalledWith(
      expect.objectContaining({
        upstream: { host: '172.20.0.5', port: 9000 },
        instance: 'worker-java',
      }),
    );
    expect(f.gateway.start).toHaveBeenCalledWith(
      expect.objectContaining({
        upstream: { host: '172.20.0.6', port: 9100 },
        instance: 'worker-dotnet',
      }),
    );
  });

  it('asks the student to choose when one backend listens on several ports', async () => {
    const f = fixture();
    f.listeners['worker-java'] = [
      { id: 'c1:9000', host: '172.20.0.5', port: 9000 },
      { id: 'c1:9001', host: '172.20.0.5', port: 9001 },
    ];
    await f.attach(consoles);
    await f.controller.select('worker-java');
    expect(f.status().choices).toEqual([
      { id: 'c1:9000', port: 9000 },
      { id: 'c1:9001', port: 9001 },
    ]);
    // Mientras no elija, no se abre una ruta a ese backend.
    expect(f.gateway.start).not.toHaveBeenCalled();
    await f.controller.choose('c1:9001');
    expect(f.gateway.start).toHaveBeenCalledWith(
      expect.objectContaining({
        upstream: { host: '172.20.0.5', port: 9001 },
        instance: 'worker-java',
      }),
    );
  });

  it('keeps the case of one console backend and a single listener, as before', async () => {
    const f = fixture();
    f.listeners['worker-java'] = [{ id: 'c1:9000', host: '172.20.0.5', port: 9000 }];
    await f.attach(association([consoleJava]));
    expect(f.gateway.start).toHaveBeenCalledWith(
      expect.objectContaining({ upstream: { host: '172.20.0.5', port: 9000 } }),
    );
  });
});

describe('several backends: the endpoints of each one', () => {
  const javaFiles: SourceFile[] = [{ path: 'api-java/src/Main.java', content: 'j' }];
  const dotnetFiles: SourceFile[] = [{ path: 'api-dotnet/Program.cs', content: 'c' }];
  const route = (path: string, file: string) => ({
    method: 'GET' as const,
    path,
    file,
    line: 3,
    partial: false,
  });

  function withCode() {
    const sources = {
      signature: vi.fn(() => Promise.resolve('v1')),
      read: vi.fn(() => Promise.resolve([...javaFiles, ...dotnetFiles])),
    };
    const scanner = {
      scan: vi.fn((files: readonly SourceFile[]) => {
        const first = files[0]?.path ?? '';
        const routes = first.startsWith('api-java')
          ? [route('/students', first)]
          : [route('/grades', first)];
        return Promise.resolve({ routes, skipped: [] } as ScanResult);
      }),
    };
    const f = fixture({ sources, scanner });
    f.request.mockImplementation(() => Promise.resolve({ ...okResponse(''), status: 404 }));
    return { f, scanner };
  }

  it('scans the folder of each backend on its own', async () => {
    const { f, scanner } = withCode();
    await f.attach(TWO_BACKENDS);
    const scanned = scanner.scan.mock.calls.map(([files]) => files.map((file) => file.path));
    expect(scanned).toContainEqual(['api-java/src/Main.java']);
    expect(scanned).toContainEqual(['api-dotnet/Program.cs']);
  });

  it('lists only the endpoints of the selected backend, each labelled with its component', async () => {
    const { f } = withCode();
    await f.attach(TWO_BACKENDS);
    await f.controller.select('api-java');
    const java = f.published.at(-1)?.discovery;
    expect(java?.kind === 'code' ? java.endpoints.map((e) => [e.path, e.component]) : []).toEqual([
      ['/students', 'api-java'],
    ]);
    await f.controller.select('api-dotnet');
    const dotnet = f.published.at(-1)?.discovery;
    expect(
      dotnet?.kind === 'code' ? dotnet.endpoints.map((e) => [e.path, e.component]) : [],
    ).toEqual([['/grades', 'api-dotnet']]);
  });

  it('does not label the endpoints when there is a single backend', async () => {
    const { f } = withCode();
    await f.attach(association([JAVA]));
    const discovery = f.published.at(-1)?.discovery;
    expect(
      discovery?.kind === 'code'
        ? discovery.endpoints.every((e) => e.component === undefined)
        : false,
    ).toBe(true);
  });

  it('does not scan a Node backend: its list comes only from its OpenAPI', async () => {
    const node = spec('api-node', {
      language: 'node',
      name: 'API Node',
      declared: { host: 'api-node', port: 3000 },
    });
    const { f, scanner } = withCode();
    await f.attach(association([JAVA, node]));
    const scanned = scanner.scan.mock.calls.flatMap(([files]) => files.map((file) => file.path));
    expect(scanned.every((path) => path.startsWith('api-java'))).toBe(true);
    expect(f.status().targets.find((target) => target.id === 'api-node')).toMatchObject({
      language: 'node',
      selectable: true,
    });
  });

  it('gives no code to a backend whose folder cannot be isolated', async () => {
    const sources = {
      signature: vi.fn(() => Promise.resolve('v1')),
      read: vi.fn(() => Promise.resolve([...javaFiles, ...dotnetFiles])),
    };
    const scanner = {
      scan: vi.fn((files: readonly SourceFile[]) =>
        Promise.resolve({
          routes: files.length === 0 ? [] : [route('/students', files[0]?.path ?? '')],
          skipped: [],
        } as ScanResult),
      ),
    };
    const f = fixture({ sources, scanner });
    f.request.mockImplementation(() => Promise.resolve({ ...okResponse(''), status: 404 }));
    // Un stack v1 monta los dos backends en /workspace: no hay carpeta que los separe.
    const flatJava = spec('api-java', {
      declared: { host: 'api-java', port: 8080 },
      workdir: '/workspace',
    });
    const flatDotnet = spec('api-dotnet', {
      language: 'csharp',
      image: 'dotnet@sha256:def',
      declared: { host: 'api-dotnet', port: 8081 },
      workdir: '/workspace',
    });
    await f.attach(association([flatJava, flatDotnet]));
    expect(scanner.scan.mock.calls.map(([files]) => files.map((file) => file.path))).toEqual([
      [],
      [],
    ]);
    await f.controller.select('api-java');
    // Sin archivos propios no se le atribuye la ruta del otro backend.
    expect(f.published.at(-1)?.discovery).toEqual({ kind: 'none' });
  });

  it('reports the files each backend could not read, not the total', async () => {
    const sources = {
      signature: vi.fn(() => Promise.resolve('v1')),
      read: vi.fn(() => Promise.resolve([...javaFiles, ...dotnetFiles])),
    };
    const scanner = {
      scan: vi.fn((files: readonly SourceFile[]) => {
        const own = files[0]?.path ?? '';
        const count = own.startsWith('api-java') ? 2 : 1;
        return Promise.resolve({
          routes: [route('/ping', own)],
          skipped: Array.from({ length: count }, () => ({
            file: own,
            reason: 'too-large' as const,
          })),
        } as ScanResult);
      }),
    };
    const f = fixture({ sources, scanner });
    f.request.mockImplementation(() => Promise.resolve({ ...okResponse(''), status: 404 }));
    await f.attach(TWO_BACKENDS);
    await f.controller.select('api-java');
    expect(f.published.at(-1)?.discovery).toMatchObject({ skipped: 2 });
    await f.controller.select('api-dotnet');
    expect(f.published.at(-1)?.discovery).toMatchObject({ skipped: 1 });
  });
});

describe('several backends: lifecycle', () => {
  it('closes every route when the session ends, and each exactly once', async () => {
    const f = fixture();
    await f.attach(TWO_BACKENDS);
    await f.controller.stop();
    await f.controller.stop();
    expect([...f.disposed].sort()).toEqual(['api-dotnet', 'api-java']);
    expect(f.status()).toEqual({ state: 'idle', available: false, targets: [] });
  });

  it('is the same challenge when nothing that defines a destination changed: no new gateways', async () => {
    const f = fixture();
    await f.attach(TWO_BACKENDS);
    await f.attach({ ...TWO_BACKENDS });
    expect(f.gateway.start).toHaveBeenCalledTimes(2);
  });

  it('forgets the chosen backend when the challenge changes', async () => {
    const f = fixture();
    await f.attach(TWO_BACKENDS);
    await f.controller.select('api-dotnet');
    await f.attach(association([JAVA, DOTNET]));
    expect(f.status().selected).toBeUndefined();
  });

  it('exposes an opaque scope for the attempt and never the attempt key', async () => {
    const f = fixture();
    await f.attach(TWO_BACKENDS);
    const scope = f.status().scope;
    expect(scope).toMatch(/^[0-9a-f]{16}$/);
    expect(JSON.stringify(f.status())).not.toContain('"a"');
  });
});

describe('a backend that declares where its OpenAPI document is', () => {
  const doc = (path: string): string =>
    JSON.stringify({
      openapi: '3.0.0',
      info: { title: 't', version: '1' },
      paths: { [path]: { get: { summary: 's' } } },
    });

  it('is read from the declared path first, even when /v3/api-docs also answers', async () => {
    const declared = spec('api-java', {
      declared: { host: 'api-java', port: 8080 },
      openapiPath: '/api-docs',
    });
    const f = fixture();
    f.request.mockImplementation((url) =>
      Promise.resolve(
        url.endsWith('/api-docs') && !url.endsWith('/v3/api-docs')
          ? okResponse(doc('/from-declared'))
          : url.endsWith('/v3/api-docs')
            ? okResponse(doc('/from-known'))
            : { ...okResponse(''), status: 404 },
      ),
    );
    await f.attach(association([declared]));
    const discovery = f.published.at(-1)?.discovery;
    expect(discovery).toMatchObject({ kind: 'document', source: '/api-docs' });
    expect(discovery?.kind === 'document' ? discovery.endpoints.map((e) => e.path) : []).toEqual([
      '/from-declared',
    ]);
    const probed = f.request.mock.calls
      .map(([url]) => url)
      .filter((url) => url.includes('api-docs'));
    expect(probed[0]).toMatch(/\/api-docs$/);
    expect(probed.some((url) => url.endsWith('/v3/api-docs'))).toBe(false);
  });

  it('falls back to the known routes when the declared one is not there', async () => {
    const declared = spec('api-java', {
      declared: { host: 'api-java', port: 8080 },
      openapiPath: '/api-docs',
    });
    const f = fixture();
    f.request.mockImplementation((url) =>
      Promise.resolve(
        url.endsWith('/v3/api-docs')
          ? okResponse(doc('/from-known'))
          : { ...okResponse(''), status: 404 },
      ),
    );
    await f.attach(association([declared]));
    expect(f.published.at(-1)?.discovery).toMatchObject({
      kind: 'document',
      source: '/v3/api-docs',
    });
  });

  it('keeps the usual order for a backend that declares nothing', async () => {
    const f = fixture();
    f.request.mockImplementation((url) =>
      Promise.resolve(
        url.endsWith('/v3/api-docs')
          ? okResponse(doc('/from-known'))
          : { ...okResponse(''), status: 404 },
      ),
    );
    await f.attach(association([JAVA]));
    expect(f.published.at(-1)?.discovery).toMatchObject({
      kind: 'document',
      source: '/v3/api-docs',
    });
  });
});
