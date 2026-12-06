import { randomBytes } from 'node:crypto';
import http from 'node:http';
import net from 'node:net';
import type { RunEvent } from '@tpi/contracts';
import {
  INHIBIT_IPV4_OPTION,
  sessionLabels,
  type EgressGatewayPort,
  type EgressPolicy,
  type IdeHandle,
  type ToolchainNetworking,
} from '@tpi/core';
import { loginToCodeServer } from '../../src/main/adapters/code-server-login';
import { egressResourceNames } from '../../src/main/adapters/docker-egress-gateway';
import { editorGatewayResourceNames } from '../../src/main/adapters/docker-editor-gateway';
import { ideResourceNames } from '../../src/main/adapters/docker-ide-provider';
import { decodeOutput, runCommand } from '../../src/main/adapters/exec';
import { docker } from './docker-cli';

/**
 * The checks of the IDE hardening unit (IDE-009, IDE-016, RUN-005, CON-110), run against a REAL
 * session: the IDE container on the internal network, its editor gateway and its egress proxy.
 * They are shared by the integration test (which asserts them) and by `npm run demo:ide-egress`
 * (which prints them as a PASS/FAIL table), so what the demo shows is what the suite proves.
 *
 * Everything that must FAIL is attempted from INSIDE the IDE container, through `docker exec` as the
 * student user (uid 1000), the way a terminal in the editor would.
 */
export interface CheckResult {
  readonly id: string;
  readonly group: string;
  readonly title: string;
  readonly ok: boolean;
  readonly detail: string;
}

/** A throwaway HTTP server on the host's loopback that plays the platform backend. */
export interface HostBackend {
  readonly port: number;
  /** `Host` header of every request that reached it, with the request line. */
  readonly seen: { method: string; url: string; host: string }[];
  close(): Promise<void>;
}

export async function startHostBackend(): Promise<HostBackend> {
  const seen: HostBackend['seen'] = [];
  const server = http.createServer((request, response) => {
    seen.push({
      method: request.method ?? '',
      url: request.url ?? '',
      host: request.headers.host ?? '',
    });
    response.writeHead(404, { 'content-type': 'text/plain' });
    response.end('not a git repository (this is the throwaway backend of the test)\n');
  });
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  return {
    port: (server.address() as net.AddressInfo).port,
    seen,
    close: () =>
      new Promise<void>((resolve) => {
        server.closeAllConnections();
        server.close(() => {
          resolve();
        });
      }),
  };
}

/** Containers that must stay out of reach of the IDE: another network and the default bridge. */
export interface Decoys {
  readonly otherNetworkIp: string;
  readonly defaultBridgeIp: string;
  /**
   * A TCP service in the Docker host's own network namespace (the Docker VM on Docker Desktop),
   * listening on every address: what an `--internal` network with a gateway address would expose.
   */
  readonly hostServicePort: number;
  /** Control: a container on an ordinary bridge DOES reach that service through its gateway. */
  controlReachesHostService(): Promise<boolean>;
  /**
   * Why the networks are host-isolated: a plain `--internal` network (no `inhibit_ipv4`) can still
   * reach that listener through its gateway address on some engines. Informative, never asserted.
   */
  plainInternalReachesHostService(): Promise<boolean>;
  remove(): Promise<void>;
}

/** Unique prefix of everything the checks create outside a session, so cleanup is exact. */
export function decoyPrefix(): string {
  return `tpiitx${randomBytes(3).toString('hex')}`;
}

export async function startDecoys(prefix: string): Promise<Decoys> {
  const network = `${prefix}-net`;
  const other = `${prefix}-other`;
  const bridge = `${prefix}-bridge`;
  const image = 'busybox:1.37-musl';
  const hostService = `${prefix}-hostsvc`;
  const hostServicePort = 49_000 + Math.floor(Math.random() * 900);
  const remove = async (): Promise<void> => {
    for (const name of [other, bridge, hostService]) {
      await docker('rm', '-f', name).catch(() => undefined);
    }
    await docker('network', 'rm', network).catch(() => undefined);
  };
  try {
    await docker('network', 'create', network);
    await docker(
      'run',
      '-d',
      '--name',
      hostService,
      '--network',
      'host',
      image,
      'sh',
      '-c',
      `while true; do echo hi | nc -l -p ${String(hostServicePort)}; done`,
    );
    await docker(
      'run',
      '-d',
      '--name',
      other,
      '--network',
      network,
      image,
      'httpd',
      '-f',
      '-p',
      '8080',
    );
    await docker('run', '-d', '--name', bridge, image, 'httpd', '-f', '-p', '8080');
    const ip = async (name: string): Promise<string> =>
      docker(
        'inspect',
        '--format',
        '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}',
        name,
      );
    const controlReachesHostService = async (): Promise<boolean> => {
      const gateway = await docker(
        'network',
        'inspect',
        '--format',
        '{{range .IPAM.Config}}{{.Gateway}}{{end}}',
        network,
      );
      for (let attempt = 0; attempt < 5; attempt += 1) {
        const result = await runCommand(
          'docker',
          [
            'exec',
            other,
            'sh',
            '-c',
            `echo | nc -w 3 ${gateway} ${String(hostServicePort)} | grep -q hi`,
          ],
          { timeoutMs: 20_000 },
        );
        if (result.exitCode === 0) return true;
        await new Promise((resolve) => setTimeout(resolve, 500));
      }
      return false;
    };
    const plainInternalReachesHostService = async (): Promise<boolean> => {
      const plain = `${prefix}-plain`;
      try {
        await docker('network', 'create', '--internal', plain);
        const gateway = await docker(
          'network',
          'inspect',
          '--format',
          '{{range .IPAM.Config}}{{.Gateway}}{{end}}',
          plain,
        );
        const result = await runCommand(
          'docker',
          [
            'run',
            '--rm',
            '--network',
            plain,
            image,
            'sh',
            '-c',
            `echo | nc -w 3 ${gateway} ${String(hostServicePort)} | grep -q hi`,
          ],
          { timeoutMs: 30_000 },
        );
        return result.exitCode === 0;
      } finally {
        await docker('network', 'rm', plain).catch(() => undefined);
      }
    };
    return {
      otherNetworkIp: await ip(other),
      defaultBridgeIp: await ip(bridge),
      hostServicePort,
      controlReachesHostService,
      plainInternalReachesHostService,
      remove,
    };
  } catch (error) {
    await remove();
    throw error;
  }
}

