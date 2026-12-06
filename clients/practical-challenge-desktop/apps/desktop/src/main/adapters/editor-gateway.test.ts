import { spawn } from 'node:child_process';
import { readFileSync } from 'node:fs';
import http from 'node:http';
import net from 'node:net';
import { join } from 'node:path';
import { EventEmitter } from 'node:events';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { afterEach, describe, expect, it } from 'vitest';

/**
 * The editor gateway is a standalone Node script inside the image: these tests exercise the pure
 * decisions it shares with the app and start the real `gateway.mjs` in front of a local fake editor,
 * so IDE-016 (Host and Origin on HTTP and WebSocket, no proxying elsewhere) is covered by
 * `npm run verify` (no Docker, no internet).
 */
const IMAGE_DIR = fileURLToPath(new URL('../../../../../images/editor-gateway/', import.meta.url));
const GATEWAY = join(IMAGE_DIR, 'gateway.mjs');

interface Check {
  ok: boolean;
  status?: number;
  reason?: string;
}

const policy = (await import(
  /* @vite-ignore */ pathToFileURL(join(IMAGE_DIR, 'policy.mjs')).href
)) as {
  MAX_HEADER_BYTES: number;
  parseConfig: (env: Record<string, string | undefined>) => {
    publicPort: number;
    upstreamHost: string;
    upstreamPort: number;
    listenPort: number;
    connectTimeoutMs: number;
    idleTimeoutMs: number;
  };
  installCrashGuards: (
    target: NodeJS.EventEmitter,
    log: (record: Record<string, unknown>) => void,
  ) => void;
  upgradeStatus: (head: string) => number | undefined;
  allowedHosts: (publicPort: number) => string[];
  headerCount: (rawHeaders: string[], name: string) => number;
  checkRequest: (
    request: {
      method: string;
      url: string;
      rawHeaders: string[];
      headers: Record<string, string>;
      upgrade: boolean;
    },
    config: { publicPort: number },
  ) => Check;
  isStrippedHeader: (name: string) => boolean;
  createRejectionCounter: () => {
    record(reason: string): boolean;
    drain(): { reason: string; count: number }[];
  };
};

const PORT = 18443;
const config = { publicPort: PORT };

/** A request as Node would parse it: `headers` is derived from `raw` pairs. */
function request(
  raw: string[],
  extra: { method?: string; url?: string; upgrade?: boolean } = {},
): Parameters<typeof policy.checkRequest>[0] {
  const headers: Record<string, string> = {};
  for (let i = 0; i < raw.length; i += 2) {
    const name = (raw[i] ?? '').toLowerCase();
    headers[name] =
      headers[name] === undefined ? (raw[i + 1] ?? '') : `${headers[name]}, ${raw[i + 1] ?? ''}`;
  }
  return {
    method: extra.method ?? 'GET',
    url: extra.url ?? '/',
    rawHeaders: raw,
    headers,
    upgrade: extra.upgrade ?? false,
  };
}

const HOST = `127.0.0.1:${String(PORT)}`;

