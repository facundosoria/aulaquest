// TCP forwarder of ONE declared host port of a session (RUN-006).
//
// Service containers of a session sit on the `--internal` network: they reach each other and the
// IDE by alias and have NO route out, but Docker does not publish ports of containers that are only
// on internal networks — and on Docker Desktop a publishing network cannot be kept egress-free
// (its NAT happens above the bridge). This app-owned container bridges the two: it joins the
// session internal network AND a regular network of the session, listens on one port and forwards
// every connection to the ONE fixed `<ip>:<port>` the app configured. It never chooses a
// destination, it publishes only the port the app gave it, and a publish conflict is decided by the
// app (never by picking another port here). Built-ins only: no dependencies to pin or audit.
//
// The upstream is a LITERAL IPv4, never a name: the app resolves the service address on the session
// internal network and passes it here, so an unresolvable alias can never fall back to a DNS search
// domain answered by the Docker host or the LAN (fail closed).
//
// Environment (set by the app, see docker-service-supervisor.ts):
//   TPI_FORWARD_LISTEN_PORT    port to listen on inside this container
//   TPI_FORWARD_UPSTREAM_HOST  literal IPv4 of the declared service on the session network
//   TPI_FORWARD_UPSTREAM_PORT  container port of the declared service
import net from 'node:net';

const CONNECT_TIMEOUT_MS = 15_000;

const log = (record) => {
  process.stdout.write(`${JSON.stringify({ t: new Date().toISOString(), ...record })}\n`);
};

function readPort(name) {
  const value = Number(process.env[name]);
  if (!Number.isInteger(value) || value < 1 || value > 65535) {
    process.stderr.write(`service-forwarder: ${name} must be a port (1-65535)\n`);
    process.exit(1);
  }
  return value;
}

/** A literal dotted quad, never a hostname: the app already resolved the service address. */
function readIpv4(name) {
  const value = process.env[name] ?? '';
  const parts = value.split('.');
  const valid =
    parts.length === 4 &&
    parts.every(
      (part) => /^\d{1,3}$/.test(part) && Number(part) <= 255 && part === String(Number(part)),
    );
  if (!valid) {
    process.stderr.write(`service-forwarder: ${name} must be a literal IPv4 address\n`);
    process.exit(1);
  }
  return value;
}

const listenPort = readPort('TPI_FORWARD_LISTEN_PORT');
const upstreamPort = readPort('TPI_FORWARD_UPSTREAM_PORT');
const upstreamHost = readIpv4('TPI_FORWARD_UPSTREAM_HOST');

// Same shape as the sibling node images: one JSON line per event, never one per byte.
const server = net.createServer((client) => {
  log({ ev: 'CLIENT_ACCEPTED' });
  const upstream = net.connect({ host: upstreamHost, port: upstreamPort });
  let connected = false;
  // Set when the upstream itself failed or timed out, so a later client close is not blamed.
  let upstreamFailed = false;
  upstream.setTimeout(CONNECT_TIMEOUT_MS, () => {
    upstreamFailed = true;
    log({ ev: 'CONNECT_TIMEOUT', host: upstreamHost, port: upstreamPort });
    upstream.destroy();
    client.destroy();
  });
  // A client that leaves while the upstream is still connecting must not keep that attempt alive
  // until CONNECT_TIMEOUT_MS: after `connect` the normal half-close handling below applies.
  client.on('close', () => {
    if (!connected && !upstreamFailed) {
      log({ ev: 'CLIENT_CLOSED_BEFORE_CONNECT', host: upstreamHost, port: upstreamPort });
      upstream.destroy();
    }
  });
  upstream.on('connect', () => {
    connected = true;
    upstream.setTimeout(0);
    client.pipe(upstream);
    upstream.pipe(client);
  });
  upstream.on('error', (error) => {
    if (!connected) {
      upstreamFailed = true;
      log({ ev: 'UPSTREAM_ERROR', code: error.code, host: upstreamHost, port: upstreamPort });
    }
  });
  for (const socket of [client, upstream]) {
    socket.on('error', () => {
      client.destroy();
      upstream.destroy();
    });
  }
  // Half-close: when the peer stops writing, the other side sees EOF instead of hanging.
  client.on('end', () => {
    upstream.end();
  });
  upstream.on('end', () => {
    client.end();
  });
});

server.on('error', (error) => {
  process.stderr.write(`service-forwarder: listen failed: ${error.message}\n`);
  process.exit(1);
});

server.listen(listenPort, '0.0.0.0', () => {
  log({ ev: 'LISTENING', port: listenPort, upstream: `${upstreamHost}:${upstreamPort}` });
});