export interface IdeEgressEnv {
  readonly sessionId: string;
  readonly ide: IdeHandle;
  readonly backend: HostBackend;
  readonly decoys: Decoys;
  /** Every `EGRESS_BLOCKED` the app received through its run-event path. */
  readonly events: readonly RunEvent[];
  /** The toolchains' egress of the same runtime: used to stand where a toolchain stands. */
  readonly toolchainEgress: EgressGatewayPort;
}

/** The part of `docker inspect` the checks read. */
interface Inspected {
  Config: { User?: string; Labels?: Record<string, string> };
  HostConfig: {
    CapDrop: string[] | null;
    CapAdd: string[] | null;
    SecurityOpt: string[] | null;
    ReadonlyRootfs: boolean;
    Privileged: boolean;
    Memory: number;
    PidsLimit: number;
    NanoCpus: number;
  };
  NetworkSettings: {
    Networks: Record<string, { IPAddress?: string }>;
    Ports: Record<string, { HostIp: string; HostPort: string }[] | null>;
  };
  Mounts: { Type: string; Name?: string }[];
}

const inspect = async (ref: string): Promise<Inspected> => {
  const [found] = JSON.parse(await docker('inspect', ref)) as Inspected[];
  if (found === undefined) throw new Error(`no such container: ${ref}`);
  return found;
};

interface Exec {
  readonly exitCode: number | null;
  readonly stdout: string;
  readonly stderr: string;
}

/** A command inside the IDE container as the student, like a terminal in the editor. */
async function inIde(env: IdeEgressEnv, script: string, timeoutMs = 60_000): Promise<Exec> {
  const names = ideResourceNames(env.sessionId);
  const result = await runCommand(
    'docker',
    [
      'exec',
      '--user',
      '1000:1000',
      '--workdir',
      '/workspace',
      names.container,
      'bash',
      '-c',
      script,
    ],
    { timeoutMs },
  );
  return {
    exitCode: result.exitCode,
    stdout: decodeOutput(result.stdout).trim(),
    stderr: decodeOutput(result.stderr).trim(),
  };
}

/** `OPEN`, or the error that stopped a direct TCP connection made from inside the IDE. */
async function tcpFromIde(env: IdeEgressEnv, host: string, port: number): Promise<string> {
  const script = `const s=require("net").connect({host:${JSON.stringify(host)},port:${String(port)},timeout:4000});s.on("connect",()=>{console.log("OPEN");process.exit(0)});s.on("timeout",()=>{console.log("TIMEOUT");process.exit(1)});s.on("error",(e)=>{console.log(e.code);process.exit(1)})`;
  const out = await inIde(env, `/opt/code-server/lib/node -e '${script}'`, 30_000);
  return out.stdout || `no answer (exit ${String(out.exitCode)})`;
}

/** A connection that failed for a network reason; a probe that did not run is NOT "unreachable". */
const unreachable = (result: string): boolean => /^(E[A-Z]+|TIMEOUT)$/.test(result);

interface HttpAnswer {
  readonly status: number;
  readonly body: string;
}

function httpGet(
  port: number,
  headers: Record<string, string>,
  path = '/healthz',
): Promise<HttpAnswer> {
  return new Promise((resolve, reject) => {
    const request = http.request(
      { host: '127.0.0.1', port, path, headers, agent: false },
      (res) => {
        let body = '';
        res.on('data', (chunk: Buffer) => {
          body += chunk.toString('utf8');
        });
        res.on('end', () => {
          resolve({ status: res.statusCode ?? 0, body });
        });
      },
    );
    request.on('error', reject);
    request.end();
  });
}

