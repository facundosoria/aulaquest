import { createServer as createHttpServer, type Server } from 'node:http';
import { createServer as createTcpServer, type AddressInfo } from 'node:net';
import { afterEach, describe, expect, it } from 'vitest';
import { createLoopbackReadinessProbe } from './loopback-readiness-probe';

// Real loopback sockets, no Docker: the probe only ever talks to 127.0.0.1.
const closers: (() => Promise<void>)[] = [];
afterEach(async () => {
  await Promise.all(closers.splice(0).map((close) => close()));
});

const closeOf = (server: Server | ReturnType<typeof createTcpServer>) => (): Promise<void> =>
  new Promise((resolve) => {
    server.close(() => {
      resolve();
    });
    if ('closeAllConnections' in server) server.closeAllConnections();
  });

async function httpServer(status: (path: string) => number): Promise<number> {
  const server = createHttpServer((request, response) => {
    response.statusCode = status(request.url ?? '');
    response.end('ok');
  });
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  closers.push(closeOf(server));
  return (server.address() as AddressInfo).port;
}

async function freePort(): Promise<number> {
  const server = createTcpServer();
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address() as AddressInfo;
  await closeOf(server)();
  return port;
}

describe('createLoopbackReadinessProbe', () => {
  const probe = createLoopbackReadinessProbe();

  it('answers a TCP readiness once something listens on the port', async () => {
    const port = await freePort();
    expect(await probe.check(port, { kind: 'TCP', timeoutSec: 5 })).toBe(false);

    const server = createTcpServer((socket) => socket.end());
    await new Promise<void>((resolve) => server.listen(port, '127.0.0.1', resolve));
    closers.push(closeOf(server));
    expect(await probe.check(port, { kind: 'TCP', timeoutSec: 5 })).toBe(true);
  });

  it('answers an HTTP readiness only for a 2xx on the declared path', async () => {
    const port = await httpServer((path) => (path === '/health' ? 204 : 503));
    expect(await probe.check(port, { kind: 'HTTP', path: '/health', timeoutSec: 5 })).toBe(true);
    expect(await probe.check(port, { kind: 'HTTP', path: '/other', timeoutSec: 5 })).toBe(false);
  });

  it('does not follow a redirect to another host: a 3xx is not ready', async () => {
    const port = await httpServer(() => 302);
    expect(await probe.check(port, { kind: 'HTTP', path: '/health', timeoutSec: 5 })).toBe(false);
  });

  it('never rejects when nothing listens', async () => {
    const port = await freePort();
    await expect(probe.check(port, { kind: 'HTTP', path: '/h', timeoutSec: 5 })).resolves.toBe(
      false,
    );
  });
});

describe('createLoopbackReadinessProbe with an app endpoint', () => {
  it('dials the endpoint of the forwarder instead of the loopback port', async () => {
    const answered = await httpServer(() => 200);
    const unusedLoopbackPort = await freePort();
    const probe = createLoopbackReadinessProbe((hostPort) =>
      hostPort === unusedLoopbackPort ? { host: '127.0.0.1', port: answered } : undefined,
    );
    await expect(
      probe.check(unusedLoopbackPort, { kind: 'HTTP', path: '/health', timeoutSec: 5 }),
    ).resolves.toBe(true);
    // A host port without an endpoint keeps probing the loopback port itself (and nobody answers).
    await expect(probe.check(await freePort(), { kind: 'TCP', timeoutSec: 5 })).resolves.toBe(
      false,
    );
  });
});
