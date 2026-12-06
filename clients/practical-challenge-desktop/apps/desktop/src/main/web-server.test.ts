import { mkdir, mkdtemp, rm, symlink, writeFile } from 'node:fs/promises';
import { IncomingMessage, ServerResponse, request, type IncomingHttpHeaders } from 'node:http';
import { connect } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi, type TestContext } from 'vitest';
import { createWebIpcBus, type WebIpcBus } from './web-ipc-bus';
import {
  createWebServer,
  isInside,
  type ListeningWebServer,
  type WebServerDeps,
} from './web-server';

// Lets a test make `readFile` misbehave; by default it is the real implementation.
const fsHook = vi.hoisted(() => ({
  readFile: undefined as undefined | ((...args: unknown[]) => Promise<unknown>),
}));

vi.mock('node:fs/promises', async (importOriginal) => {
  const actual = await importOriginal<Record<string, unknown>>();
  return {
    ...actual,
    readFile: (...args: unknown[]) =>
      fsHook.readFile
        ? fsHook.readFile(...args)
        : (actual['readFile'] as (...a: unknown[]) => Promise<unknown>)(...args),
  };
});

/** Skip only when Windows refuses the symlink privilege; all other errors must fail. */
async function create_test_symlink(
  context: TestContext,
  ...args: Parameters<typeof symlink>
): Promise<void> {
  try {
    await symlink(...args);
  } catch (error) {
    if (process.platform === 'win32' && (error as NodeJS.ErrnoException).code === 'EPERM') {
      context.skip('Windows does not permit symlink creation in this process');
    }
    throw error;
  }
}

/**
 * Directory links work without the Windows symlink privilege when created as junctions, so the
 * escape check of the static server is exercised on every platform instead of being skipped.
 */
async function create_test_dir_symlink(
  context: TestContext,
  target: string,
  path: string,
): Promise<void> {
  try {
    await symlink(target, path, process.platform === 'win32' ? 'junction' : 'dir');
  } catch (error) {
    if (process.platform === 'win32' && (error as NodeJS.ErrnoException).code === 'EPERM') {
      context.skip('Windows does not permit directory links in this process');
    }
    throw error;
  }
}

const TOKEN = 'test-token-0123456789abcdef';
const COOKIE_NAME = 'tpi_ui';

interface Reply {
  readonly status: number;
  readonly headers: IncomingHttpHeaders;
  readonly body: string;
}

interface Harness {
  readonly bus: WebIpcBus;
  readonly root: string;
  readonly outside: string;
  readonly server: ListeningWebServer;
  /** The `Host` the browser would send. */
  readonly host: string;
  send(options: SendOptions): Promise<Reply>;
  /** Performs the token exchange and returns the `tpi_ui=<id>` cookie pair. */
  login(): Promise<string>;
}

interface SendOptions {
  readonly method?: string;
  readonly path: string;
  readonly headers?: Record<string, string>;
  readonly body?: string;
  /** Overrides the default Host; `null` removes it. */
  readonly host?: string | null;
}

let cleanup: Array<() => Promise<void>> = [];
let sessionCounter = 0;

async function start(
  overrides: Partial<WebServerDeps> = {},
  options: { publicPort?: number } = {},
): Promise<Harness> {
  const base = await mkdtemp(join(tmpdir(), 'tpi-web-server-'));
  const root = join(base, 'renderer');
  const outside = join(base, 'outside');
  await mkdir(join(root, 'assets'), { recursive: true });
  await mkdir(outside);
  await writeFile(join(root, 'index.html'), '<!doctype html><title>tpi</title>');
  await writeFile(join(root, 'assets', 'app.js'), 'console.log(1);');
  await writeFile(join(outside, 'secret.txt'), 'top secret');
  const bus = createWebIpcBus();
  const web = createWebServer({
    bus,
    rendererRoot: root,
    generateToken: () => TOKEN,
    generateSessionId: () => `session-${++sessionCounter}`,
    allowedChannels: new Set(['echo', 'fail', 'void', 'unregistered', 'weird']),
    ...(options.publicPort === undefined ? {} : { publicPort: options.publicPort }),
    heartbeatMs: 60_000,
    ...overrides,
  });
  const server = await web.listen({ port: 0, host: '127.0.0.1' });
  cleanup.push(async () => {
    await server.close();
    await rm(base, { recursive: true, force: true });
  });
  const port = server.port;
  const host = `127.0.0.1:${options.publicPort ?? port}`;
  const send = (opts: SendOptions): Promise<Reply> =>
    new Promise((resolve, reject) => {
      const headers: Record<string, string> = { ...opts.headers };
      if (opts.host !== null) headers['Host'] = opts.host ?? host;
      const req = request(
        { host: '127.0.0.1', port, method: opts.method ?? 'GET', path: opts.path, headers },
        (res) => {
          const chunks: Buffer[] = [];
          res.on('data', (chunk: Buffer) => chunks.push(chunk));
          res.on('end', () => {
            resolve({
              status: res.statusCode ?? 0,
              headers: res.headers,
              body: Buffer.concat(chunks).toString('utf8'),
            });
          });
        },
      );
      req.on('error', reject);
      req.end(opts.body);
    });
  const login = async (): Promise<string> => {
    const reply = await send({ path: `/?t=${TOKEN}` });
    const setCookie = reply.headers['set-cookie']?.[0] ?? '';
    return setCookie.split(';')[0] ?? '';
  };
  return { bus, root, outside, server, host, send, login };
}

function jsonPost(
  harness: Harness,
  cookie: string,
  channel: string,
  body: string,
  extra: Record<string, string> = {},
): Promise<Reply> {
  return harness.send({
    method: 'POST',
    path: `/api/${channel}`,
    headers: {
      Cookie: cookie,
      Origin: `http://${harness.host}`,
      'Content-Type': 'application/json',
      ...extra,
    },
    body,
  });
}

/** Sends a raw HTTP request so headers can be duplicated or malformed. */
function rawRequest(port: number, raw: string): Promise<string> {
  return new Promise((resolve, reject) => {
    const socket = connect(port, '127.0.0.1');
    const chunks: Buffer[] = [];
    socket.on('connect', () => socket.write(raw));
    socket.on('data', (chunk: Buffer) => chunks.push(chunk));
    socket.on('end', () => {
      resolve(Buffer.concat(chunks).toString('utf8'));
    });
    socket.on('error', reject);
  });
}

beforeEach(() => {
  cleanup = [];
  sessionCounter = 0;
});

afterEach(async () => {
  fsHook.readFile = undefined;
  vi.restoreAllMocks();
  for (const fn of cleanup.reverse()) await fn();
});

describe('token exchange', () => {
  it('exchanges a valid token for an HttpOnly SameSite=Strict cookie and redirects to /', async () => {
    const h = await start();

    const reply = await h.send({ path: `/?t=${TOKEN}` });

    expect(reply.status).toBe(302);
    expect(reply.headers.location).toBe('/');
    const cookie = reply.headers['set-cookie']?.[0] ?? '';
    expect(cookie).toContain(`${COOKIE_NAME}=session-1`);
    expect(cookie).toContain('HttpOnly');
    expect(cookie).toContain('SameSite=Strict');
    expect(cookie).toContain('Path=/');
  });

  it('rejects an invalid token with a bare 401 and no cookie or redirect', async () => {
    const h = await start();

    const reply = await h.send({ path: '/?t=wrong-token' });

    expect(reply.status).toBe(401);
    expect(reply.headers.location).toBeUndefined();
    expect(reply.headers['set-cookie']).toBeUndefined();
    expect(reply.body).not.toContain(TOKEN);
  });

  it('rejects a token of a different length without throwing', async () => {
    const h = await start();

    expect((await h.send({ path: '/?t=x' })).status).toBe(401);
    expect((await h.send({ path: `/?t=${TOKEN}${TOKEN}` })).status).toBe(401);
  });

  it('rejects a missing or empty token with 401', async () => {
    const h = await start();

    expect((await h.send({ path: '/' })).status).toBe(401);
    expect((await h.send({ path: '/?t=' })).status).toBe(401);
  });

  it('keeps the token valid so the link can be reopened', async () => {
    const h = await start();

    const first = await h.send({ path: `/?t=${TOKEN}` });
    const second = await h.send({ path: `/?t=${TOKEN}` });

    expect(first.status).toBe(302);
    expect(second.status).toBe(302);
    expect(second.headers['set-cookie']?.[0]).toContain('session-2');
  });

  it('serves the app when a valid cookie accompanies an invalid token', async () => {
    const h = await start();
    const cookie = await h.login();

    const reply = await h.send({ path: '/?t=stale', headers: { Cookie: cookie } });

    expect(reply.status).toBe(200);
  });

  it('exposes the token and the access URL on the listening handle', async () => {
    const h = await start({}, { publicPort: 4321 });

    expect(h.server.token).toBe(TOKEN);
    expect(h.server.accessUrl()).toBe(`http://127.0.0.1:4321/?t=${TOKEN}`);
    expect(h.server.accessUrl(9999)).toBe(`http://127.0.0.1:9999/?t=${TOKEN}`);
  });

  it('generates a 256-bit hex token by default', async () => {
    const base = await mkdtemp(join(tmpdir(), 'tpi-web-server-'));
    const server = await createWebServer({
      bus: createWebIpcBus(),
      rendererRoot: base,
      allowedChannels: new Set(),
    }).listen({ port: 0 });
    cleanup.push(async () => {
      await server.close();
      await rm(base, { recursive: true, force: true });
    });

    expect(server.token).toMatch(/^[0-9a-f]{64}$/);
  });
});