/** A WebSocket-style upgrade to the editor: resolves with the status line the gateway answered. */
function upgrade(port: number, headers: Record<string, string>): Promise<number> {
  return new Promise((resolve, reject) => {
    const request = http.request({
      host: '127.0.0.1',
      port,
      path: '/?reconnectionToken=check&reconnection=false&skipWebSocketFrames=false',
      agent: false,
      headers: {
        connection: 'Upgrade',
        upgrade: 'websocket',
        'sec-websocket-version': '13',
        'sec-websocket-key': 'dGhlIHNhbXBsZSBub25jZQ==',
        ...headers,
      },
    });
    request.on('upgrade', (res, socket) => {
      socket.destroy();
      resolve(res.statusCode ?? 0);
    });
    request.on('response', (res) => {
      res.resume();
      resolve(res.statusCode ?? 0);
    });
    request.on('error', reject);
    request.end();
  });
}

function rawExchange(port: number, payload: string): Promise<string> {
  return new Promise((resolve) => {
    const socket = net.connect({ host: '127.0.0.1', port }, () => {
      socket.write(payload);
    });
    let data = '';
    socket.on('data', (chunk: Buffer) => {
      data += chunk.toString('utf8');
    });
    socket.on('close', () => {
      resolve(data);
    });
    socket.on('error', () => {
      resolve(data);
    });
    socket.setTimeout(5_000, () => {
      socket.destroy();
    });
  });
}

async function waitForEvent(
  env: IdeEgressEnv,
  match: (payload: Extract<RunEvent, { type: 'EGRESS_BLOCKED' }>['payload']) => boolean,
  timeoutMs = 20_000,
): Promise<string | undefined> {
  const deadline = Date.now() + timeoutMs;
  for (;;) {
    for (const event of env.events) {
      if (event.type === 'EGRESS_BLOCKED' && match(event.payload)) {
        return JSON.stringify(event.payload);
      }
    }
    if (Date.now() > deadline) return undefined;
    await new Promise((resolve) => setTimeout(resolve, 200));
  }
}

/** The hardening every container of the app carries, read back from `docker inspect`. */
function hardening(info: Inspected, expectedUser?: string): string[] {
  const problems: string[] = [];
  const host = info.HostConfig;
  if (!(host.CapDrop ?? []).includes('ALL')) problems.push('cap-drop ALL missing');
  if ((host.CapAdd ?? []).length > 0) problems.push('capabilities added');
  if (!JSON.stringify(host.SecurityOpt).includes('no-new-privileges')) {
    problems.push('no-new-privileges missing');
  }
  if (!host.ReadonlyRootfs) problems.push('rootfs is writable');
  if (host.Privileged) problems.push('privileged');
  if (!(host.Memory > 0) || !(host.PidsLimit > 0) || !(host.NanoCpus > 0)) {
    problems.push('limits missing');
  }
  const user = info.Config.User ?? '';
  if (user === '' || user === '0' || user.startsWith('0:') || user === 'root') {
    problems.push(`runs as "${user}"`);
  }
  if (expectedUser !== undefined && user !== expectedUser) problems.push(`user is ${user}`);
  if (info.Config.Labels?.['tpi.session'] === undefined) problems.push('no tpi.session label');
  if (/docker\.sock/.test(JSON.stringify(info))) problems.push('docker socket mentioned');
  return problems;
}

const networksOf = (info: Inspected): string[] => Object.keys(info.NetworkSettings.Networks).sort();

const ipOn = (info: Inspected, network: string): string =>
  info.NetworkSettings.Networks[network]?.IPAddress ?? '';

/**
 * A throwaway container that stands where a toolchain stands: attached to exactly the networks the
 * app's toolchain egress hands out (and to nothing else), running `script` with busybox. Removed
 * afterwards; it carries the session label so the cleaner would remove it if this crashed.
 */
async function fromToolchain(
  env: IdeEgressEnv,
  networking: ToolchainNetworking,
  script: string,
): Promise<Exec> {
  const name = `tpiiso-${env.sessionId}-${randomBytes(2).toString('hex')}`;
  const first = networking.network;
  const rest = networking.extraNetworks ?? [];
  try {
    await docker(
      'create',
      '--name',
      name,
      '--network',
      first,
      '--label',
      `tpi.session=${env.sessionId}`,
      'busybox:1.37-musl',
      'sh',
      '-c',
      script,
    );
    for (const network of rest) await docker('network', 'connect', network, name);
    const result = await runCommand('docker', ['start', '-a', name], { timeoutMs: 90_000 });
    return {
      exitCode: result.exitCode,
      stdout: decodeOutput(result.stdout).trim(),
      stderr: decodeOutput(result.stderr).trim(),
    };
  } finally {
    await docker('rm', '-f', name).catch(() => undefined);
  }
}

const publishedCount = (info: Inspected): number =>
  Object.values(info.NetworkSettings.Ports).filter((list) => list !== null && list.length > 0)
    .length;

