import { describe, expect, it, vi, type Mock } from 'vitest';
import {
  PortError,
  assertContainerSpecAllowed,
  createCancellationToken,
  type CancellationToken,
  type ContainerEnginePort,
  type ContainerInfo,
  type ContainerSpec,
  type EgressGatewayPort,
  type EgressPolicy,
  type LogChunk,
  type ServiceSupervisorPort,
  type ToolchainNetworking,
  type ToolchainPublicationRequest,
  type ToolchainRunSpec,
  type VolumeInfo,
  type VolumeSpec,
} from '@tpi/core';
import { parseStack, type PortMapping, type StackService } from '@tpi/contracts';
import {
  MAX_TOOLCHAIN_CPUS,
  MAX_TOOLCHAIN_MEMORY_MB,
  JAVA_HEAP_OPTIONS,
  MAX_NODE_OLD_SPACE_MB,
  MAX_TOOLCHAIN_PIDS,
  clampToolchainLimits,
  createDockerToolchainExecutor,
  heapSizingEnvironment,
} from './docker-toolchain-executor';

const DIGEST = `sha256:${'a'.repeat(64)}`;
const IMAGE = `maven@${DIGEST}`;

const stack = parseStack({
  schemaVersion: 1,
  toolchains: [
    {
      alias: 'maven',
      image: IMAGE,
      workdir: '/workspace',
      kinds: ['BUILD', 'TEST'],
      limits: { cpus: 1.5, memoryMb: 1024, timeoutSec: 60, pids: 256 },
    },
  ],
});
const toolchain = stack.ok ? stack.value.toolchains[0] : undefined;
if (toolchain === undefined) throw new Error('bad fixture');

const ALLOWLIST: EgressPolicy = {
  mode: 'ALLOWLIST',
  destinations: [
    { host: 'repo.maven.apache.org', ports: [80, 443] },
    { host: 'registry.npmjs.org', ports: [80, 443] },
  ],
};

const runSpec = (egress: EgressPolicy = ALLOWLIST): ToolchainRunSpec => ({
  sessionId: 's1',
  runId: 'r1',
  kind: 'BUILD',
  toolchain,
  command: ['mvn', 'test'],
  workdir: '/workspace/app',
  egress,
  services: [],
  ports: [],
});

const PROXIED: ToolchainNetworking = {
  network: 'tpi-egi-s1',
  extraNetworks: ['tpi-egt-s1'],
  proxy: { host: 'tpi-egress-s1', port: 3128 },
  configVolume: 'tpi-egcfg-s1',
};

const DECLARED_SERVICE: ToolchainRunSpec['services'][number] = {
  alias: 'db',
  image: `postgres@${DIGEST}`,
  env: {},
  ports: [5432],
  limits: { cpus: 0.5, memoryMb: 256 },
};
const DECLARED_PORT: ToolchainRunSpec['ports'][number] = {
  name: 'db',
  containerPort: 5432,
  hostPort: 15432,
  protocol: 'tcp',
};

/** Egress gateway fake: answers `prepare` per policy and records what the executor tells it. */
function fakeEgress(options: { prepareError?: Error } = {}) {
  const calls: string[] = [];
  const prepare = vi.fn((_sessionId: string, policy: EgressPolicy) => {
    calls.push('prepare');
    if (options.prepareError !== undefined) return Promise.reject(options.prepareError);
    return Promise.resolve<ToolchainNetworking>(
      policy.mode === 'NONE' ? { network: 'tpi-egi-s1' } : PROXIED,
    );
  });
  const gateway: EgressGatewayPort = {
    prepare,
    shutdown: vi.fn(() => Promise.resolve()),
  };
  return { gateway, prepare, calls };
}

/** Service supervisor fake: records the call and can fail the run before any container exists. */
function fakeServices(options: { error?: Error; publishError?: Error } = {}) {
  const publications: ToolchainPublicationRequest[] = [];
  const releases: Mock[] = [];
  const calls: {
    sessionId: string;
    services: readonly StackService[];
    ports: readonly PortMapping[];
    signal: CancellationToken | undefined;
  }[] = [];
  const services: ServiceSupervisorPort = {
    ensureStarted: vi.fn(
      (
        sessionId: string,
        declared: readonly StackService[],
        ports: readonly PortMapping[],
        signal?: CancellationToken,
      ) => {
        calls.push({ sessionId, services: declared, ports, signal });
        return options.error === undefined ? Promise.resolve() : Promise.reject(options.error);
      },
    ),
    publishToolchainPorts: vi.fn((request: ToolchainPublicationRequest) => {
      publications.push(request);
      const publication = {
        ports: request.ports.map((port) => ({
          containerPort: port.containerPort,
          hostPort: port.hostPort === 0 ? 49153 : port.hostPort,
        })),
        release: vi.fn(() => Promise.resolve()),
      };
      releases.push(publication.release);
      return options.publishError === undefined
        ? Promise.resolve(publication)
        : Promise.reject(options.publishError);
    }),
  };
  return { services, calls, publications, releases };
}

