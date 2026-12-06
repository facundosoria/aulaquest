import { createServer, connect, type Server, type Socket } from 'node:net';
import { afterEach, describe, expect, it } from 'vitest';
import { startLoopbackForwarder, type LoopbackForwarder } from './loopback-forwarder';

const opened: { close: () => Promise<void> }[] = [];

afterEach(async () => {
  await Promise.all(opened.splice(0).map((item) => item.close()));
});

function echoServer(): Promise<{ server: Server; port: number }> {
  return new Promise((resolve) => {
    const server = createServer((socket) => {
      socket.pipe(socket);
    });
    server.listen(0, '127.0.0.1', () => {
      const address = server.address();
      opened.push({
        close: () =>
          new Promise((done) => {
            server.close(() => {
              done();
            });
          }),
      });
      resolve({ server, port: typeof address === 'object' && address !== null ? address.port : 0 });
    });
  });
}

function exchange(port: number, text: string): Promise<string> {
  return new Promise((resolve, reject) => {
    const socket: Socket = connect(port, '127.0.0.1', () => {
      socket.end(text);
    });
    let received = '';
    socket.setEncoding('utf8');
    socket.on('data', (chunk: string) => {
      received += chunk;
    });
    socket.on('close', () => {
      resolve(received);
    });
    socket.on('error', reject);
  });
}

async function forwarder(
  options: Parameters<typeof startLoopbackForwarder>[0],
): Promise<LoopbackForwarder> {
  const started = await startLoopbackForwarder(options);
  opened.push(started);
  return started;
}

describe('startLoopbackForwarder', () => {
  it('relays bytes both ways between a loopback port and the target', async () => {
    const target = await echoServer();
    const relay = await forwarder({
      listenPort: 0,
      targetHost: '127.0.0.1',
      targetPort: target.port,
    });
    expect(relay.port).toBeGreaterThan(0);
    await expect(exchange(relay.port, 'hello through the relay')).resolves.toBe(
      'hello through the relay',
    );
  });

  it('listens on 127.0.0.1 only', async () => {
    const target = await echoServer();
    const relay = await forwarder({
      listenPort: 0,
      targetHost: '127.0.0.1',
      targetPort: target.port,
    });
    expect(relay.address).toBe('127.0.0.1');
  });

  it('closes the client connection when the target refuses, and reports it', async () => {
    const target = await echoServer();
    const deadPort = target.port;
    await opened.pop()?.close();
    const failures: string[] = [];
    const relay = await forwarder({
      listenPort: 0,
      targetHost: '127.0.0.1',
      targetPort: deadPort,
      onError: (message) => failures.push(message),
    });
    await expect(exchange(relay.port, 'x')).resolves.toBe('');
    expect(failures).toEqual([expect.stringMatching(new RegExp(`127\\.0\\.0\\.1:${deadPort}`))]);
  });

  describe('failure reporting window', () => {
    async function deadPort(): Promise<number> {
      const target = await echoServer();
      await opened.pop()?.close();
      return target.port;
    }

    it('reports a repeated failure once per window and says the service may still be starting', async () => {
      const port = await deadPort();
      const failures: string[] = [];
      let now = 1_000;
      const relay = await forwarder({
        listenPort: 0,
        targetHost: '127.0.0.1',
        targetPort: port,
        onError: (message) => failures.push(message),
        now: () => now,
      });
      await exchange(relay.port, 'x');
      await exchange(relay.port, 'x');
      expect(failures).toHaveLength(1);
      expect(failures[0]).toMatch(/may still be starting/);
      now += 5_000;
      await exchange(relay.port, 'x');
      expect(failures).toHaveLength(2);
    });

    it('starts a new window after a successful connection', async () => {
      const dead = await deadPort();
      const failures: string[] = [];
      const now = 1_000;
      const relay = await forwarder({
        listenPort: 0,
        targetHost: '127.0.0.1',
        targetPort: dead,
        onError: (message) => failures.push(message),
        now: () => now,
      });
      await exchange(relay.port, 'x');
      expect(failures).toHaveLength(1);
      // Bring the target up on the dead port: the next connection succeeds and resets the window.
      const revived = await new Promise<Server>((resolve) => {
        const server = createServer((socket) => {
          socket.pipe(socket);
        });
        server.listen(dead, '127.0.0.1', () => {
          resolve(server);
        });
      });
      await expect(exchange(relay.port, 'ok')).resolves.toBe('ok');
      await new Promise<void>((done) => {
        revived.close(() => {
          done();
        });
      });
      await exchange(relay.port, 'x');
      expect(failures).toHaveLength(2);
    });

    it('keeps the windows of different targets independent', async () => {
      const failures: string[] = [];
      const now = 1_000;
      const first = await forwarder({
        listenPort: 0,
        targetHost: '127.0.0.1',
        targetPort: await deadPort(),
        onError: (message) => failures.push(message),
        now: () => now,
      });
      const second = await forwarder({
        listenPort: 0,
        targetHost: '127.0.0.1',
        targetPort: await deadPort(),
        onError: (message) => failures.push(message),
        now: () => now,
      });
      await exchange(first.port, 'x');
      await exchange(second.port, 'x');
      expect(failures).toHaveLength(2);
    });
  });

  it('gives up on a target that does not answer within the connect timeout, and reports it once', async () => {
    const failures: string[] = [];
    // TEST-NET-1 (RFC 5737): never routed, so the connection either hangs or fails at once.
    const relay = await forwarder({
      listenPort: 0,
      targetHost: '192.0.2.1',
      targetPort: 9,
      connectTimeoutMs: 200,
      onError: (message) => failures.push(message),
    });
    const started = Date.now();
    await expect(exchange(relay.port, 'x')).resolves.toBe('');
    expect(Date.now() - started).toBeLessThan(3_000);
    expect(failures).toHaveLength(1);
    expect(failures[0]).toMatch(/192\.0\.2\.1:9/);
  });

  it('rejects when the loopback port is already taken', async () => {
    const target = await echoServer();
    await expect(
      startLoopbackForwarder({ listenPort: target.port, targetHost: '127.0.0.1', targetPort: 1 }),
    ).rejects.toThrow(/in use|EADDRINUSE/);
  });

  it('stops accepting after close and closes open connections', async () => {
    const target = await echoServer();
    const relay = await startLoopbackForwarder({
      listenPort: 0,
      targetHost: '127.0.0.1',
      targetPort: target.port,
    });
    const port = relay.port;
    const client = connect(port, '127.0.0.1');
    await new Promise((resolve) => client.once('connect', resolve));
    const clientClosed = new Promise((resolve) => client.once('close', resolve));
    await relay.close();
    await clientClosed;
    await expect(exchange(port, 'late')).rejects.toThrow(/ECONNREFUSED/);
  });
});
