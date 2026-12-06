import { lookup as dnsLookup } from 'node:dns/promises';
import net from 'node:net';
import type { Duplex } from 'node:stream';
import type { EgressBlockedEvent } from '@tpi/contracts';
import { createEgressBlockAggregator, proxyPolicyFile, type EgressPolicy } from '@tpi/core';
import {
  decideDestination,
  forbiddenAddress,
  normalizeHost,
  parseAuthority,
  parsePolicy,
  type ProxyPolicy,
} from '../../../../../images/egress-proxy/policy.mjs';

/** The same host alphabet the Docker proxy's log parser accepts: anything else is refused unlogged. */
const HOST_PATTERN = /^[a-z0-9._:[\]-]{1,253}$/;
/** The request head of a guest connection may not exceed this; a longer one is refused. */
const MAX_HEAD_BYTES = 16 * 1024;
const CONNECT_TIMEOUT_MS = 15_000;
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

export interface VmEgressRelayDeps {
  /** The session's egress policy: `deriveEgressPolicy(stack.network)`. `NONE` refuses everything. */
  readonly policy: EgressPolicy;
  /** Receives `EGRESS_BLOCKED` (CON-110), aggregated per destination in the window. */
  readonly onEvent: (event: EgressBlockedEvent) => void;
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  readonly windowMs?: number;
  readonly onWarning?: (message: string) => void;
  /**
   * The IPv4 address of an ALLOWED name. Only called after the policy allowed the destination, so a
   * disallowed name is never resolved. Default: the system resolver, IPv4 only (the session carries
   * no IPv6).
   */
  readonly lookup?: (host: string) => Promise<string>;
  /** Opens the upstream connection to an allowed, resolved address. Default: `net.connect`. */
  readonly connect?: (port: number, address: string) => net.Socket;
}

export interface VmEgressRelay {
  /** Serves one guest connection that the port mux delivered for the `egress` target. */
  handle(stream: Duplex): void;
  /** Flushes the pending `EGRESS_BLOCKED` events and refuses further ones. */
  stop(): void;
}

const defaultLookup = async (host: string): Promise<string> =>
  (await dnsLookup(host, { family: 4 })).address;

const defaultConnect = (port: number, address: string): net.Socket =>
  net.connect({ host: address, port, timeout: CONNECT_TIMEOUT_MS });

/**
 * The egress relay of the microVM (C6): the HTTP forward proxy the guest reaches on
 * `127.0.0.1:3128` through the port mux, enforcing the session policy with the Docker proxy's own
 * decision functions (`images/egress-proxy/policy.mjs`). It accepts HTTPS through CONNECT and plain
 * HTTP in absolute form. A denied destination gets a 403 with `X-Egress-Policy: blocked` and is
 * reported as `EGRESS_BLOCKED` with the origin supplied by the guest listener. Nothing is resolved
 * before the policy allowed it.
 */