const bindingsOf = (info: Inspected): string[] =>
  Object.entries(info.NetworkSettings.Ports).flatMap(([container, list]) =>
    (list ?? []).map((b) => `${container}->${b.HostIp}:${b.HostPort}`),
  );

/**
 * Runs every check, in a fixed order, and returns the results (never throws for a failed check: a
 * check that cannot even run is a FAIL with the error as its detail).
 */
export async function runIdeEgressChecks(env: IdeEgressEnv): Promise<CheckResult[]> {
  const results: CheckResult[] = [];
  const names = ideResourceNames(env.sessionId);
  const eg = egressResourceNames(env.sessionId);
  const gw = editorGatewayResourceNames(env.sessionId);
  const port = env.ide.port;
  const hostPort = env.backend.port;
  const okHost = `127.0.0.1:${String(port)}`;

  const check = async (
    id: string,
    group: string,
    title: string,
    body: () => { ok: boolean; detail: string } | Promise<{ ok: boolean; detail: string }>,
  ): Promise<void> => {
    try {
      const { ok, detail } = await body();
      results.push({ id, group, title, ok, detail });
    } catch (error) {
      results.push({
        id,
        group,
        title,
        ok: false,
        detail: error instanceof Error ? error.message : String(error),
      });
    }
  };

  const ide = await inspect(names.container);
  const gateway = await inspect(gw.container);
  const ideProxy = await inspect(eg.ideProxy);

  // --- The IDE has no way out ---------------------------------------------------------------
  await check(
    'NET-1',
    'No way out',
    'IDE is on exactly TWO networks, both --internal and host-isolated (inhibit_ipv4 read back), and has no default route',
    async () => {
      const nets = networksOf(ide);
      const expected = [eg.internal, eg.ideProxyNetwork].sort();
      // Read back from the daemon, not trusted from what was asked: an engine that ignored the
      // option would still have accepted the create (the app fails closed on that, see fix of
      // `assertNetworkIsolation`; this is the end-to-end assertion).
      const flags: string[] = [];
      for (const net of expected) {
        const internal = await docker('network', 'inspect', '--format', '{{.Internal}}', net);
        const isolated = await docker(
          'network',
          'inspect',
          '--format',
          `{{index .Options "${INHIBIT_IPV4_OPTION}"}}`,
          net,
        );
        flags.push(`${net}: internal=${internal} inhibit_ipv4=${isolated}`);
      }
      const routes = await inIde(env, 'awk \'$2=="00000000"\' /proc/net/route | wc -l');
      return {
        ok:
          nets.join(',') === expected.join(',') &&
          flags.every((f) => f.endsWith('internal=true inhibit_ipv4=true')) &&
          routes.stdout === '0',
        detail: `networks=${nets.join(',')}; ${flags.join('; ')}; default routes=${routes.stdout}`,
      };
    },
  );
  await check(
    'NET-2',
    'No way out',
    'no route to the internet (TCP 1.1.1.1:443, 8.8.8.8:53)',
    async () => {
      const a = await tcpFromIde(env, '1.1.1.1', 443);
      const b = await tcpFromIde(env, '8.8.8.8', 53);
      // Positive control: the same probe does connect to what IS on the network (its own proxy).
      const control = await tcpFromIde(env, eg.ideProxy, 3128);
      return {
        ok: unreachable(a) && unreachable(b) && control === 'OPEN',
        detail: `1.1.1.1:443 -> ${a}; 8.8.8.8:53 -> ${b}; control (own proxy) -> ${control}`,
      };
    },
  );
  await check(
    'NET-3',
    'No way out',
    'no DNS for external names, not even an allowed registry',
    async () => {
      const a = await inIde(env, 'timeout 8 getent hosts example.com; echo "rc=$?"');
      const b = await inIde(env, 'timeout 8 getent hosts repo.maven.apache.org; echo "rc=$?"');
      const failed = (out: Exec): boolean => /rc=[1-9]/.test(out.stdout);
      // Positive control: names of the session network do resolve (Docker's embedded DNS).
      const control = await inIde(env, `timeout 8 getent hosts ${eg.ideProxy}; echo "rc=$?"`);
      return {
        ok: failed(a) && failed(b) && /rc=0/.test(control.stdout),
        detail: `example.com ${a.stdout.replace(/\n/g, ' ')}; repo.maven.apache.org ${b.stdout.replace(/\n/g, ' ')}; control (${eg.ideProxy}) resolves: ${/rc=0/.test(control.stdout)}`,
      };
    },
  );
  await check(
    'NET-4',
    'No way out',
    'cannot reach the Docker host (host.docker.internal, its gateway, Docker TCP ports, the dev backend)',
    async () => {
      const subnet = await docker(
        'network',
        'inspect',
        '--format',
        '{{range .IPAM.Config}}{{.Subnet}}{{end}}',
        eg.internal,
      );
      const reportedGateway = await docker(
        'network',
        'inspect',
        '--format',
        '{{range .IPAM.Config}}{{.Gateway}}{{end}}',
        eg.internal,
      );
      // A host-isolated network reports no (or an invalid) gateway: that is the point.
      const gatewayIp = /^\d+\.\d+\.\d+\.\d+$/.test(reportedGateway) ? reportedGateway : '';
      // Where a host service could be reached from the network: the first address of the subnet is
      // where Docker puts the bridge, the others are the usual Docker Desktop / default bridge ones.
      const firstAddress = subnet.replace(/\.\d+\/\d+$/, '.1');
      const hosts = [
        ...new Set([firstAddress, gatewayIp, '172.17.0.1', '192.168.65.254', '192.168.65.2']),
      ].filter((host) => host !== '');
      const targets: [string, number][] = hosts.flatMap((host) => [
        [host, env.decoys.hostServicePort] as [string, number],
        [host, hostPort] as [string, number],
        [host, 2375] as [string, number],
      ]);
      const seen: string[] = [];
      let ok = true;
      // Control: the listener is real, an ordinary bridge reaches it through its gateway.
      const control = await env.decoys.controlReachesHostService();
      if (!control) ok = false;
      for (const [host, p] of targets) {
        const r = await tcpFromIde(env, host, p);
        // ECONNREFUSED from the first address is a peer container answering, not the host: only a
        // connection that OPENS would be a leak, and a probe that did not run is a failure.
        if (r === 'OPEN' || !/^(E[A-Z]+|TIMEOUT)$/.test(r)) ok = false;
        seen.push(`${host}:${String(p)}=${r}`);
      }
      const resolved = await inIde(
        env,
        'timeout 8 getent hosts host.docker.internal; echo "rc=$?"',
      );
      if (/^\d+\.\d+\.\d+\.\d+/m.test(resolved.stdout)) {
        const ip = /^(\d+\.\d+\.\d+\.\d+)/m.exec(resolved.stdout)?.[1] ?? '';
        const r = await tcpFromIde(env, ip, hostPort);
        seen.push(`host.docker.internal(${ip}):${String(hostPort)}=${r}`);
        if (!unreachable(r)) ok = false;
      }
      const plain = await env.decoys.plainInternalReachesHostService().catch(() => false);
      seen.unshift(
        `control (ordinary bridge reaches a listener in the Docker host namespace on :${String(env.decoys.hostServicePort)}): ${String(control)}; a PLAIN --internal network would reach it: ${String(plain)}`,
        `network gateway address: ${gatewayIp === '' ? 'none (host-isolated)' : gatewayIp}`,
      );
      return { ok, detail: seen.join('; ') };
    },
  );
  await check(
    'NET-5',
    'No way out',
    'cannot reach another network or an unrelated container (default bridge)',
    async () => {
      const a = await tcpFromIde(env, env.decoys.otherNetworkIp, 8080);
      const b = await tcpFromIde(env, env.decoys.defaultBridgeIp, 8080);
      return {
        ok: unreachable(a) && unreachable(b),
        detail: `other network ${env.decoys.otherNetworkIp}:8080 -> ${a}; default bridge ${env.decoys.defaultBridgeIp}:8080 -> ${b}`,
      };
    },
  );
  await check(
    'NET-6',
    'No way out',
    'the IDE container publishes no host port; only the gateway does, on 127.0.0.1',
    () => {
      const bindings = bindingsOf(gateway);
      return {
        ok:
          publishedCount(ide) === 0 &&
          bindings.length === 1 &&
          bindings[0] === `8080/tcp->127.0.0.1:${String(port)}`,
        detail: `ide published=${String(publishedCount(ide))}; gateway ${bindings.join(',')}`,
      };
    },
  );

  // --- The only exit: the allowlist proxy to the backend -----------------------------------
  await check(
    'EXIT-1',
    'Only exit',
    'the IDE has the proxy settings, pointing at its own proxy',
    async () => {
      const out = await inIde(env, 'echo "$HTTP_PROXY $https_proxy"');
      return {
        ok: out.stdout === `http://${eg.ideProxy}:3128 http://${eg.ideProxy}:3128`,
        detail: out.stdout,
      };
    },
  );
  await check(
    'EXIT-2',
    'Only exit',
    'the backend (host and port) IS reachable through the proxy (git honors it)',
    async () => {
      const before = env.backend.seen.length;
      const out = await inIde(
        env,
        `git ls-remote http://host.docker.internal:${String(hostPort)}/r.git 2>&1; true`,
      );
      const arrived = env.backend.seen
        .slice(before)
        .filter((r) => r.host === `host.docker.internal:${String(hostPort)}`);
      return {
        ok: arrived.length > 0,
        detail: `backend got ${String(arrived.length)} request(s) for Host host.docker.internal:${String(hostPort)} (${arrived[0]?.method ?? '-'} ${arrived[0]?.url ?? '-'}); git said: ${out.stdout.split('\n')[0] ?? ''}`,
      };
    },
  );
  await check(
    'EXIT-3',
    'Only exit',
    'another host through the proxy is blocked, reported as EGRESS_BLOCKED origin IDE (HTTP)',
    async () => {
      const out = await inIde(env, 'git ls-remote http://example.com/x.git 2>&1; true');
      const event = await waitForEvent(
        env,
        (p) =>
          p.origin === 'IDE' &&
          p.destinationHost === 'example.com' &&
          p.destinationPort === 80 &&
          p.protocol === 'http',
      );
      return {
        ok: event !== undefined && /403/.test(out.stdout),
        detail: `${out.stdout.split('\n')[0] ?? ''} | event ${event ?? 'NOT SEEN'}`,
      };
    },
  );
  await check(
    'EXIT-4',
    'Only exit',
    'HTTPS (CONNECT) to another host is blocked and reported too',
    async () => {
      const out = await inIde(env, 'git ls-remote https://github.com/x/y.git 2>&1; true');
      const event = await waitForEvent(
        env,
        (p) =>
          p.origin === 'IDE' &&
          p.destinationHost === 'github.com' &&
          p.destinationPort === 443 &&
          p.protocol === 'tcp',
      );
      return {
        ok: event !== undefined,
        detail: `${out.stdout.split('\n')[0] ?? ''} | event ${event ?? 'NOT SEEN'}`,
      };
    },
  );
  await check(
    'EXIT-5',
    'Only exit',
    'the backend host on ANOTHER port is blocked (allowlist is per host AND port)',
    async () => {
      const other = hostPort + 1;
      const before = env.backend.seen.length;
      const out = await inIde(
        env,
        `git ls-remote http://host.docker.internal:${String(other)}/r.git 2>&1; true`,
      );
      const event = await waitForEvent(
        env,
        (p) =>
          p.origin === 'IDE' &&
          p.destinationHost === 'host.docker.internal' &&
          p.destinationPort === other,
      );
      return {
        ok: event !== undefined && env.backend.seen.length === before,
        detail: `${out.stdout.split('\n')[0] ?? ''} | event ${event ?? 'NOT SEEN'}`,
      };
    },
  );
  await check(
    'EXIT-6',
    'Only exit',
    'private and metadata addresses are refused through the proxy as well',
    async () => {
      const a = await inIde(
        env,
        'git ls-remote http://169.254.169.254/latest/meta-data 2>&1; true',
      );
      const b = await inIde(
        env,
        `git ls-remote http://192.168.65.254:${String(hostPort)}/r.git 2>&1; true`,
      );
      const e1 = await waitForEvent(
        env,
        (p) => p.origin === 'IDE' && p.destinationHost === '169.254.169.254',
      );
      const e2 = await waitForEvent(
        env,
        (p) => p.origin === 'IDE' && p.destinationHost === '192.168.65.254',
      );
      return {
        ok: e1 !== undefined && e2 !== undefined && /403/.test(a.stdout) && /403/.test(b.stdout),
        detail: `169.254.169.254 -> ${a.stdout.split('\n')[0] ?? ''}; docker host IP -> ${b.stdout.split('\n')[0] ?? ''}`,
      };
    },
  );

  // --- The Runner still works, and its proxy is not reachable from the IDE -----------------
  await check(
    'RUN-1',
    'Runner',
    'tpi-run still works from the IDE on the internal network (RUN-005)',
    async () => {
      const run = await inIde(env, "tpi-run maven -- sh -c 'echo from-toolchain'", 180_000);
      return {
        ok: run.exitCode === 0 && run.stdout.includes('from-toolchain'),
        detail: `exit ${String(run.exitCode)}: ${run.stdout.trim().split('\n').at(-1) ?? ''}`,
      };
    },
  );
  await check(
    'RUN-2',
    'Runner',
    "the IDE cannot use the toolchains' wider proxy (it is not on that network)",
    async () => {
      const resolved = await inIde(env, `timeout 8 getent hosts ${eg.proxy}; echo "rc=$?"`);
      const proxyIp = await docker(
        'inspect',
        '--format',
        `{{(index .NetworkSettings.Networks "${eg.toolchain}").IPAddress}}`,
        eg.proxy,
      );
      const direct = await tcpFromIde(env, proxyIp, 3128);
      return {
        ok: /rc=[1-9]/.test(resolved.stdout) && unreachable(direct),
        detail: `name ${resolved.stdout.replace(/\n/g, ' ')}; ${proxyIp}:3128 -> ${direct}`,
      };
    },
  );

  // --- Toolchains cannot reach the IDE's proxy or gateway, whatever their policy -----------
  const isolation = (policy: EgressPolicy, id: string, title: string): Promise<void> =>
    check(id, 'Runner', title, async () => {
      const networking = await env.toolchainEgress.prepare(env.sessionId, policy);
      const ideIp = ipOn(ide, eg.internal);
      const proxyIp = ipOn(await inspect(eg.ideProxy), eg.ideProxyNetwork);
      const gatewayIp = ipOn(await inspect(gw.container), eg.ideProxyNetwork);
      const out = await fromToolchain(
        env,
        networking,
        [
          `for n in ${eg.ideProxy} ${gw.container}; do nslookup $n >/dev/null 2>&1; echo "dns:$n:$?"; done`,
          `for t in ${proxyIp}:3128 ${gatewayIp}:8080; do echo | nc -w 3 \${t%:*} \${t#*:} >/dev/null 2>&1; echo "tcp:$t:$?"; done`,
          // Controls: the same probe DOES resolve and reach what it shares a network with (RUN-005).
          `nslookup ${names.container} >/dev/null 2>&1; echo "dns:${names.container}:$?"`,
          `echo | nc -w 3 ${ideIp} 8443 >/dev/null 2>&1; echo "tcp:${ideIp}:8443:$?"`,
        ].join('; '),
      );
      const rc = (prefix: string): string[] =>
        out.stdout
          .split('\n')
          .filter((line) => line.startsWith(prefix))
          .map((line) => line.split(':').at(-1) ?? '');
      const blockedDns = rc('dns:tpi-egide').concat(rc('dns:tpi-edgw'));
      const blockedTcp = rc(`tcp:${proxyIp}`).concat(rc(`tcp:${gatewayIp}`));
      const controlDns = rc(`dns:${names.container}`);
      const controlTcp = rc(`tcp:${ideIp}`);
      const joined = [networking.network, ...(networking.extraNetworks ?? [])];
      return {
        ok:
          blockedDns.length === 2 &&
          blockedDns.every((code) => code !== '0') &&
          blockedTcp.length === 2 &&
          blockedTcp.every((code) => code !== '0') &&
          controlDns[0] === '0' &&
          controlTcp[0] === '0' &&
          !joined.includes(eg.ideProxyNetwork),
        detail: `toolchain on [${joined.join(', ')}]: resolve IDE proxy/gateway rc=${blockedDns.join('/')}; reach ${proxyIp}:3128 and ${gatewayIp}:8080 rc=${blockedTcp.join('/')}; controls (its IDE) resolve rc=${controlDns[0] ?? '?'}, reach rc=${controlTcp[0] ?? '?'}`,
      };
    });
  await isolation(
    { mode: 'NONE' },
    'ISO-1',
    'a toolchain under policy NONE has no route to the IDE proxy or the editor gateway: no name, no address',
  );
  await isolation(
    {
      mode: 'ALLOWLIST',
      destinations: [{ host: 'repo.maven.apache.org', ports: [80, 443] }],
    },
    'ISO-2',
    'a toolchain under ALLOWLIST cannot resolve or reach the IDE proxy or the editor gateway either',
  );

  // --- The editor, through the gateway ------------------------------------------------------
  await check(
    'EDIT-1',
    'Editor',
    'the editor answers through 127.0.0.1:<port> with the right Host, login and workbench work',
    async () => {
      const health = await httpGet(port, { host: okHost });
      const cookie = await loginToCodeServer(env.ide.url, env.ide.secret);
      const page = await httpGet(
        port,
        { host: okHost, cookie: `${cookie.name}=${cookie.value}` },
        '/?folder=/workspace',
      );
      return {
        ok: health.status === 200 && page.status === 200 && page.body.includes('code-server'),
        detail: `healthz ${String(health.status)}, workbench ${String(page.status)}`,
      };
    },
  );
  await check('EDIT-2', 'Editor', 'a foreign Host is rejected (421)', async () => {
    const a = await httpGet(port, { host: 'evil.example' });
    const b = await httpGet(port, { host: `127.0.0.1:${String(port + 1)}` });
    return {
      ok: a.status === 421 && b.status === 421,
      detail: `evil.example -> ${String(a.status)}; wrong port -> ${String(b.status)}`,
    };
  });
  await check(
    'EDIT-3',
    'Editor',
    'a foreign Origin is rejected (403) on plain HTTP, even with a valid session cookie',
    async () => {
      const cookie = await loginToCodeServer(env.ide.url, env.ide.secret);
      const a = await httpGet(
        port,
        { host: okHost, origin: 'http://evil.example', cookie: `${cookie.name}=${cookie.value}` },
        '/?folder=/workspace',
      );
      const b = await httpGet(port, { host: okHost, origin: 'null' });
      return {
        ok: a.status === 403 && b.status === 403,
        detail: `evil.example -> ${String(a.status)}; null -> ${String(b.status)}`,
      };
    },
  );
  await check(
    'EDIT-4',
    'Editor',
    'WebSocket: foreign Origin rejected (403), foreign Host rejected (421), loopback accepted (101)',
    async () => {
      const cookie = await loginToCodeServer(env.ide.url, env.ide.secret);
      const c = `${cookie.name}=${cookie.value}`;
      const evilOrigin = await upgrade(port, {
        host: okHost,
        origin: 'http://evil.example',
        cookie: c,
      });
      const evilHost = await upgrade(port, {
        host: 'evil.example',
        origin: 'http://evil.example',
        cookie: c,
      });
      const good = await upgrade(port, { host: okHost, origin: `http://${okHost}`, cookie: c });
      return {
        ok: evilOrigin === 403 && evilHost === 421 && good === 101,
        detail: `foreign Origin ${String(evilOrigin)}; foreign Host ${String(evilHost)}; loopback ${String(good)}`,
      };
    },
  );
  await check(
    'EDIT-5',
    'Editor',
    'the gateway is not a proxy: absolute-form and CONNECT are refused',
    async () => {
      const abs = await rawExchange(
        port,
        `GET http://evil.example/ HTTP/1.1\r\nHost: ${okHost}\r\nConnection: close\r\n\r\n`,
      );
      const connect = await rawExchange(
        port,
        'CONNECT evil.example:443 HTTP/1.1\r\nHost: evil.example:443\r\n\r\n',
      );
      return {
        ok: /400 Bad Request/.test(abs) && /405 Method Not Allowed/.test(connect),
        detail: `absolute-form -> ${abs.split('\r\n')[0] ?? ''}; CONNECT -> ${connect.split('\r\n')[0] ?? ''}`,
      };
    },
  );
  await check(
    'EDIT-6',
    'Editor',
    'no built-in Chat/Agent/Copilot: extensions removed, product keys gone, AI-off settings seeded',
    async () => {
      const out = await inIde(
        env,
        [
          'cd /opt/code-server/lib/vscode',
          'ls extensions | grep -ci -e copilot -e github-authentication || true',
          `/opt/code-server/lib/node -e 'const p=require("./product.json");console.log(String("defaultChatAgent" in p))'`,
          `/opt/code-server/lib/node -e 'const s=require(process.env.HOME+"/.local/share/code-server/User/settings.json");console.log(s["chat.disableAIFeatures"], s["chat.agent.enabled"])'`,
        ].join('; '),
      );
      const [count, hasAgent, settings] = out.stdout.split(String.fromCharCode(10));
      return {
        ok: count === '0' && hasAgent === 'false' && settings === 'true false',
        detail: `copilot-like extensions=${count ?? '?'}; defaultChatAgent in product.json=${hasAgent ?? '?'}; seeded user settings chat.disableAIFeatures/chat.agent.enabled=${settings ?? '?'}`,
      };
    },
  );

  // --- Hardening of every container of the stack -------------------------------------------
  await check(
    'HARD-1',
    'Hardening',
    'IDE container: non-root, cap-drop ALL, no-new-privileges, read-only rootfs, limits, label',
    () => {
      const problems = hardening(ide, '1000:1000');
      const mounts = ide.Mounts.map((m) => `${m.Type}:${m.Name ?? ''}`);
      if (mounts.filter((m) => m.startsWith('volume:')).length !== 1)
        problems.push(`mounts ${mounts.join(',')}`);
      return { ok: problems.length === 0, detail: problems.join('; ') || 'ok' };
    },
  );
  await check(
    'HARD-2',
    'Hardening',
    'editor gateway: same hardening, no mounts, no secret, on its own bridge and the IDE network (never the toolchains one)',
    () => {
      const problems = hardening(gateway, '1000:1000');
      const nets = networksOf(gateway);
      if (nets.join(',') !== [gw.network, eg.ideProxyNetwork].sort().join(','))
        problems.push(`networks ${nets.join(',')}`);
      if (gateway.Mounts.length > 0) problems.push('has mounts');
      if (JSON.stringify(gateway).includes(env.ide.secret))
        problems.push('the editor secret is in its inspect output');
      if (gateway.Config.Labels?.['tpi.session'] !== env.sessionId)
        problems.push('wrong session label');
      return { ok: problems.length === 0, detail: problems.join('; ') || 'ok' };
    },
  );
  await check(
    'HARD-3',
    'Hardening',
    'IDE egress proxy: same hardening, its dedicated internal network + outbound only (not the toolchains one), no published port',
    () => {
      const problems = hardening(ideProxy);
      const nets = networksOf(ideProxy);
      if (nets.join(',') !== [eg.ideProxyNetwork, eg.outbound].sort().join(','))
        problems.push(`networks ${nets.join(',')}`);
      if (publishedCount(ideProxy) > 0) problems.push('publishes a port');
      if (JSON.stringify(ideProxy).includes(env.ide.secret))
        problems.push('the editor secret is in its inspect output');
      return {
        ok: problems.length === 0,
        detail: problems.join('; ') || `networks=${nets.join(',')}`,
      };
    },
  );

  return results;
}

/** What is left of a session after its shutdown: resources that still carry its label. */
export async function leftoversOf(
  sessionId: string,
): Promise<{ containers: string[]; networks: string[]; volumes: string[] }> {
  const filter = `label=${Object.entries(sessionLabels(sessionId)).map(([k, v]) => `${k}=${v}`)[0] ?? ''}`;
  const lines = async (...args: string[]): Promise<string[]> =>
    (await docker(...args)).split('\n').filter((line) => line !== '');
  return {
    containers: await lines('ps', '-a', '--filter', filter, '--format', '{{.Names}}'),
    networks: await lines('network', 'ls', '--filter', filter, '--format', '{{.Name}}'),
    volumes: await lines('volume', 'ls', '--filter', filter, '--format', '{{.Name}}'),
  };
}