describe('session cap', () => {
  it('drops the oldest session beyond maxSessions', async () => {
    const h = await start({ maxSessions: 2 });
    const first = await h.login();
    const second = await h.login();
    expect((await h.send({ path: '/', headers: { Cookie: first } })).status).toBe(200);

    const third = await h.login();

    expect((await h.send({ path: '/', headers: { Cookie: first } })).status).toBe(401);
    expect((await h.send({ path: '/', headers: { Cookie: second } })).status).toBe(200);
    expect((await h.send({ path: '/', headers: { Cookie: third } })).status).toBe(200);
  });
});

describe('authentication', () => {
  it('requires the cookie for static files, the API and the event stream', async () => {
    const h = await start();
    h.bus.handle('echo', () => 1);

    expect((await h.send({ path: '/' })).status).toBe(401);
    expect((await h.send({ path: '/assets/app.js' })).status).toBe(401);
    expect((await h.send({ path: '/events' })).status).toBe(401);
    const post = await h.send({
      method: 'POST',
      path: '/api/echo',
      headers: { Origin: `http://${h.host}`, 'Content-Type': 'application/json' },
      body: '{}',
    });
    expect(post.status).toBe(401);
  });

  it('rejects an unknown session id', async () => {
    const h = await start();

    const reply = await h.send({ path: '/', headers: { Cookie: `${COOKIE_NAME}=forged` } });

    expect(reply.status).toBe(401);
  });

  it('ignores unknown cookies such as code-server-session', async () => {
    const h = await start();
    const cookie = await h.login();

    const reply = await h.send({
      path: '/',
      headers: { Cookie: `code-server-session=abc; other=1; ${cookie}; trailing=2` },
    });

    expect(reply.status).toBe(200);
  });

  it('does not accept the token as a cookie value', async () => {
    const h = await start();

    const reply = await h.send({ path: '/', headers: { Cookie: `${COOKIE_NAME}=${TOKEN}` } });

    expect(reply.status).toBe(401);
  });
});

describe('host validation', () => {
  it('rejects a foreign Host with 421', async () => {
    const h = await start();

    const reply = await h.send({ path: `/?t=${TOKEN}`, host: 'evil.example:80' });

    expect(reply.status).toBe(421);
    expect(reply.headers['set-cookie']).toBeUndefined();
  });

  it('rejects a Host on the wrong port with 421', async () => {
    const h = await start();

    const reply = await h.send({ path: `/?t=${TOKEN}`, host: '127.0.0.1:1' });

    expect(reply.status).toBe(421);
  });

  it('rejects a Host without a port with 421', async () => {
    const h = await start();

    expect((await h.send({ path: `/?t=${TOKEN}`, host: '127.0.0.1' })).status).toBe(421);
  });

  it('redirects a GET on localhost to the same path and query on 127.0.0.1 without a cookie', async () => {
    const h = await start();

    const reply = await h.send({ path: `/?t=${TOKEN}`, host: `localhost:${h.server.port}` });

    expect(reply.status).toBe(302);
    expect(reply.headers.location).toBe(`http://127.0.0.1:${h.server.port}/?t=${TOKEN}`);
    expect(reply.headers['set-cookie']).toBeUndefined();
    expect(reply.headers['cache-control']).toBe('no-store');
    expect(reply.headers['content-security-policy']).toBe("frame-ancestors 'none'");
    expect(reply.headers['x-frame-options']).toBe('DENY');
    expect(reply.body).toBe('');
  });

  it('redirects any path on localhost, not only the token link', async () => {
    const h = await start();
    const cookie = await h.login();

    const reply = await h.send({
      path: '/assets/app.js?v=2',
      host: `localhost:${h.server.port}`,
      headers: { Cookie: cookie },
    });

    expect(reply.status).toBe(302);
    expect(reply.headers.location).toBe(`http://127.0.0.1:${h.server.port}/assets/app.js?v=2`);
    expect(reply.headers['set-cookie']).toBeUndefined();
  });

  it('answers 421 for any other method on localhost', async () => {
    const h = await start();
    h.bus.handle('echo', () => 1);
    const cookie = await h.login();

    for (const method of ['POST', 'OPTIONS', 'PUT', 'DELETE']) {
      const reply = await h.send({
        method,
        path: '/api/echo',
        host: `localhost:${h.server.port}`,
        headers: { Cookie: cookie, Origin: `http://localhost:${h.server.port}` },
      });
      expect(reply.status, method).toBe(421);
      expect(reply.body, method).toBe('Misdirected request');
      expect(reply.headers.location, method).toBeUndefined();
      expect(reply.headers['set-cookie'], method).toBeUndefined();
    }
  });

  it('answers 404 for an absolute-form GET through localhost instead of bouncing it', async () => {
    const h = await start();
    const raw = await rawRequest(
      h.server.port,
      `GET http://evil.example/ HTTP/1.1\r\nHost: localhost:${h.server.port}\r\nConnection: close\r\n\r\n`,
    );

    expect(raw).toMatch(/^HTTP\/1\.1 404/);
  });

  it('ends a token link opened through localhost on 127.0.0.1, where the cookie is issued', async () => {
    const h = await start();

    const first = await h.send({ path: `/?t=${TOKEN}`, host: `localhost:${h.server.port}` });
    const target = new URL(first.headers.location ?? '');
    const second = await h.send({ path: `${target.pathname}${target.search}`, host: target.host });

    expect(target.host).toBe(`127.0.0.1:${h.server.port}`);
    expect(second.status).toBe(302);
    expect(second.headers['set-cookie']?.[0]).toContain(`${COOKIE_NAME}=session-1`);
  });

  it('rejects a missing Host', async () => {
    const h = await start();
    const raw = await rawRequest(h.server.port, 'GET / HTTP/1.0\r\n\r\n');

    expect(raw).toMatch(/^HTTP\/1\.\d 421/);
  });

  it('rejects duplicate Host headers with 421', async () => {
    const h = await start();
    const port = h.server.port;
    const raw = await rawRequest(
      port,
      `GET /?t=${TOKEN} HTTP/1.1\r\nHost: 127.0.0.1:${port}\r\nHost: evil.example\r\nConnection: close\r\n\r\n`,
    );

    expect(raw).toMatch(/^HTTP\/1\.1 421/);
  });

  it('validates against publicPort rather than the listening port', async () => {
    const h = await start({}, { publicPort: 4321 });

    expect((await h.send({ path: `/?t=${TOKEN}` })).status).toBe(302);
    const viaLocalhost = await h.send({ path: `/?t=${TOKEN}`, host: `localhost:4321` });
    expect(viaLocalhost.status).toBe(302);
    expect(viaLocalhost.headers.location).toBe(`http://127.0.0.1:4321/?t=${TOKEN}`);
    const listenHost = `127.0.0.1:${h.server.port}`;
    expect((await h.send({ path: `/?t=${TOKEN}`, host: listenHost })).status).toBe(421);
  });

  it('applies the Host check before authentication', async () => {
    const h = await start();

    expect((await h.send({ path: '/events', host: 'evil.example' })).status).toBe(421);
  });
});