export function createVmEgressRelay(deps: VmEgressRelayDeps): VmEgressRelay {
  const lookup = deps.lookup ?? defaultLookup;
  const connect = deps.connect ?? defaultConnect;
  const proxyPolicy: ProxyPolicy | undefined =
    deps.policy.mode === 'ALLOWLIST'
      ? parsePolicy(JSON.parse(proxyPolicyFile(deps.policy)))
      : undefined;
  const aggregators = {
    IDE: createEgressBlockAggregator({
      origin: 'IDE',
      schedule: deps.schedule,
      ...(deps.windowMs === undefined ? {} : { windowMs: deps.windowMs }),
      ...(deps.onWarning === undefined ? {} : { onWarning: deps.onWarning }),
      onEvent: deps.onEvent,
    }),
    RUNNER: createEgressBlockAggregator({
      origin: 'RUNNER',
      schedule: deps.schedule,
      ...(deps.windowMs === undefined ? {} : { windowMs: deps.windowMs }),
      ...(deps.onWarning === undefined ? {} : { onWarning: deps.onWarning }),
      onEvent: deps.onEvent,
    }),
  };
  const idleTimeoutMs = proxyPolicy?.idleTimeoutMs ?? 5 * 60_000;

  function refuse(stream: Duplex, status: string): void {
    stream.end(`HTTP/1.1 ${status}\r\nX-Egress-Policy: blocked\r\nConnection: close\r\n\r\n`);
  }

  /** Reports a denial of a host the parser would accept; anything else is refused without a log line. */
  function report(
    origin: 'IDE' | 'RUNNER',
    host: string,
    port: number,
    protocol: 'tcp' | 'http',
  ): void {
    if (HOST_PATTERN.test(host)) aggregators[origin].record({ host, port, protocol });
  }

  function pipeThrough(stream: Duplex, upstream: Duplex, head: Buffer): void {
    if (head.length > 0) upstream.write(head);
    stream.pipe(upstream);
    upstream.pipe(stream);
    upstream.on('error', () => stream.destroy());
    stream.on('error', () => upstream.destroy());
    stream.on('close', () => upstream.destroy());
    upstream.on('close', () => stream.destroy());
  }

  async function serve(
    stream: Duplex,
    origin: 'IDE' | 'RUNNER',
    requestLine: string,
    headers: string[],
    rest: Buffer,
  ) {
    const [method = '', target = '', version = ''] = requestLine.split(' ');
    if (!version.startsWith('HTTP/')) {
      refuse(stream, '400 Bad Request');
      return;
    }

    let host: string;
    let port: number;
    let protocol: 'tcp' | 'http';
    let rewritten: string | undefined;
    if (method === 'CONNECT') {
      const authority = parseAuthority(target);
      if (authority === undefined) {
        refuse(stream, '400 Bad Request');
        return;
      }
      ({ host, port } = authority);
      protocol = 'tcp';
    } else {
      let url: URL;
      try {
        url = new URL(target);
      } catch {
        refuse(stream, '400 Bad Request');
        return;
      }
      if (url.protocol !== 'http:') {
        refuse(stream, '400 Bad Request');
        return;
      }
      host = normalizeHost(url.hostname);
      port = url.port === '' ? 80 : Number(url.port);
      protocol = 'http';
      const kept = headers
        .filter((line) => !HOP_BY_HOP.has(line.split(':')[0]?.trim().toLowerCase() ?? ''))
        .filter((line) => !/^host:/i.test(line));
      rewritten = [
        `${method} ${url.pathname}${url.search} HTTP/1.1`,
        `Host: ${url.host}`,
        ...kept,
        'Connection: close',
        '',
        '',
      ].join('\r\n');
    }
    host = normalizeHost(host);

    if (proxyPolicy === undefined) {
      // NONE: there is no route, so nothing is resolved and nothing is reported.
      refuse(stream, '403 Forbidden');
      return;
    }
    if (!HOST_PATTERN.test(host)) {
      refuse(stream, '403 Forbidden');
      return;
    }
    const decision = decideDestination(proxyPolicy, host, port);
    if (!decision.allowed) {
      report(origin, host, port, protocol);
      refuse(stream, '403 Forbidden');
      return;
    }

    let address: string;
    try {
      address = await lookup(host);
    } catch {
      refuse(stream, '502 Bad Gateway');
      return;
    }
    if (forbiddenAddress(address, decision.allowPrivate)) {
      report(origin, host, port, protocol);
      refuse(stream, '403 Forbidden');
      return;
    }

    const upstream = connect(port, address);
    let connected = false;
    upstream.on('error', () => {
      // Before the tunnel is up the client gets a 502; after it, the pipe ends the connection.
      if (!connected && !stream.writableEnded) refuse(stream, '502 Bad Gateway');
      upstream.destroy();
    });
    upstream.once('connect', () => {
      connected = true;
      upstream.setTimeout(idleTimeoutMs, () => upstream.destroy());
      if (method === 'CONNECT') {
        stream.write('HTTP/1.1 200 Connection Established\r\n\r\n');
        pipeThrough(stream, upstream, rest);
      } else {
        pipeThrough(stream, upstream, Buffer.concat([Buffer.from(rewritten ?? ''), rest]));
      }
    });
  }

  return {
    handle(stream) {
      let head = Buffer.alloc(0);
      let served = false;
      const onData = (chunk: Buffer): void => {
        if (served) return;
        head = Buffer.concat([head, chunk]);
        const end = head.indexOf('\r\n\r\n');
        if (end === -1) {
          if (head.length > MAX_HEAD_BYTES) {
            served = true;
            stream.off('data', onData);
            refuse(stream, '400 Bad Request');
          }
          return;
        }
        served = true;
        stream.off('data', onData);
        stream.pause();
        const lines = head.subarray(0, end).toString('latin1').split('\r\n');
        // Legacy guest streams have no preamble and represent runner traffic.
        const [firstLine = '', ...remainingLines] = lines;
        const hasOrigin = /^TPI-EGRESS\/1 (IDE|RUNNER)$/.test(firstLine);
        const origin = hasOrigin
          ? (firstLine.slice('TPI-EGRESS/1 '.length) as 'IDE' | 'RUNNER')
          : 'RUNNER';
        const [requestLine = '', ...headers] = hasOrigin ? remainingLines : lines;
        const rest = head.subarray(end + 4);
        serve(stream, origin, requestLine, headers, rest).catch(() => {
          stream.destroy();
        });
      };
      stream.on('data', onData);
      stream.on('error', () => stream.destroy());
    },
    stop() {
      aggregators.IDE.stop();
      aggregators.RUNNER.stop();
    },
  };
}