/** Engine fake that applies the real policy guard and records the calls. */
function fakeEngine(
  options: {
    hasImage?: boolean;
    pullError?: Error;
    startError?: Error;
    waitError?: Error;
    exitCode?: number;
    oom?: boolean;
    logLines?: LogChunk[];
    /** What `inspectVolume` answers for the Maven repository volume; missing when not given. */
    mavenVolume?: VolumeInfo;
  } = {},
) {
  const calls: string[] = [];
  const created: ContainerSpec[] = [];
  const volumes: VolumeSpec[] = [];
  let release!: (code: number) => void;
  const waiting = new Promise<number>((resolve) => {
    release = resolve;
  });
  const engine = {
    hasImage: vi.fn(() => Promise.resolve(options.hasImage ?? true)),
    pullByDigest: vi.fn<
      (image: string, expected: string, signal?: CancellationToken) => Promise<void>
    >(() => {
      calls.push('pull');
      return options.pullError === undefined
        ? Promise.resolve()
        : Promise.reject(options.pullError);
    }),
    // Only a toolchain with a cache volume calls this: a Maven run must never reach it.
    createVolume: vi.fn((spec: VolumeSpec) => {
      calls.push('volume');
      volumes.push(spec);
      return Promise.resolve(spec.name);
    }),
    // Not in `calls`: a lookup, not a step of the run.
    inspectVolume: vi.fn((name: string) =>
      options.mavenVolume?.name === name
        ? Promise.resolve(options.mavenVolume)
        : Promise.reject(new PortError('not-found', `Volume "${name}" does not exist.`)),
    ),
    createContainer: vi.fn((spec: ContainerSpec) => {
      assertContainerSpecAllowed(spec);
      calls.push('create');
      created.push(spec);
      return Promise.resolve('c'.repeat(64));
    }),
    startContainer: vi.fn(() => {
      calls.push('start');
      return options.startError === undefined
        ? Promise.resolve()
        : Promise.reject(options.startError);
    }),
    streamLogs: vi.fn((_id: string, onChunk: (chunk: LogChunk) => void) => {
      calls.push('logs');
      for (const chunk of options.logLines ?? []) onChunk(chunk);
      return { stop: vi.fn(), done: Promise.resolve() };
    }),
    waitContainer: vi.fn(() => {
      calls.push('wait');
      if (options.waitError !== undefined) return Promise.reject(options.waitError);
      if (options.exitCode !== undefined) return Promise.resolve(options.exitCode);
      return waiting;
    }),
    inspectContainer: vi.fn(() =>
      Promise.resolve({ oomKilled: options.oom === true } as ContainerInfo),
    ),
    killContainer: vi.fn(() => {
      calls.push('kill');
      release(137);
      return Promise.resolve();
    }),
    removeContainer: vi.fn(() => {
      calls.push('remove');
      return Promise.resolve();
    }),
  };
  return {
    engine: engine as unknown as ContainerEnginePort,
    mocks: engine,
    calls,
    created,
    volumes,
  };
}

/** An executor over fakes, with logs that drain quickly. */
function executorOver(
  fake: { engine: ContainerEnginePort },
  egress = fakeEgress(),
  services = fakeServices(),
) {
  return {
    egress,
    services,
    executor: createDockerToolchainExecutor({
      engine: fake.engine,
      egress: egress.gateway,
      services: services.services,
      logDrainMs: 10,
    }),
  };
}

