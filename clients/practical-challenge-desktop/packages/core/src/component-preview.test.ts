import { parseStack, type Stack } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import { previewTargetsOf } from './component-preview';

const DIGEST = `sha256:${'d'.repeat(64)}`;
const limits = { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 };

const component = (
  alias: string,
  role: 'BACKEND' | 'FRONTEND',
  mode: string,
  extra: object = {},
): object => ({
  alias,
  image: `${role === 'FRONTEND' ? 'node' : 'maven'}@${DIGEST}`,
  workdir: `/workspace/components/${alias}`,
  kinds: ['RUN'],
  runnerProfile: role === 'FRONTEND' ? 'node' : 'maven',
  component: { function: role, mode },
  limits,
  ...extra,
});

const port = (alias: string, containerPort: number, extra: object = {}): object => ({
  name: alias,
  containerPort,
  hostPort: 10_000 + containerPort,
  protocol: 'tcp',
  toolchain: alias,
  ...extra,
});

const v2 = (toolchains: object[], ports: object[]): Stack => {
  const parsed = parseStack({ schemaVersion: 2, toolchains, ports });
  if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
  return parsed.value;
};

const v1 = (toolchains: object[], ports: object[]): Stack => {
  const parsed = parseStack({ schemaVersion: 1, toolchains, ports });
  if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
  return parsed.value;
};

