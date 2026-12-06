/**
 * Integration test of the egress control (RUN-015, CON-110) against a REAL daemon, the REAL
 * `tpi-egress-proxy` image and the REAL pinned Maven toolchain image: an `--internal` session
 * network, an allowlist proxy as the only way out, denials reported as `EGRESS_BLOCKED`.
 *
 * It skips cleanly when no daemon answers or the proxy image cannot be built/resolved
 * (`npm run egress:build`); the tests that need the internet (Maven Central) skip when it is
 * unreachable. Run it with `npm run test:integration`.
 *
 * Safety: the session ids are unique per run, every resource carries them, teardown removes only
 * what carries them.
 */
import { randomBytes } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { parseStack, type EgressBlockedEvent } from '@tpi/contracts';
import {
  createSessionResourceCleaner,
  createServiceSupervisor,
  deriveEgressPolicy,
  serviceForwarderNetworkName,
  workspaceVolumeLabels,
  type ContainerEnginePort,
  type EgressGatewayPort,
  type LogChunk,
  type ToolchainExecutorPort,
} from '@tpi/core';
import { MAVEN_IMAGE } from '../example-stack';
import { createDevIdeImageSource } from './dev-ide-image';
import { createDockerEgressGateway, egressResourceNames } from './docker-egress-gateway';
import { EGRESS_PROXY_MEMORY_MB } from './egress-proxy-channel';
import { createDockerEngine } from './docker-engine';
import { createDockerProbe } from './docker-probe';
import { ideResourceNames } from './docker-ide-provider';
import { createDockerToolchainExecutor } from './docker-toolchain-executor';
import { decodeOutput, runCommand } from './exec';
import { docker } from '../../../scripts/support/docker-cli';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const egressImage = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/egress-proxy',
  tag: 'tpi-egress-proxy:dev',
  label: 'egress proxy',
  buildCommand: 'npm run egress:build',
  buildIfMissing: true,
});
const imageReady = reachable
  ? await egressImage.resolve().then(
      () => true,
      () => false,
    )
  : false;

async function mavenCentralReachable(): Promise<boolean> {
  try {
    const response = await fetch('https://repo.maven.apache.org/maven2/', {
      method: 'HEAD',
      signal: AbortSignal.timeout(5_000),
    });
    return response.ok;
  } catch {
    return false;
  }
}
const online = imageReady ? await mavenCentralReachable() : false;

const engine: ContainerEnginePort = createDockerEngine(deps);
const mavenPresent = imageReady ? await engine.hasImage(MAVEN_IMAGE).catch(() => false) : false;
// Without the Maven image the executor would have to pull it, which needs the internet.
const ready = imageReady && (mavenPresent || online);
if (!ready) {
  console.warn(
    '[integration] No Docker daemon, no egress proxy image or no Maven image: skipping the egress tests.',
  );
} else if (!online) {
  console.warn('[integration] Maven Central is unreachable: skipping the tests that download.');
}

const run = randomBytes(3).toString('hex');
const sessionId = `tpieg${run}`;
const noneSessionId = `tpien${run}`;
const events: EgressBlockedEvent[] = [];
const names = egressResourceNames(sessionId);

const stack = (() => {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'maven',
        image: MAVEN_IMAGE,
        workdir: '/workspace',
        kinds: ['BUILD', 'RUN', 'TEST'],
        limits: { cpus: 2, memoryMb: 1536, timeoutSec: 600, pids: 512 },
      },
    ],
    network: { egress: 'ALLOWLIST', hosts: [] },
  });
  if (!parsed.ok) throw new Error('bad stack fixture');
  return parsed.value;
})();
const toolchain = (() => {
  const found = stack.toolchains[0];
  if (found === undefined) throw new Error('bad stack fixture');
  return found;
})();
const allowlist = deriveEgressPolicy(stack.network);
const none = deriveEgressPolicy({ egress: 'NONE', hosts: [] });