describe('createDockerToolchainExecutor', () => {
  it('configures .NET for a non-root offline image without Maven or npm settings', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const { executor } = executorOver(fake);
    const spec = runSpec({ mode: 'NONE' });
    const execution = await executor.start(
      {
        ...spec,
        toolchain: {
          ...spec.toolchain,
          alias: 'dotnet',
          image: `registry.example/dotnet@${DIGEST}`,
        },
        command: ['dotnet', 'test'],
      },
      () => undefined,
    );
    await execution.finished;
    expect(fake.created[0]?.env).toMatchObject({
      DOTNET_CLI_UI_LANGUAGE: 'en-US',
      NUGET_PACKAGES: '/opt/tpi/nuget',
      NuGetAudit: 'false',
      DOTNET_CLI_TELEMETRY_OPTOUT: '1',
    });
    expect(fake.created[0]?.env).not.toHaveProperty('MAVEN_ARGS');
    expect(fake.created[0]?.env).not.toHaveProperty('npm_config_cache');
    expect(fake.created[0]?.readOnlyRootFs).toBe(true);
    expect(fake.volumes).toHaveLength(0);
  });
  it.each(['custom/java', 'custom/node', 'constructor'])(
    'warns in the run log when repository %s has no runtime profile, without weakening isolation',
    async (repository) => {
      const fake = fakeEngine({ exitCode: 0 });
      const output = vi.fn<(chunk: LogChunk) => void>();
      const execution = await executorOver(fake).executor.start(
        { ...runSpec(), toolchain: { ...toolchain, image: `${repository}@${DIGEST}` } },
        output,
      );
      await execution.finished;
      expect(output).toHaveBeenCalledWith({
        stream: 'stderr',
        text: expect.stringContaining(
          `no runtime profile is configured for image repository "${repository}"`,
        ) as unknown,
      });
      expect(fake.created[0]).toMatchObject({
        user: '1000:1000',
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
        network: PROXIED.network,
        env: { HOME: '/home/tpi' },
      });
      expect(fake.created[0]?.env).not.toHaveProperty('MAVEN_CONFIG');
      expect(fake.created[0]?.env).not.toHaveProperty('npm_config_cache');
      expect(fake.volumes).toEqual([]);
    },
  );

  it.each(['maven', 'node'])(
    'keeps the configured %s profile without warning',
    async (repository) => {
      const fake = fakeEngine({ exitCode: 0 });
      const output = vi.fn<(chunk: LogChunk) => void>();
      const execution = await executorOver(fake).executor.start(
        { ...runSpec(), toolchain: { ...toolchain, image: `${repository}@${DIGEST}` } },
        output,
      );
      await execution.finished;
      expect(output).not.toHaveBeenCalled();
      expect(fake.created[0]?.env).toHaveProperty(
        repository === 'maven' ? 'MAVEN_CONFIG' : 'npm_config_cache',
      );
    },
  );

  it('mounts the whole workspace at its root for a v2 component and starts in its folder', async () => {
    const v2 = parseStack({
      schemaVersion: 2,
      toolchains: [
        {
          alias: 'api-a',
          image: IMAGE,
          workdir: '/workspace/components/api-a',
          kinds: ['BUILD'],
          runnerProfile: 'maven',
          component: { function: 'BACKEND', mode: 'CONSOLE' },
          limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 },
        },
      ],
    });
    const component = v2.ok ? v2.value.toolchains[0] : undefined;
    if (component === undefined) throw new Error('bad v2 fixture');
    const fake = fakeEngine({ exitCode: 0 });
    const execution = await executorOver(fake).executor.start(
      { ...runSpec(), toolchain: component, workdir: '/workspace/components/api-a/src' },
      () => undefined,
    );
    await execution.finished;
    expect(fake.created[0]?.workdir).toBe('/workspace/components/api-a/src');
    expect(fake.created[0]?.mounts?.[0]).toEqual({
      volume: 'tpi-ws-s-s1',
      target: '/workspace',
      noCopy: true,
    });
  });

  it('mounts the volume at the workspace root for a v1 toolchain whose workdir is a workspace folder', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const execution = await executorOver(fake).executor.start(
      {
        ...runSpec(),
        toolchain: { ...toolchain, workdir: '/workspace/components/api' },
        workdir: '/workspace/components/api',
      },
      () => undefined,
    );
    await execution.finished;
    expect(fake.created[0]?.workdir).toBe('/workspace/components/api');
    expect(fake.created[0]?.mounts?.[0]).toEqual({
      volume: 'tpi-ws-s-s1',
      target: '/workspace',
      noCopy: true,
    });
  });

  it('mounts the workspace of the attempt and carries the attempt label (DSK-017)', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const execution = await executorOver(fake).executor.start(
      { ...runSpec(), attemptKey: 'a-77' },
      () => undefined,
    );
    await execution.finished;
    expect(fake.created[0]?.mounts?.[0]).toEqual({
      volume: 'tpi-ws-a-77',
      target: '/workspace',
      noCopy: true,
    });
    expect(fake.created[0]?.labels).toMatchObject({
      'tpi.session': 's1',
      'tpi.attempt': 'a-77',
      'tpi.role': 'toolchain',
    });
  });

  it('labels the container with the component alias so two backends sharing an image stay apart', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const spec = runSpec();
    const execution = await executorOver(fake).executor.start(spec, () => undefined);
    await execution.finished;

    expect(fake.created[0]?.labels['tpi.alias']).toBe(spec.toolchain.alias);
  });

  it('runs the command in a hardened container on the session workspace (RUN-004)', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const execution = await executorOver(fake).executor.start(runSpec(), () => undefined);
    await execution.finished;

    expect(fake.created).toHaveLength(1);
    expect(fake.created[0]).toMatchObject({
      name: 'tpi-run-s1-r1',
      image: IMAGE,
      user: '1000:1000',
      workdir: '/workspace/app',
      command: ['mvn', 'test'],
      // The internal network: no route out. The proxy is the only way (RUN-015).
      network: 'tpi-egi-s1',
      // The network it shares with the proxy and nobody else (the IDE is not on it).
      extraNetworks: ['tpi-egt-s1'],
      limits: { cpus: 1.5, memoryMb: 1024, pids: 256 },
      labels: { 'tpi.session': 's1', 'tpi.role': 'toolchain', 'tpi.run': 'r1' },
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
    });
    expect(fake.created[0]?.mounts).toEqual([
      { volume: 'tpi-ws-s-s1', target: '/workspace', noCopy: true },
      { volume: 'tpi-egcfg-s1', target: '/etc/tpi-egress', readOnly: true },
    ]);
    expect(fake.created[0]?.tmpfs).toEqual([
      { target: '/tmp', sizeMb: 256, mode: '1777', exec: true },
      { target: '/home/tpi', sizeMb: 512, uid: 1000, gid: 1000, mode: '0700' },
    ]);
    expect(fake.created[0]?.env).toMatchObject({
      HOME: '/home/tpi',
      MAVEN_CONFIG: '/home/tpi/.m2',
    });
    expect(JSON.stringify(fake.created[0])).not.toMatch(/docker\.sock|privileged/);
  });

  it('puts only a declared-port server run on the session network under its alias', async () => {
    const server = fakeEngine({ exitCode: 0 });
    const ordinary = fakeEngine({ exitCode: 0 });
    const serverServices = fakeServices();

    const serverExecution = await executorOver(server, fakeEgress(), serverServices).executor.start(
      {
        ...runSpec(),
        networkAlias: 'node',
        ports: [
          {
            name: 'frontend',
            containerPort: 4200,
            hostPort: 14200,
            protocol: 'tcp',
            toolchain: 'node',
          },
        ],
      },
      () => undefined,
    );
    const ordinaryExecution = await executorOver(ordinary).executor.start(
      runSpec(),
      () => undefined,
    );
    await Promise.all([serverExecution.finished, ordinaryExecution.finished]);

    expect(server.created[0]?.networkAlias).toBe('node');
    // The toolchain is internal-only: Docker would silently skip a publish, so none is requested on it.
    expect(server.created[0]?.ports).toBeUndefined();
    expect(serverServices.publications).toEqual([
      expect.objectContaining({
        sessionId: 's1',
        runId: 'r1',
        ports: [expect.objectContaining({ containerPort: 4200, hostPort: 14200 })],
      }),
    ]);
    expect(serverServices.releases[0]).toHaveBeenCalledTimes(1);
    expect(ordinary.created[0]?.networkAlias).toBeUndefined();
    expect(ordinary.created[0]?.ports).toBeUndefined();
  });

  it('publishes a host_publication AUTO port through the forwarders and reports the real one', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const services = fakeServices();

    const execution = await executorOver(fake, fakeEgress(), services).executor.start(
      {
        ...runSpec(),
        networkAlias: 'node',
        ports: [
          {
            name: 'api',
            containerPort: 8080,
            hostPort: 0,
            protocol: 'tcp',
            toolchain: 'node',
          },
        ],
      },
      () => undefined,
    );
    await expect(execution.publishedPorts?.()).resolves.toEqual([
      { containerPort: 8080, hostPort: 49153 },
    ]);
    await execution.finished;
    expect(fake.created[0]?.ports).toBeUndefined();
  });

  it('only publishes the ports of its own alias', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const services = fakeServices();
    const execution = await executorOver(fake, fakeEgress(), services).executor.start(
      {
        ...runSpec(),
        networkAlias: 'api',
        ports: [
          { name: 'a', containerPort: 8080, hostPort: 0, protocol: 'tcp', toolchain: 'api' },
          { name: 'b', containerPort: 3000, hostPort: 0, protocol: 'tcp', toolchain: 'web' },
        ],
      },
      () => undefined,
    );
    await execution.finished;
    expect(services.publications[0]?.ports.map((port) => port.containerPort)).toEqual([8080]);
  });

  it('fails the run and discards the container when the publication fails', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const services = fakeServices({ publishError: new PortError('service', 'forwarder died') });
    await expect(
      executorOver(fake, fakeEgress(), services).executor.start(
        {
          ...runSpec(),
          networkAlias: 'node',
          ports: [
            { name: 'a', containerPort: 8080, hostPort: 0, protocol: 'tcp', toolchain: 'node' },
          ],
        },
        () => undefined,
      ),
    ).rejects.toMatchObject({ code: 'service' });
    expect(fake.mocks.removeContainer).toHaveBeenCalled();
  });

  it('rejects a reserved server alias before creating a container', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    await expect(
      executorOver(fake).executor.start(
        { ...runSpec(), networkAlias: 'tpi-node' },
        () => undefined,
      ),
    ).rejects.toMatchObject({ code: 'configuration' });
    expect(fake.created).toEqual([]);
  });

  it.each([
    {
      name: 'oversized limits are capped',
      asked: { cpus: 64, memoryMb: 1_048_576, timeoutSec: 60, pids: 1_000_000 },
      expected: {
        cpus: MAX_TOOLCHAIN_CPUS,
        memoryMb: MAX_TOOLCHAIN_MEMORY_MB,
        pids: MAX_TOOLCHAIN_PIDS,
      },
    },
    {
      name: "today's stack limits pass through unchanged",
      asked: { cpus: 2, memoryMb: 1536, timeoutSec: 60, pids: 512 },
      expected: { cpus: 2, memoryMb: 1536, pids: 512 },
    },
  ])('caps the container limits at the spec boundary: $name', async ({ asked, expected }) => {
    const fake = fakeEngine({ exitCode: 0 });
    const execution = await executorOver(fake).executor.start(
      { ...runSpec(), toolchain: { ...toolchain, limits: asked } },
      () => undefined,
    );
    await execution.finished;

    expect(fake.created[0]?.limits).toEqual(expected);
  });

  it('streams logs, reports the exit code and removes the container', async () => {
    const lines: LogChunk[] = [{ stream: 'stdout', text: 'BUILD SUCCESS\n' }];
    const fake = fakeEngine({ exitCode: 3, logLines: lines });
    const seen: LogChunk[] = [];
    const execution = await executorOver(fake).executor.start(runSpec(), (c) => seen.push(c));
    expect(await execution.finished).toEqual({ exitCode: 3, oomKilled: false });
    expect(seen).toEqual(lines);
    expect(fake.calls).toEqual(['create', 'start', 'logs', 'wait', 'remove']);
  });

  it('reports an out-of-memory kill', async () => {
    const fake = fakeEngine({ exitCode: 137, oom: true });
    const execution = await executorOver(fake).executor.start(runSpec(), () => undefined);
    expect(await execution.finished).toEqual({ exitCode: 137, oomKilled: true });
  });

  it('kills the container on request and still cleans up', async () => {
    const fake = fakeEngine();
    const execution = await executorOver(fake).executor.start(runSpec(), () => undefined);
    await execution.kill();
    expect(await execution.finished).toMatchObject({ exitCode: 137 });
    expect(fake.calls).toContain('kill');
    expect(fake.calls.at(-1)).toBe('remove');
  });

  it('pulls by digest only when the pinned image is missing, once for parallel runs', async () => {
    const present = fakeEngine({ hasImage: true, exitCode: 0 });
    await (
      await executorOver(present).executor.start(runSpec(), () => undefined)
    ).finished;
    expect(present.mocks.pullByDigest).not.toHaveBeenCalled();

    const missing = fakeEngine({ hasImage: false, exitCode: 0 });
    const { executor } = executorOver(missing);
    const notices: string[] = [];
    const [a, b] = await Promise.all([
      executor.start({ ...runSpec(), runId: 'r1' }, (c) => notices.push(c.text)),
      executor.start({ ...runSpec(), runId: 'r2' }, () => undefined),
    ]);
    await Promise.all([a.finished, b.finished]);
    expect(missing.mocks.pullByDigest).toHaveBeenCalledTimes(1);
    expect(missing.mocks.pullByDigest).toHaveBeenCalledWith(IMAGE, DIGEST, undefined);
    expect(notices.join('')).toContain('descargando maven');
  });

  it('refuses to run when the pull fails verification and creates nothing', async () => {
    const fake = fakeEngine({ hasImage: false, pullError: new PortError('integrity', 'mismatch') });
    await expect(
      executorOver(fake).executor.start(runSpec(), () => undefined),
    ).rejects.toMatchObject({ code: 'integrity' });
    expect(fake.mocks.createContainer).not.toHaveBeenCalled();
  });

  it('removes the container when it cannot be started', async () => {
    const fake = fakeEngine({ startError: new PortError('conflict', 'port busy') });
    await expect(
      executorOver(fake).executor.start(runSpec(), () => undefined),
    ).rejects.toMatchObject({ code: 'conflict' });
    expect(fake.calls).toEqual(['create', 'start', 'remove']);
  });

  it('rejects `finished` with the engine error when the daemon fails mid-run', async () => {
    const fake = fakeEngine({ waitError: new PortError('unavailable', 'daemon gone') });
    const execution = await executorOver(fake).executor.start(runSpec(), () => undefined);
    await expect(execution.finished).rejects.toMatchObject({ code: 'unavailable' });
    expect(fake.calls.at(-1)).toBe('remove');
  });

  describe('stack-derived environment', () => {
    it('passes the spec environment to the container', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const { executor } = executorOver(fake);
      const env = { TPI_SERVICE_API_URL: 'http://api:8080', TPI_API_TARGET: 'http://api:8080' };
      await (
        await executor.start({ ...runSpec(), env }, () => undefined)
      ).finished;

      expect(fake.created[0]?.env).toMatchObject(env);
    });

    it('never lets it override a platform variable', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const { executor } = executorOver(fake);
      const env = { HOME: '/evil', HTTPS_PROXY: 'http://evil:1', TPI_API_TARGET: 'http://api:1' };
      await (
        await executor.start({ ...runSpec(), env }, () => undefined)
      ).finished;

      const created = fake.created[0]?.env ?? {};
      expect(created['HOME']).not.toBe('/evil');
      expect(created['HTTPS_PROXY']).toBe('http://tpi-egress-s1:3128');
      expect(created['TPI_API_TARGET']).toBe('http://api:1');
    });
  });

  describe('egress (RUN-015)', () => {
    it('points the toolchain at the proxy: environment, Maven settings, read-only config', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const { executor } = executorOver(fake);
      await (
        await executor.start(runSpec(), () => undefined)
      ).finished;

      const env = fake.created[0]?.env ?? {};
      expect(env).toMatchObject({
        HTTPS_PROXY: 'http://tpi-egress-s1:3128',
        https_proxy: 'http://tpi-egress-s1:3128',
        HTTP_PROXY: 'http://tpi-egress-s1:3128',
        npm_config_https_proxy: 'http://tpi-egress-s1:3128',
        MAVEN_ARGS: '--no-transfer-progress --settings /etc/tpi-egress/maven-settings.xml',
      });
      // Nothing secret travels in the argument vector, only the proxy address.
      expect(JSON.stringify(env)).not.toMatch(/secret|token|password/i);
    });

    it('gives a NONE session no proxy at all: no variables, no settings, no config mount', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const { executor } = executorOver(fake);
      await (
        await executor.start(runSpec({ mode: 'NONE' }), () => undefined)
      ).finished;

      const created = fake.created[0];
      expect(created?.network).toBe('tpi-egi-s1');
      expect(created?.extraNetworks).toBeUndefined();
      expect(created?.mounts).toEqual([
        { volume: 'tpi-ws-s-s1', target: '/workspace', noCopy: true },
      ]);
      const env = created?.env ?? {};
      expect(Object.keys(env).filter((key) => /proxy/i.test(key))).toEqual([]);
      expect(env['MAVEN_ARGS']).toBe('--no-transfer-progress');
    });

    it('prepares the gateway with the run policy before creating the container', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const { executor, egress } = executorOver(fake);
      await (
        await executor.start(runSpec(), () => undefined)
      ).finished;

      expect(egress.prepare).toHaveBeenCalledWith('s1', ALLOWLIST);
      expect(egress.calls).toEqual(['prepare']);
    });

    it('fails closed: no proxy means no container', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const { executor } = executorOver(
        fake,
        fakeEgress({ prepareError: new PortError('unavailable', 'proxy did not start') }),
      );
      await expect(executor.start(runSpec(), () => undefined)).rejects.toMatchObject({
        code: 'unavailable',
      });
      expect(fake.mocks.createContainer).not.toHaveBeenCalled();
    });

    it('keeps the policy guard in front of the egress wiring', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const egress = fakeEgress();
      // A gateway answering with the host network must be refused by the guard, not obeyed.
      egress.prepare.mockResolvedValueOnce({ network: 'host' });
      const { executor } = executorOver(fake, egress);
      await expect(executor.start(runSpec(), () => undefined)).rejects.toMatchObject({
        code: 'denied',
      });
    });
  });

  describe('declared services and ports (RUN-006, RUN-010)', () => {
    it('starts the declared services after the gateway and before the toolchain container', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const services = fakeServices();
      const { executor, egress } = executorOver(fake, fakeEgress(), services);
      const spec: ToolchainRunSpec = {
        ...runSpec(),
        services: [DECLARED_SERVICE],
        ports: [DECLARED_PORT],
      };
      await (
        await executor.start(spec, () => undefined)
      ).finished;

      expect(egress.calls).toEqual(['prepare']);
      expect(services.calls).toEqual([
        {
          sessionId: 's1',
          services: [DECLARED_SERVICE],
          ports: [DECLARED_PORT],
          signal: undefined,
        },
      ]);
      expect(fake.mocks.createContainer).toHaveBeenCalledTimes(1);
    });

    it('hands the run cancellation token to the service bring-up (RUN-010)', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const services = fakeServices();
      const { executor } = executorOver(fake, fakeEgress(), services);
      const token = createCancellationToken();
      await (
        await executor.start(
          { ...runSpec(), services: [DECLARED_SERVICE], ports: [DECLARED_PORT] },
          () => undefined,
          token,
        )
      ).finished;

      expect(services.calls[0]?.signal).toBe(token);
    });

    it('fails the run and creates no toolchain container when a service cannot start', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const failure = new PortError('service', 'Service "db" did not become healthy');
      const { executor } = executorOver(fake, fakeEgress(), fakeServices({ error: failure }));
      await expect(
        executor.start(
          { ...runSpec(), services: [DECLARED_SERVICE], ports: [DECLARED_PORT] },
          () => undefined,
        ),
      ).rejects.toMatchObject({ code: 'service' });
      expect(fake.mocks.createContainer).not.toHaveBeenCalled();
    });

    it('still calls the supervisor for an empty stack so it can remove stale resources', async () => {
      const fake = fakeEngine({ exitCode: 0 });
      const services = fakeServices();
      const { executor } = executorOver(fake, fakeEgress(), services);
      await (
        await executor.start(runSpec(), () => undefined)
      ).finished;
      expect(services.calls).toEqual([
        { sessionId: 's1', services: [], ports: [], signal: undefined },
      ]);
    });
  });

  it('force-removes the container when the kill fails', async () => {
    const fake = fakeEngine({});
    fake.mocks.killContainer.mockImplementation(() => {
      fake.calls.push('kill');
      return Promise.reject(new PortError('unknown', 'kill failed'));
    });
    const { executor } = executorOver(fake);
    const execution = await executor.start(runSpec(), () => undefined);
    await execution.kill();
    expect(fake.calls).toContain('kill');
    expect(fake.mocks.removeContainer).toHaveBeenCalledWith('c'.repeat(64), { force: true });
  });

  it('refuses to start when the signal is already aborted and creates nothing', async () => {
    const fake = fakeEngine({ hasImage: true });
    const controller = createCancellationToken();
    controller.abort();
    await expect(
      executorOver(fake).executor.start(runSpec(), () => undefined, controller),
    ).rejects.toMatchObject({ code: 'timeout' });
    expect(fake.mocks.createContainer).not.toHaveBeenCalled();
  });

  it('cancels the pull through the signal when the run is cancelled while preparing', async () => {
    const fake = fakeEngine({ hasImage: false });
    let seen: CancellationToken | undefined;
    fake.mocks.pullByDigest.mockImplementation((_image, _digest, signal?: CancellationToken) => {
      seen = signal;
      return new Promise((_resolve, reject) => {
        signal?.onAbort(() => {
          reject(new PortError('timeout', 'Docker was cancelled while trying to pull maven.'));
        });
      });
    });
    const controller = createCancellationToken();
    const started = executorOver(fake).executor.start(runSpec(), () => undefined, controller);
    await Promise.resolve();
    controller.abort();
    await expect(started).rejects.toMatchObject({ code: 'timeout' });
    expect(seen).toBe(controller);
  });
});

