// Allowlist forward proxy of a session (RUN-015, CON-400, CON-110).
//
// Toolchain containers sit on an `--internal` Docker network: they have no route to the internet
// and no external DNS. This proxy is the only way out. It speaks plain HTTP proxying and HTTPS
// CONNECT, lets through exact allowlisted hostnames on the ports listed FOR THAT HOST, resolves DNS itself
// and writes one JSON line per DENIED connection to stdout (the app turns them into EGRESS_BLOCKED
// events). Built-ins only: no dependencies to pin or audit.
//
// Usage: node proxy.mjs <policy.json>
// Policy: { "version": 2, "destinations": [{ "host": "repo.maven.apache.org", "ports": [80, 443] }], "listenPort": 3128 }
// Optional limits: "maxConnectionsPerSource" (default 64) and "idleTimeoutMs" (default 5 min).
// A destination may carry "allowPrivate": true, honoured for host.docker.internal only (the
// development backend on the host); every other name that resolves to a private range is refused.
import { readFileSync } from 'node:fs';
import { lookup, reverse } from 'node:dns/promises';
import http from 'node:http';
import net from 'node:net';
import {
  MAX_CONNECTIONS,
  createDenialAggregator,
  createSourceLimiter,
  decideDestination,
  forbiddenAddress,
  normalizeHost,
  parseAuthority,
  parsePolicy,
} from './policy.mjs';

const REQUEST_TIMEOUT_MS = 30_000;
const CONNECT_TIMEOUT_MS = 15_000;
/**
 * Denials of the same destination and reason are accumulated for this long and then logged as one
 * line carrying the total `count` (CON-110): a retry loop reports the true number of blocked
 * attempts without flooding the log with one line per attempt.
 */
const DENIAL_WINDOW_MS = 1_000;

const log = (record) => {
  process.stdout.write(`${JSON.stringify({ t: new Date().toISOString(), ...record })}\n`);
};

function loadPolicy(path) {
  return parsePolicy(JSON.parse(readFileSync(path, 'utf8')));
}

let policy;
try {
  policy = loadPolicy(process.argv[2] ?? '/etc/egress/policy.json');
} catch (error) {
  process.stderr.write(`egress-proxy: invalid policy: ${error.message}\n`);
  process.exit(1);
}

// Longer than DENIAL_WINDOW_MS: the name is looked up when the denial happens and must still be
// there when the window is flushed.
const PEER_CACHE_MS = 5_000;
const PEER_TIMEOUT_MS = 300;
const peers = new Map();
const denials = createDenialAggregator();
/** @type {ReturnType<typeof setTimeout> | undefined} */
let denialTimer;

/** Writes one line per destination and reason, with the total count of the window. */
function flushDenials() {
  denialTimer = undefined;
  for (const record of denials.drain()) {
    const { host, port, protocol, source, reason, count } = record;
    // Fire and forget: the client already got its 403; only the attribution waits.
    void peerOf(source).then((peer) => {
      log({ ev: 'EGRESS_BLOCKED', host, port, protocol, src: source, peer, reason, count });
    });
  }
}

/**
 * Name of the container behind `address`, from Docker's embedded DNS (it answers PTR queries for
 * the containers of the network). Looked up while the container is surely alive, because it is
 * making the connection right now. Undefined when it cannot be told.
 */
function peerOf(address) {
  const cached = peers.get(address);
  if (cached !== undefined && Date.now() - cached.at < PEER_CACHE_MS) return cached.peer;
  const peer = Promise.race([
    reverse(address).then((names) => names[0]?.split('.')[0]),
    new Promise((resolve) => setTimeout(resolve, PEER_TIMEOUT_MS)),
  ]).catch(() => undefined);
  peers.set(address, { at: Date.now(), peer });
  if (peers.size > 256) peers.delete(peers.keys().next().value);
  return peer;
}

function blocked(host, port, protocol, source, reason) {
  // Resolve the container behind the connection NOW, while it surely is alive: the line is written
  // up to DENIAL_WINDOW_MS later, and a short run (a failing `curl`) may be gone by then.
  void peerOf(source);
  // Accumulated per destination+reason and flushed with the total count: the client gets its 403
  // without waiting, and CON-110 receives how many attempts were blocked, not a sample.
  const first = denials.record(`${host}:${String(port)}:${reason}`, {
    host,
    port,
    protocol,
    source,
    reason,
  });
  if (first) denialTimer ??= setTimeout(flushDenials, DENIAL_WINDOW_MS);
}

/** Resolves the upstream address of an allowed destination, or undefined (and logs) when refused. */
async function resolveUpstream(host, port, protocol, source) {
  const decision = decideDestination(policy, host, port);
  if (!decision.allowed) {
    blocked(host, port, protocol, source, decision.reason);
    return undefined;
  }
  const literal = net.isIP(host) === 4 ? host : undefined;
  try {
    // IPv4 only: the session networks carry no IPv6.
    const address = literal ?? (await lookup(host, { family: 4 })).address;
    // Re-checked after the lookup too: an allowlisted name must not resolve into a private range.
    if (forbiddenAddress(address, decision.allowPrivate)) {
      blocked(host, port, protocol, source, 'address-not-allowed');
      return undefined;
    }
    return address;
  } catch {
    return null; // allowed but unresolvable: a 502, not a policy denial
  }
}

const sourceOf = (socket) => (socket.remoteAddress ?? '').replace(/^::ffff:/, '');