describe('editor gateway policy (images/editor-gateway/policy.mjs)', () => {
  it('reads its fixed configuration and refuses a bad one', () => {
    expect(
      policy.parseConfig({
        TPI_GATEWAY_PUBLIC_PORT: '8443',
        TPI_GATEWAY_UPSTREAM_HOST: 'Tpi-Ide-S1',
        TPI_GATEWAY_UPSTREAM_PORT: '8443',
      }),
    ).toEqual({
      publicPort: 8443,
      upstreamHost: 'tpi-ide-s1',
      upstreamPort: 8443,
      listenPort: 8080,
      // A request in flight may wait long for the editor; only the connect is short.
      connectTimeoutMs: 10_000,
      idleTimeoutMs: 300_000,
    });
    for (const env of [
      {},
      {
        TPI_GATEWAY_PUBLIC_PORT: '0',
        TPI_GATEWAY_UPSTREAM_HOST: 'a',
        TPI_GATEWAY_UPSTREAM_PORT: '1',
      },
      {
        TPI_GATEWAY_PUBLIC_PORT: '1',
        TPI_GATEWAY_UPSTREAM_HOST: 'a b',
        TPI_GATEWAY_UPSTREAM_PORT: '1',
      },
      {
        TPI_GATEWAY_PUBLIC_PORT: '1',
        TPI_GATEWAY_UPSTREAM_HOST: 'a/b',
        TPI_GATEWAY_UPSTREAM_PORT: '1',
      },
      {
        TPI_GATEWAY_PUBLIC_PORT: '1',
        TPI_GATEWAY_UPSTREAM_HOST: 'a',
        TPI_GATEWAY_UPSTREAM_PORT: '70000',
      },
      {
        TPI_GATEWAY_PUBLIC_PORT: 'x',
        TPI_GATEWAY_UPSTREAM_HOST: 'a',
        TPI_GATEWAY_UPSTREAM_PORT: '1',
      },
      {
        TPI_GATEWAY_PUBLIC_PORT: '1',
        TPI_GATEWAY_UPSTREAM_HOST: 'a',
        TPI_GATEWAY_UPSTREAM_PORT: '1',
        TPI_GATEWAY_IDLE_TIMEOUT_MS: '5',
      },
      {
        TPI_GATEWAY_PUBLIC_PORT: '1',
        TPI_GATEWAY_UPSTREAM_HOST: 'a',
        TPI_GATEWAY_UPSTREAM_PORT: '1',
        TPI_GATEWAY_CONNECT_TIMEOUT_MS: 'soon',
      },
    ]) {
      expect(() => policy.parseConfig(env), JSON.stringify(env)).toThrow();
    }
  });

  it('reads the status of an upstream answer to a WebSocket upgrade', () => {
    expect(policy.upgradeStatus('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket')).toBe(
      101,
    );
    expect(policy.upgradeStatus('HTTP/1.1 200 OK\r\nContent-Length: 2')).toBe(200);
    expect(policy.upgradeStatus('HTTP/1.0 302 Found\r\n')).toBe(302);
    // Anything that is not a status line is "not a successful upgrade" (undefined), never a 101.
    for (const head of ['', 'garbage', 'HTTP/2 101', 'HTTP/1.1 1010 x', ' HTTP/1.1 101 x']) {
      expect(policy.upgradeStatus(head), head).toBeUndefined();
    }
  });

  it('logs an uncaught error or rejection (no stack, no payload) instead of dying', () => {
    const target = new EventEmitter();
    const lines: Record<string, unknown>[] = [];
    policy.installCrashGuards(target, (record) => lines.push(record));
    target.emit('uncaughtException', new Error('boom with token=hunter2'));
    target.emit('unhandledRejection', 'plain reason');
    expect(lines).toEqual([
      { ev: 'ERROR', kind: 'uncaughtException', name: 'Error' },
      { ev: 'ERROR', kind: 'unhandledRejection', name: 'string' },
    ]);
    // Nothing of the message may reach the log: it can carry request data.
    expect(JSON.stringify(lines)).not.toContain('hunter2');
  });

  it('answers only to the loopback names with the published port', () => {
    expect(policy.allowedHosts(PORT)).toEqual([
      `127.0.0.1:${String(PORT)}`,
      `localhost:${String(PORT)}`,
    ]);
  });

  it('accepts a loopback Host, with or without a matching Origin (case-insensitive Host)', () => {
    for (const host of [HOST, `localhost:${String(PORT)}`, `LocalHost:${String(PORT)}`]) {
      expect(policy.checkRequest(request(['Host', host]), config), host).toEqual({ ok: true });
      expect(
        policy.checkRequest(
          request(['Host', host, 'Origin', `http://${host.toLowerCase()}`]),
          config,
        ),
        host,
      ).toEqual({ ok: true });
    }
  });

  it('refuses a Host that is missing, repeated, foreign or on another port (421)', () => {
    for (const raw of [
      [],
      ['Host', HOST, 'Host', HOST],
      ['Host', 'evil.example'],
      ['Host', 'evil.example:18443'],
      ['Host', '127.0.0.1'],
      ['Host', '127.0.0.1:9999'],
      ['Host', `127.0.0.1:${String(PORT)}.evil.example`],
      ['Host', `0.0.0.0:${String(PORT)}`],
      ['Host', `[::1]:${String(PORT)}`],
      ['Host', `user@127.0.0.1:${String(PORT)}`],
    ]) {
      expect(policy.checkRequest(request(raw), config), JSON.stringify(raw)).toMatchObject({
        ok: false,
        status: 421,
      });
    }
  });

  it('refuses an Origin that is not the same loopback origin (403)', () => {
    for (const origin of [
      'http://evil.example',
      'null',
      '',
      `https://${HOST}`,
      `http://localhost:${String(PORT)}`,
      `http://127.0.0.1:${String(PORT + 1)}`,
      `http://${HOST}/`,
      `http://${HOST}.evil.example`,
    ]) {
      expect(
        policy.checkRequest(request(['Host', HOST, 'Origin', origin]), config),
        origin,
      ).toMatchObject({ ok: false, status: 403 });
    }
    // A repeated Origin is refused even when each value alone would pass.
    expect(
      policy.checkRequest(
        request(['Host', HOST, 'Origin', `http://${HOST}`, 'Origin', `http://${HOST}`]),
        config,
      ),
    ).toMatchObject({ ok: false, status: 403 });
  });

  it('refuses every request target that is not origin-form, and CONNECT (no forward proxying)', () => {
    for (const url of [
      'http://evil.example/',
      'https://evil.example/',
      '*',
      'evil.example:443',
      '//evil.example/x',
      '',
      'x',
    ]) {
      expect(policy.checkRequest(request(['Host', HOST], { url }), config), url).toMatchObject({
        ok: false,
        status: 400,
      });
    }
    expect(
      policy.checkRequest(
        request(['Host', HOST], { method: 'CONNECT', url: 'evil.example:443' }),
        config,
      ),
    ).toMatchObject({ ok: false, status: 405 });
  });

  it('lets only a GET asking for websocket upgrade', () => {
    const raw = ['Host', HOST, 'Upgrade', 'WebSocket', 'Connection', 'Upgrade'];
    expect(policy.checkRequest(request(raw, { upgrade: true }), config)).toEqual({ ok: true });
    expect(
      policy.checkRequest(request(['Host', HOST, 'Upgrade', 'h2c'], { upgrade: true }), config),
    ).toMatchObject({ ok: false, status: 400 });
    expect(
      policy.checkRequest(request(raw, { upgrade: true, method: 'POST' }), config),
    ).toMatchObject({ ok: false, status: 400 });
  });

  it('strips the headers a client could use to claim another origin', () => {
    for (const name of [
      'X-Forwarded-Host',
      'x-forwarded-for',
      'X-Forwarded-Proto',
      'Forwarded',
      'X-Real-IP',
    ]) {
      expect(policy.isStrippedHeader(name), name).toBe(true);
    }
    for (const name of ['Cookie', 'Host', 'Origin', 'Sec-WebSocket-Key']) {
      expect(policy.isStrippedHeader(name), name).toBe(false);
    }
  });

  it('counts repeated rejections per reason and arms the flush once', () => {
    const counter = policy.createRejectionCounter();
    expect(counter.record('host-not-allowed')).toBe(true);
    expect(counter.record('host-not-allowed')).toBe(false);
    expect(counter.record('origin-not-allowed')).toBe(false);
    expect(counter.drain()).toEqual([
      { reason: 'host-not-allowed', count: 2 },
      { reason: 'origin-not-allowed', count: 1 },
    ]);
    expect(counter.record('host-not-allowed')).toBe(true);
  });
});

