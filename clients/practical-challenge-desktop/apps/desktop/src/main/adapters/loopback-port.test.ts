import net from 'node:net';
import { afterEach, describe, expect, it } from 'vitest';
import { findFreeLoopbackPort } from './loopback-port';
import { probeHttp } from './http-probe';
import http from 'node:http';

const servers: net.Server[] = [];
afterEach(async () => {
  await Promise.all(
    servers.splice(0).map(
      (s) =>
        new Promise<void>((resolve) => {
          s.close(() => {
            resolve();
          });
        }),
    ),
  );
});

function listen(server: net.Server, port = 0): Promise<number> {
  servers.push(server);
  return new Promise((resolve) => {
    server.listen({ host: '127.0.0.1', port }, () => {
      resolve((server.address() as net.AddressInfo).port);
    });
  });
}

describe('findFreeLoopbackPort', () => {
  it('returns the preferred port when it is free', async () => {
    const probe = net.createServer();
    const free = await listen(probe);
    await new Promise<void>((resolve) =>
      probe.close(() => {
        resolve();
      }),
    );
    expect(await findFreeLoopbackPort(free)).toBe(free);
  });

  it('falls back to another free loopback port when the preferred one is taken (IDE-016)', async () => {
    const taken = await listen(net.createServer());
    const port = await findFreeLoopbackPort(taken);
    expect(port).not.toBe(taken);
    expect(port).toBeGreaterThan(0);
  });

  it('ignores the preference when asked for 0', async () => {
    expect(await findFreeLoopbackPort(0)).toBeGreaterThan(0);
  });
});

describe('probeHttp', () => {
  it('is true below 500, false for server errors and refused connections', async () => {
    const server = http.createServer((req, res) => {
      res.statusCode = req.url === '/boom' ? 503 : req.url === '/login' ? 302 : 200;
      res.end();
    });
    const port = await listen(server);
    expect(await probeHttp(`http://127.0.0.1:${String(port)}/healthz`)).toBe(true);
    expect(await probeHttp(`http://127.0.0.1:${String(port)}/login`)).toBe(true);
    expect(await probeHttp(`http://127.0.0.1:${String(port)}/boom`)).toBe(false);
    await new Promise<void>((resolve) =>
      server.close(() => {
        resolve();
      }),
    );
    expect(await probeHttp(`http://127.0.0.1:${String(port)}/healthz`)).toBe(false);
  });

  it('gives up on a server that never answers', async () => {
    const sockets: net.Socket[] = [];
    const hung = net.createServer((socket) => {
      sockets.push(socket);
      socket.on('error', () => undefined);
    });
    const port = await listen(hung);
    expect(await probeHttp(`http://127.0.0.1:${String(port)}/`, 100)).toBe(false);
    sockets.forEach((socket) => socket.destroy());
  });
});