describe('clampToolchainLimits', () => {
  it('exposes the caps', () => {
    expect([MAX_TOOLCHAIN_CPUS, MAX_TOOLCHAIN_MEMORY_MB, MAX_TOOLCHAIN_PIDS]).toEqual([
      4, 4096, 1024,
    ]);
  });

  it('clamps a 64-CPU, 1 TiB, huge-pids request to the caps', () => {
    expect(clampToolchainLimits({ cpus: 64, memoryMb: 1024 * 1024, pids: 1_000_000 })).toEqual({
      cpus: 4,
      memoryMb: 4096,
      pids: 1024,
    });
  });

  it('leaves values under the cap untouched, including the current stack', () => {
    for (const limits of [
      { cpus: 2, memoryMb: 1536, pids: 512 },
      { cpus: 0.5, memoryMb: 256, pids: 64 },
      { cpus: 4, memoryMb: 4096, pids: 1024 },
    ]) {
      expect(clampToolchainLimits(limits)).toEqual(limits);
    }
  });

  it('clamps each limit on its own', () => {
    expect(clampToolchainLimits({ cpus: 8, memoryMb: 512, pids: 100 })).toEqual({
      cpus: 4,
      memoryMb: 512,
      pids: 100,
    });
  });
});

describe('npm cache of Node toolchains', () => {
  const NODE_IMAGE = `node@${DIGEST}`;
  const nodeStack = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'node',
        image: NODE_IMAGE,
        workdir: '/workspace',
        kinds: ['BUILD', 'RUN', 'TEST'],
        limits: { cpus: 2, memoryMb: 1536, timeoutSec: 600, pids: 512 },
      },
    ],
  });
  const nodeToolchain = nodeStack.ok ? nodeStack.value.toolchains[0] : undefined;
  if (nodeToolchain === undefined) throw new Error('bad fixture');
  const nodeSpec = (extra: Partial<ToolchainRunSpec> = {}): ToolchainRunSpec => ({
    ...runSpec(),
    toolchain: nodeToolchain,
    command: ['npm', 'ci'],
    ...extra,
  });

  it('creates the session cache volume, labelled with the session only, before the container', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const execution = await executorOver(fake).executor.start(
      nodeSpec({ attemptKey: 'a-77' }),
      () => undefined,
    );
    await execution.finished;

    expect(fake.volumes).toEqual([
      { name: 'tpi-npm-s1', labels: { 'tpi.session': 's1', 'tpi.role': 'npm-cache' } },
    ]);
    expect(fake.calls).toEqual(['volume', 'create', 'start', 'logs', 'wait', 'remove']);
  });

  it('mounts it outside the workspace and points npm at it', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const execution = await executorOver(fake).executor.start(nodeSpec(), () => undefined);
    await execution.finished;

    expect(fake.created[0]?.mounts).toEqual([
      { volume: 'tpi-ws-s-s1', target: '/workspace', noCopy: true },
      { volume: 'tpi-egcfg-s1', target: '/etc/tpi-egress', readOnly: true },
      { volume: 'tpi-npm-s1', target: '/home/node' },
    ]);
    expect(fake.created[0]?.env).toMatchObject({
      HOME: '/home/tpi',
      npm_config_cache: '/home/node/.npm',
      npm_config_update_notifier: 'false',
      npm_config_fund: 'false',
      // The proxy variables npm honours are still there: the cache does not open another way out.
      npm_config_proxy: 'http://tpi-egress-s1:3128',
      npm_config_https_proxy: 'http://tpi-egress-s1:3128',
    });
    expect(fake.created[0]?.env).not.toHaveProperty('MAVEN_CONFIG');
    expect(fake.created[0]).toMatchObject({
      user: '1000:1000',
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
      labels: { 'tpi.session': 's1', 'tpi.role': 'toolchain', 'tpi.run': 'r1' },
    });
  });

  it('shares one volume across parallel runs and keeps it for the next one', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const { executor } = executorOver(fake);
    const [a, b] = await Promise.all([
      executor.start(nodeSpec({ runId: 'r1' }), () => undefined),
      executor.start(nodeSpec({ runId: 'r2' }), () => undefined),
    ]);
    await Promise.all([a.finished, b.finished]);
    expect(fake.volumes).toHaveLength(1);

    await (
      await executor.start(nodeSpec({ runId: 'r3' }), () => undefined)
    ).finished;
    expect(fake.created.map((spec) => spec.mounts?.at(-1)?.volume)).toEqual([
      'tpi-npm-s1',
      'tpi-npm-s1',
      'tpi-npm-s1',
    ]);
  });

  it('gives each session its own cache volume', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const { executor } = executorOver(fake);
    await (
      await executor.start(nodeSpec({ sessionId: 's2' }), () => undefined)
    ).finished;
    expect(fake.volumes[0]).toMatchObject({
      name: 'tpi-npm-s2',
      labels: { 'tpi.session': 's2' },
    });
  });

  it('fails the run without a container when the volume cannot be created', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    fake.mocks.createVolume.mockRejectedValueOnce(new PortError('unavailable', 'no space'));
    await expect(
      executorOver(fake).executor.start(nodeSpec(), () => undefined),
    ).rejects.toMatchObject({ code: 'unavailable' });
    expect(fake.mocks.createContainer).not.toHaveBeenCalled();
  });

  it('is only for Node: a Maven run creates and mounts nothing extra, as before', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    await (
      await executorOver(fake).executor.start(runSpec(), () => undefined)
    ).finished;

    expect(fake.mocks.createVolume).not.toHaveBeenCalled();
    expect(fake.created[0]?.mounts).toEqual([
      { volume: 'tpi-ws-s-s1', target: '/workspace', noCopy: true },
      { volume: 'tpi-egcfg-s1', target: '/etc/tpi-egress', readOnly: true },
    ]);
    expect(fake.created[0]?.env).not.toHaveProperty('npm_config_cache');
  });

  it('is decided by the image, not by the alias the stack gives it', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    const aliased = { ...nodeToolchain, alias: 'maven' };
    await (
      await executorOver(fake).executor.start(nodeSpec({ toolchain: aliased }), () => undefined)
    ).finished;
    expect(fake.volumes).toHaveLength(1);

    const other = fakeEngine({ exitCode: 0 });
    const mavenImage = { ...nodeToolchain, alias: 'node', image: IMAGE };
    await (
      await executorOver(other).executor.start(nodeSpec({ toolchain: mavenImage }), () => undefined)
    ).finished;
    expect(other.volumes).toHaveLength(0);
  });
});