describe('response headers and methods', () => {
  it('sets security headers on every response, including errors', async () => {
    const h = await start();
    const cookie = await h.login();
    const replies = [
      await h.send({ path: '/' }),
      await h.send({ path: '/', headers: { Cookie: cookie } }),
      await h.send({ path: '/missing', headers: { Cookie: cookie } }),
      await h.send({ path: '/', host: 'evil.example' }),
      await h.send({ method: 'OPTIONS', path: '/' }),
    ];

    for (const reply of replies) {
      expect(reply.headers['cache-control']).toBe('no-store');
      expect(reply.headers['x-content-type-options']).toBe('nosniff');
      expect(reply.headers['referrer-policy']).toBe('no-referrer');
      expect(reply.headers['cross-origin-resource-policy']).toBe('same-origin');
    }
  });

  it('refuses framing with HTTP frame-ancestors and X-Frame-Options on every response', async () => {
    const h = await start({
      ideLogin: () =>
        Promise.resolve({
          url: 'http://127.0.0.1:51234/',
          setCookie: 'code-server-session=abc; Path=/',
        }),
    });
    h.bus.handle('echo', () => 1);
    const cookie = await h.login();
    const json = { Cookie: cookie, Origin: `http://${h.host}`, 'Content-Type': 'application/json' };
    const replies: Array<[string, Reply]> = [
      ['static file', await h.send({ path: '/', headers: { Cookie: cookie } })],
      ['asset', await h.send({ path: '/assets/app.js', headers: { Cookie: cookie } })],
      ['api', await h.send({ method: 'POST', path: '/api/echo', headers: json, body: '{}' })],
      ['401', await h.send({ path: '/' })],
      ['403', await h.send({ method: 'POST', path: '/api/echo', headers: { Cookie: cookie } })],
      ['404', await h.send({ path: '/missing', headers: { Cookie: cookie } })],
      ['405', await h.send({ method: 'OPTIONS', path: '/' })],
      [
        '415',
        await h.send({
          method: 'POST',
          path: '/api/echo',
          headers: { ...json, 'Content-Type': 'text/plain' },
          body: '{}',
        }),
      ],
      ['421', await h.send({ path: '/', host: 'evil.example' })],
      ['token 302', await h.send({ path: `/?t=${TOKEN}` })],
      ['ide 302', await h.send({ path: '/ide/open', headers: { Cookie: cookie } })],
    ];

    for (const [kind, reply] of replies) {
      expect(reply.headers['content-security-policy'], kind).toBe("frame-ancestors 'none'");
      expect(reply.headers['x-frame-options'], kind).toBe('DENY');
    }
  });

  it('never sends CORS headers, not even for a preflight', async () => {
    const h = await start();
    const cookie = await h.login();
    const replies = [
      await h.send({ path: '/', headers: { Cookie: cookie, Origin: `http://${h.host}` } }),
      await h.send({
        method: 'OPTIONS',
        path: '/api/echo',
        headers: {
          Origin: 'http://evil.example',
          'Access-Control-Request-Method': 'POST',
          Cookie: cookie,
        },
      }),
      await h.send({ path: '/events', headers: { Cookie: cookie, Origin: 'http://evil.example' } }),
    ];

    for (const reply of replies) {
      const names = Object.keys(reply.headers).filter((name) => name.startsWith('access-control-'));
      expect(names).toEqual([]);
    }
  });

  it('answers OPTIONS and unknown methods with 405', async () => {
    const h = await start();
    const cookie = await h.login();

    for (const method of ['OPTIONS', 'PUT', 'DELETE', 'PATCH', 'HEAD']) {
      const reply = await h.send({ method, path: '/', headers: { Cookie: cookie } });
      expect(reply.status).toBe(405);
    }
  });

  it('rejects the wrong method for a route with 405', async () => {
    const h = await start();
    const cookie = await h.login();

    expect((await h.send({ path: '/api/echo', headers: { Cookie: cookie } })).status).toBe(405);
    const post = await h.send({ method: 'POST', path: '/events', headers: { Cookie: cookie } });
    expect(post.status).toBe(405);
    const staticPost = await h.send({
      method: 'POST',
      path: '/index.html',
      headers: { Cookie: cookie },
    });
    expect(staticPost.status).toBe(405);
  });
});

