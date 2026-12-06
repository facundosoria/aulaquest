import { createServer } from 'node:http';
import { createHash } from 'node:crypto';
import { spawn } from 'node:child_process';
import { pathToFileURL } from 'node:url';

// Technical fixture, not an Angular substitute. Every control is loopback/container-local.
export async function startFixture({
  port = 4200,
  host = '0.0.0.0',
  delay = 0,
  child = true,
} = {}) {
  const sockets = new Set();
  let descendant;
  let version = 0;
  const server = createServer((request, response) => {
    if (request.url === '/healthz') {
      response.writeHead(404).end('No custom health route');
    } else if (request.url === '/update' && request.method === 'POST') {
      version++;
      const payload = Buffer.from(JSON.stringify({ type: 'update', version }));
      for (const socket of sockets)
        socket.write(Buffer.concat([Buffer.from([0x81, payload.length]), payload]));
      response.end(String(version));
    } else if (request.url === '/crash' && request.method === 'POST') {
      response.end('crashing');
      setTimeout(() => process.exit(23), 20);
    } else {
      response.setHeader('content-type', 'text/html');
      response.end(
        '<!doctype html><title>Preview fixture</title><input value="preserved"><output>0</output><script>const ws = new WebSocket(location.origin.replace("http", "ws")); ws.onmessage = e => document.querySelector("output").textContent = JSON.parse(e.data).version;</script>',
      );
    }
  });
  server.on('upgrade', (request, socket) => {
    const key = request.headers['sec-websocket-key'];
    if (typeof key !== 'string') return socket.destroy();
    const accept = createHash('sha1')
      .update(key + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11')
      .digest('base64');
    socket.write(
      `HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ${accept}\r\n\r\n`,
    );
    sockets.add(socket);
    socket.on('close', () => sockets.delete(socket));
    socket.on('error', () => sockets.delete(socket));
  });
  await new Promise((resolve) => setTimeout(resolve, delay));
  for (;;) {
    try {
      await new Promise((resolve, reject) => {
        server.once('error', reject);
        server.listen(port, host, () => {
          server.removeListener('error', reject);
          resolve();
        });
      });
      break;
    } catch (error) {
      if (error.code !== 'EADDRINUSE' || port >= 65535) throw error;
      port++;
    }
  }
  if (child)
    descendant = spawn(process.execPath, ['-e', 'setInterval(() => {}, 1000)'], {
      stdio: 'ignore',
    });
  return {
    port: server.address().port,
    childPid: descendant?.pid,
    async close() {
      descendant?.kill();
      for (const socket of sockets) socket.destroy();
      server.closeAllConnections();
      await new Promise((resolve) => server.close(resolve));
    },
  };
}
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const fixture = await startFixture({
    port: Number(process.env.PORT ?? 4200),
    delay: Number(process.env.START_DELAY_MS ?? 0),
  });
  console.log(JSON.stringify({ event: 'listening', ...fixture, pid: process.pid }));
  const stop = () => {
    void fixture.close().then(() => process.exit(0));
  };
  process.once('SIGTERM', stop);
  process.once('SIGINT', stop);
}
