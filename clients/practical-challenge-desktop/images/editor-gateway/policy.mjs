// Pure decisions of the editor gateway (IDE-016). No server and no side effects: `gateway.mjs`
// imports them and the app's unit tests import them directly, so what matters (which Host and
// Origin are accepted, what a request target may look like) is covered by `npm run verify` and not
// only by the Docker integration suite.

/** Largest request head the gateway reads; a bigger one is answered with 431 by Node itself. */
export const MAX_HEADER_BYTES = 16 * 1024;

const HOSTNAME = /^[A-Za-z0-9](?:[A-Za-z0-9.-]{0,251}[A-Za-z0-9])?$/;

const isPort = (value) => Number.isInteger(value) && value >= 1 && value <= 65535;

function readPort(env, name, { allowZero = false } = {}) {
  const raw = env[name];
  if (raw === undefined || !/^\d{1,5}$/.test(raw)) throw new Error(`${name} must be a port number`);
  const port = Number(raw);
  if (!(isPort(port) || (allowZero && port === 0)))
    throw new Error(`${name} must be a port number`);
  return port;
}

/** Optional duration in milliseconds, between 100 ms and 1 h; `fallback` when the variable is unset. */
function readMillis(env, name, fallback) {
  const raw = env[name];
  if (raw === undefined) return fallback;
  const value = /^\d{1,7}$/.test(raw) ? Number(raw) : Number.NaN;
  if (!(value >= 100 && value <= 3_600_000)) {
    throw new Error(`${name} must be a number of milliseconds between 100 and 3600000`);
  }
  return value;
}

/**
 * Reads the gateway configuration from the environment the app sets when it creates the container.
 * None of it is a secret and none of it comes from a request: the upstream is fixed here.
 *   TPI_GATEWAY_PUBLIC_PORT    port the editor is published on, on the host's loopback
 *   TPI_GATEWAY_UPSTREAM_HOST  alias of the IDE container on the session network
 *   TPI_GATEWAY_UPSTREAM_PORT  port code-server listens on
 *   TPI_GATEWAY_LISTEN_PORT    port the gateway listens on inside its container (default 8080)
 *   TPI_GATEWAY_CONNECT_TIMEOUT_MS  how long to wait for a connection to the editor (default 10 s)
 *   TPI_GATEWAY_IDLE_TIMEOUT_MS     how long a request in flight may stay silent (default 5 min)
 */
export function parseConfig(env) {
  const upstreamHost = env.TPI_GATEWAY_UPSTREAM_HOST ?? '';
  if (!HOSTNAME.test(upstreamHost)) throw new Error('TPI_GATEWAY_UPSTREAM_HOST must be a hostname');
  return {
    publicPort: readPort(env, 'TPI_GATEWAY_PUBLIC_PORT'),
    upstreamHost: upstreamHost.toLowerCase(),
    upstreamPort: readPort(env, 'TPI_GATEWAY_UPSTREAM_PORT'),
    listenPort:
      env.TPI_GATEWAY_LISTEN_PORT === undefined
        ? 8080
        : readPort(env, 'TPI_GATEWAY_LISTEN_PORT', { allowZero: true }),
    connectTimeoutMs: readMillis(env, 'TPI_GATEWAY_CONNECT_TIMEOUT_MS', 10_000),
    idleTimeoutMs: readMillis(env, 'TPI_GATEWAY_IDLE_TIMEOUT_MS', 5 * 60_000),
  };
}

/** The only authorities the editor answers to: the loopback names with the published port. */
export function allowedHosts(publicPort) {
  return [`127.0.0.1:${publicPort}`, `localhost:${publicPort}`];
}

/** How many times `name` appears in a flat `rawHeaders` list (case-insensitive). */
export function headerCount(rawHeaders, name) {
  let count = 0;
  for (let i = 0; i < rawHeaders.length; i += 2) {
    if (rawHeaders[i].toLowerCase() === name) count += 1;
  }
  return count;
}

const REJECT = Object.freeze({
  target: { status: 400, reason: 'bad-target' },
  host: { status: 421, reason: 'host-not-allowed' },
  origin: { status: 403, reason: 'origin-not-allowed' },
  method: { status: 405, reason: 'method-not-allowed' },
  upgrade: { status: 400, reason: 'bad-upgrade' },
});

