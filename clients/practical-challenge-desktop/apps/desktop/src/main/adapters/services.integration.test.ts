/**
 * Integration test of the declared services and their published ports (RUN-005, RUN-006, RUN-010,
 * RUN-013) against a REAL daemon: the REAL `tpi-editor-gateway` image plays the declared service
 * (its bundled node listens on 8080), a REAL Maven toolchain resolves the service alias inside the
 * session `--internal` network, and the app-owned forwarder publishes only the declared host port
 * on loopback.
 *
 * It skips cleanly when no daemon answers, when a dev image cannot be resolved or when the pinned
 * Maven image is neither local nor pullable. Run it with `npm run test:integration`.
 *
 * Safety: every session id is unique per run, every resource carries it, teardown removes only what
 * carries it.
 */
import { randomBytes } from 'node:crypto';
import net from 'node:net';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { parseStack, type PortMapping, type Stack, type StackService } from '@tpi/contracts';
import {
  createSessionResourceCleaner,
  deriveEgressPolicy,
  serviceContainerName,
  serviceForwarderContainerName,
  serviceForwarderNetworkName,
  sessionLabels,
  workspaceVolumeLabels,
  type ContainerEnginePort,
  type EgressGatewayPort,
  type LogChunk,
  type ServiceSupervisorPort,
  type ToolchainExecutorPort,
} from '@tpi/core';
import { MAVEN_IMAGE } from '../example-stack';
import { createDevIdeImageSource } from './dev-ide-image';
import { createDockerEgressGateway, egressResourceNames } from './docker-egress-gateway';
import { createDockerEngine } from './docker-engine';
import { createDockerProbe } from './docker-probe';
import { ideResourceNames } from './docker-ide-provider';
import { createDockerServiceSupervisor } from './docker-service-supervisor';
import { createDockerToolchainExecutor } from './docker-toolchain-executor';
import { runCommand } from './exec';
import { findFreeLoopbackPort } from './loopback-port';
import { docker } from '../../../scripts/support/docker-cli';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();

const gatewayImage = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/editor-gateway',
  tag: 'tpi-editor-gateway:dev',
  label: 'editor gateway',
  buildCommand: 'npm run editor-gateway:build',
  buildIfMissing: true,
});
const proxyImage = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/egress-proxy',
  tag: 'tpi-egress-proxy:dev',
  label: 'egress proxy',
  buildCommand: 'npm run egress:build',
  buildIfMissing: true,
});

async function resolveOrUndefined(
  source: ReturnType<typeof createDevIdeImageSource>,
): Promise<string | undefined> {
  return source.resolve().then(
    (reference) => reference,
    () => undefined,
  );
}

const engine: ContainerEnginePort = createDockerEngine(deps);
const [serviceImage, forwarderImage] = reachable
  ? await Promise.all([resolveOrUndefined(gatewayImage), resolveOrUndefined(proxyImage)])
  : [undefined, undefined];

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
const mavenPresent =
  reachable && serviceImage !== undefined
    ? await engine.hasImage(MAVEN_IMAGE).catch(() => false)
    : false;
const online = reachable ? await mavenCentralReachable() : false;
const ready =
  reachable &&
  serviceImage !== undefined &&
  forwarderImage !== undefined &&
  (mavenPresent || online);
if (!ready) {
  console.warn(
    '[integration] No Docker daemon, no dev images or no Maven image: skipping the services tests.',
  );
}

const run = randomBytes(3).toString('hex');
const sessionA = `tpisv${run}a`;
const sessionB = `tpisv${run}b`;
const sessionC = `tpisv${run}c`;
const sessionD = `tpisv${run}d`;
const sessionE = `tpisv${run}e`;
const sessionIds = [sessionA, sessionB, sessionC, sessionD, sessionE] as const;