// ---------------------------------------------------------------------------------------------
// The real gateway in front of a fake editor, on local sockets.
// ---------------------------------------------------------------------------------------------

interface Upstream {
  readonly port: number;
  /** Requests (head only) the fake editor received. */
  readonly seen: { method: string; url: string; headers: http.IncomingHttpHeaders }[];
  readonly upgrades: { url: string; headers: http.IncomingHttpHeaders }[];
  /** What clients sent on an upgraded connection, after the answer. */
  readonly afterUpgrade: string[];
  close(): Promise<void>;
}

interface UpstreamOptions {
  /** Delay before the editor answers a plain request. */
  readonly delayMs?: number;
  /** Never answer a plain request (the connection stays open). */
  readonly hang?: boolean;
  /** Raw answer to a WebSocket upgrade instead of `101` (the socket then stays open). */
  readonly upgradeAnswer?: string;
}

async function startUpstream(options: UpstreamOptions = {}): Promise<Upstream> {
  const seen: Upstream['seen'] = [];
  const upgrades: Upstream['upgrades'] = [];
  const afterUpgrade: string[] = [];
  const sockets = new Set<net.Socket>();
  const server = http.createServer((req, res) => {
    seen.push({ method: req.method ?? '', url: req.url ?? '', headers: req.headers });
    if (options.hang === true) return;
    const answer = (): void => {
      res.writeHead(200, { 'content-type': 'text/plain', 'x-editor': 'yes' });
      res.end('editor says hi');
    };
    if (options.delayMs === undefined) answer();
    else setTimeout(answer, options.delayMs);
  });
  server.on('connection', (socket) => {
    sockets.add(socket);
    socket.on('close', () => sockets.delete(socket));
  });
  server.on('upgrade', (req, socket) => {
    upgrades.push({ url: req.url ?? '', headers: req.headers });
    socket.write(
      options.upgradeAnswer ??
        'HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n\r\n',
    );
    socket.on('data', (chunk: Buffer) => {
      afterUpgrade.push(chunk.toString('utf8'));
      socket.write(`echo:${chunk.toString('utf8')}`);
    });
  });
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  return {
    port: (server.address() as net.AddressInfo).port,
    seen,
    upgrades,
    afterUpgrade,
    close: () =>
      new Promise<void>((resolve) => {
        for (const socket of sockets) socket.destroy();
        server.close(() => {
          resolve();
        });
      }),
  };
}