/**
 * Decides whether a request may be forwarded to the editor. Returns `{ ok: true }` or
 * `{ ok: false, status, reason }`; nothing of the request is echoed back, only the fixed reason.
 *
 * - The target must be origin-form (`/path`): absolute-form (`http://...`), authority-form
 *   (`CONNECT host:port`), `*` and protocol-relative (`//host`) targets are refused, so the gateway
 *   can never be turned into a proxy to somewhere else.
 * - `Host` must be present exactly once and be `127.0.0.1:<port>` or `localhost:<port>`: this is
 *   what closes DNS rebinding, because code-server has no Host allowlist of its own.
 * - `Origin`, if present, must be exactly `http://<that same Host>`; `null`, empty, another port,
 *   another scheme or a repeated header are refused. This is checked on plain HTTP too, where
 *   code-server never checks it (it only compares Origin on the WebSocket upgrade).
 * - `upgrade` requests must be a GET asking for `websocket`.
 */
export function checkRequest({ method, url, rawHeaders, headers, upgrade }, config) {
  if (method === 'CONNECT') return { ok: false, ...REJECT.method };
  if (typeof url !== 'string' || !/^\/(?!\/)/.test(url)) return { ok: false, ...REJECT.target };

  if (headerCount(rawHeaders, 'host') !== 1) return { ok: false, ...REJECT.host };
  const host = String(headers.host).toLowerCase();
  if (!allowedHosts(config.publicPort).includes(host)) return { ok: false, ...REJECT.host };

  const origins = headerCount(rawHeaders, 'origin');
  if (origins > 1) return { ok: false, ...REJECT.origin };
  if (origins === 1 && headers.origin !== `http://${host}`) {
    return { ok: false, ...REJECT.origin };
  }

  if (upgrade) {
    if (method !== 'GET' || String(headers.upgrade ?? '').toLowerCase() !== 'websocket') {
      return { ok: false, ...REJECT.upgrade };
    }
  }
  return { ok: true };
}

/** Headers that a client must not be able to use to claim another origin to the editor. */
const SPOOFABLE = new Set(['forwarded', 'x-real-ip']);

/** True for a header the gateway never passes on to the editor. */
export function isStrippedHeader(name) {
  const lower = name.toLowerCase();
  return lower.startsWith('x-forwarded-') || SPOOFABLE.has(lower);
}

/**
 * Aggregates rejections per reason so that a client that hammers the gateway cannot flood its log:
 * the gateway writes one line per reason and window with the total count.
 */
export function createRejectionCounter() {
  const pending = new Map();
  return {
    /** Returns true when this is the first pending rejection (arm the flush). */
    record(reason) {
      const first = pending.size === 0;
      pending.set(reason, (pending.get(reason) ?? 0) + 1);
      return first;
    },
    drain() {
      const batch = [...pending.entries()].map(([reason, count]) => ({ reason, count }));
      pending.clear();
      return batch;
    },
  };
}

/**
 * Status code of the answer an upstream gave to a WebSocket upgrade, from the head it sent, or
 * undefined when it is not an HTTP/1.x status line. Only `101` may turn the connection into a raw
 * tunnel; anything else (including undefined) is relayed or refused and the connection is closed.
 */
export function upgradeStatus(head) {
  const match = /^HTTP\/1\.[01] (\d{3})(?: |\r?\n|$)/.exec(head);
  return match === null ? undefined : Number(match[1]);
}

/**
 * Keeps the process serving when a handler throws or a promise is rejected unhandled: the gateway
 * is the student's only way to the editor, and a crash there looks like "the editor stopped". Only
 * the kind and the error NAME are logged, never the message or stack, because those can carry data
 * of a request. `target` is `process` in production.
 */
export function installCrashGuards(target, log) {
  for (const kind of ['uncaughtException', 'unhandledRejection']) {
    target.on(kind, (error) => {
      log({ ev: 'ERROR', kind, name: error instanceof Error ? error.name : typeof error });
    });
  }
}