/** The IDE image (built by the integration globalSetup): used to prove alias resolution there. */
const ideProbeImage = reachable
  ? await createDevIdeImageSource({
      run: runCommand,
      contextDir: 'images/ide',
      tag: 'tpi-ide:dev',
      label: 'IDE',
      buildCommand: 'npm run ide:build',
      buildIfMissing: false,
    })
      .resolve()
      .catch(() => undefined)
  : undefined;
if (reachable && ideProbeImage === undefined) {
  console.warn('[integration] No IDE image: skipping the in-IDE alias resolution check.');
}

/** `redis:7.4-alpine` declares `VOLUME /data`: the image that proves anonymous volumes are removed. */
const redisImage = reachable
  ? await docker('image', 'inspect', '--format', '{{index .RepoDigests 0}}', 'redis:7.4-alpine')
      .then((value) => value.trim())
      .catch(() => undefined)
  : undefined;
if (reachable && (redisImage === undefined || redisImage === '')) {
  console.warn('[integration] No redis:7.4-alpine image: skipping the ephemeral-volume check.');
}

/** A declared service that never becomes healthy within its own configured timeout. */
const healthTimeoutSec = 2;

const schedule = (callback: () => void, delayMs: number): (() => void) => {
  const timer = setTimeout(callback, delayMs);
  return () => {
    clearTimeout(timer);
  };
};

/** The `tpi-editor-gateway` image as a declared service: its bundled node listens on 8080. */
const serviceEnv = (publicPort: number): Record<string, string> => ({
  TPI_GATEWAY_LISTEN_PORT: '8080',
  TPI_GATEWAY_PUBLIC_PORT: String(publicPort),
  TPI_GATEWAY_UPSTREAM_HOST: '127.0.0.1',
  TPI_GATEWAY_UPSTREAM_PORT: '9',
});

const declaredService = (alias: string, publicPort: number): StackService => ({
  alias,
  image: serviceImage ?? MAVEN_IMAGE,
  env: serviceEnv(publicPort),
  ports: [8080],
  health: { cmd: 'nc -z 127.0.0.1 8080', timeoutSec: 30 },
  limits: { cpus: 0.5, memoryMb: 256 },
});

/** A declared service whose own port (6379) has NO `stack.ports` entry: it must not be published. */
const cacheService: StackService = {
  alias: 'cache',
  image: serviceImage ?? MAVEN_IMAGE,
  env: serviceEnv(8080),
  ports: [6379],
  health: { cmd: 'nc -z 127.0.0.1 8080', timeoutSec: 30 },
  limits: { cpus: 0.5, memoryMb: 256 },
};

const stackFor = (services: readonly StackService[], ports: readonly PortMapping[]): Stack => {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'maven',
        image: MAVEN_IMAGE,
        workdir: '/workspace',
        kinds: ['BUILD', 'RUN', 'TEST'],
        limits: { cpus: 2, memoryMb: 1536, timeoutSec: 120, pids: 512 },
      },
    ],
    services,
    ports,
    network: { egress: 'NONE', hosts: [] },
  });
  if (!parsed.ok) throw new Error(`bad stack fixture: ${JSON.stringify(parsed.error.issues)}`);
  return parsed.value;
};

const withHostPort = (hostPort: number): PortMapping => ({
  name: 'web',
  containerPort: 8080,
  hostPort,
  protocol: 'tcp',
});

type Inspected = Record<string, unknown>;
const inspect = async (ref: string): Promise<Inspected> =>
  (JSON.parse(await docker('inspect', ref)) as Inspected[])[0] ?? {};

