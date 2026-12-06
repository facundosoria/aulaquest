// Editor gateway of a session (IDE-016, IDE-009).
//
// The IDE container sits on an `--internal` Docker network, and Docker does not publish host ports
// for containers that are only on internal networks. This container is the one that is published:
// it is attached to the internal network AND to a regular one, listens on a single port that the app
// maps to `127.0.0.1:<port>` and forwards to ONE fixed upstream, the editor of the session. It is a
// reverse proxy, not a forward proxy: no absolute-form requests, no CONNECT, no way for a request to
// choose where it goes.
//
// It also enforces what code-server does not (the gap that images/ide/scripts/verify-ide.mjs
// recorded): `Host` must be exactly `127.0.0.1:<port>` or `localhost:<port>` and, when `Origin` is
// present, it must be the same loopback origin, on plain HTTP and on WebSocket upgrades alike.
// Built-ins only: no dependencies to pin or audit.
//
// Environment (set by the app, see policy.mjs): TPI_GATEWAY_PUBLIC_PORT, TPI_GATEWAY_UPSTREAM_HOST,
// TPI_GATEWAY_UPSTREAM_PORT, TPI_GATEWAY_LISTEN_PORT. No secret is passed here: the editor still
// authenticates every request with its own per-session secret.
import http from 'node:http';
import net from 'node:net';
import {
  MAX_HEADER_BYTES,
  checkRequest,
  createRejectionCounter,
  installCrashGuards,
  isStrippedHeader,
  parseConfig,
  upgradeStatus,
} from './policy.mjs';

const MAX_CONNECTIONS = 512;
const REJECTION_WINDOW_MS = 1_000;

const log = (record) => {
  process.stdout.write(`${JSON.stringify({ t: new Date().toISOString(), ...record })}\n`);
};

// Before anything else: whatever goes wrong later is logged and the gateway keeps serving.
installCrashGuards(process, log);

let config;
try {
  config = parseConfig(process.env);
} catch (error) {
  process.stderr.write(`editor-gateway: invalid configuration: ${error.message}\n`);
  process.exit(1);
}

const CONNECT_TIMEOUT_MS = config.connectTimeoutMs;
const IDLE_TIMEOUT_MS = config.idleTimeoutMs;

const rejections = createRejectionCounter();
let rejectionTimer;
function flushRejections() {
  rejectionTimer = undefined;
  for (const { reason, count } of rejections.drain()) log({ ev: 'REJECTED', reason, count });
}
function reject(reason) {
  if (rejections.record(reason))
    rejectionTimer ??= setTimeout(flushRejections, REJECTION_WINDOW_MS);
}

const STATUS_TEXT = {
  400: 'Bad Request',
  403: 'Forbidden',
  405: 'Method Not Allowed',
  421: 'Misdirected Request',
};

/** Writes a fixed answer on a raw socket (upgrade and CONNECT have no `ServerResponse`). */
function refuseSocket(socket, status) {
  socket.end(
    `HTTP/1.1 ${status} ${STATUS_TEXT[status] ?? 'Error'}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n`,
  );
}

const server = http.createServer({
  maxHeaderSize: MAX_HEADER_BYTES,
  requestTimeout: 0,
  headersTimeout: 30_000,
});
server.maxConnections = MAX_CONNECTIONS;

server.on('request', (request, response) => {
  const decision = checkRequest(
    {
      method: request.method,
      url: request.url,
      rawHeaders: request.rawHeaders,
      headers: request.headers,
      upgrade: false,
    },
    config,
  );
  if (!decision.ok) {
    reject(decision.reason);
    response.writeHead(decision.status, { 'content-type': 'text/plain', connection: 'close' });
    // A fixed body: nothing of the request is echoed back.
    response.end('Request refused by the editor gateway.\n');
    return;
  }
  const headers = Object.fromEntries(
    Object.entries(request.headers).filter(([name]) => !isStrippedHeader(name)),
  );
  const upstream = http.request(
    {
      host: config.upstreamHost,
      port: config.upstreamPort,
      method: request.method,
      path: request.url,
      // The original Host is kept: code-server builds its redirects from it.
      headers,
      // Idle timeout of an ESTABLISHED request: a slow answer (a big extension, a heavy search) is
      // normal. Only the connect has the short limit, set below.
      timeout: IDLE_TIMEOUT_MS,
    },
    (upstreamResponse) => {
      response.writeHead(upstreamResponse.statusCode ?? 502, upstreamResponse.headers);
      upstreamResponse.pipe(response);
    },
  );
  upstream.once('socket', (socket) => {
    if (!socket.connecting) return;
    const timer = setTimeout(() => {
      upstream.destroy(new Error('connect timeout'));
    }, CONNECT_TIMEOUT_MS);
    socket.once('connect', () => {
      clearTimeout(timer);
    });
    socket.once('close', () => {
      clearTimeout(timer);
    });
  });
  upstream.on('timeout', () => {
    upstream.destroy();
  });
  upstream.on('error', () => {
    if (!response.headersSent) response.writeHead(502, { 'content-type': 'text/plain' });
    response.end('The editor is not answering.\n');
  });
  response.on('close', () => {
    upstream.destroy();
  });
  request.pipe(upstream);
});