describe('static files', () => {
  it('serves index.html at / with the right content type', async () => {
    const h = await start();
    const cookie = await h.login();

    const reply = await h.send({ path: '/', headers: { Cookie: cookie } });

    expect(reply.status).toBe(200);
    expect(reply.headers['content-type']).toContain('text/html');
    expect(reply.body).toContain('<title>tpi</title>');
  });

  it('serves nested files and ignores the query string', async () => {
    const h = await start();
    const cookie = await h.login();

    const reply = await h.send({ path: '/assets/app.js?v=1', headers: { Cookie: cookie } });

    expect(reply.status).toBe(200);
    expect(reply.headers['content-type']).toContain('text/javascript');
    expect(reply.body).toBe('console.log(1);');
  });

  it('maps the supported extensions to content types', async () => {
    const h = await start();
    const cookie = await h.login();
    const expected: Record<string, string> = {
      'a.css': 'text/css',
      'a.map': 'application/json',
      'a.json': 'application/json',
      'a.svg': 'image/svg+xml',
      'a.png': 'image/png',
      'a.ico': 'image/x-icon',
      'a.woff2': 'font/woff2',
      'a.ttf': 'font/ttf',
      'a.bin': 'application/octet-stream',
    };
    for (const name of Object.keys(expected)) await writeFile(join(h.root, name), 'x');

    for (const [name, type] of Object.entries(expected)) {
      const reply = await h.send({ path: `/${name}`, headers: { Cookie: cookie } });
      expect(reply.status).toBe(200);
      expect(reply.headers['content-type']).toContain(type);
    }
  });

  it('answers 404 for a missing file and for a directory', async () => {
    const h = await start();
    const cookie = await h.login();

    expect((await h.send({ path: '/nope.js', headers: { Cookie: cookie } })).status).toBe(404);
    expect((await h.send({ path: '/assets', headers: { Cookie: cookie } })).status).toBe(404);
    expect((await h.send({ path: '/assets/', headers: { Cookie: cookie } })).status).toBe(404);
  });

  it('rejects path traversal variants with 404', async () => {
    const h = await start();
    const cookie = await h.login();
    const paths = [
      '/../outside/secret.txt',
      '/assets/../../outside/secret.txt',
      '/%2e%2e/outside/secret.txt',
      '/%2E%2E/outside/secret.txt',
      '/assets/%2e%2e/%2e%2e/outside/secret.txt',
      '/..%2foutside%2fsecret.txt',
      '/%2e%2e%2foutside%2fsecret.txt',
      '/..%5coutside%5csecret.txt',
      '/assets\\..\\..\\outside\\secret.txt',
      '/%00',
      '/index.html%00.png',
      '//etc/passwd',
      '/etc/passwd',
      `/${h.outside}/secret.txt`,
      '/%252e%252e/outside/secret.txt',
      '/%zz',
    ];

    for (const path of paths) {
      const reply = await h.send({ path, headers: { Cookie: cookie } });
      expect(reply.status, path).toBe(404);
      expect(reply.body, path).not.toContain('top secret');
    }
  });

  it('rejects an absolute-form request target', async () => {
    const h = await start();
    const cookie = await h.login();

    const reply = await h.send({ path: 'http://evil.example/', headers: { Cookie: cookie } });

    expect(reply.status).toBe(404);
  });

  it('does not follow a symlink that escapes the root', async (context) => {
    const h = await start();
    const cookie = await h.login();
    await create_test_symlink(context, join(h.outside, 'secret.txt'), join(h.root, 'link.txt'));

    const file = await h.send({ path: '/link.txt', headers: { Cookie: cookie } });

    expect(file.status).toBe(404);
    expect(file.body).not.toContain('top secret');
  });

  it('does not follow a directory link that escapes the root', async (context) => {
    const h = await start();
    const cookie = await h.login();
    await create_test_dir_symlink(context, h.outside, join(h.root, 'linkdir'));

    const nested = await h.send({ path: '/linkdir/secret.txt', headers: { Cookie: cookie } });

    expect(nested.status).toBe(404);
    expect(nested.body).not.toContain('top secret');
  });

  it('follows a symlink that stays inside the root', async (context) => {
    const h = await start();
    const cookie = await h.login();
    await create_test_symlink(context, join(h.root, 'assets', 'app.js'), join(h.root, 'alias.js'));

    const reply = await h.send({ path: '/alias.js', headers: { Cookie: cookie } });

    expect(reply.status).toBe(200);
    expect(reply.body).toBe('console.log(1);');
  });

  it('follows a directory link that stays inside the root', async (context) => {
    const h = await start();
    const cookie = await h.login();
    await create_test_dir_symlink(context, join(h.root, 'assets'), join(h.root, 'assets-alias'));

    const reply = await h.send({ path: '/assets-alias/app.js', headers: { Cookie: cookie } });

    expect(reply.status).toBe(200);
    expect(reply.body).toBe('console.log(1);');
  });

  it('answers 500 without leaking details when reading the file fails', async () => {
    const h = await start();
    const cookie = await h.login();
    fsHook.readFile = () =>
      Promise.reject(Object.assign(new Error(`EACCES: ${h.root}`), { code: 'EACCES' }));

    const failed = await h.send({ path: '/assets/app.js', headers: { Cookie: cookie } });
    fsHook.readFile = undefined;
    const next = await h.send({ path: '/assets/app.js', headers: { Cookie: cookie } });

    expect(failed.status).toBe(500);
    expect(failed.body).toBe('Internal error');
    expect(next.status).toBe(200);
  });

  it('answers 404 when the file disappears before it is read', async () => {
    const h = await start();
    const cookie = await h.login();
    fsHook.readFile = () => Promise.reject(Object.assign(new Error('gone'), { code: 'ENOENT' }));

    const reply = await h.send({ path: '/assets/app.js', headers: { Cookie: cookie } });

    expect(reply.status).toBe(404);
    expect(reply.body).toBe('Not found');
  });

  it.each([
    ['fails', () => Promise.reject(Object.assign(new Error('boom'), { code: 'EMFILE' }))],
    ['succeeds', () => Promise.resolve(Buffer.from('late'))],
  ])('survives a client aborting while the read %s', async (_label, outcome) => {
    const h = await start();
    const cookie = await h.login();
    const unhandled: unknown[] = [];
    const onUnhandled = (reason: unknown): void => {
      unhandled.push(reason);
    };
    process.on('unhandledRejection', onUnhandled);
    try {
      let release: () => void = () => undefined;
      const gate = new Promise<void>((resolve) => {
        release = resolve;
      });
      let reading: () => void = () => undefined;
      const started = new Promise<void>((resolve) => {
        reading = resolve;
      });
      fsHook.readFile = async () => {
        reading();
        await gate;
        return outcome();
      };
      const req = request({
        host: '127.0.0.1',
        port: h.server.port,
        path: '/assets/app.js',
        headers: { Host: h.host, Cookie: cookie },
      });
      req.on('error', () => undefined);
      req.end();
      await started;
      req.destroy();
      await new Promise((resolve) => setTimeout(resolve, 20));
      release();
      await new Promise((resolve) => setTimeout(resolve, 20));
      fsHook.readFile = undefined;

      const next = await h.send({ path: '/assets/app.js', headers: { Cookie: cookie } });

      expect(next.status).toBe(200);
      expect(unhandled).toEqual([]);
    } finally {
      process.off('unhandledRejection', onUnhandled);
    }
  });

  it('serves files and still rejects escapes when the root ends with a separator', async (context) => {
    const h = await start();
    const cookie = await h.login();
    await create_test_dir_symlink(context, h.outside, join(h.root, 'linkdir'));
    const web = createWebServer({
      bus: h.bus,
      rendererRoot: `${h.root}/`,
      generateToken: () => TOKEN,
      generateSessionId: () => 'trailing-session',
      allowedChannels: new Set(),
      heartbeatMs: 60_000,
    });
    const server = await web.listen({ port: 0, host: '127.0.0.1' });
    cleanup.push(() => server.close());
    const get = (path: string): Promise<Reply> =>
      new Promise((resolve, reject) => {
        const req = request(
          {
            host: '127.0.0.1',
            port: server.port,
            path,
            headers: {
              Host: `127.0.0.1:${server.port}`,
              Cookie: `${COOKIE_NAME}=trailing-session`,
            },
          },
          (res) => {
            const chunks: Buffer[] = [];
            res.on('data', (chunk: Buffer) => chunks.push(chunk));
            res.on('end', () => {
              resolve({
                status: res.statusCode ?? 0,
                headers: res.headers,
                body: Buffer.concat(chunks).toString('utf8'),
              });
            });
          },
        );
        req.on('error', reject);
        req.end();
      });
    await new Promise<void>((resolve, reject) => {
      const req = request(
        {
          host: '127.0.0.1',
          port: server.port,
          path: `/?t=${TOKEN}`,
          headers: { Host: `127.0.0.1:${server.port}` },
        },
        (res) => {
          res.resume();
          res.on('end', resolve);
        },
      );
      req.on('error', reject);
      req.end();
    });

    expect(cookie).not.toBe('');
    expect((await get('/assets/app.js')).body).toBe('console.log(1);');
    expect((await get('/linkdir/secret.txt')).status).toBe(404);
    expect((await get('/../outside/secret.txt')).status).toBe(404);
  });
});

describe('isInside', () => {
  it('accepts a child of a regular root', () => {
    expect(isInside('/srv/app', '/srv/app/index.html')).toBe(true);
  });

  it('accepts a child of the filesystem root', () => {
    expect(isInside('/', '/index.html')).toBe(true);
  });

  it('accepts a root that already ends with a separator', () => {
    expect(isInside('/srv/app/', '/srv/app/assets/app.js')).toBe(true);
  });

  it('rejects the root itself, siblings sharing a prefix and parents', () => {
    expect(isInside('/srv/app', '/srv/app')).toBe(false);
    expect(isInside('/srv/app', '/srv/app-other/x.js')).toBe(false);
    expect(isInside('/srv/app', '/srv')).toBe(false);
    expect(isInside('/srv/app', '/etc/passwd')).toBe(false);
  });

  it('accepts a child whose name merely starts with two dots', () => {
    expect(isInside('/srv/app', '/srv/app/..hidden')).toBe(true);
  });
});

