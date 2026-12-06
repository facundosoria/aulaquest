// Pure policy helpers of the egress proxy (RUN-015, CON-400). No side effects and no server:
// `proxy.mjs` imports them and the app's unit tests import them directly, so the decisions that
// matter (what is a valid authority, what is a forbidden address, what the policy file may say)
// are covered by `npm run verify` instead of only by the Docker integration suite.
import net from 'node:net';

/** Upper bound on the allowlist size: a hostile policy file must not balloon memory. */
export const MAX_POLICY_DESTINATIONS = 256;
/** Upper bound on the ports one destination may list. */
export const MAX_PORTS_PER_DESTINATION = 16;
/** Version of the policy file this proxy reads (`proxyPolicyFile` in `@tpi/core` writes it). */
export const POLICY_VERSION = 2;
/**
 * The ONLY name a destination may be allowed to resolve into a private address, so the app can
 * reach the backend that runs on the developer's machine while it is unpackaged (see
 * `deriveIdeEgressPolicy` in `@tpi/core`). Everything else that resolves to a private range stays
 * refused, whatever the policy file says.
 */
export const PRIVATE_EXCEPTION_HOST = 'host.docker.internal';
/** Total simultaneous connections the proxy accepts (`proxy.mjs`). */
export const MAX_CONNECTIONS = 256;
/**
 * Simultaneous connections ONE source address may hold: a single client (a runaway tool, a hostile
 * student process) must not be able to take every slot and starve the others. The policy file may
 * lower it for a channel; it cannot be raised past the total.
 */
export const DEFAULT_MAX_CONNECTIONS_PER_SOURCE = 64;
/** How long a tunnel may stay silent before it is closed; the policy file may shorten it. */
export const DEFAULT_IDLE_TIMEOUT_MS = 5 * 60_000;
const MIN_IDLE_TIMEOUT_MS = 1_000;
const MAX_IDLE_TIMEOUT_MS = 10 * 60_000;

export function normalizeHost(host) {
  return host.toLowerCase().replace(/\.$/, '');
}

/** `host:port` or `[v6]:port` as sent in CONNECT; undefined when malformed. */
export function parseAuthority(authority) {
  const match = /^(?:\[([^\]]+)\]|([^:\[\]]+)):(\d{1,5})$/.exec(authority ?? '');
  if (match === null) return undefined;
  const port = Number(match[3]);
  if (port < 1 || port > 65535) return undefined;
  return { host: normalizeHost(match[1] ?? match[2]), port };
}

/**
 * Loopback, private (RFC1918), CGNAT (100.64/10), link-local, unspecified, multicast and reserved
 * addresses are never a valid upstream: an allowlisted name that resolves to one of them would let
 * the session reach the host, the LAN or another service (SSRF). Checked on the literal AND on the
 * address the DNS lookup returned, so a name cannot be rebound after the fact.
 *
 * `allowPrivate` is the explicit development exception (`PRIVATE_EXCEPTION_HOST` only): it lifts
 * the loopback/private/CGNAT/link-local refusal, never the unspecified, multicast and reserved one.
 * "Reserved" includes the special-purpose and documentation ranges (192.0.0.0/24, 192.0.2.0/24,
 * 198.18.0.0/15, 198.51.100.0/24, 203.0.113.0/24): nothing legitimate lives there, and some setups
 * route them to internal services.
 */
export function forbiddenAddress(address, allowPrivate = false) {
  const [a = 0, b = 0, c = 0] = address.split('.').map(Number);
  if (a === 0 || a >= 224) return true;
  if (
    (a === 192 && b === 0 && (c === 0 || c === 2)) ||
    (a === 198 && (b === 18 || b === 19)) ||
    (a === 198 && b === 51 && c === 100) ||
    (a === 203 && b === 0 && c === 113)
  ) {
    return true;
  }
  if (allowPrivate) return false;
  return (
    a === 10 ||
    a === 127 ||
    (a === 100 && b >= 64 && b <= 127) ||
    (a === 169 && b === 254) ||
    (a === 172 && b >= 16 && b <= 31) ||
    (a === 192 && b === 168)
  );
}

const isValidPort = (port) => Number.isInteger(port) && port >= 1 && port <= 65535;

function limitFrom(value, fallback, min, max, name) {
  if (value === undefined) return fallback;
  if (!Number.isInteger(value) || value < min || value > max) {
    throw new Error(`limit ${name} must be an integer between ${min} and ${max}`);
  }
  return value;
}

/**
 * Counts the connections each source address holds. `acquire` returns the function that releases
 * the slot (idempotent), or undefined when the source is already at its cap. A source that holds
 * nothing is forgotten, so the table never outgrows the live connections.
 */