const server = http.createServer({ requestTimeout: REQUEST_TIMEOUT_MS, headersTimeout: 30_000 });
server.maxConnections = MAX_CONNECTIONS;

// One source must not be able to hold every slot: past its cap a connection is dropped at once.
// (The proxy has no authentication; the source address is what tells its clients apart.)
const sources = createSourceLimiter(policy.maxConnectionsPerSource);
const limitNoticeAt = new Map();
server.on('connection', (socket) => {
  const source = sourceOf(socket);
  const release = sources.acquire(source);
  if (release === undefined) {
    // One notice per source and 10 s: a flood must not become a flood of log lines.
    if (Date.now() - (limitNoticeAt.get(source) ?? 0) > 10_000) {
      limitNoticeAt.set(source, Date.now());
      if (limitNoticeAt.size > 256) limitNoticeAt.delete(limitNoticeAt.keys().next().value);
      log({ ev: 'CONNECTION_LIMIT', src: source, max: policy.maxConnectionsPerSource });
    }
    socket.destroy();
    return;
  }
  socket.once('close', release);
});

// HTTPS (and any other TCP) through CONNECT.
server.on('connect', async (request, clientSocket, head) => {
  const source = sourceOf(clientSocket);
  clientSocket.on('error', () => clientSocket.destroy());
  const target = parseAuthority(request.url);
  if (target === undefined) {
    clientSocket.end('HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n');
    return;
  }
  const address = await resolveUpstream(target.host, target.port, 'tcp', source);
  if (address === undefined) {
    clientSocket.end(
      'HTTP/1.1 403 Forbidden\r\nX-Egress-Policy: blocked\r\nConnection: close\r\n\r\n',
    );
    return;
  }
  if (address === null) {
    clientSocket.end('HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n');
    return;
  }
  const upstream = net.connect({ host: address, port: target.port, timeout: CONNECT_TIMEOUT_MS });
  upstream.on('error', () => {
    if (!clientSocket.writableEnded) {
      clientSocket.end('HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n');
    }
    upstream.destroy();
  });
  upstream.once('connect', () => {
    upstream.setTimeout(policy.idleTimeoutMs, () => upstream.destroy());
    clientSocket.setTimeout(policy.idleTimeoutMs, () => clientSocket.destroy());
    clientSocket.write('HTTP/1.1 200 Connection Established\r\n\r\n');
    if (head.length > 0) upstream.write(head);
    upstream.pipe(clientSocket);
    clientSocket.pipe(upstream);
  });
  clientSocket.on('close', () => upstream.destroy());
  upstream.on('close', () => clientSocket.destroy());
});

const HOP_BY_HOP = new Set([
  'connection',
  'proxy-connection',
  'proxy-authorization',
  'keep-alive',
  'te',
  'trailer',
  'transfer-encoding',
  'upgrade',
]);

// Plain HTTP proxying (absolute-form request target).
server.on('request', async (request, response) => {
  const source = sourceOf(request.socket);
  let url;
  try {
    url = new URL(request.url ?? '');
  } catch {
    response.writeHead(400, { 'content-type': 'text/plain' });
    response.end('This is a forward proxy: send an absolute-form request or CONNECT.\n');
    return;
  }
  const port = url.port === '' ? 80 : Number(url.port);
  if (url.protocol !== 'http:') {
    response.writeHead(400).end();
    return;
  }
  const host = normalizeHost(url.hostname);
  const address = await resolveUpstream(host, port, 'http', source);
  if (address === undefined) {
    response.writeHead(403, { 'content-type': 'text/plain', 'x-egress-policy': 'blocked' });
    response.end(`Egress to ${host}:${String(port)} is not allowed by the session policy.\n`);
    return;
  }
  if (address === null) {
    response.writeHead(502).end();
    return;
  }
  const headers = Object.fromEntries(
    Object.entries(request.headers).filter(([name]) => !HOP_BY_HOP.has(name)),
  );
  const upstream = http.request(
    {
      host: address,
      port,
      method: request.method,
      path: `${url.pathname}${url.search}`,
      headers: { ...headers, host: url.host },
      timeout: CONNECT_TIMEOUT_MS,
    },
    (upstreamResponse) => {
      response.writeHead(upstreamResponse.statusCode ?? 502, upstreamResponse.headers);
      upstreamResponse.pipe(response);
    },
  );
  upstream.on('timeout', () => upstream.destroy());
  upstream.on('error', () => {
    if (!response.headersSent) response.writeHead(502);
    response.end();
  });
  request.pipe(upstream);
});

server.on('clientError', (_error, socket) => {
  socket.destroy();
});

server.listen(policy.listenPort, '0.0.0.0', () => {
  // The bound port, not the requested one: `listenPort: 0` asks the OS for a free port.
  const address = server.address();
  const port = typeof address === 'object' && address !== null ? address.port : policy.listenPort;
  log({
    ev: 'LISTENING',
    port,
    destinations: [...policy.destinations].map(([host, { ports, allowPrivate }]) => ({
      host,
      ports: [...ports],
      ...(allowPrivate ? { allowPrivate } : {}),
    })),
  });
});

for (const signal of ['SIGTERM', 'SIGINT']) {
  process.on(signal, () => {
    server.close();
    // Pending denials from the last window still have to reach the app.
    clearTimeout(denialTimer);
    flushDenials();
    // A short grace period lets those last lines reach stdout (the peer lookup may take up to
    // PEER_TIMEOUT_MS before a line is written).
    setTimeout(() => {
      process.exit(0);
    }, 500);
  });
}