type Inspected = Record<string, unknown>;
const inspect = async (ref: string): Promise<Inspected> =>
  (JSON.parse(await docker('inspect', ref)) as Inspected[])[0] ?? {};

const lines = (text: string): string[] => text.split('\n').filter((line) => line !== '');

async function waitFor<T>(
  what: string,
  probe: () => T | undefined,
  timeoutMs = 20_000,
): Promise<T> {
  const deadline = Date.now() + timeoutMs;
  for (;;) {
    const value = probe();
    if (value !== undefined) return value;
    if (Date.now() > deadline) throw new Error(`timed out waiting for ${what}`);
    await new Promise((resolve) => setTimeout(resolve, 100));
  }
}

describe.skipIf(!ready)('Egress control of the toolchain containers (real daemon)', () => {
  let gateway: EgressGatewayPort;
  let executor: ToolchainExecutorPort;
  let counter = 0;

  /** Runs one command in a toolchain container of `session` and returns what it printed. */
  async function inToolchain(
    script: string,
    options: { session?: string; policy?: typeof allowlist; cwd?: string; shell?: string } = {},
  ): Promise<{ exitCode: number; output: string; runId: string }> {
    const runId = `r${String((counter += 1))}`;
    let output = '';
    const execution = await executor.start(
      {
        sessionId: options.session ?? sessionId,
        runId,
        kind: 'BUILD',
        toolchain,
        command: [options.shell ?? 'sh', '-c', script],
        workdir: options.cwd ?? '/workspace',
        egress: options.policy ?? allowlist,
        services: stack.services,
        ports: stack.ports,
      },
      (chunk: LogChunk) => {
        output += chunk.text;
      },
    );
    const outcome = await execution.finished;
    return { exitCode: outcome.exitCode, output, runId };
  }

  beforeAll(async () => {
    gateway = createDockerEgressGateway({
      engine,
      image: egressImage,
      schedule: (callback, delayMs) => {
        const timer = setTimeout(callback, delayMs);
        return () => {
          clearTimeout(timer);
        };
      },
      onEvent: (event) => events.push(event),
      windowMs: 1_000,
    });
    executor = createDockerToolchainExecutor({
      engine,
      egress: gateway,
      // This suite declares no services and no ports; the supervisor is present but never used.
      services: createServiceSupervisor({
        engine,
        clock: { monotonicMs: () => Date.now() },
        schedule: (callback, delayMs) => {
          const timer = setTimeout(callback, delayMs);
          return () => {
            clearTimeout(timer);
          };
        },
        internalNetwork: (id) => egressResourceNames(id).internal,
        forwarderNetwork: serviceForwarderNetworkName,
        forwarderImage: () => egressImage.resolve(),
      }),
    });
    // The workspace volume the toolchains mount (the IDE normally creates it), writable by the student.
    for (const id of [sessionId, noneSessionId]) {
      const workspace = ideResourceNames(id).workspace;
      await engine.createVolume({ name: workspace, labels: workspaceVolumeLabels(id) });
      await docker(
        'run',
        '--rm',
        '--user',
        '0',
        '--network',
        'none',
        '--volume',
        `${workspace}:/w`,
        '--entrypoint',
        'chown',
        MAVEN_IMAGE,
        '1000:1000',
        '/w',
      );
    }
  }, 300_000);

  afterAll(async () => {
    const cleaner = createSessionResourceCleaner(engine);
    for (const id of [sessionId, noneSessionId]) {
      await gateway.shutdown(id).catch(() => undefined);
      await cleaner.cleanup(id).catch(() => undefined);
      await engine.removeVolume(ideResourceNames(id).workspace).catch(() => undefined);
    }
  }, 120_000);

  it.skipIf(!online)(
    'lets a toolchain reach Maven Central through the proxy, over https and http (RUN-015 baseline)',
    async () => {
      const result = await inToolchain(
        [
          'curl -sS -m 30 -I -o /dev/null -w "https=%{http_code}\\n" https://repo.maven.apache.org/maven2/junit/junit/4.13.2/junit-4.13.2.pom',
          'curl -sS -m 30 -I -o /dev/null -w "http=%{http_code}\\n" http://repo.maven.apache.org/maven2/',
        ].join('; '),
      );
      expect(result.output).toMatch(/https=200/);
      expect(result.output).toMatch(/http=(200|301)/);
      // Allowed traffic is not an incident.
      expect(events.filter((e) => e.payload.destinationHost === 'repo.maven.apache.org')).toEqual(
        [],
      );
    },
    120_000,
  );

  it.skipIf(!online)(
    'still builds a Maven project through the proxy, downloading from Maven Central (RUN-015)',
    async () => {
      const sample = join('images', 'ide', 'samples', 'hello-maven');
      const files = [
        'pom.xml',
        'src/main/java/ar/edu/utn/tpi/sample/Greeter.java',
        'src/test/java/ar/edu/utn/tpi/sample/GreeterTest.java',
      ];
      // The toolchain is the only thing that can write the workspace here: decode the files in it.
      const writes = files.map((file) => {
        const content = readFileSync(join(sample, file)).toString('base64');
        const target = `/workspace/hello-maven/${file}`;
        return `mkdir -p "$(dirname ${target})" && echo ${content} | base64 -d > ${target}`;
      });
      const written = await inToolchain(writes.join(' && '));
      expect(written.exitCode).toBe(0);

      const before = events.length;
      const build = await inToolchain('mvn -B test', { cwd: '/workspace/hello-maven' });
      expect(build.output).toContain('Tests run: 2, Failures: 0, Errors: 0, Skipped: 0');
      expect(build.output).toContain('BUILD SUCCESS');
      expect(build.exitCode).toBe(0);
      // Maven only talked to Maven Central: nothing was blocked.
      expect(events.slice(before)).toEqual([]);
    },
    420_000,
  );

  it('blocks a host that is not allowed and reports EGRESS_BLOCKED with host, port and count (CON-110)', async () => {
    const before = events.length;
    const result = await inToolchain(
      [
        // HTTPS (CONNECT) three times, plain HTTP once, and a different host once.
        'for i in 1 2 3; do curl -sS -m 10 -I -o /dev/null https://example.com 2>&1 | head -1; done',
        'curl -sS -m 10 -I -o /dev/null -w "http=%{http_code}\\n" http://example.org/ 2>&1 | tail -1',
        'curl -sS -m 10 -I -o /dev/null https://api.github.com 2>&1 | head -1',
      ].join('; '),
    );
    expect(result.output).toMatch(/CONNECT tunnel failed, response 403/);
    expect(result.output).toContain('http=403');

    // Wait until every destination is reported and the three blocked attempts are counted: the
    // proxy accumulates the suppressed attempts per second and the app sums them per window.
    await waitFor('the EGRESS_BLOCKED events', () => {
      const seen = events.slice(before).map((e) => e.payload);
      const has = (host: string, port: number): boolean =>
        seen.some((p) => p.destinationHost === host && p.destinationPort === port);
      const exampleComTotal = seen
        .filter((p) => p.destinationHost === 'example.com')
        .reduce((sum, p) => sum + p.count, 0);
      return has('example.org', 80) && has('api.github.com', 443) && exampleComTotal >= 3
        ? true
        : undefined;
    });
    const mine = events.slice(before).map((e) => e.payload);
    const exampleCom = mine.find((p) => p.destinationHost === 'example.com');
    expect(exampleCom).toMatchObject({
      origin: 'RUNNER',
      runId: result.runId,
      destinationHost: 'example.com',
      destinationPort: 443,
      protocol: 'tcp',
    });
    const exampleComTotal = mine
      .filter((p) => p.destinationHost === 'example.com')
      .reduce((sum, p) => sum + p.count, 0);
    expect(exampleComTotal).toBe(3);
    expect(mine).toContainEqual({
      origin: 'RUNNER',
      runId: result.runId,
      destinationHost: 'example.org',
      destinationPort: 80,
      protocol: 'http',
      count: 1,
    });
    expect(mine).toContainEqual({
      origin: 'RUNNER',
      runId: result.runId,
      destinationHost: 'api.github.com',
      destinationPort: 443,
      protocol: 'tcp',
      count: 1,
    });
    // The payload carries where the connection was headed, nothing else.
    for (const payload of mine) {
      expect(Object.keys(payload).sort()).toEqual(
        ['count', 'destinationHost', 'destinationPort', 'origin', 'protocol', 'runId'].sort(),
      );
    }
  }, 120_000);

  it('does not let a port other than 80/443 through, even to an allowed host', async () => {
    const before = events.length;
    const result = await inToolchain(
      'curl -sS -m 10 -I -o /dev/null https://repo.maven.apache.org:8443/ 2>&1 | head -1',
    );
    expect(result.output).toMatch(/CONNECT tunnel failed, response 403/);
    await waitFor('the port denial', () =>
      events.slice(before).find((e) => e.payload.destinationPort === 8443),
    );
  }, 60_000);

  it('has no route out for traffic that ignores the proxy: raw IP, raw DNS, no-proxy curl (RUN-015)', async () => {
    const result = await inToolchain(
      [
        'echo "default-routes=$(awk \'$2 == "00000000"\' /proc/net/route | wc -l)"',
        'curl -sS -m 6 --noproxy "*" https://1.1.1.1 -o /dev/null 2>&1 | head -1; echo "ip-rc=${PIPESTATUS[0]}"',
        'curl -sS -m 6 --noproxy "*" https://repo.maven.apache.org -o /dev/null 2>&1 | head -1',
        'getent hosts example.com; echo "dns-rc=$?"',
        'getent hosts repo.maven.apache.org; echo "dns-allowed-rc=$?"',
        'timeout 6 bash -c "exec 3<>/dev/tcp/1.1.1.1/443" 2>&1 | head -1; echo "tcp-rc=${PIPESTATUS[0]}"',
        'timeout 6 bash -c "exec 3<>/dev/udp/8.8.8.8/53" 2>&1 | head -1; echo "udp-rc=${PIPESTATUS[0]}"',
        'env -u HTTPS_PROXY -u https_proxy curl -sS -m 6 https://repo.maven.apache.org -o /dev/null 2>&1 | head -1',
      ].join('\n'),
      { shell: 'bash' },
    );
    expect(result.output).toContain('default-routes=0');
    // A raw IP: no route.
    expect(result.output).toMatch(/Failed to connect to 1\.1\.1\.1|Network is unreachable/);
    expect(result.output).toMatch(/ip-rc=(?!0)\d+/);
    // The names do not resolve at all: no external DNS, so nothing can be exfiltrated through it.
    expect(result.output).toMatch(/Could not resolve host: repo\.maven\.apache\.org/);
    expect(result.output).toContain('dns-rc=2');
    expect(result.output).toContain('dns-allowed-rc=2');
    expect(result.output).toMatch(/tcp-rc=(?!0)\d+/);
    expect(result.output).not.toContain('sent');
    expect(result.output).toMatch(/udp-rc=(?!0)\d+/);
    // Without the proxy variables even an allowed host is unreachable: the proxy is the only way.
    expect(result.output.trim().split('\n').at(-1)).toMatch(/Could not resolve host/);
  }, 120_000);

  it('gives egress NONE no route at all, not even through a proxy (RUN-015)', async () => {
    const networking = await gateway.prepare(noneSessionId, none);
    expect(networking).toEqual({ network: egressResourceNames(noneSessionId).internal });
    // No proxy and no outbound network exist for this session.
    const containers = lines(
      await docker(
        'ps',
        '-a',
        '--filter',
        `label=tpi.session=${noneSessionId}`,
        '--format',
        '{{.Names}}',
      ),
    );
    expect(containers).toEqual([]);
    const nets = lines(
      await docker(
        'network',
        'ls',
        '--filter',
        `label=tpi.session=${noneSessionId}`,
        '--format',
        '{{.Name}}',
      ),
    );
    expect(nets).toEqual([egressResourceNames(noneSessionId).internal]);

    const proxyOfSessionA = `http://${names.proxy}:3128`;
    const result = await inToolchain(
      [
        'echo "proxy-env=$(env | grep -ci proxy)"',
        'curl -sS -m 6 https://repo.maven.apache.org -o /dev/null 2>&1 | head -1',
        `curl -sS -m 6 -x ${proxyOfSessionA} https://repo.maven.apache.org -o /dev/null 2>&1 | head -1`,
        'curl -sS -m 6 --noproxy "*" https://1.1.1.1 -o /dev/null 2>&1 | head -1',
        'echo "maven-args=$MAVEN_ARGS"',
      ].join('; '),
      { session: noneSessionId, policy: none },
    );
    expect(result.output).toContain('proxy-env=0');
    expect(result.output).toMatch(/Could not resolve host: repo\.maven\.apache\.org/);
    // Another session's proxy cannot even be resolved from here (RUN-015: no reaching other sessions).
    expect(result.output).toMatch(/Could not resolve proxy: tpi-egress-/);
    expect(result.output).toMatch(/Failed to connect to 1\.1\.1\.1|Network is unreachable/);
    expect(result.output).toContain('maven-args=--no-transfer-progress\n');
  }, 120_000);

  it('keeps the proxy unreachable from outside the session network and publishes no host port', async () => {
    await gateway.prepare(sessionId, allowlist);
    const proxy = await inspect(names.proxy);
    const host = proxy['HostConfig'] as Inspected;
    const config = proxy['Config'] as Inspected;
    const settings = proxy['NetworkSettings'] as Inspected;

    // No published port, nothing bound on the host.
    expect(host['PortBindings'] ?? {}).toEqual({});
    const ports = (settings['Ports'] ?? {}) as Record<string, unknown>;
    expect(Object.values(ports).filter((binding) => binding !== null)).toEqual([]);
    // Hardening (the same envelope as every other session container).
    expect(config['User']).toBe('1000:1000');
    expect(host['CapDrop']).toContain('ALL');
    expect(host['CapAdd']).toBeNull();
    expect(JSON.stringify(host['SecurityOpt'])).toContain('no-new-privileges');
    expect(host['Privileged']).toBe(false);
    expect(host['ReadonlyRootfs']).toBe(true);
    expect(host['Memory']).toBe(EGRESS_PROXY_MEMORY_MB * 1024 * 1024);
    expect(host['PidsLimit']).toBe(64);
    expect(config['Labels']).toMatchObject({
      'tpi.session': sessionId,
      'tpi.role': 'egress-proxy',
    });
    expect(JSON.stringify(proxy)).not.toMatch(/docker\.sock|pid=host/);
    // The allowlist is a read-only file, not environment.
    const env = (config['Env'] ?? []) as string[];
    expect(env.join('\n')).not.toMatch(/repo\.maven|policy|allow/i);
    const mounts = proxy['Mounts'] as {
      Type: string;
      Name?: string;
      Destination: string;
      RW: boolean;
    }[];
    expect(mounts.map((m) => `${m.Type}:${m.Name}:${m.Destination}:${String(m.RW)}`)).toEqual([
      `volume:${names.config}:/etc/egress:false`,
    ]);
    // Exactly two networks: the one it shares with the toolchains ONLY (the IDE is not on it) and
    // its own way out.
    const networks = Object.keys(settings['Networks'] as Record<string, unknown>).sort();
    expect(networks).toEqual([names.toolchain, names.outbound].sort());

    for (const [name, internal] of [
      [names.internal, true],
      [names.toolchain, true],
      [names.outbound, false],
    ] as const) {
      expect((await inspect(name))['Internal'], name).toBe(internal);
    }

    // From a container on ANOTHER network (the default bridge) the proxy cannot be reached...
    const address = (settings['Networks'] as Record<string, { IPAddress: string }>)[names.toolchain]
      ?.IPAddress;
    expect(address).toMatch(/^\d+\.\d+\.\d+\.\d+$/);
    const outsider = await runCommand(
      'docker',
      [
        'run',
        '--rm',
        '--network',
        'bridge',
        '--entrypoint',
        'bash',
        MAVEN_IMAGE,
        '-c',
        `timeout 6 bash -c 'exec 3<>/dev/tcp/${address ?? ''}/3128' && echo REACHED || echo unreachable`,
      ],
      { timeoutMs: 60_000 },
    );
    expect(decodeOutput(outsider.stdout)).toContain('unreachable');
    // ...and from another session's toolchain neither (separate internal networks).
    const otherSession = await inToolchain(
      `timeout 6 bash -c 'exec 3<>/dev/tcp/${address ?? ''}/3128' && echo REACHED || echo unreachable`,
      { session: noneSessionId, policy: none, shell: 'bash' },
    );
    expect(otherSession.output).toContain('unreachable');
    // Positive control: a toolchain of the session does reach it.
    const own = await inToolchain(
      `timeout 6 bash -c 'exec 3<>/dev/tcp/${address ?? ''}/3128' && echo REACHED || echo unreachable`,
      { shell: 'bash' },
    );
    expect(own.output).toContain('REACHED');
  }, 180_000);

  it('hardens the toolchain container itself and keeps it on internal networks only (RUN-004, RUN-015)', async () => {
    const runId = `r${String((counter += 1))}`;
    const execution = await executor.start(
      {
        sessionId,
        runId,
        kind: 'BUILD',
        toolchain,
        command: ['sleep', '30'],
        workdir: '/workspace',
        egress: allowlist,
        services: stack.services,
        ports: stack.ports,
      },
      () => undefined,
    );
    try {
      const name = `tpi-run-${sessionId}-${runId}`;
      const c = await inspect(name);
      const host = c['HostConfig'] as Inspected;
      const settings = c['NetworkSettings'] as Inspected;
      // The session internal network (where the IDE reaches it by alias, RUN-005) and the one it
      // shares with its proxy: both --internal, never a regular network.
      expect(Object.keys(settings['Networks'] as Record<string, unknown>).sort()).toEqual(
        [names.internal, names.toolchain].sort(),
      );
      expect(host['NetworkMode']).toBe(names.internal);
      expect(host['CapDrop']).toContain('ALL');
      expect(host['ReadonlyRootfs']).toBe(true);
      const env = ((c['Config'] as Inspected)['Env'] ?? []) as string[];
      expect(env).toContain(`HTTPS_PROXY=http://${names.proxy}:3128`);
      const mounts = c['Mounts'] as { Name?: string; Destination: string; RW: boolean }[];
      expect(
        mounts.filter((m) => m.Destination === '/etc/tpi-egress').map((m) => [m.Name, m.RW]),
      ).toEqual([[names.config, false]]);
    } finally {
      await execution.kill();
      await execution.finished.catch(() => undefined);
    }
  }, 120_000);

  it('removes every egress resource of the session on cleanup (RUN-013)', async () => {
    const cleaner = createSessionResourceCleaner(engine);
    for (const id of [sessionId, noneSessionId]) {
      await gateway.shutdown(id);
      const report = await cleaner.cleanup(id);
      expect(report.failures).toEqual([]);
      await engine.removeVolume(ideResourceNames(id).workspace);

      const filter = `label=tpi.session=${id}`;
      expect(lines(await docker('ps', '-a', '--filter', filter, '--format', '{{.Names}}'))).toEqual(
        [],
      );
      expect(
        lines(await docker('network', 'ls', '--filter', filter, '--format', '{{.Name}}')),
      ).toEqual([]);
      expect(
        lines(await docker('volume', 'ls', '--filter', filter, '--format', '{{.Name}}')),
      ).toEqual([]);
    }
    // Both the internal and the outbound network are gone by name too.
    const remaining = lines(await docker('network', 'ls', '--format', '{{.Name}}'));
    expect(remaining.filter((name) => name.includes(run))).toEqual([]);
  }, 120_000);
});