interface GatewayRun {
  readonly port: number;
  /** Lines the gateway wrote to stdout. */
  readonly lines: string[];
  stop(): Promise<void>;
}

async function startGateway(
  upstreamPort: number,
  extraEnv: Record<string, string> = {},
): Promise<GatewayRun> {
  const child = spawn(process.execPath, [GATEWAY], {
    stdio: ['ignore', 'pipe', 'pipe'],
    env: {
      TPI_GATEWAY_PUBLIC_PORT: String(PORT),
      TPI_GATEWAY_UPSTREAM_HOST: '127.0.0.1',
      TPI_GATEWAY_UPSTREAM_PORT: String(upstreamPort),
      TPI_GATEWAY_LISTEN_PORT: '0',
      ...extraEnv,
    },
  });
  const lines: string[] = [];
  let buffered = '';
  const port = await new Promise<number>((resolve, reject) => {
    child.once('error', reject);
    child.once('exit', (code) => {
      reject(new Error(`gateway exited early with ${String(code)}`));
    });
    child.stdout.on('data', (chunk: Buffer) => {
      buffered += chunk.toString('utf8');
      const split = buffered.split('\n');
      buffered = split.pop() ?? '';
      for (const line of split) {
        lines.push(line);
        const match = /"ev":"LISTENING","port":(\d+)/.exec(line);
        if (match?.[1] !== undefined) resolve(Number(match[1]));
      }
    });
  });
  return {
    port,
    lines,
    stop: () =>
      new Promise<void>((resolve) => {
        child.removeAllListeners('exit');
        child.once('exit', () => {
          resolve();
        });
        child.kill();
      }),
  };
}

interface Answer {
  status: number;
  body: string;
}

