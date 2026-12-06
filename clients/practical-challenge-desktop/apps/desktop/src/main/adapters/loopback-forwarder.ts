import { connect, createServer, type Socket } from 'node:net';

/**
 * A plain TCP relay from a port on THIS process's loopback (`127.0.0.1`) to another address.
 *
 * Container mode: the app runs in a container whose `127.0.0.1` is not the student's computer. A
 * URL that names a loopback address (a demo backend on the host, an editor published on the host) is
 * made reachable by listening on that same loopback port inside the container and relaying to where
 * the service really is (`host.docker.internal`, a session-network address). The bytes are not
 * inspected or changed, so what the client sends (its `Host` and `Origin` headers included) reaches
 * the service exactly as if it had connected to the loopback address itself.
 *
 * It only ever listens on `127.0.0.1`: nothing outside the container (or the host network namespace
 * it shares) can use it.
 */
export interface LoopbackForwarderOptions {
  /** Loopback port to listen on; 0 picks a free one. */
  readonly listenPort: number;
  readonly targetHost: string;
  readonly targetPort: number;
  /** A connection to the target failed (the client is disconnected). Never contains payload bytes. */
  readonly onError?: (message: string) => void;
  /** How long a connection to the target may take before the client is disconnected (5 s). */
  readonly connectTimeoutMs?: number;
  /** Clock for the failure-report window (tests inject one). */
  readonly now?: () => number;
  /** Optional callback invoked when a connection to the upstream is established. Receives the connection establishment latency in ms. */
  readonly onConnect?: (latencyMs: number) => void;
  /** Optional callback invoked when data is relayed. Receives the number of bytes transferred in each direction. */
  readonly onData?: (bytesClientToUpstream: number, bytesUpstreamToClient: number) => void;
}

const DEFAULT_CONNECT_TIMEOUT_MS = 5_000;
/** The same failure to the same target is reported at most once per window. */
const REPORT_WINDOW_MS = 5_000;

export interface LoopbackForwarder {
  /** Always `127.0.0.1`. */
  readonly address: string;
  /** The loopback port it listens on. */
  readonly port: number;
  /** Stops listening and closes every open connection. Never rejects. */
  close(): Promise<void>;
}

const LISTEN_HOST = '127.0.0.1';

export function startLoopbackForwarder(
  options: LoopbackForwarderOptions,
): Promise<LoopbackForwarder> {
  const sockets = new Set<Socket>();
  const track = (socket: Socket): void => {
    sockets.add(socket);
    socket.once('close', () => sockets.delete(socket));
  };
  const target = `${options.targetHost}:${String(options.targetPort)}`;
  const connectTimeoutMs = options.connectTimeoutMs ?? DEFAULT_CONNECT_TIMEOUT_MS;
  const now = options.now ?? Date.now;
  // One forwarder has one target, so this is the per-target window. A success clears it.
  let lastReportedAt: number | undefined;

  // Half-open on both legs: a client that finishes sending (FIN) still gets the whole answer.
  const server = createServer({ allowHalfOpen: true }, (client) => {
    track(client);
    const connectStart = now();
    const upstream = connect({
      port: options.targetPort,
      host: options.targetHost,
      allowHalfOpen: true,
    });
    track(upstream);
    let failed = false;
    const fail = (reason: string): void => {
      if (failed) return;
      failed = true;
      const at = now();
      if (lastReportedAt === undefined || at - lastReportedAt >= REPORT_WINDOW_MS) {
        lastReportedAt = at;
        try {
          options.onError?.(
            `Relay to ${target} failed: ${reason} (the service may still be starting; the first connections can fail, and repeats are not logged for ${String(REPORT_WINDOW_MS / 1000)} s)`,
          );
        } catch {
          // Reporting is best effort.
        }
      }
      upstream.destroy();
      // A clean FIN, not a reset: the client sees a closed connection, like a refused one.
      client.end();
    };
    // A target that never answers (dropped packets, an unresolvable alias still retrying) must not
    // hold the client until the OS gives up (about 21 s on Windows, minutes on Linux).
    upstream.setTimeout(connectTimeoutMs, () => {
      fail('connect timed out');
    });
    upstream.once('connect', () => {
      lastReportedAt = undefined;
      upstream.setTimeout(0);
      // Report connection latency
      const latencyMs = now() - connectStart;
      try {
        options.onConnect?.(latencyMs);
      } catch {
        // Measurement is best effort.
      }
    });
    // `on`, not `once`: a socket can emit more than one error; an unhandled one would crash the app.
    upstream.on('error', (error: NodeJS.ErrnoException) => {
      fail(error.code ?? error.message);
    });
    client.on('error', () => {
      upstream.destroy();
    });
    // Track bytes for overhead measurement
    let bytesClientToUpstream = 0;
    let bytesUpstreamToClient = 0;
    client.on('data', (chunk: Buffer) => {
      bytesClientToUpstream += chunk.length;
    });
    upstream.on('data', (chunk: Buffer) => {
      bytesUpstreamToClient += chunk.length;
    });
    const reportData = () => {
      try {
        options.onData?.(bytesClientToUpstream, bytesUpstreamToClient);
      } catch {
        // Measurement is best effort.
      }
    };
    client.on('close', reportData);
    upstream.on('close', reportData);
    client.pipe(upstream);
    upstream.pipe(client);
  });

  return new Promise((resolve, reject) => {
    server.once('error', (error: NodeJS.ErrnoException) => {
      reject(
        new Error(
          error.code === 'EADDRINUSE'
            ? `Loopback port ${String(options.listenPort)} is already in use (EADDRINUSE).`
            : `The loopback relay could not listen: ${error.code ?? error.message}`,
        ),
      );
    });
    server.listen(options.listenPort, LISTEN_HOST, () => {
      const address = server.address();
      const port = typeof address === 'object' && address !== null ? address.port : 0;
      resolve({
        address: LISTEN_HOST,
        port,
        close: () =>
          new Promise<void>((done) => {
            for (const socket of sockets) socket.destroy();
            server.close(() => {
              done();
            });
          }),
      });
    });
  });
}