export function createSourceLimiter(max) {
  const held = new Map();
  return {
    acquire(source) {
      const count = held.get(source) ?? 0;
      if (count >= max) return undefined;
      held.set(source, count + 1);
      let released = false;
      return () => {
        if (released) return;
        released = true;
        const left = (held.get(source) ?? 1) - 1;
        if (left <= 0) held.delete(source);
        else held.set(source, left);
      };
    },
    held: (source) => held.get(source) ?? 0,
  };
}

/**
 * Validates a parsed policy object; throws with the reason when it is invalid. Returns the
 * destinations by exact hostname, each with its own ports (a host is NOT allowed on every port).
 */
export function parsePolicy(raw) {
  if (raw?.version !== POLICY_VERSION) {
    throw new Error(`unsupported policy version ${String(raw?.version)}`);
  }
  const destinations = Array.isArray(raw.destinations) ? raw.destinations : [];
  const listenPort = Number.isInteger(raw.listenPort) ? raw.listenPort : 3128;
  if (destinations.length > MAX_POLICY_DESTINATIONS) {
    throw new Error(`too many allowed destinations (max ${MAX_POLICY_DESTINATIONS})`);
  }
  const byHost = new Map();
  for (const destination of destinations) {
    const host = destination?.host;
    if (
      typeof host !== 'string' ||
      host === '' ||
      host.includes('*') ||
      net.isIP(host) !== 0 ||
      !/^[A-Za-z0-9.-]+$/.test(host)
    ) {
      throw new Error('hosts must be exact hostnames (no wildcards, no IP literals)');
    }
    const ports = destination.ports;
    if (
      !Array.isArray(ports) ||
      ports.length > MAX_PORTS_PER_DESTINATION ||
      !ports.every(isValidPort)
    ) {
      throw new Error(`ports of ${host} must be a short list of integers between 1 and 65535`);
    }
    const allowPrivate = destination.allowPrivate === true;
    if (allowPrivate && normalizeHost(host) !== PRIVATE_EXCEPTION_HOST) {
      throw new Error(
        `only ${PRIVATE_EXCEPTION_HOST} may be allowed to resolve to a private address`,
      );
    }
    const key = normalizeHost(host);
    const existing = byHost.get(key);
    if (existing === undefined) {
      byHost.set(key, { ports: new Set(ports), allowPrivate });
    } else {
      for (const port of ports) existing.ports.add(port);
      existing.allowPrivate ||= allowPrivate;
    }
  }
  return {
    destinations: byHost,
    listenPort,
    maxConnectionsPerSource: limitFrom(
      raw.maxConnectionsPerSource,
      DEFAULT_MAX_CONNECTIONS_PER_SOURCE,
      1,
      MAX_CONNECTIONS,
      'maxConnectionsPerSource',
    ),
    idleTimeoutMs: limitFrom(
      raw.idleTimeoutMs,
      DEFAULT_IDLE_TIMEOUT_MS,
      MIN_IDLE_TIMEOUT_MS,
      MAX_IDLE_TIMEOUT_MS,
      'idleTimeoutMs',
    ),
  };
}

/**
 * Whether `host:port` may be reached under `policy`: either `{ allowed: true, allowPrivate }` or
 * `{ allowed: false, reason }` with the reason the denial log carries.
 */
export function decideDestination(policy, host, port) {
  const destination = policy.destinations.get(host);
  if (destination === undefined) return { allowed: false, reason: 'host-not-allowed' };
  if (!destination.ports.has(port)) return { allowed: false, reason: 'port-not-allowed' };
  return { allowed: true, allowPrivate: destination.allowPrivate };
}

/**
 * Aggregates repeated denials of the same destination and reason into one record carrying the
 * TOTAL `count`, drained when the caller flushes the window. The proxy must report how many
 * attempts were blocked, not a sample: CON-110's scenario (40 retries in one window) needs
 * count=40, and a retry loop must still not flood the log with 40 lines.
 */
export function createDenialAggregator() {
  const pending = new Map();
  return {
    /** Adds one denial. Returns true when this was the first pending entry (arm the flush). */
    record(key, record) {
      const existing = pending.get(key);
      if (existing !== undefined) {
        existing.count += 1;
        return false;
      }
      pending.set(key, { ...record, count: 1 });
      return pending.size === 1;
    },
    /** Removes and returns every pending record, with its accumulated count. */
    drain() {
      const batch = [...pending.values()];
      pending.clear();
      return batch;
    },
  };
}
