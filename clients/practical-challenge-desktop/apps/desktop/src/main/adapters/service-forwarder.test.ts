import { spawn, type ChildProcess } from 'node:child_process';
import net from 'node:net';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { afterEach, describe, expect, it } from 'vitest';

/**
 * `images/egress-proxy/forward.mjs` is a standalone Node script inside the image (RUN-006): these
 * tests start the real script against local sockets (no Docker, no internet).
 */
const FORWARDER = join(
  fileURLToPath(new URL('../../../../../images/egress-proxy/', import.meta.url)),
  'forward.mjs',
);

/** TEST-NET-1 (RFC 5737): never routed, so a connect to it stays pending. */
const BLACKHOLE_HOST = '192.0.2.1';

const children: ChildProcess[] = [];
const servers: net.Server[] = [];
const clients: net.Socket[] = [];

afterEach(() => {
  for (const client of clients.splice(0)) client.destroy();
  for (const child of children.splice(0)) child.kill();
  for (const server of servers.splice(0)) server.close();
});

async function freePort(): Promise<number> {
  const probe = net.createServer();
  await new Promise<void>((resolve) => probe.listen(0, '127.0.0.1', resolve));
  const { port } = probe.address() as net.AddressInfo;
  await new Promise<void>((resolve) =>
    probe.close(() => {
      resolve();
    }),
  );
  return port;
}

function connectClient(port: number): net.Socket {
  const client = net.connect({ host: '127.0.0.1', port });
  clients.push(client);
  return client;
}

type LogRecord = Record<string, unknown>;

interface ForwarderRun {
  readonly port: number;
  /** Every log record seen so far, in order. */
  readonly records: readonly LogRecord[];
  /** Resolves with the first record whose `ev` is in `evs`; rejects after `timeoutMs`. */
  waitForAny(evs: readonly string[], timeoutMs: number): Promise<LogRecord>;
}

async function startForwarder(upstreamHost: string, upstreamPort: number): Promise<ForwarderRun> {
  const port = await freePort();
  const child = spawn(process.execPath, [FORWARDER], {
    stdio: ['ignore', 'pipe', 'pipe'],
    env: {
      TPI_FORWARD_LISTEN_PORT: String(port),
      TPI_FORWARD_UPSTREAM_HOST: upstreamHost,
      TPI_FORWARD_UPSTREAM_PORT: String(upstreamPort),
    },
  });
  children.push(child);
  // Drain stderr so a chatty child can never block on a full pipe.
  child.stderr.resume();
  const records: LogRecord[] = [];
  const listeners: (() => void)[] = [];
  let buffered = '';
  child.stdout.on('data', (chunk: Buffer) => {
    buffered += chunk.toString('utf8');
    const lines = buffered.split('\n');
    buffered = lines.pop() ?? '';
    for (const line of lines) {
      try {
        records.push(JSON.parse(line) as LogRecord);
      } catch {
        // Not a JSON log line: ignore it.
      }
    }
    for (const listener of [...listeners]) listener();
  });
  const run: ForwarderRun = {
    port,
    records,
    waitForAny: (evs, timeoutMs) =>
      new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          reject(new Error(`no ${evs.join(' / ')} record within ${String(timeoutMs)} ms`));
        }, timeoutMs);
        const check = (): boolean => {
          const found = records.find((record) => evs.includes(String(record['ev'])));
          if (found === undefined) return false;
          clearTimeout(timer);
          resolve(found);
          return true;
        };
        if (!check()) listeners.push(check);
      }),
  };
  await run.waitForAny(['LISTENING'], 5_000);
  return run;
}

const evs = (run: ForwarderRun): string[] => run.records.map((record) => String(record['ev']));

describe('service forwarder (images/egress-proxy/forward.mjs)', () => {
  it('tears the upstream down promptly when the client closes while it is still connecting', async (ctx) => {
    const forwarder = await startForwarder(BLACKHOLE_HOST, 9);
    const client = connectClient(forwarder.port);
    await forwarder.waitForAny(['CLIENT_ACCEPTED'], 5_000);
    // An unreachable network fails the connect at once (offline, VPN, transparent proxy): then
    // nothing is pending and this test would prove nothing, so it must not pass by accident.
    await new Promise((resolve) => setTimeout(resolve, 300));
    if (evs(forwarder).includes('UPSTREAM_ERROR'))
      ctx.skip('connect failed immediately on this network');

    client.destroy();
    // Far below the 15 s connect timeout the upstream used to linger for.
    const outcome = await forwarder.waitForAny(
      ['CLIENT_CLOSED_BEFORE_CONNECT', 'UPSTREAM_ERROR'],
      3_000,
    );
    if (outcome['ev'] === 'UPSTREAM_ERROR') ctx.skip('connect failed immediately on this network');

    expect(outcome['ev']).toBe('CLIENT_CLOSED_BEFORE_CONNECT');
    expect(evs(forwarder)).not.toContain('CONNECT_TIMEOUT');
  });

  it('still forwards both ways once connected and ends the upstream when the client ends', async () => {
    const upstream = net.createServer((socket) => {
      socket.on('data', (data) => socket.write(data));
      socket.on('end', () => socket.end());
    });
    servers.push(upstream);
    await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
    const forwarder = await startForwarder(
      '127.0.0.1',
      (upstream.address() as net.AddressInfo).port,
    );

    const upstreamEnded = new Promise<void>((resolve) => {
      upstream.once('connection', (socket) =>
        socket.once('end', () => {
          resolve();
        }),
      );
    });
    const client = connectClient(forwarder.port);
    const reply = await new Promise<string>((resolve, reject) => {
      client.once('error', reject);
      client.once('data', (chunk) => {
        resolve(chunk.toString('utf8'));
      });
      client.write('ping');
    });
    expect(reply).toBe('ping');

    client.end();
    await upstreamEnded;
  });
});