// WebSocket (the workbench is almost entirely one).
server.on('upgrade', (request, socket, head) => {
  socket.on('error', () => {
    socket.destroy();
  });
  const decision = checkRequest(
    {
      method: request.method,
      url: request.url,
      rawHeaders: request.rawHeaders,
      headers: request.headers,
      upgrade: true,
    },
    config,
  );
  if (!decision.ok) {
    reject(decision.reason);
    refuseSocket(socket, decision.status);
    return;
  }
  const upstream = net.connect({
    host: config.upstreamHost,
    port: config.upstreamPort,
    timeout: CONNECT_TIMEOUT_MS,
  });
  const fail = () => {
    if (!socket.writableEnded) socket.end('HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n');
    upstream.destroy();
  };
  upstream.on('error', fail);
  upstream.once('timeout', fail);
  upstream.once('connect', () => {
    // Until the editor has accepted the upgrade this is NOT a tunnel: its first bytes are read here
    // and only a `101` turns the connection into one. The client's own bytes stay unread until then.
    upstream.setTimeout(CONNECT_TIMEOUT_MS);
    // Rebuilt from the parsed head: the upstream only ever sees what passed the checks above.
    const lines = [`GET ${request.url} HTTP/1.1`];
    for (let i = 0; i < request.rawHeaders.length; i += 2) {
      const name = request.rawHeaders[i];
      const lower = name.toLowerCase();
      if (isStrippedHeader(lower) || lower === 'content-length' || lower === 'transfer-encoding') {
        continue;
      }
      lines.push(`${name}: ${request.rawHeaders[i + 1]}`);
    }
    upstream.write(`${lines.join('\r\n')}\r\n\r\n`);

    let answer = Buffer.alloc(0);
    const onAnswer = (chunk) => {
      answer = Buffer.concat([answer, chunk]);
      const headEnd = answer.indexOf('\r\n\r\n');
      if (headEnd === -1 && answer.length < MAX_HEADER_BYTES) return; // keep reading the head
      upstream.off('data', onAnswer);
      upstream.off('timeout', fail);
      const status = upgradeStatus(answer.subarray(0, 64).toString('latin1'));
      if (status === undefined) {
        // Not even an HTTP status line: never relayed, never a tunnel.
        reject('bad-upstream-answer');
        fail();
        return;
      }
      if (status !== 101) {
        // The editor did not accept the upgrade (a login redirect, an error): relay what it said so
        // the client sees it, then close both sides. A refused upgrade never becomes a tunnel.
        socket.end(answer);
        upstream.destroy();
        return;
      }
      upstream.setTimeout(0);
      socket.write(answer);
      upstream.pipe(socket);
      socket.pipe(upstream);
      // What the client sent together with its request head, before the editor accepted.
      if (head.length > 0) upstream.write(head);
    };
    upstream.on('data', onAnswer);
  });
  socket.on('close', () => {
    upstream.destroy();
  });
  upstream.on('close', () => {
    socket.destroy();
  });
});

// CONNECT is never served: this is not a forward proxy.
server.on('connect', (_request, socket) => {
  socket.on('error', () => {
    socket.destroy();
  });
  reject('method-not-allowed');
  refuseSocket(socket, 405);
});

server.on('clientError', (error, socket) => {
  if (socket.writable && error.code === 'HPE_HEADER_OVERFLOW') {
    reject('headers-too-large');
    socket.end('HTTP/1.1 431 Request Header Fields Too Large\r\nConnection: close\r\n\r\n');
    return;
  }
  // The parser refuses absolute-form targets that are not http(s) (`data:`, `blob:`, `about:`)
  // before a request exists: answer the same 400 the target policy gives, instead of hanging up.
  if (socket.writable && error.code === 'HPE_INVALID_URL') {
    reject('bad-target');
    socket.end('HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n');
    return;
  }
  socket.destroy();
});

server.listen(config.listenPort, '0.0.0.0', () => {
  // The bound port, not the requested one: `TPI_GATEWAY_LISTEN_PORT=0` asks the OS for a free port.
  const address = server.address();
  const port = typeof address === 'object' && address !== null ? address.port : config.listenPort;
  log({
    ev: 'LISTENING',
    port,
    upstream: `${config.upstreamHost}:${String(config.upstreamPort)}`,
    publicPort: config.publicPort,
  });
});

for (const signal of ['SIGTERM', 'SIGINT']) {
  process.on(signal, () => {
    server.close();
    clearTimeout(rejectionTimer);
    flushRejections();
    setTimeout(() => {
      process.exit(0);
    }, 200);
  });
}
