import type { StackNetwork } from '@tpi/contracts';
import { PortError } from './errors';
import { m } from './messages/index';

/**
 * Registries every toolchain may reach under the default `ALLOWLIST` policy (RUN-015: "platform
 * baseline registries"), on top of whatever the challenge declares in `stack.network.hosts`.
 */
export const EGRESS_BASELINE_HOSTS = ['repo.maven.apache.org', 'registry.npmjs.org'] as const;

/** Ports the toolchain baseline and `stack.network.hosts` are allowed on. */
export const EGRESS_ALLOWED_PORTS = [80, 443] as const;

/**
 * The name a container uses to reach the developer's machine (Docker Desktop resolves it). It is
 * the ONLY destination that may be allowed to resolve into a private range, and only through the
 * development exception of `deriveIdeEgressPolicy`.
 */
export const DEV_HOST_ALIAS = 'host.docker.internal';

/** Version of the proxy policy file; `images/egress-proxy/policy.mjs` accepts exactly this one. */
export const PROXY_POLICY_VERSION = 2;

/** Port the egress proxy listens on, inside the session network. */
export const EGRESS_PROXY_PORT = 3128;

/** Name of the Maven settings file generated next to the proxy policy. */
export const MAVEN_SETTINGS_FILE = 'maven-settings.xml';

/** One allowed destination: an exact hostname and the ports it may be reached on. */
export interface EgressDestination {
  /** Lowercase hostname, no wildcard, never an IP literal. */
  readonly host: string;
  /** Ports allowed FOR THIS HOST only. */
  readonly ports: readonly number[];
  /**
   * Development exception: the name may resolve into a private/loopback range. Only
   * `DEV_HOST_ALIAS` ever carries it, only `deriveIdeEgressPolicy` sets it and the proxy refuses it
   * on any other host. Never derived from a `stack` or from anything the student controls.
   */
  readonly allowPrivate?: true;
}

/** What a session's toolchains or its IDE may reach (RUN-015, IDE-009). */
export type EgressPolicy =
  /** No route at all: no proxy exists, the container only sees its internal network. */
  | { readonly mode: 'NONE' }
  | {
      readonly mode: 'ALLOWLIST';
      /** Exact hostnames, each with its own ports; lowercase, no duplicate hosts. */
      readonly destinations: readonly EgressDestination[];
    };

const normalizeHost = (host: string): string => host.trim().toLowerCase().replace(/\.$/, '');

/** A dotted quad or anything with a colon (IPv6): syntactically possible, never allowed here. */
const IP_LITERAL = /^\d{1,3}(?:\.\d{1,3}){3}$/;

/**
 * Effective egress policy of a `stack` (CON-400): `NONE`, or baseline + `network.hosts`.
 * IP-literal hosts are refused even though the stack validator rejects them already: a hand-built
 * stack must not smuggle one in (the proxy re-checks the resolved address too).
 */
export function deriveEgressPolicy(network: StackNetwork): EgressPolicy {
  if (network.egress === 'NONE') return { mode: 'NONE' };
  for (const host of network.hosts) {
    const normalized = normalizeHost(host);
    if (IP_LITERAL.test(normalized) || normalized.includes(':')) {
      throw new PortError(
        'denied',
        `Egress host "${host}" is an IP literal; the allowlist takes hostnames only (RUN-015).`,
      );
    }
  }
  const hosts = [...EGRESS_BASELINE_HOSTS, ...network.hosts].map(normalizeHost);
  return {
    mode: 'ALLOWLIST',
    destinations: [...new Set(hosts)].map((host) => ({ host, ports: [...EGRESS_ALLOWED_PORTS] })),
  };
}

export interface IdeEgressInput {
  /** `API_GATEWAY_URL` of the typed config: the one backend the IDE may talk to. */
  readonly apiGatewayUrl: string | undefined;
  /**
   * The app decided (not the stack, not the student) that it runs unpackaged for development: a
   * backend on the developer's own machine is then reachable through `DEV_HOST_ALIAS`.
   */
  readonly developmentException: boolean;
}