describe.skipIf(!ready)('Services and published ports (real daemon)', () => {
  let gateway: EgressGatewayPort;
  let supervisor: ServiceSupervisorPort;
  let executor: ToolchainExecutorPort;
  let cleaner: ReturnType<typeof createSessionResourceCleaner>;

  const stacks = new Map<string, Stack>();
  const heldServers: net.Server[] = [];

  const stackOf = (sessionId: string): Stack => {
    const stack = stacks.get(sessionId);
    if (stack === undefined) throw new Error(`no stack fixture for ${sessionId}`);
    return stack;
  };

  const holdLoopbackPort = (): Promise<number> =>
    new Promise((resolve, reject) => {
      const server = net.createServer();
      server.once('error', reject);
      server.listen({ host: '127.0.0.1', port: 0 }, () => {
        const address = server.address();
        if (address === null || typeof address === 'string') {
          reject(new Error('could not determine the held port'));
          return;
        }
        heldServers.push(server);
        resolve(address.port);
      });
    });

  /** Runs one command in a toolchain of `session` with the services of its stack. */
  async function inToolchain(sessionId: string, script: string) {
    const stack = stackOf(sessionId);
    const toolchain = stack.toolchains[0];
    if (toolchain === undefined) throw new Error('bad stack fixture');
    let output = '';
    const runId = `r-${randomBytes(3).toString('hex')}`;
    const execution = await executor.start(
      {
        sessionId,
        runId,
        kind: 'BUILD',
        toolchain,
        command: ['bash', '-c', script],
        workdir: '/workspace',
        egress: deriveEgressPolicy(stack.network),
        services: stack.services,
        ports: stack.ports,
      },
      (chunk: LogChunk) => {
        output += chunk.text;
      },
    );
    const outcome = await execution.finished;
    return { output, exitCode: outcome.exitCode };
  }

  let hostPortA = 0;
  /** Anonymous volumes of session E's service, captured to prove cleanup takes them along. */
  const ephemeralVolumes: string[] = [];

  beforeAll(async () => {
    gateway = createDockerEgressGateway({
      engine,
      image: proxyImage,
      schedule,
      onEvent: () => undefined,
      windowMs: 1_000,
    });
    supervisor = createDockerServiceSupervisor({
      engine,
      image: proxyImage,
      clock: { monotonicMs: () => Date.now() },
      schedule,
      healthPollIntervalMs: 250,
    });
    executor = createDockerToolchainExecutor({ engine, egress: gateway, services: supervisor });
    cleaner = createSessionResourceCleaner(engine);

    hostPortA = await findFreeLoopbackPort(0);
    // The service's gateway checks `Host`; its public port is the host port it is published on.
    stacks.set(
      sessionA,
      stackFor([declaredService('dba', hostPortA), cacheService], [withHostPort(hostPortA)]),
    );
    stacks.set(sessionB, stackFor([declaredService('dbb', 8080)], []));
    stacks.set(
      sessionC,
      stackFor(
        [
          {
            alias: 'slow',
            image: serviceImage ?? MAVEN_IMAGE,
            env: serviceEnv(8080),
            ports: [8080],
            health: { cmd: 'false', timeoutSec: healthTimeoutSec },
            limits: { cpus: 0.5, memoryMb: 256 },
          },
        ],
        [],
      ),
    );
    stacks.set(
      sessionD,
      stackFor([declaredService('dbd', 8080)], [withHostPort(await findFreeLoopbackPort(0))]),
    );
    if (redisImage !== undefined && redisImage !== '') {
      // A REAL challenge image that declares `VOLUME /data`: Docker creates an anonymous volume.
      stacks.set(
        sessionE,
        stackFor(
          [
            {
              alias: 'cache',
              image: redisImage,
              env: {},
              ports: [6379],
              health: { cmd: 'redis-cli ping', timeoutSec: 30 },
              limits: { cpus: 0.5, memoryMb: 256 },
            },
          ],
          [],
        ),
      );
    }

    // The workspace volumes the toolchains mount (the IDE normally creates them).
    for (const id of sessionIds) {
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
    for (const server of heldServers) server.close();
    for (const id of sessionIds) {
      await gateway.shutdown(id).catch(() => undefined);
      await cleaner.cleanup(id).catch(() => undefined);
      await engine.removeVolume(ideResourceNames(id).workspace).catch(() => undefined);
    }
  }, 180_000);

  it('starts the declared service and lets a toolchain reach it by alias inside the session network (RUN-005, RUN-010)', async () => {
    const result = await inToolchain(
      sessionA,
      [
        'getent hosts dba',
        'bash -c "exec 3<>/dev/tcp/dba/8080" && echo PORT_OPEN || echo PORT_CLOSED',
      ].join('; '),
    );
    expect(result.output).toMatch(/dba/);
    expect(result.output).toMatch(/PORT_OPEN/);

    // The service sits only on the session internal network and publishes nothing itself (RUN-005).
    const service = await inspect(serviceContainerName(sessionA, 'dba'));
    const serviceNetworks = (service['NetworkSettings'] as Inspected)['Networks'] as Inspected;
    expect(Object.keys(serviceNetworks)).toEqual([egressResourceNames(sessionA).internal]);
    // RUN-010 ephemerality: a service mounts no host path and no named volume.
    expect(service['Mounts']).toEqual([]);
    expect((service['HostConfig'] as Inspected)['Binds'] ?? null).toBeNull();

    // The service has no route out (RUN-015): its network is internal-only.
    const egress = await docker(
      'exec',
      serviceContainerName(sessionA, 'dba'),
      'node',
      '-e',
      "fetch('http://1.1.1.1', {signal: AbortSignal.timeout(4000)}).then(() => console.log('REACHED')).catch(() => console.log('BLOCKED'))",
    );
    expect(egress).toContain('BLOCKED');
  }, 180_000);

  it.skipIf(ideProbeImage === undefined)(
    'resolves the service alias from INSIDE the IDE image on the shared network (RUN-005)',
    async () => {
      // The full IDE stack (code-server + gateway + bridge) is exercised by
      // docker-ide-provider.integration.test.ts. What matters here is name resolution from the IDE
      // side of the shared network: a one-shot container runs the IDE image's own bundled node
      // (the same resolver path code-server and its terminal use) and looks the alias up.
      const script =
        'const dns = require("dns"); dns.lookup("dba", (error, address) => { if (error) { console.error("IDE_NO_ALIAS", error.code); process.exit(2); } console.log("IDE_RESOLVED", address); process.exit(0); });';
      const id = await engine.createContainer({
        name: `tpi-run-${sessionA}-ideprobe`,
        image: ideProbeImage ?? MAVEN_IMAGE,
        user: '1000:1000',
        entrypoint: '/opt/code-server/lib/node',
        command: ['-e', script],
        network: egressResourceNames(sessionA).internal,
        limits: { cpus: 0.5, memoryMb: 256, pids: 128 },
        labels: sessionLabels(sessionA, { 'tpi.role': 'toolchain' }),
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
      });
      try {
        await engine.startContainer(id);
        const exitCode = await engine.waitContainer(id);
        const logs = await engine.containerLogs(id);
        expect(logs.stdout).toContain('IDE_RESOLVED');
        expect(exitCode).toBe(0);
      } finally {
        await engine.removeContainer(id, { force: true }).catch(() => undefined);
      }
    },
    180_000,
  );

  it('publishes ONLY the declared port, on loopback, through the app-owned forwarder (RUN-006)', async () => {
    // The declared mapping is live on 127.0.0.1 and answers end to end (the fake service's upstream
    // is dead, so the gateway answers 502: the port is published and forwarding).
    const response = await fetch(`http://127.0.0.1:${hostPortA}/`);
    expect(response.status).toBe(502);

    const forwarder = await inspect(serviceForwarderContainerName(sessionA, hostPortA));
    expect((forwarder['HostConfig'] as Inspected)['PortBindings']).toMatchObject({
      '8080/tcp': [{ HostIp: '127.0.0.1', HostPort: String(hostPortA) }],
    });
    const networks = Object.keys(
      (forwarder['NetworkSettings'] as Inspected)['Networks'] as Inspected,
    );
    expect(networks.sort()).toEqual(
      [egressResourceNames(sessionA).internal, serviceForwarderNetworkName(sessionA)].sort(),
    );
    // The forwarder upstream is the LITERAL service address, never a DNS name (fail-closed DNS).
    const forwarderEnv = ((forwarder['Config'] as Inspected)['Env'] ?? []) as string[];
    const upstream = forwarderEnv.find((entry) => entry.startsWith('TPI_FORWARD_UPSTREAM_HOST='));
    expect(upstream?.split('=')[1]).toMatch(/^\d+\.\d+\.\d+\.\d+$/);

    // A port only the SERVICE declares (no stack.ports entry) is not published (RUN-006): the
    // cache service was started by the run above and its 6379 is not in stack.ports.
    const cacheInfo = await inspect(serviceContainerName(sessionA, 'cache'));
    expect((cacheInfo['HostConfig'] as Inspected)['PortBindings'] ?? {}).toEqual({});
    // The image's EXPOSE shows up as an entry with `null` (nothing bound): no host port is taken.
    const cachePorts = ((cacheInfo['NetworkSettings'] as Inspected)['Ports'] ?? {}) as Record<
      string,
      unknown
    >;
    expect(Object.values(cachePorts).every((binding) => binding === null)).toBe(true);
  }, 180_000);

  it('reuses the running service on the next run instead of starting another one (RUN-010)', async () => {
    const names = async (): Promise<string> =>
      docker('ps', '--format', '{{.Names}}', '--filter', `label=tpi.session=${sessionA}`);
    const before = await names();
    expect(before.trim()).not.toBe('');
    await inToolchain(sessionA, 'true');
    expect(await names()).toBe(before);
  }, 180_000);

  it('recreates a service whose declaration drifted and removes stale session containers (RUN-010)', async () => {
    const declared = stackOf(sessionA);
    const dbaBefore = (
      await docker('inspect', '--format', '{{.Id}}', serviceContainerName(sessionA, 'dba'))
    ).trim();
    const forwarderBefore = (
      await docker(
        'inspect',
        '--format',
        '{{.Id}}',
        serviceForwarderContainerName(sessionA, hostPortA),
      )
    ).trim();
    const cacheBefore = (
      await docker('inspect', '--format', '{{.Id}}', serviceContainerName(sessionA, 'cache'))
    ).trim();

    // An orphan of an earlier stack: a forwarder the current stack does not declare.
    const orphan = `tpi-svcf-${sessionA}-59999`;
    await docker(
      'run',
      '-d',
      '--name',
      orphan,
      '--network',
      'none',
      '--label',
      `tpi.session=${sessionA}`,
      '--label',
      'tpi.role=service-forwarder',
      '--label',
      'tpi.spec=deadbeefdeadbeef',
      serviceImage ?? MAVEN_IMAGE,
    );

    // The cache declaration changed; everything else stays as it is.
    const cache = declared.services.find((service) => service.alias === 'cache');
    if (cache === undefined) throw new Error('cache not declared');
    await supervisor.ensureStarted(
      sessionA,
      [
        ...declared.services.filter((service) => service.alias !== 'cache'),
        { ...cache, env: { ...cache.env, TPI_GATEWAY_UPSTREAM_PORT: '10' } },
      ],
      declared.ports,
    );

    // Drift: only the drifted service was recreated.
    const idOf = async (name: string): Promise<string> =>
      (await docker('inspect', '--format', '{{.Id}}', name)).trim();
    expect(await idOf(serviceContainerName(sessionA, 'cache'))).not.toBe(cacheBefore);
    expect(await idOf(serviceContainerName(sessionA, 'dba'))).toBe(dbaBefore);
    expect(await idOf(serviceForwarderContainerName(sessionA, hostPortA))).toBe(forwarderBefore);
    // Orphan: a stale forwarder is removed, it cannot keep publishing an undeclared port.
    const orphanGone = await docker('inspect', orphan).then(
      () => false,
      () => true,
    );
    expect(orphanGone).toBe(true);
  }, 180_000);

  it('fails the run with a service error naming its configured timeout when the service never turns healthy (RUN-010)', async () => {
    const startedAt = Date.now();
    const failure: unknown = await inToolchain(sessionC, 'true').then(
      () => undefined,
      (error: unknown) => error,
    );
    expect(failure).toBeInstanceOf(Error);
    expect((failure as Error).message).toMatch(
      new RegExp(
        `Service "slow".*${String(healthTimeoutSec)} s.*stack\\.services\\[\\]\\.health\\.timeoutSec`,
      ),
    );
    const elapsed = Date.now() - startedAt;
    expect(elapsed).toBeGreaterThanOrEqual(healthTimeoutSec * 1_000 - 100);
    // The wait is governed by the configured timeout, not by some longer global wait.
    expect(elapsed).toBeLessThan(healthTimeoutSec * 1_000 + 3_000);

    // No toolchain container was started: the run failed before it existed.
    const toolchains = await docker(
      'ps',
      '-a',
      '--quiet',
      '--filter',
      `label=tpi.session=${sessionC}`,
      '--filter',
      'label=tpi.role=toolchain',
    );
    expect(toolchains.trim()).toBe('');
  }, 180_000);

  it('fails the run with an explicit conflict when the declared host port is taken, and never picks another (RUN-006)', async () => {
    const held = await holdLoopbackPort();
    stacks.set(sessionD, stackFor([declaredService('dbd', 8080)], [withHostPort(held)]));

    const failure: unknown = await inToolchain(sessionD, 'true').then(
      () => undefined,
      (error: unknown) => error,
    );
    expect(failure).toBeInstanceOf(Error);
    expect((failure as Error).message).toMatch(new RegExp(`Host port ${String(held)}`));
    expect((failure as Error).message).toMatch(/already in use/);

    // The listener the test holds is untouched and the failed forwarder is not left behind.
    expect(heldServers.at(-1)?.listening).toBe(true);
    const forwarders = await docker(
      'ps',
      '-a',
      '--quiet',
      '--filter',
      `label=tpi.session=${sessionD}`,
      '--filter',
      'label=tpi.role=service-forwarder',
    );
    expect(forwarders.trim()).toBe('');
  }, 180_000);

  it('fails closed when the service has no address on the session network (RUN-006, RUN-015)', async () => {
    // Take the service out of the session network: the app can no longer learn its literal IP, so
    // it must NOT publish (the forwarder would fall back to a DNS lookup).
    const declared = stackOf(sessionD);
    await docker(
      'network',
      'disconnect',
      egressResourceNames(sessionD).internal,
      serviceContainerName(sessionD, 'dbd'),
    );

    const failure: unknown = await supervisor
      .ensureStarted(sessionD, declared.services, declared.ports)
      .then(
        () => undefined,
        (error: unknown) => error,
      );
    expect(failure).toBeInstanceOf(Error);
    expect((failure as Error).message).toMatch(/no IPv4 address on the session internal network/);

    const forwarders = await docker(
      'ps',
      '-a',
      '--quiet',
      '--filter',
      `label=tpi.session=${sessionD}`,
      '--filter',
      'label=tpi.role=service-forwarder',
    );
    expect(forwarders.trim()).toBe('');
  }, 180_000);

  it.skipIf(redisImage === undefined || redisImage === '')(
    'starts a real VOLUME-declaring image and leaves no anonymous volume for cleanup to find (RUN-010, RUN-013)',
    async () => {
      const stack = stacks.get(sessionE);
      if (stack === undefined) throw new Error('no redis stack fixture');
      await gateway.prepare(sessionE, deriveEgressPolicy({ egress: 'NONE', hosts: [] }));
      await supervisor.ensureStarted(sessionE, stack.services, []);

      const service = await inspect(serviceContainerName(sessionE, 'cache'));
      const mounts = (service['Mounts'] ?? []) as Inspected[];
      ephemeralVolumes.push(
        ...mounts
          .filter((mount) => mount['Type'] === 'volume')
          .map((mount) => String(mount['Name'])),
      );
      // The image declares VOLUME: Docker really created an anonymous volume for the service.
      expect(ephemeralVolumes.length).toBeGreaterThan(0);
    },
    300_000,
  );

  it('fails a second session on the same host port and keeps the sessions unreachable from each other', async () => {
    // Session B starts its own service (dbb), declared without a published port.
    const own = await inToolchain(sessionB, 'getent hosts dbb && echo OWN_ALIAS_OK');
    expect(own.output).toMatch(/OWN_ALIAS_OK/);

    // Its toolchain cannot resolve the OTHER session's alias nor reach its container by IP.
    const serviceAIp = (
      await docker(
        'inspect',
        serviceContainerName(sessionA, 'dba'),
        '--format',
        '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}',
      )
    ).trim();
    expect(serviceAIp).toMatch(/^\d+\.\d+\.\d+\.\d+$/);
    const cross = await inToolchain(
      sessionB,
      [
        'getent hosts dba >/dev/null 2>&1 && echo DNS_LEAK || echo DNS_ISOLATED',
        `timeout 5 bash -c "exec 3<>/dev/tcp/${serviceAIp}/8080" && echo REACHED || echo UNREACHABLE`,
      ].join('; '),
    );
    expect(cross.output).toMatch(/DNS_ISOLATED/);
    expect(cross.output).toMatch(/UNREACHABLE/);

    // The second session cannot take the host port of the first one (RUN-006).
    const conflict: unknown = await supervisor
      .ensureStarted(sessionB, stackOf(sessionB).services, [withHostPort(hostPortA)])
      .then(
        () => undefined,
        (error: unknown) => error,
      );
    expect(conflict).toBeInstanceOf(Error);
    expect((conflict as Error).message).toMatch(new RegExp(`Host port ${String(hostPortA)}`));

    // The first session's published port still answers: the failed second session changed nothing.
    expect((await fetch(`http://127.0.0.1:${hostPortA}/`)).status).toBe(502);
    // No forwarder of the second session exists for that port.
    const bForwarders = await docker(
      'ps',
      '-a',
      '--quiet',
      '--filter',
      `label=tpi.session=${sessionB}`,
      '--filter',
      'label=tpi.role=service-forwarder',
    );
    expect(bForwarders.trim()).toBe('');
  }, 300_000);

  it('removes service and forwarder containers with the session, keeping the workspace (RUN-013)', async () => {
    for (const id of sessionIds) {
      const report = await cleaner.cleanup(id);
      expect(report.failures).toEqual([]);
      expect(report.preservedVolumes).toContain(ideResourceNames(id).workspace);
      const containers = await docker('ps', '-a', '--quiet', '--filter', `label=tpi.session=${id}`);
      const networks = await docker(
        'network',
        'ls',
        '--quiet',
        '--filter',
        `label=tpi.session=${id}`,
      );
      expect(containers.trim()).toBe('');
      expect(networks.trim()).toBe('');
    }
    // RUN-010/RUN-013: the anonymous volumes a service image declared are gone with the session,
    // so nothing keeps growing the host disk.
    for (const volume of ephemeralVolumes) {
      const gone = await docker('volume', 'inspect', volume).then(
        () => false,
        () => true,
      );
      expect(gone).toBe(true);
    }
    // The workspace volumes survive cleanup (only the test removes them, in afterAll).
    await docker('volume', 'inspect', ideResourceNames(sessionA).workspace);
  }, 180_000);
});
