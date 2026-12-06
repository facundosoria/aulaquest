import type { EgressBlockedEvent, EgressOrigin, EgressProtocol } from '@tpi/contracts';

/** One denial, ready to be aggregated: where it was headed and, when known, which run made it. */
export interface BlockedConnection {
  readonly host: string;
  readonly port: number;
  readonly protocol: EgressProtocol;
  readonly runId?: string;
}

/** One denial as the egress proxy logged it. */
export interface ProxyDenial {
  readonly host: string;
  readonly port: number;
  readonly protocol: EgressProtocol;
  /** Name of the container that made the attempt, as the proxy resolved it (best effort). */
  readonly peer?: string;
  /** Attempts the proxy accumulated into this line (CON-110); omitted means one. */
  readonly count?: number;
}

/** CON-110 batch window used until the telemetry agent's receipt cycle (CON-203) exists. */
export const DEFAULT_EGRESS_WINDOW_MS = 5_000;
/** Distinct destinations one aggregation window keeps; beyond it, denials are dropped. */
export const DEFAULT_MAX_DESTINATIONS = 64;

export interface EgressBlockAggregatorDeps {
  readonly origin: EgressOrigin;
  /** Length of the aggregation window, counted from the first denial in it. Default 5 s. */
  readonly windowMs?: number;
  /** Distinct destinations kept per window. Default 64. */
  readonly maxDestinations?: number;
  /** Runs `callback` once after `delayMs`; returns the function that cancels it. */
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  readonly onEvent: (event: EgressBlockedEvent) => void;
  /** Reports destinations dropped because the window was full (a hostile retry storm). */
  readonly onWarning?: (message: string) => void;
}

export interface EgressBlockAggregator {
  record(connection: BlockedConnection, count?: number): void;
  /** Emits what is pending now, without waiting for the window to end. */
  flush(): void;
  /** Flushes and refuses further records. Safe to call more than once. */
  stop(): void;
}

interface Pending {
  readonly connection: BlockedConnection;
  count: number;
}

/**
 * Collapses repeated denials of one destination into a single `EGRESS_BLOCKED` per window
 * (CON-110: "a build that retries a non-allowlisted host 40 times in one batch window" yields one
 * event with `count=40`). The window starts at the first denial; every destination that was denied
 * in it is emitted when it ends, in order of first denial. Denials of different runs stay apart.
 */
export function createEgressBlockAggregator(
  deps: EgressBlockAggregatorDeps,
): EgressBlockAggregator {
  const windowMs = deps.windowMs ?? DEFAULT_EGRESS_WINDOW_MS;
  const maxDestinations = deps.maxDestinations ?? DEFAULT_MAX_DESTINATIONS;
  const pending = new Map<string, Pending>();
  let cancelTimer: (() => void) | undefined;
  let stopped = false;
  let dropped = 0;

  function flush(): void {
    cancelTimer?.();
    cancelTimer = undefined;
    if (dropped > 0) {
      deps.onWarning?.(
        `Dropped ${String(dropped)} egress destinations: the aggregation window was full (max ${String(maxDestinations)}).`,
      );
      dropped = 0;
    }
    const batch = [...pending.values()];
    pending.clear();
    for (const { connection, count } of batch) {
      const { host, port, protocol, runId } = connection;
      deps.onEvent({
        type: 'EGRESS_BLOCKED',
        typeVersion: 1,
        payload: {
          origin: deps.origin,
          ...(runId === undefined ? {} : { runId }),
          destinationHost: host,
          destinationPort: port,
          protocol,
          count,
        },
      });
    }
  }

  return {
    record(connection, count = 1) {
      if (stopped || count < 1) return;
      const key = `${connection.runId ?? ''}|${connection.host}|${String(connection.port)}|${connection.protocol}`;
      const existing = pending.get(key);
      if (existing === undefined) {
        // A window full of distinct destinations is a flood, not information: drop and count.
        if (pending.size >= maxDestinations) {
          dropped += count;
          cancelTimer ??= deps.schedule(flush, windowMs);
          return;
        }
        pending.set(key, { connection, count });
      } else {
        existing.count += count;
      }
      cancelTimer ??= deps.schedule(flush, windowMs);
    },
    flush,
    stop() {
      if (stopped) return;
      stopped = true;
      flush();
    },
  };
}

const HOST = /^[a-z0-9._:[\]-]{1,253}$/;
const PEER = /^[A-Za-z0-9][A-Za-z0-9_.-]{0,127}$/;
const MAX_LINE_CHARS = 8 * 1024;
/** Upper bound on a reported count: a hostile line must not claim billions of attempts. */
const MAX_COUNT = 1_000_000;

export interface ProxyLogParser {
  push(text: string): void;
  /** Oversized lines discarded since the parser was created (diagnostics, never silent). */
  droppedOversized(): number;
}

/**
 * Reads the stdout of the egress proxy (one JSON object per line, see `images/egress-proxy`) and
 * reports each denial. Anything else (the `LISTENING` line, junk, hostile text) is ignored: the
 * destination is student-controlled, so only plain hostname characters survive. Lines over
 * `MAX_LINE_CHARS` are counted as oversized and dropped without buffering them.
 */
export function createProxyLogParser(onBlocked: (denial: ProxyDenial) => void): ProxyLogParser {
  let partial = '';
  let oversized = 0;

  function handle(line: string): void {
    if (line === '') return;
    if (line.length > MAX_LINE_CHARS) {
      oversized += 1;
      return;
    }
    let record: unknown;
    try {
      record = JSON.parse(line);
    } catch {
      return;
    }
    if (record === null || typeof record !== 'object') return;
    const { ev, host, port, protocol, peer, count } = record as Record<string, unknown>;
    if (ev !== 'EGRESS_BLOCKED') return;
    if (typeof host !== 'string' || !HOST.test(host.toLowerCase())) return;
    if (typeof port !== 'number' || !Number.isInteger(port) || port < 1 || port > 65535) return;
    if (protocol !== 'tcp' && protocol !== 'http') return;
    const accumulated =
      typeof count === 'number' && Number.isInteger(count) && count >= 1 && count <= MAX_COUNT
        ? count
        : undefined;
    onBlocked({
      host: host.toLowerCase(),
      port,
      protocol,
      ...(typeof peer === 'string' && PEER.test(peer) ? { peer } : {}),
      ...(accumulated === undefined || accumulated === 1 ? {} : { count: accumulated }),
    });
  }

  return {
    push(text) {
      partial += text;
      const lines = partial.split('\n');
      partial = lines.pop() ?? '';
      // A line that never ends must not grow without bound; it counts as oversized.
      if (partial.length > MAX_LINE_CHARS) {
        partial = '';
        oversized += 1;
      }
      for (const line of lines) handle(line.trim());
    },
    droppedOversized: () => oversized,
  };
}