describe('Maven repository of Maven toolchains', () => {
  const mavenVolume = (extra: Partial<VolumeInfo> = {}): VolumeInfo => ({
    name: 'tpi-m2-s1',
    labels: { 'tpi.session': 's1', 'tpi.role': 'maven-cache' },
    driver: 'local',
    options: {},
    mountpoint: '/var/lib/docker/volumes/tpi-m2-s1/_data',
    ...extra,
  });

  it('mounts the session volume (made by the IDE) and makes it the local repository', async () => {
    const fake = fakeEngine({ exitCode: 0, mavenVolume: mavenVolume() });
    await (
      await executorOver(fake).executor.start(runSpec(), () => undefined)
    ).finished;

    // The toolchain never creates it: the IDE does, so that the volume gets the student's ownership.
    expect(fake.mocks.createVolume).not.toHaveBeenCalled();
    expect(fake.created[0]?.mounts).toEqual([
      { volume: 'tpi-ws-s-s1', target: '/workspace', noCopy: true },
      { volume: 'tpi-egcfg-s1', target: '/etc/tpi-egress', readOnly: true },
      { volume: 'tpi-m2-s1', target: '/opt/tpi/maven-repository', noCopy: true },
    ]);
    expect(fake.created[0]?.env).toMatchObject({
      MAVEN_CONFIG: '/home/tpi/.m2',
      MAVEN_OPTS: '-Duser.home=/home/tpi -Dmaven.repo.local=/opt/tpi/maven-repository',
    });
    expect(fake.created[0]).toMatchObject({
      user: '1000:1000',
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
    });
  });

  it('runs as before, with the repository on the throwaway HOME, when the volume is missing', async () => {
    const fake = fakeEngine({ exitCode: 0 });
    await (
      await executorOver(fake).executor.start(runSpec(), () => undefined)
    ).finished;

    expect(fake.created[0]?.mounts?.map((mount) => mount.volume)).not.toContain('tpi-m2-s1');
    expect(fake.created[0]?.env).toMatchObject({ MAVEN_OPTS: '-Duser.home=/home/tpi' });
  });

  it.each([
    ['another session', { labels: { 'tpi.session': 's2', 'tpi.role': 'maven-cache' } }],
    ['another role', { labels: { 'tpi.session': 's1', 'tpi.role': 'npm-cache' } }],
    ['a driver option (a host directory)', { options: { type: 'none', o: 'bind', device: '/' } }],
    ['another driver', { driver: 'nfs' }],
  ])('does not mount a volume of %s', async (_what, extra: Partial<VolumeInfo>) => {
    const fake = fakeEngine({ exitCode: 0, mavenVolume: mavenVolume(extra) });
    await (
      await executorOver(fake).executor.start(runSpec(), () => undefined)
    ).finished;

    expect(fake.created[0]?.mounts?.map((mount) => mount.volume)).not.toContain('tpi-m2-s1');
    expect(fake.created[0]?.env).not.toHaveProperty(
      'MAVEN_OPTS',
      expect.stringContaining('maven.repo.local'),
    );
  });

  it('is only for Maven: a Node run never mounts it', async () => {
    const stack = parseStack({
      schemaVersion: 1,
      toolchains: [
        {
          alias: 'node',
          image: `node@${DIGEST}`,
          workdir: '/workspace',
          kinds: ['BUILD', 'RUN', 'TEST'],
          limits: { cpus: 2, memoryMb: 1536, timeoutSec: 600, pids: 512 },
        },
      ],
    });
    const node = stack.ok ? stack.value.toolchains[0] : undefined;
    if (node === undefined) throw new Error('bad fixture');
    const fake = fakeEngine({ exitCode: 0, mavenVolume: mavenVolume() });
    await (
      await executorOver(fake).executor.start({ ...runSpec(), toolchain: node }, () => undefined)
    ).finished;

    expect(fake.created[0]?.mounts?.map((mount) => mount.volume)).not.toContain('tpi-m2-s1');
  });
});