/** A plain request to the gateway with the given headers (Host is set explicitly). */
function get(port: number, headers: Record<string, string>, path = '/'): Promise<Answer> {
  return new Promise((resolve, reject) => {
    const req = http.request({ host: '127.0.0.1', port, path, headers, agent: false }, (res) => {
      let body = '';
      res.on('data', (chunk: Buffer) => {
        body += chunk.toString('utf8');
      });
      res.on('end', () => {
        resolve({ status: res.statusCode ?? 0, body });
      });
    });
    req.on('error', reject);
    req.end();
  });
}

/** Sends `payload` on a raw socket and resolves with everything the gateway answers until close. */
function raw(port: number, payload: string): Promise<string> {
  return new Promise((resolve, reject) => {
    const socket = net.connect({ host: '127.0.0.1', port }, () => {
      socket.write(payload);
    });
    let data = '';
    socket.on('data', (chunk: Buffer) => {
      data += chunk.toString('utf8');
    });
    socket.on('close', () => {
      resolve(data);
    });
    socket.on('error', (error: NodeJS.ErrnoException) => {
      // The gateway may reset the connection after refusing an oversized head.
      if (error.code === 'ECONNRESET' || error.code === 'EPIPE') resolve(data);
      else reject(error);
    });
    socket.setTimeout(5_000, () => {
      socket.destroy();
    });
  });
}

interface UpgradeAnswer {
  status: number;
  echoed?: string;
}

/** A WebSocket-style upgrade request; when it succeeds, sends "ping" and reads the echo. */
function upgrade(port: number, headers: Record<string, string>): Promise<UpgradeAnswer> {
  return new Promise((resolve, reject) => {
    const req = http.request({
      host: '127.0.0.1',
      port,
      path: '/?reconnectionToken=t',
      headers: {
        connection: 'Upgrade',
        upgrade: 'websocket',
        'sec-websocket-version': '13',
        'sec-websocket-key': 'dGhlIHNhbXBsZSBub25jZQ==',
        ...headers,
      },
      agent: false,
    });
    req.on('upgrade', (res, socket) => {
      socket.once('data', (chunk: Buffer) => {
        socket.destroy();
        resolve({ status: res.statusCode ?? 0, echoed: chunk.toString('utf8') });
      });
      socket.write('ping');
    });
    req.on('response', (res) => {
      res.resume();
      resolve({ status: res.statusCode ?? 0 });
    });
    req.on('error', reject);
    req.end();
  });
}

const cleanups: (() => Promise<void>)[] = [];
afterEach(async () => {
  await Promise.all(cleanups.splice(0).map((cleanup) => cleanup()));
});

async function setup(
  options: UpstreamOptions = {},
  env: Record<string, string> = {},
): Promise<{ upstream: Upstream; gateway: GatewayRun }> {
  const upstream = await startUpstream(options);
  cleanups.push(() => upstream.close());
  const gateway = await startGateway(upstream.port, env);
  cleanups.push(() => gateway.stop());
  return { upstream, gateway };
}

describe('the image carries what the gateway imports', () => {
  it('copies every local module of gateway.mjs into the image', () => {
    const dockerfile = readFileSync(join(IMAGE_DIR, 'Dockerfile'), 'utf8');
    const copied = (/^COPY\s+(?:--\S+\s+)*(.+?)\s+\S+\/\s*$/m.exec(dockerfile)?.[1] ?? '').split(
      /\s+/,
    );
    const source = readFileSync(GATEWAY, 'utf8');
    const imports = [...source.matchAll(/from '\.\/([\w.-]+\.mjs)'/g)].map((m) => m[1]);
    expect(copied).toContain('gateway.mjs');
    expect(imports.length).toBeGreaterThan(0);
    for (const local of imports) expect(copied, String(local)).toContain(local);
  });
});