describe('POST /api/<channel>', () => {
  it('returns the handler result in the ok envelope and forwards the args', async () => {
    const h = await start();
    h.bus.handle('echo', (...args) => ({ got: args }));
    const cookie = await h.login();

    const reply = await jsonPost(h, cookie, 'echo', '{"args":[1,"two",{"three":3}]}');

    expect(reply.status).toBe(200);
    expect(reply.headers['content-type']).toContain('application/json');
    expect(JSON.parse(reply.body)).toEqual({
      ok: true,
      result: { got: [1, 'two', { three: 3 }] },
    });
  });

  it('treats absent args as an empty list and accepts a charset', async () => {
    const h = await start();
    h.bus.handle('echo', (...args) => args.length);
    const cookie = await h.login();

    const reply = await jsonPost(h, cookie, 'echo', '{}', {
      'Content-Type': 'application/json; charset=utf-8',
    });

    expect(JSON.parse(reply.body)).toEqual({ ok: true, result: 0 });
  });

  it('turns an undefined result into null', async () => {
    const h = await start();
    h.bus.handle('void', () => undefined);
    const cookie = await h.login();

    const reply = await jsonPost(h, cookie, 'void', '{"args":[]}');

    expect(JSON.parse(reply.body)).toEqual({ ok: true, result: null });
  });

  it('reports a handler rejection as 500 with only the message', async () => {
    const h = await start();
    h.bus.handle('fail', () => {
      throw new Error('disk on fire');
    });
    const cookie = await h.login();

    const reply = await jsonPost(h, cookie, 'fail', '{"args":[]}');

    expect(reply.status).toBe(500);
    expect(JSON.parse(reply.body)).toEqual({ ok: false, error: 'disk on fire' });
    expect(reply.body).not.toContain('at ');
    expect(reply.body).not.toContain('.ts');
  });

  it('uses a generic message for a non-Error rejection', async () => {
    const h = await start();
    h.bus.handle('fail', () => Promise.reject(new Error('')));
    const cookie = await h.login();

    const reply = await jsonPost(h, cookie, 'fail', '{}');

    expect(reply.status).toBe(500);
    expect(JSON.parse(reply.body)).toEqual({ ok: false, error: 'Internal error' });
  });

  it('answers 500 when the result cannot be serialised', async () => {
    const h = await start();
    h.bus.handle('weird', () => 10n);
    const cookie = await h.login();

    const reply = await jsonPost(h, cookie, 'weird', '{}');

    expect(reply.status).toBe(500);
    expect(JSON.parse(reply.body)).toEqual({ ok: false, error: 'Internal error' });
  });

  it('requires an Origin header', async () => {
    const h = await start();
    h.bus.handle('echo', () => 1);
    const cookie = await h.login();

    const reply = await h.send({
      method: 'POST',
      path: '/api/echo',
      headers: { Cookie: cookie, 'Content-Type': 'application/json' },
      body: '{}',
    });

    expect(reply.status).toBe(403);
  });

  it('rejects a foreign or mismatched Origin', async () => {
    const h = await start();
    h.bus.handle('echo', () => 1);
    const cookie = await h.login();

    for (const origin of [
      'http://evil.example',
      `http://127.0.0.1:${h.server.port + 1}`,
      `https://${h.host}`,
      'null',
      `http://localhost:${h.server.port}`,
    ]) {
      const reply = await jsonPost(h, cookie, 'echo', '{}', { Origin: origin });
      expect(reply.status, origin).toBe(403);
    }
  });

  it('accepts the Origin that matches the validated Host', async () => {
    const h = await start();
    h.bus.handle('echo', () => 1);
    const cookie = await h.login();

    const reply = await jsonPost(h, cookie, 'echo', '{}', { Origin: `http://${h.host}` });

    expect(reply.status).toBe(200);
  });

  it('rejects a body that is not JSON content with 415', async () => {
    const h = await start();
    h.bus.handle('echo', () => 1);
    const cookie = await h.login();

    for (const type of ['text/plain', 'application/x-www-form-urlencoded', 'application/jsonx']) {
      const reply = await jsonPost(h, cookie, 'echo', '{}', { 'Content-Type': type });
      expect(reply.status, type).toBe(415);
    }
  });

  it('rejects a missing content type with 415', async () => {
    const h = await start();
    h.bus.handle('echo', () => 1);
    const cookie = await h.login();

    const reply = await h.send({
      method: 'POST',
      path: '/api/echo',
      headers: { Cookie: cookie, Origin: `http://${h.host}` },
      body: '{}',
    });

    expect(reply.status).toBe(415);
  });

  it('rejects an oversized body with 413', async () => {
    const h = await start({ maxBodyBytes: 64 });
    let called = false;
    h.bus.handle('echo', () => {
      called = true;
    });
    const cookie = await h.login();
    const big = JSON.stringify({ args: ['x'.repeat(200)] });

    const reply = await jsonPost(h, cookie, 'echo', big);

    expect(reply.status).toBe(413);
    expect(called).toBe(false);
  });

  describe('per-channel body limits', () => {
    const startLimited = async () => {
      const h = await start({
        maxBodyBytes: 64,
        bodyLimits: { upload: 512, small: 32 },
        allowedChannels: new Set(['echo', 'upload', 'small']),
      });
      const calls: string[] = [];
      for (const channel of ['echo', 'upload', 'small']) {
        h.bus.handle(channel, () => {
          calls.push(channel);
          return 'fine';
        });
      }
      return { h, calls, cookie: await h.login() };
    };
    const body = (size: number): string => JSON.stringify({ args: ['x'.repeat(size)] });

    it('accepts a larger body on a listed channel', async () => {
      const { h, calls, cookie } = await startLimited();
      const reply = await jsonPost(h, cookie, 'upload', body(400));
      expect(reply.status).toBe(200);
      expect(calls).toEqual(['upload']);
    });

    it('rejects a body over the channel limit with 413', async () => {
      const { h, calls, cookie } = await startLimited();
      const reply = await jsonPost(h, cookie, 'upload', body(600));
      expect(reply.status).toBe(413);
      expect(calls).toEqual([]);
    });

    it('can also lower the limit of a listed channel under the global one', async () => {
      const { h, calls, cookie } = await startLimited();
      expect((await jsonPost(h, cookie, 'small', body(40))).status).toBe(413);
      expect((await jsonPost(h, cookie, 'small', body(10))).status).toBe(200);
      expect(calls).toEqual(['small']);
    });

    it('keeps the default for a channel that is not listed', async () => {
      const { h, calls, cookie } = await startLimited();
      // Between the global limit (64) and the listed channel's (512).
      expect((await jsonPost(h, cookie, 'echo', body(200))).status).toBe(413);
      expect((await jsonPost(h, cookie, 'echo', body(20))).status).toBe(200);
      expect(calls).toEqual(['echo']);
    });

    it('enforces the channel limit on a chunked body too', async () => {
      const { h, cookie } = await startLimited();
      const raw = await rawRequest(
        h.server.port,
        `POST /api/upload HTTP/1.1\r\nHost: ${h.host}\r\nOrigin: http://${h.host}\r\nCookie: ${cookie}\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n` +
          `${(600).toString(16)}\r\n${'z'.repeat(600)}\r\n0\r\n\r\n`,
      );
      expect(raw).toMatch(/^HTTP\/1\.1 413/);
    });
  });

  it('rejects an oversized chunked body with 413 and accepts one at the limit', async () => {
    const h = await start({ maxBodyBytes: 64 });
    h.bus.handle('echo', () => 'fine');
    const cookie = await h.login();
    const exact = `{"args":["${'y'.repeat(64 - 13)}"]}`;
    expect(Buffer.byteLength(exact)).toBe(64);

    const ok = await jsonPost(h, cookie, 'echo', exact);
    const raw = await rawRequest(
      h.server.port,
      `POST /api/echo HTTP/1.1\r\nHost: ${h.host}\r\nOrigin: http://${h.host}\r\nCookie: ${cookie}\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n` +
        `${(100).toString(16)}\r\n${'z'.repeat(100)}\r\n0\r\n\r\n`,
    );

    expect(ok.status).toBe(200);
    expect(raw).toMatch(/^HTTP\/1\.1 413/);
  });

  it('sends one 413 and detaches its body listeners when chunks keep arriving past the limit', async () => {
    const h = await start({ maxBodyBytes: 64 });
    h.bus.handle('echo', () => 'fine');
    const cookie = await h.login();
    const requests: IncomingMessage[] = [];
    // Node attaches its own 'end' listener; only the ones registered by the body reader must go.
    const ours: unknown[] = [];
    let afterData = false;
    const originalOn = Reflect.get(IncomingMessage.prototype, 'on');
    vi.spyOn(IncomingMessage.prototype, 'on').mockImplementation(function (
      this: IncomingMessage,
      ...args: Parameters<IncomingMessage['on']>
    ) {
      if (args[0] === 'data') requests.push(this);
      // The body reader registers 'data' then 'end' back to back; Node's own listeners come apart.
      if (args[0] === 'data' || (args[0] === 'end' && afterData)) ours.push(args[1]);
      afterData = args[0] === 'data';
      return originalOn.apply(this, args);
    });

    const replies = await new Promise<string>((resolve, reject) => {
      const socket = connect(h.server.port, '127.0.0.1');
      const chunks: Buffer[] = [];
      let extraSent = false;
      socket.on('connect', () => {
        socket.write(
          `POST /api/echo HTTP/1.1\r\nHost: ${h.host}\r\nOrigin: http://${h.host}\r\nCookie: ${cookie}\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\n\r\n` +
            `${(100).toString(16)}\r\n${'z'.repeat(100)}\r\n`,
        );
      });
      socket.on('data', (chunk: Buffer) => {
        chunks.push(chunk);
        if (!extraSent) {
          extraSent = true;
          // More body after the limit was crossed: it must not trigger a second reply.
          socket.write(`${(100).toString(16)}\r\n${'q'.repeat(100)}\r\n0\r\n\r\n`);
        }
      });
      socket.on('end', () => {
        resolve(Buffer.concat(chunks).toString('utf8'));
      });
      socket.on('close', () => {
        resolve(Buffer.concat(chunks).toString('utf8'));
      });
      socket.on('error', (error: NodeJS.ErrnoException) => {
        // Windows may reset the socket after the server closes with unread request bytes.
        // The assertions below still require one 413 and verify every detached body listener.
        const response = Buffer.concat(chunks).toString('utf8');
        if (
          process.platform === 'win32' &&
          error.code === 'ECONNRESET' &&
          response.startsWith('HTTP/1.1 413')
        ) {
          resolve(response);
        } else {
          reject(error);
        }
      });
    });

    expect(replies.match(/HTTP\/1\.1 /g)).toHaveLength(1);
    expect(replies).toMatch(/^HTTP\/1\.1 413/);
    expect(replies).toMatch(/connection: close/i);
    expect(requests).toHaveLength(1);
    expect(requests[0]?.listenerCount('data')).toBe(0);
    const remaining = requests[0]?.listeners('end') ?? [];
    expect(remaining.filter((fn) => ours.includes(fn))).toEqual([]);
  });

  it('survives a client that aborts in the middle of the request body', async () => {
    const h = await start();
    h.bus.handle('echo', () => 'fine');
    const cookie = await h.login();
    const reads: IncomingMessage[] = [];
    const originalOn = Reflect.get(IncomingMessage.prototype, 'on') as (
      ...args: unknown[]
    ) => IncomingMessage;
    vi.spyOn(IncomingMessage.prototype, 'on').mockImplementation(function (
      this: IncomingMessage,
      ...args: unknown[]
    ) {
      if (args[0] === 'data') reads.push(this);
      return originalOn.apply(this, args);
    } as never);

    const socket = connect(h.server.port, '127.0.0.1');
    await new Promise<void>((resolve, reject) => {
      socket.once('connect', resolve);
      socket.once('error', reject);
    });
    socket.on('error', () => undefined);
    socket.write(
      `POST /api/echo HTTP/1.1\r\nHost: ${h.host}\r\nCookie: ${cookie}\r\nOrigin: http://${h.host}\r\nContent-Type: application/json\r\nContent-Length: 100\r\n\r\n{"args":[`,
    );
    await vi.waitFor(() => {
      expect(reads).toHaveLength(1);
    });
    socket.destroy();
    await new Promise((resolve) => setTimeout(resolve, 20));

    const next = await h.send({ path: '/', headers: { Cookie: cookie } });

    expect(next.status).toBe(200);
  });

  it('rejects invalid JSON and wrong shapes with 400', async () => {
    const h = await start();
    h.bus.handle('echo', () => 1);
    const cookie = await h.login();

    for (const body of [
      '',
      '{not json',
      '[]',
      '"text"',
      'null',
      '42',
      '{"args":"nope"}',
      '{"args":{"a":1}}',
      '{"args":null}',
    ]) {
      const reply = await jsonPost(h, cookie, 'echo', body);
      expect(reply.status, body).toBe(400);
    }
  });

  it('answers 404 for a channel outside the allow-list even if registered', async () => {
    const h = await start();
    h.bus.handle('internal:secret', () => 'leak');
    const cookie = await h.login();

    const reply = await jsonPost(h, cookie, 'internal:secret', '{}');

    expect(reply.status).toBe(404);
    expect(reply.body).not.toContain('leak');
  });

  it('answers 404 for an allowed channel nobody registered', async () => {
    const h = await start();
    const cookie = await h.login();

    const reply = await jsonPost(h, cookie, 'unregistered', '{}');

    expect(reply.status).toBe(404);
  });

  it('answers 404 for malformed channel names', async () => {
    const h = await start();
    const cookie = await h.login();

    expect((await jsonPost(h, cookie, '', '{}')).status).toBe(404);
    expect((await jsonPost(h, cookie, '%zz', '{}')).status).toBe(404);
    expect((await jsonPost(h, cookie, 'echo/extra', '{}')).status).toBe(404);
  });

  it('supports channel names with a colon, as the real IPC channels use', async () => {
    const h = await start({ allowedChannels: new Set(['session:get']) });
    h.bus.handle('session:get', () => 'yes');
    const cookie = await h.login();

    const reply = await jsonPost(h, cookie, 'session%3Aget', '{}');
    const plain = await jsonPost(h, cookie, 'session:get', '{}');

    expect(JSON.parse(reply.body)).toEqual({ ok: true, result: 'yes' });
    expect(plain.status).toBe(200);
  });
});