describe('previewTargetsOf: the unflagged fallbacks', () => {
  it('previews the only browser dev server, at the application root', () => {
    const stack = v2([component('web', 'FRONTEND', 'BROWSER_DEV_SERVER')], [port('web', 4200)]);
    expect(previewTargetsOf(stack)).toEqual([
      { port: stack.ports[0], alias: 'web', mode: 'BROWSER_DEV_SERVER' },
    ]);
  });

  it('previews an HTTP service whose port is flagged, carrying its declared route', () => {
    const stack = v2(
      [
        component('api', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/swagger-ui/index.html' }),
        component('web', 'FRONTEND', 'BROWSER_DEV_SERVER'),
      ],
      [port('api', 8080, { preview: true }), port('web', 4200)],
    );
    const targets = previewTargetsOf(stack);
    expect(targets).toHaveLength(1);
    expect(targets[0]?.port).toEqual(stack.ports[0]);
    expect(targets[0]?.path).toBe('/swagger-ui/index.html');
  });

  it('previews a flagged browser dev server with its route when it declares one', () => {
    const stack = v2(
      [
        component('web-a', 'FRONTEND', 'BROWSER_DEV_SERVER'),
        component('web-b', 'FRONTEND', 'BROWSER_DEV_SERVER', { previewPath: '/app' }),
      ],
      [port('web-a', 4200), port('web-b', 4201, { preview: true })],
    );
    expect(previewTargetsOf(stack)).toEqual([
      { port: stack.ports[1], alias: 'web-b', mode: 'BROWSER_DEV_SERVER', path: '/app' },
    ]);
  });

  it('returns nothing when several components are candidates and none is flagged', () => {
    const stack = v2(
      [
        component('web-a', 'FRONTEND', 'BROWSER_DEV_SERVER'),
        component('web-b', 'FRONTEND', 'BROWSER_DEV_SERVER'),
      ],
      [port('web-a', 4200), port('web-b', 4201)],
    );
    expect(previewTargetsOf(stack)).toEqual([]);
  });

  it('previews the only backend that declares its route, without a flag', () => {
    const stack = v2(
      [component('api', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/swagger-ui/index.html' })],
      [port('api', 8080)],
    );
    expect(previewTargetsOf(stack)).toEqual([
      {
        port: stack.ports[0],
        alias: 'api',
        mode: 'HTTP_SERVICE',
        path: '/swagger-ui/index.html',
      },
    ]);
  });

  it('returns nothing when the only server is a backend that declares no route', () => {
    const stack = v2([component('api', 'BACKEND', 'HTTP_SERVICE')], [port('api', 8080)]);
    expect(previewTargetsOf(stack)).toEqual([]);
  });

  it('lets a browser dev server win over a backend that declares its route', () => {
    const stack = v2(
      [
        component('api', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/swagger-ui/index.html' }),
        component('web', 'FRONTEND', 'BROWSER_DEV_SERVER'),
      ],
      [port('api', 8080), port('web', 4200)],
    );
    expect(previewTargetsOf(stack)).toEqual([
      { port: stack.ports[1], alias: 'web', mode: 'BROWSER_DEV_SERVER' },
    ]);
  });

  it('returns nothing when two backends declare a route and none is flagged', () => {
    const stack = v2(
      [
        component('api-a', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/a/swagger-ui/index.html' }),
        component('api-b', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/b/swagger-ui/index.html' }),
      ],
      [port('api-a', 8080), port('api-b', 8081)],
    );
    expect(previewTargetsOf(stack)).toEqual([]);
  });

  it('returns nothing when there is no server at all', () => {
    const stack = v2([component('cli', 'BACKEND', 'CONSOLE')], []);
    expect(previewTargetsOf(stack)).toEqual([]);
  });

  it('returns nothing for a v1 stack that owns no port', () => {
    const stack = v1(
      [{ alias: 'maven', image: `maven@${DIGEST}`, workdir: '/workspace', kinds: ['RUN'], limits }],
      [{ name: 'db', containerPort: 5432, hostPort: 5432, protocol: 'tcp' }],
    );
    expect(previewTargetsOf(stack)).toEqual([]);
  });
});

describe('previewTargetsOf', () => {
  const apiAndJava = (): Stack =>
    v2(
      [
        component('api', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/swagger-ui.html' }),
        component('java-backend', 'BACKEND', 'HTTP_SERVICE'),
        component('web', 'FRONTEND', 'BROWSER_DEV_SERVER'),
      ],
      [
        port('web', 4200),
        port('java-backend', 8081, { preview: true }),
        port('api', 8080, { preview: true }),
      ],
    );

  it('lists every flagged server port, each with its alias, mode and route', () => {
    const targets = previewTargetsOf(apiAndJava());
    expect(targets.map((target) => target.alias)).toEqual(['api', 'java-backend']);
    expect(targets[0]).toMatchObject({
      alias: 'api',
      mode: 'HTTP_SERVICE',
      path: '/swagger-ui.html',
    });
    expect(targets[0]?.port.containerPort).toBe(8080);
    expect(targets[1]?.mode).toBe('HTTP_SERVICE');
    expect(targets[1]?.path).toBeUndefined();
  });

  it('orders the list by component start order, not by ports order', () => {
    const stack = v2(
      [
        component('late', 'BACKEND', 'HTTP_SERVICE', { dependsOn: [{ componentId: 'early' }] }),
        component('early', 'BACKEND', 'HTTP_SERVICE'),
      ],
      [port('late', 8081, { preview: true }), port('early', 8080, { preview: true })],
    );
    expect(previewTargetsOf(stack).map((target) => target.alias)).toEqual(['early', 'late']);
  });

  it('lists a flagged dev server next to flagged backends', () => {
    const stack = v2(
      [
        component('api', 'BACKEND', 'HTTP_SERVICE'),
        component('web', 'FRONTEND', 'BROWSER_DEV_SERVER'),
      ],
      [port('api', 8080, { preview: true }), port('web', 4200, { preview: true })],
    );
    const targets = previewTargetsOf(stack);
    expect(targets.map((target) => [target.alias, target.mode])).toEqual([
      ['api', 'HTTP_SERVICE'],
      ['web', 'BROWSER_DEV_SERVER'],
    ]);
  });

  it('keeps the unflagged fallbacks as a list of one', () => {
    const dev = v2([component('web', 'FRONTEND', 'BROWSER_DEV_SERVER')], [port('web', 4200)]);
    expect(previewTargetsOf(dev)).toEqual([
      { port: dev.ports[0], alias: 'web', mode: 'BROWSER_DEV_SERVER' },
    ]);
    const route = v2(
      [component('api', 'BACKEND', 'HTTP_SERVICE', { previewPath: '/docs' })],
      [port('api', 8080)],
    );
    expect(previewTargetsOf(route).map((target) => [target.alias, target.path])).toEqual([
      ['api', '/docs'],
    ]);
    const none = v2(
      [component('a', 'BACKEND', 'HTTP_SERVICE'), component('b', 'BACKEND', 'HTTP_SERVICE')],
      [port('a', 8080), port('b', 8081)],
    );
    expect(previewTargetsOf(none)).toEqual([]);
  });

  it('keeps the v1 rule as a list of one, without a route', () => {
    const stack = v1(
      [{ alias: 'maven', image: `maven@${DIGEST}`, workdir: '/workspace', kinds: ['RUN'], limits }],
      [
        { name: 'db', containerPort: 5432, hostPort: 5432, protocol: 'tcp' },
        { name: 'app', containerPort: 8080, hostPort: 8080, protocol: 'tcp', toolchain: 'maven' },
      ],
    );
    expect(previewTargetsOf(stack)).toEqual([{ port: stack.ports[1], alias: 'maven' }]);
  });

  it('matches owners case-insensitively', () => {
    const stack = v2(
      [component('Java-Backend', 'BACKEND', 'HTTP_SERVICE')],
      [port('Java-Backend', 8080, { preview: true, toolchain: 'java-backend' })],
    );
    expect(previewTargetsOf(stack).map((target) => target.alias)).toEqual(['Java-Backend']);
  });
});