describe('editor-gateway against a local fake editor (CI-safe)', () => {
  it('refuses to start with an invalid configuration', async () => {
    const child = spawn(process.execPath, [GATEWAY], {
      stdio: ['ignore', 'pipe', 'pipe'],
      env: {},
    });
    let stderr = '';
    child.stderr.on('data', (chunk: Buffer) => {
      stderr += chunk.toString('utf8');
    });
    const code = await new Promise<number | null>((resolve) => {
      child.once('exit', resolve);
    });
    expect(code).toBe(1);
    expect(stderr).toContain('invalid configuration');
  });

  it('forwards an allowed Host and Origin to the editor, keeping Host and stripping forwarded headers', async () => {
    const { upstream, gateway } = await setup();
    const answer = await get(
      gateway.port,
      {
        host: HOST,
        origin: `http://${HOST}`,
        cookie: 'code-server-session=abc',
        'x-forwarded-host': 'evil.example',
        'x-forwarded-for': '6.6.6.6',
      },
      '/login?x=1',
    );
    expect(answer).toEqual({ status: 200, body: 'editor says hi' });
    const [seen] = upstream.seen;
    expect(seen?.url).toBe('/login?x=1');
    expect(seen?.headers.host).toBe(HOST);
    expect(seen?.headers.cookie).toBe('code-server-session=abc');
    expect(seen?.headers['x-forwarded-host']).toBeUndefined();
    expect(seen?.headers['x-forwarded-for']).toBeUndefined();
  });

  it('answers localhost:<port> too, and a request without Origin', async () => {
    const { gateway } = await setup();
    const answer = await get(gateway.port, { host: `localhost:${String(PORT)}` });
    expect(answer.status).toBe(200);
  });

  it('rejects a foreign Host with 421 and never reaches the editor', async () => {
    const { upstream, gateway } = await setup();
    const answer = await get(gateway.port, { host: 'evil.example' });
    expect(answer.status).toBe(421);
    // Nothing of the request is echoed back.
    expect(answer.body).not.toContain('evil');
    expect(upstream.seen).toEqual([]);
  });

  it('rejects a foreign Origin, null included, with 403 on plain HTTP', async () => {
    const { upstream, gateway } = await setup();
    for (const origin of ['http://evil.example', 'null']) {
      const answer = await get(gateway.port, { host: HOST, origin });
      expect(answer.status, origin).toBe(403);
      expect(answer.body).not.toContain('evil');
    }
    expect(upstream.seen).toEqual([]);
  });

  it('rejects an absolute-form request: it cannot be used as a proxy', async () => {
    const { upstream, gateway } = await setup();
    const answer = await raw(
      gateway.port,
      `GET http://evil.example/steal HTTP/1.1\r\nHost: ${HOST}\r\nConnection: close\r\n\r\n`,
    );
    expect(answer).toContain('400 Bad Request');
    expect(upstream.seen).toEqual([]);
  });

  it('rejects CONNECT', async () => {
    const { upstream, gateway } = await setup();
    const answer = await raw(
      gateway.port,
      'CONNECT evil.example:443 HTTP/1.1\r\nHost: evil.example:443\r\n\r\n',
    );
    expect(answer).toContain('405 Method Not Allowed');
    expect(upstream.seen).toEqual([]);
  });

  it('rejects oversized request headers', async () => {
    const { upstream, gateway } = await setup();
    const answer = await raw(
      gateway.port,
      `GET / HTTP/1.1\r\nHost: ${HOST}\r\nX-Pad: ${'a'.repeat(policy.MAX_HEADER_BYTES * 2)}\r\nConnection: close\r\n\r\n`,
    );
    expect(answer).not.toContain('200 OK');
    expect(answer === '' || answer.includes('431')).toBe(true);
    expect(upstream.seen).toEqual([]);
  });

  it('passes a WebSocket upgrade with the loopback Host and Origin through, both ways', async () => {
    const { upstream, gateway } = await setup();
    const answer = await upgrade(gateway.port, { host: HOST, origin: `http://${HOST}` });
    expect(answer).toEqual({ status: 101, echoed: 'echo:ping' });
    expect(upstream.upgrades[0]?.headers.origin).toBe(`http://${HOST}`);
    expect(upstream.upgrades[0]?.headers['sec-websocket-key']).toBe('dGhlIHNhbXBsZSBub25jZQ==');
  });

  it('rejects a WebSocket upgrade with a foreign Origin (403) or a foreign Host (421)', async () => {
    const { upstream, gateway } = await setup();
    expect(await upgrade(gateway.port, { host: HOST, origin: 'http://evil.example' })).toEqual({
      status: 403,
    });
    expect(
      await upgrade(gateway.port, { host: 'evil.example', origin: 'http://evil.example' }),
    ).toEqual({
      status: 421,
    });
    expect(await upgrade(gateway.port, { host: 'evil.example', origin: `http://${HOST}` })).toEqual(
      {
        status: 421,
      },
    );
    expect(upstream.upgrades).toEqual([]);
  });

  it('does not turn a refused upgrade into a raw tunnel: relays the answer and closes both sides (4)', async () => {
    const answer = 'HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 4\r\n\r\nnope';
    const { upstream, gateway } = await setup({ upgradeAnswer: answer });
    const received = await raw(
      gateway.port,
      [
        'GET /?x=1 HTTP/1.1',
        `Host: ${HOST}`,
        'Connection: Upgrade',
        'Upgrade: websocket',
        'Sec-WebSocket-Version: 13',
        'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==',
        '',
        'smuggled-after-the-head',
      ].join('\r\n'),
    );
    // `raw` resolves on close: the gateway closed even though the editor kept its socket open.
    expect(received).toContain('200 OK');
    expect(received).toContain('nope');
    expect(received).not.toContain('echo:');
    // Nothing the client sent after the head ever reached the editor.
    await new Promise((done) => setTimeout(done, 200));
    expect(upstream.afterUpgrade).toEqual([]);
  });

  it('answers a malformed upstream upgrade answer with 502 and closes (4)', async () => {
    const { gateway } = await setup({ upgradeAnswer: 'this is not http\r\n\r\n' });
    const received = await raw(
      gateway.port,
      `GET / HTTP/1.1\r\nHost: ${HOST}\r\nConnection: Upgrade\r\nUpgrade: websocket\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n`,
    );
    expect(received).toContain('502 Bad Gateway');
    expect(received).not.toContain('this is not http');
  });

  it('lets a slow editor answer: only the connect is short, not the wait (5)', async () => {
    // The old behaviour destroyed any request idle for the connect timeout (here 300 ms).
    const { gateway } = await setup({ delayMs: 900 }, { TPI_GATEWAY_CONNECT_TIMEOUT_MS: '300' });
    const answer = await get(gateway.port, { host: HOST });
    expect(answer).toEqual({ status: 200, body: 'editor says hi' });
  });

  it('gives up on an editor that never answers once the idle timeout passes (5)', async () => {
    const { gateway } = await setup(
      { hang: true },
      { TPI_GATEWAY_CONNECT_TIMEOUT_MS: '300', TPI_GATEWAY_IDLE_TIMEOUT_MS: '1000' },
    );
    const started = Date.now();
    const answer = await get(gateway.port, { host: HOST });
    expect(answer.status).toBe(502);
    expect(Date.now() - started).toBeGreaterThanOrEqual(900);
  });

  it('answers 502 without details when the editor is down', async () => {
    const { upstream, gateway } = await setup();
    await upstream.close();
    const answer = await get(gateway.port, { host: HOST });
    expect(answer.status).toBe(502);
    expect(answer.body).not.toMatch(/ECONN|127\.0\.0\.1/);
  });

  it('logs rejections by reason only, never what the client sent', async () => {
    const { gateway } = await setup();
    await get(gateway.port, { host: 'secret-looking-host.example' });
    await get(gateway.port, { host: 'secret-looking-host.example' });
    for (let i = 0; i < 100 && !gateway.lines.some((l) => l.includes('REJECTED')); i += 1) {
      await new Promise((done) => setTimeout(done, 50));
    }
    const rejection = gateway.lines.find((line) => line.includes('"ev":"REJECTED"'));
    expect(rejection).toContain('"reason":"host-not-allowed"');
    expect(rejection).toContain('"count":2');
    expect(gateway.lines.join('\n')).not.toContain('secret-looking-host');
  });
});