describe('GET /events', () => {
  interface Stream {
    readonly status: number;
    readonly headers: IncomingHttpHeaders;
    text(): string;
    waitFor(predicate: (text: string) => boolean): Promise<void>;
    closed(): Promise<void>;
    abort(): void;
  }

  function openStream(h: Harness, headers: Record<string, string>): Promise<Stream> {
    return new Promise((resolve, reject) => {
      const req = request(
        {
          host: '127.0.0.1',
          port: h.server.port,
          path: '/events',
          headers: { Host: h.host, ...headers },
        },
        (res) => {
          let text = '';
          const waiters: Array<() => void> = [];
          let isClosed = false;
          res.setEncoding('utf8');
          res.on('data', (chunk: string) => {
            text += chunk;
            for (const waiter of [...waiters]) waiter();
          });
          const finish = (): void => {
            isClosed = true;
            for (const waiter of [...waiters]) waiter();
          };
          res.on('end', finish);
          res.on('close', finish);
          res.on('error', () => undefined);
          resolve({
            status: res.statusCode ?? 0,
            headers: res.headers,
            text: () => text,
            waitFor: (predicate) =>
              new Promise((done, fail) => {
                const timer = setTimeout(() => {
                  fail(new Error(`timeout; got: ${text}`));
                }, 3000);
                const check = (): void => {
                  if (predicate(text) || isClosed) {
                    clearTimeout(timer);
                    done();
                  }
                };
                waiters.push(check);
                check();
              }),
            closed: () =>
              new Promise((done, fail) => {
                const timer = setTimeout(() => {
                  fail(new Error('stream did not close'));
                }, 3000);
                const check = (): void => {
                  if (isClosed) {
                    clearTimeout(timer);
                    done();
                  }
                };
                waiters.push(check);
                check();
              }),
            abort: () => req.destroy(),
          });
        },
      );
      req.on('error', reject);
      req.end();
    });
  }

  it('streams broadcasts as SSE events', async () => {
    const h = await start();
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });

    expect(stream.status).toBe(200);
    expect(stream.headers['content-type']).toContain('text/event-stream');
    expect(stream.headers['cache-control']).toBe('no-store');
    expect(stream.headers['content-security-policy']).toBe("frame-ancestors 'none'");
    expect(stream.headers['x-frame-options']).toBe('DENY');
    await stream.waitFor((text) => text.includes('retry: 2000'));
    h.bus.broadcast('progress', { done: 3 });
    h.bus.broadcast('bare');
    h.bus.broadcast('nil', null);
    await stream.waitFor((text) => text.includes('event: nil'));

    expect(stream.text()).toContain('event: progress\ndata: {"done":3}\n\n');
    expect(stream.text()).toContain('event: bare\ndata: null\n\n');
    expect(stream.text()).toContain('event: nil\ndata: null\n\n');
    stream.abort();
  });

  it('keeps payload newlines inside one data line', async () => {
    const h = await start();
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });

    h.bus.broadcast('multi', 'line1\nline2\r\nevent: forged');
    await stream.waitFor((text) => text.includes('event: multi'));

    expect(stream.text()).toContain('data: "line1\\nline2\\r\\nevent: forged"\n\n');
    stream.abort();
  });

  it('skips a broadcast payload that cannot be serialised without closing the stream', async () => {
    const h = await start();
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });
    const circular: Record<string, unknown> = {};
    circular['self'] = circular;

    expect(() => {
      h.bus.broadcast('bad', circular);
    }).not.toThrow();
    h.bus.broadcast('good', { ok: true });
    await stream.waitFor((text) => text.includes('event: good'));

    expect(stream.text()).not.toContain('event: bad');
    expect(stream.text()).toContain('event: good\ndata: {"ok":true}\n\n');
    stream.abort();
  });

  it('sends a heartbeat comment on the configured interval', async () => {
    const h = await start({ heartbeatMs: 20 });
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });

    await stream.waitFor((text) => text.includes(': ping'));

    expect(stream.text()).toContain(': ping\n\n');
    stream.abort();
  });

  it('requires the cookie and a matching Origin when one is sent', async () => {
    const h = await start();
    const cookie = await h.login();

    expect((await openStream(h, {})).status).toBe(401);
    expect((await openStream(h, { Cookie: cookie, Origin: 'http://evil.example' })).status).toBe(
      403,
    );
    const same = await openStream(h, { Cookie: cookie, Origin: `http://${h.host}` });
    expect(same.status).toBe(200);
    same.abort();
  });

  it('unsubscribes when the client disconnects', async () => {
    const seen: string[] = [];
    const bus = createWebIpcBus();
    const original = bus.subscribe.bind(bus);
    let live = 0;
    const counting: WebIpcBus = {
      ...bus,
      subscribe(listener) {
        live += 1;
        const off = original(listener);
        return () => {
          live -= 1;
          seen.push('unsubscribed');
          off();
        };
      },
    };
    const h = await start({ bus: counting });
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });
    await stream.waitFor((text) => text.includes('retry'));
    expect(live).toBe(1);

    stream.abort();
    await new Promise<void>((resolve, reject) => {
      const started = Date.now();
      const poll = (): void => {
        if (live === 0) resolve();
        else if (Date.now() - started > 3000) reject(new Error('listener not removed'));
        else setTimeout(poll, 10);
      };
      poll();
    });

    expect(seen).toEqual(['unsubscribed']);
  });

  /** A bus that exposes the subscribed listeners and how many subscriptions are still live. */
  function trackedBus(): {
    bus: WebIpcBus;
    listeners: Array<(c: string, p?: unknown) => void>;
    live: () => number;
  } {
    const inner = createWebIpcBus();
    const listeners: Array<(c: string, p?: unknown) => void> = [];
    let live = 0;
    const bus: WebIpcBus = {
      ...inner,
      subscribe(listener) {
        live += 1;
        listeners.push(listener);
        const off = inner.subscribe(listener);
        let released = false;
        return () => {
          if (!released) live -= 1;
          released = true;
          off();
        };
      },
    };
    return { bus, listeners, live: () => live };
  }

  /** Records every SSE write together with the state of the response it targeted. */
  function spyOnWrites(): { responses: ServerResponse[]; unsafe: () => number } {
    const responses: ServerResponse[] = [];
    let unsafe = 0;
    const originalWrite = Reflect.get(ServerResponse.prototype, 'write') as (
      ...args: unknown[]
    ) => boolean;
    vi.spyOn(ServerResponse.prototype, 'write').mockImplementation(function (
      this: ServerResponse,
      ...args: unknown[]
    ) {
      if (!responses.includes(this)) responses.push(this);
      if (this.writableEnded || this.destroyed) unsafe += 1;
      return originalWrite.apply(this, args);
    } as never);
    return { responses, unsafe: () => unsafe };
  }

  async function until(predicate: () => boolean): Promise<void> {
    const started = Date.now();
    while (!predicate()) {
      if (Date.now() - started > 3000) throw new Error('condition not reached');
      await new Promise((resolve) => setTimeout(resolve, 10));
    }
  }

  it('ignores a broadcast delivered after the client aborted', async () => {
    const tracked = trackedBus();
    const writes = spyOnWrites();
    const h = await start({ bus: tracked.bus, heartbeatMs: 10 });
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });
    await stream.waitFor((text) => text.includes('retry'));
    const listener = tracked.listeners[0];

    stream.abort();
    await until(() => tracked.live() === 0);
    const before = writes.unsafe();
    expect(() => listener?.('late', { n: 1 })).not.toThrow();
    await new Promise((resolve) => setTimeout(resolve, 60));

    expect(writes.unsafe()).toBe(before);
    expect(tracked.live()).toBe(0);
  });

  it('cleans up when writing a broadcast frame throws', async () => {
    const tracked = trackedBus();
    const writes = spyOnWrites();
    const h = await start({ bus: tracked.bus });
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });
    await stream.waitFor((text) => text.includes('retry'));
    const res = writes.responses.find((response) => response.req.url === '/events');
    if (res === undefined) throw new Error('the SSE response was not captured');

    const failWrite = vi.fn(() => {
      throw new Error('write boom');
    });
    Object.defineProperty(res, 'write', { configurable: true, value: failWrite });
    expect(() => {
      tracked.bus.broadcast('explode', {});
    }).not.toThrow();
    expect(failWrite).toHaveBeenCalled();
    await until(() => tracked.live() === 0);
    await stream.closed();

    expect(tracked.live()).toBe(0);
  });

  it('does not throw when close races an in-flight broadcast', async () => {
    const tracked = trackedBus();
    const writes = spyOnWrites();
    const h = await start({ bus: tracked.bus });
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });
    await stream.waitFor((text) => text.includes('retry'));
    const listener = tracked.listeners[0];

    const closing = h.server.close();
    expect(() => listener?.('racing', 1)).not.toThrow();
    await closing;
    await stream.closed();
    await new Promise((resolve) => setTimeout(resolve, 30));

    expect(writes.unsafe()).toBe(0);
    expect(tracked.live()).toBe(0);
  });

  it('handles an error on the response socket and cleans up', async () => {
    const tracked = trackedBus();
    const writes = spyOnWrites();
    const h = await start({ bus: tracked.bus, heartbeatMs: 10 });
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });
    await stream.waitFor((text) => text.includes('retry'));
    const res = writes.responses[0];

    expect(() => res?.emit('error', new Error('socket boom'))).not.toThrow();
    await until(() => tracked.live() === 0);
    await stream.closed();
    const before = writes.unsafe();
    await new Promise((resolve) => setTimeout(resolve, 40));

    expect(writes.unsafe()).toBe(before);
  });

  it('handles an error on the request and cleans up', async () => {
    const tracked = trackedBus();
    const writes = spyOnWrites();
    const h = await start({ bus: tracked.bus });
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });
    await stream.waitFor((text) => text.includes('retry'));
    const req = writes.responses[0]?.req;

    expect(() => req?.emit('error', new Error('request boom'))).not.toThrow();
    await until(() => tracked.live() === 0);
    await stream.closed();
  });

  it('cleans up exactly once however many terminal events fire', async () => {
    const tracked = trackedBus();
    const unsubscribed: string[] = [];
    const bus: WebIpcBus = {
      ...tracked.bus,
      subscribe(listener) {
        const off = tracked.bus.subscribe(listener);
        return () => {
          unsubscribed.push('off');
          off();
        };
      },
    };
    const writes = spyOnWrites();
    const h = await start({ bus });
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });
    await stream.waitFor((text) => text.includes('retry'));
    const res = writes.responses[0];

    res?.emit('error', new Error('first'));
    res?.emit('error', new Error('second'));
    res?.emit('close');
    stream.abort();
    await stream.closed();
    await new Promise((resolve) => setTimeout(resolve, 30));

    expect(unsubscribed).toEqual(['off']);
  });

  it('ends open streams when the server closes', async () => {
    const h = await start();
    const cookie = await h.login();
    const stream = await openStream(h, { Cookie: cookie });
    await stream.waitFor((text) => text.includes('retry'));

    await h.server.close();

    await stream.closed();
  });
});