/** `http(s)://host[:port]` followed by a path, a query, a fragment or nothing; no credentials. */
const BACKEND_URL =
  /^(https?):\/\/(\[[0-9a-fA-F:.]+\]|[^\s/:?#@[\]]+)(?::(\d{1,5}))?(?:[/?#].*)?$/i;

const LOOPBACK_HOST = /^(?:localhost|\[::1\]|::1|127(?:\.\d{1,3}){3})$/;

/**
 * Egress policy of the IDE (IDE-009): the host and port of the backend and nothing else; that is
 * the single channel the telemetry agent, Git and the AI client use. The result is always an
 * `ALLOWLIST`, even when it ends up empty (an unusable URL), so that attempts are still reported.
 *
 * A loopback backend (the dev stack on the host) cannot be reached from a container. Only with the
 * development exception it becomes `DEV_HOST_ALIAS` with `allowPrivate`; otherwise it is dropped.
 * IP-literal backends are dropped too: the proxy allows hostnames only.
 */
export function deriveIdeEgressPolicy(input: IdeEgressInput): EgressPolicy {
  const none: EgressPolicy = { mode: 'ALLOWLIST', destinations: [] };
  if (input.apiGatewayUrl === undefined) return none;
  const parsed = BACKEND_URL.exec(input.apiGatewayUrl.trim());
  if (parsed === null) return none;
  const scheme = parsed[1]?.toLowerCase();
  const host = normalizeHost(parsed[2] ?? '');
  const port = parsed[3] === undefined ? (scheme === 'https' ? 443 : 80) : Number(parsed[3]);
  if (host === '' || !Number.isInteger(port) || port < 1 || port > 65535) return none;
  if (LOOPBACK_HOST.test(host)) {
    return input.developmentException
      ? {
          mode: 'ALLOWLIST',
          destinations: [{ host: DEV_HOST_ALIAS, ports: [port], allowPrivate: true }],
        }
      : none;
  }
  if (IP_LITERAL.test(host) || host.includes(':')) return none;
  return { mode: 'ALLOWLIST', destinations: [{ host, ports: [port] }] };
}

/**
 * A sentence for the log and the status when the IDE allowlist is EMPTY: an unusable
 * `API_GATEWAY_URL` (missing, malformed, an IP literal, or a localhost address in a packaged build)
 * collapses to no destinations, and the editor then has no way to the platform at all: Git and the
 * assessment services fail, and every attempt is reported as blocked. That must be said, not
 * discovered. `undefined` when there is something to reach.
 */
export function ideEgressWarning(policy: EgressPolicy): string | undefined {
  if (policy.mode !== 'ALLOWLIST' || policy.destinations.length > 0) return undefined;
  return m('egressPolicy.la-direccion-del-backend-api');
}

/**
 * Connection limits a channel may ask its proxy for (both optional: the proxy has its own
 * defaults). Written into the policy file, so they are read-only for everything but the app.
 */
export interface ProxyLimits {
  /** Simultaneous connections one source address may hold (the proxy takes at most 256 in all). */
  readonly maxConnectionsPerSource?: number;
  /** Milliseconds a tunnel may stay silent before the proxy closes it. */
  readonly idleTimeoutMs?: number;
}

/**
 * The IDE channel: one editor container is the only client, so a few dozen connections are plenty
 * and a tunnel that has been silent for a minute is not a Git operation in progress. The toolchain
 * channel keeps the proxy defaults (a build may open many downloads and wait on a slow mirror).
 */
export const IDE_PROXY_LIMITS: ProxyLimits = { maxConnectionsPerSource: 64, idleTimeoutMs: 60_000 };

/** Content of the proxy `policy.json` (read by `images/egress-proxy/proxy.mjs`). */
export function proxyPolicyFile(
  policy: Extract<EgressPolicy, { mode: 'ALLOWLIST' }>,
  limits: ProxyLimits = {},
): string {
  return JSON.stringify({
    version: PROXY_POLICY_VERSION,
    destinations: policy.destinations.map(({ host, ports, allowPrivate }) => ({
      host,
      ports,
      ...(allowPrivate === true ? { allowPrivate: true } : {}),
    })),
    listenPort: EGRESS_PROXY_PORT,
    ...(limits.maxConnectionsPerSource === undefined
      ? {}
      : { maxConnectionsPerSource: limits.maxConnectionsPerSource }),
    ...(limits.idleTimeoutMs === undefined ? {} : { idleTimeoutMs: limits.idleTimeoutMs }),
  });
}

/** Where the toolchains find the proxy (a name that resolves on the session internal network). */
export interface ProxyEndpoint {
  readonly host: string;
  readonly port: number;
}

const proxyUrl = (proxy: ProxyEndpoint): string => `http://${proxy.host}:${String(proxy.port)}`;

const NO_PROXY = 'localhost,127.0.0.1,::1';

/**
 * Environment that points the common tools at the proxy. Both spellings are set because tools
 * disagree (curl ignores an uppercase `HTTP_PROXY`). Maven reads none of it: see `mavenSettingsXml`.
 * `noProxyHosts` are reached directly (appended to `NO_PROXY`): app-owned endpoints on the same
 * internal network that the allowlist proxy must never see.
 */
export function proxyEnvironment(
  proxy: ProxyEndpoint,
  noProxyHosts: readonly string[] = [],
): Readonly<Record<string, string>> {
  const url = proxyUrl(proxy);
  const noProxy = [NO_PROXY, ...noProxyHosts].join(',');
  return {
    HTTP_PROXY: url,
    HTTPS_PROXY: url,
    http_proxy: url,
    https_proxy: url,
    NO_PROXY: noProxy,
    no_proxy: noProxy,
    npm_config_proxy: url,
    npm_config_https_proxy: url,
  };
}

const xmlEscape = (value: string): string =>
  value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

/**
 * Maven ignores `HTTP_PROXY` and (since 3.9) the JVM `http.proxyHost` properties, so the proxy goes
 * into a `settings.xml` that the toolchain mounts read-only and passes with `--settings`.
 */
export function mavenSettingsXml(proxy: ProxyEndpoint): string {
  const entry = (protocol: 'http' | 'https'): string =>
    [
      '    <proxy>',
      `      <id>tpi-egress-${protocol}</id>`,
      '      <active>true</active>',
      `      <protocol>${protocol}</protocol>`,
      `      <host>${xmlEscape(proxy.host)}</host>`,
      `      <port>${String(proxy.port)}</port>`,
      '      <nonProxyHosts>localhost|127.0.0.1</nonProxyHosts>',
      '    </proxy>',
    ].join('\n');
  return `<settings>\n  <proxies>\n${entry('http')}\n${entry('https')}\n  </proxies>\n</settings>\n`;
}