it('captures the exact execution binding and rejects inspection after targeted kill', async () => {
  const fake = fakeEngine();
  const id = 'c'.repeat(64);
  const info = {
    id,
    state: 'running' as const,
    name: 'owned',
    image: IMAGE,
    labels: { 'tpi.session': 's1', 'tpi.attempt': 'a1', 'tpi.run': 'r1', 'tpi.role': 'toolchain' },
    addresses: { 'tpi-egi-s1': '172.20.0.3' },
  };
  fake.mocks.inspectContainer.mockResolvedValue(info);
  const attachProcess = vi.fn((request: Parameters<ContainerEnginePort['attachProcess']>[0]) => {
    request.onStdout(
      ' sl local_address rem_address st\n0: 00000000:1069 00000000:0000 0A 0 0 0 0 0 0\n',
    );
    return Promise.resolve({
      done: Promise.resolve({ exitCode: 0 }),
      stop: vi.fn(),
      endInput: vi.fn(),
    });
  });
  Object.assign(fake.engine, { attachProcess });
  const execution = await executorOver(fake).executor.start(
    { ...runSpec(), attemptKey: 'a1' },
    () => undefined,
  );
  await expect(execution.discoverFrontendListener?.()).resolves.toMatchObject({
    containerId: id,
    sessionId: 's1',
    runId: 'r1',
    host: '172.20.0.3',
    port: 4201,
  });
  expect(attachProcess.mock.calls[0]?.[0].containerId).toBe(id);
  await execution.kill();
  await expect(execution.discoverFrontendListener?.()).rejects.toThrow();
  await execution.finished;
});