describe('lifecycle', () => {
  it('binds 127.0.0.1 by default', async () => {
    const base = await mkdtemp(join(tmpdir(), 'tpi-web-server-'));
    const server = await createWebServer({
      bus: createWebIpcBus(),
      rendererRoot: base,
      allowedChannels: new Set(),
    }).listen({ port: 0 });
    cleanup.push(async () => {
      await server.close();
      await rm(base, { recursive: true, force: true });
    });

    expect(server.address).toBe('127.0.0.1');
  });

  it('stops answering after close', async () => {
    const h = await start();
    await h.server.close();

    await expect(h.send({ path: '/' })).rejects.toThrow();
  });

  it('allows close to be called twice', async () => {
    const h = await start();

    await h.server.close();
    await expect(h.server.close()).resolves.toBeUndefined();
  });
});

describe('GET /ide/open', () => {
  const ok = {
    url: 'http://127.0.0.1:51234/',
    setCookie: 'code-server-session=abc; Path=/; SameSite=Lax; HttpOnly',
  };

  it('requires the session cookie', async () => {
    const ideLogin = vi.fn().mockResolvedValue(ok);
    const h = await start({ ideLogin });

    const reply = await h.send({ path: '/ide/open' });

    expect(reply.status).toBe(401);
    expect(ideLogin).not.toHaveBeenCalled();
  });

  it('rejects a foreign Host with 421 before anything else', async () => {
    const ideLogin = vi.fn().mockResolvedValue(ok);
    const h = await start({ ideLogin });

    const reply = await h.send({ path: '/ide/open', host: 'evil.test' });

    expect(reply.status).toBe(421);
    expect(ideLogin).not.toHaveBeenCalled();
  });

  it('rejects a foreign Origin with 403 and accepts a matching one', async () => {
    const ideLogin = vi.fn().mockResolvedValue(ok);
    const h = await start({ ideLogin });
    const cookie = await h.login();

    const bad = await h.send({
      path: '/ide/open',
      headers: { Cookie: cookie, Origin: 'http://evil.test' },
    });
    const good = await h.send({
      path: '/ide/open',
      headers: { Cookie: cookie, Origin: `http://${h.host}` },
    });

    expect(bad.status).toBe(403);
    expect(good.status).toBe(302);
  });

  it('answers 404 when no ideLogin dependency is wired', async () => {
    const h = await start();
    const cookie = await h.login();

    const reply = await h.send({ path: '/ide/open', headers: { Cookie: cookie } });

    expect(reply.status).toBe(404);
    expect(reply.body).toBe('IDE not available');
  });

  it('answers 404 when there is no IDE to open', async () => {
    const h = await start({ ideLogin: () => Promise.resolve(undefined) });
    const cookie = await h.login();

    const reply = await h.send({ path: '/ide/open', headers: { Cookie: cookie } });

    expect(reply.status).toBe(404);
    expect(reply.body).toBe('IDE not available');
  });

  it('redirects to the editor and adds its cookie next to nothing of the UI one', async () => {
    const h = await start({ ideLogin: () => Promise.resolve(ok) });
    const cookie = await h.login();

    const reply = await h.send({ path: '/ide/open', headers: { Cookie: cookie } });

    expect(reply.status).toBe(302);
    expect(reply.headers.location).toBe(ok.url);
    expect(reply.headers['set-cookie']).toEqual([ok.setCookie]);
    expect(reply.headers['cache-control']).toBe('no-store');
    expect(reply.body).toBe('');
  });

  it('keeps the UI cookie when the login response also sets one', async () => {
    const h = await start({ ideLogin: () => Promise.resolve(ok) });
    const cookie = await h.login();

    const reply = await h.send({ path: '/ide/open?x=1', headers: { Cookie: cookie } });

    // The UI cookie is only issued by the token exchange; this response must add the editor one
    // without touching headers set earlier.
    expect(reply.headers['set-cookie']).toContain(ok.setCookie);
    expect(reply.headers['set-cookie']?.some((c) => c.startsWith(`${COOKIE_NAME}=`))).toBe(false);
  });

  it('through localhost sets no cookie and redirects to 127.0.0.1', async () => {
    const ideLogin = vi.fn().mockResolvedValue(ok);
    const h = await start({ ideLogin });
    const cookie = await h.login();

    const reply = await h.send({
      path: '/ide/open',
      host: `localhost:${h.server.port}`,
      headers: { Cookie: cookie },
    });

    expect(reply.status).toBe(302);
    expect(reply.headers.location).toBe(`http://127.0.0.1:${h.server.port}/ide/open`);
    expect(reply.headers['set-cookie']).toBeUndefined();
    expect(ideLogin).not.toHaveBeenCalled();
  });

  it('puts the UI and the editor cookies on the same hostname when started from localhost', async () => {
    const h = await start({ ideLogin: () => Promise.resolve(ok) });
    const canonical = `127.0.0.1:${h.server.port}`;

    // 1. The token link is opened through localhost and bounces to 127.0.0.1.
    const bounce = await h.send({ path: `/?t=${TOKEN}`, host: `localhost:${h.server.port}` });
    expect(new URL(bounce.headers.location ?? '').host).toBe(canonical);
    // 2. On 127.0.0.1 the UI cookie is issued.
    const login = await h.send({ path: `/?t=${TOKEN}`, host: canonical });
    const uiCookie = (login.headers['set-cookie']?.[0] ?? '').split(';')[0] ?? '';
    expect(uiCookie).toContain(`${COOKIE_NAME}=`);
    // 3. "Open IDE" from that page sets the editor cookie on the same hostname as the redirect.
    const open = await h.send({
      path: '/ide/open',
      host: canonical,
      headers: { Cookie: uiCookie },
    });
    expect(open.headers['set-cookie']).toEqual([ok.setCookie]);
    expect(new URL(open.headers.location ?? '').hostname).toBe('127.0.0.1');
  });

  it('accepts a localhost editor URL', async () => {
    const h = await start({
      ideLogin: () => Promise.resolve({ ...ok, url: 'http://localhost:8443/' }),
    });
    const cookie = await h.login();

    const reply = await h.send({ path: '/ide/open', headers: { Cookie: cookie } });

    expect(reply.status).toBe(302);
    expect(reply.headers.location).toBe('http://localhost:8443/');
  });

  it('answers 502 when the editor cookie cannot be appended', async () => {
    const h = await start({ ideLogin: () => Promise.resolve(ok) });
    const cookie = await h.login();
    const append = vi.spyOn(ServerResponse.prototype, 'appendHeader').mockImplementation(() => {
      throw new Error('headers already sent');
    });

    try {
      const reply = await h.send({ path: '/ide/open', headers: { Cookie: cookie } });

      expect(reply.status).toBe(502);
      expect(reply.body).toBe('Bad gateway');
      expect(reply.headers.location).toBeUndefined();
    } finally {
      append.mockRestore();
    }
  });

  it.each([
    'http://evil.test:8443/',
    'https://127.0.0.1:8443/',
    'http://127.0.0.1/',
    'http://127.0.0.1:8443/other',
    'http://user@127.0.0.1:8443/',
    'http://127.0.0.1:8443/?x=1',
    'javascript:alert(1)',
    'not a url',
  ])('answers 502 for the editor URL %s', async (url) => {
    const h = await start({ ideLogin: () => Promise.resolve({ ...ok, url }) });
    const cookie = await h.login();

    const reply = await h.send({ path: '/ide/open', headers: { Cookie: cookie } });

    expect(reply.status).toBe(502);
    expect(reply.body).toBe('Bad gateway');
    expect(reply.headers.location).toBeUndefined();
    expect(reply.headers['set-cookie']).toBeUndefined();
  });

  it('answers 502 without leaking the message when ideLogin throws', async () => {
    const h = await start({ ideLogin: () => Promise.reject(new Error('secret-leak')) });
    const cookie = await h.login();

    const reply = await h.send({ path: '/ide/open', headers: { Cookie: cookie } });

    expect(reply.status).toBe(502);
    expect(reply.body).toBe('Bad gateway');
    expect(reply.body).not.toContain('secret-leak');
  });

  it('logs in on every call', async () => {
    const ideLogin = vi.fn().mockResolvedValue(ok);
    const h = await start({ ideLogin });
    const cookie = await h.login();

    await h.send({ path: '/ide/open', headers: { Cookie: cookie } });
    await h.send({ path: '/ide/open', headers: { Cookie: cookie } });

    expect(ideLogin).toHaveBeenCalledTimes(2);
  });

  it('rejects POST with 405', async () => {
    const h = await start({ ideLogin: () => Promise.resolve(ok) });
    const cookie = await h.login();

    const reply = await h.send({ method: 'POST', path: '/ide/open', headers: { Cookie: cookie } });

    expect(reply.status).toBe(405);
  });
});