describe('heap sizing of toolchain runs', () => {
  const envOf = async (
    extra: Partial<ToolchainRunSpec>,
  ): Promise<Readonly<Record<string, string>>> => {
    const fake = fakeEngine({ exitCode: 0 });
    const execution = await executorOver(fake).executor.start(
      { ...runSpec(), ...extra },
      () => undefined,
    );
    await execution.finished;
    return fake.created[0]?.env ?? {};
  };
  const base = runSpec().toolchain;
  const node = (memoryMb: number): ToolchainRunSpec['toolchain'] => ({
    ...base,
    alias: 'node',
    image: `node@${DIGEST}`,
    limits: { ...base.limits, memoryMb },
  });

  it('exposes the constants', () => {
    expect(JAVA_HEAP_OPTIONS).toBe('-XX:MaxRAMPercentage=25 -XX:+UseSerialGC');
    expect(MAX_NODE_OLD_SPACE_MB).toBe(768);
  });

  it.each([
    ['maven', 1536, { JAVA_TOOL_OPTIONS: '-XX:MaxRAMPercentage=25 -XX:+UseSerialGC' }],
    ['node', 1024, { NODE_OPTIONS: '--max-old-space-size=512' }],
    ['node', 1536, { NODE_OPTIONS: '--max-old-space-size=768' }],
    ['node', 4096, { NODE_OPTIONS: '--max-old-space-size=768' }],
    ['node', 601, { NODE_OPTIONS: '--max-old-space-size=300' }],
    ['dotnet', 1280, { DOTNET_gcServer: '0' }],
    ['unknown', 2048, {}],
  ] as const)('gives a %s toolchain of %d MB its own settings', (family, memoryMb, expected) => {
    expect(heapSizingEnvironment(family, memoryMb)).toEqual(expected);
  });

  it('caps every JVM of a Maven run and keeps the Maven variables', async () => {
    const env = await envOf({});
    expect(env['JAVA_TOOL_OPTIONS']).toBe(JAVA_HEAP_OPTIONS);
    expect(env['MAVEN_OPTS']).toBe('-Duser.home=/home/tpi');
    expect(env).not.toHaveProperty('NODE_OPTIONS');
    expect(env).not.toHaveProperty('DOTNET_gcServer');
  });

  it('sizes the Node heap from the clamped limit', async () => {
    expect((await envOf({ toolchain: node(1024), command: ['npm', 'test'] }))['NODE_OPTIONS']).toBe(
      '--max-old-space-size=512',
    );
    // 16384 is clamped to MAX_TOOLCHAIN_MEMORY_MB (4096) first: half is 2048, capped at 768.
    expect(
      (await envOf({ toolchain: node(16384), command: ['npm', 'test'] }))['NODE_OPTIONS'],
    ).toBe('--max-old-space-size=768');
    expect(await envOf({ toolchain: node(1024), command: ['npm', 'test'] })).not.toHaveProperty(
      'JAVA_TOOL_OPTIONS',
    );
  });

  it('uses workstation GC for .NET', async () => {
    const env = await envOf({
      toolchain: { ...base, alias: 'dotnet', image: `registry.example/dotnet@${DIGEST}` },
      command: ['dotnet', 'test'],
    });
    expect(env['DOTNET_gcServer']).toBe('0');
    expect(env).not.toHaveProperty('JAVA_TOOL_OPTIONS');
    expect(env).not.toHaveProperty('NODE_OPTIONS');
  });

  it('sets nothing for a toolchain of an unknown family', async () => {
    const env = await envOf({
      toolchain: { ...base, alias: 'custom', image: `custom/tool@${DIGEST}` },
    });
    expect(env).not.toHaveProperty('JAVA_TOOL_OPTIONS');
    expect(env).not.toHaveProperty('NODE_OPTIONS');
    expect(env).not.toHaveProperty('DOTNET_gcServer');
  });

  it('follows the runner profile of a v2 component, whatever its alias', async () => {
    const env = await envOf({
      toolchain: { ...base, alias: 'web', image: `custom/web@${DIGEST}`, runnerProfile: 'node' },
    });
    expect(env['NODE_OPTIONS']).toBe('--max-old-space-size=512');
  });

  it('lets a variable of the stack win', async () => {
    const env = await envOf({
      toolchain: node(1024),
      command: ['npm', 'test'],
      env: { NODE_OPTIONS: '--max-old-space-size=256' },
    });
    expect(env['NODE_OPTIONS']).toBe('--max-old-space-size=256');
  });
});
