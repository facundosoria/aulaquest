import { describe, expect, it, vi, type Mock } from 'vitest';
import type { PortMapping, StackService } from '@tpi/contracts';
import { createCancellationToken } from './cancellation';
import { assertContainerSpecAllowed } from './container-policy';
import { PortError } from './errors';
import { SESSION_LABEL_KEY, sessionLabels } from './labels';
import type {
  AttachRequest,
  AttachedProcess,
  ContainerEnginePort,
  ContainerInfo,
  ContainerSpec,
  NetworkInfo,
  NetworkSpec,
  ResourceFilter,
  ResourceRef,
} from './ports/container-engine';
import {
  DEFAULT_SERVICE_PIDS_LIMIT,
  SERVICE_ALIAS_LABEL_KEY,
  SPEC_LABEL_KEY,
  createServiceSupervisor,
  type ServiceSupervisorDeps,
  serviceContainerName,
  serviceForwarderContainerName,
  serviceForwarderNetworkName,
  toolchainForwarderContainerName,
} from './service-supervisor';
import { createFakeTime, flushPromises } from './testing/fakes';

const DIGEST = `sha256:${'b'.repeat(64)}`;
const POSTGRES = `postgres@${DIGEST}`;
const FORWARDER_IMAGE = `tpi-egress-proxy@${DIGEST}`;
/** Address the fake engine reports for every network of a container. */
const FAKE_IP = '172.18.0.10';

const service = (overrides: Partial<StackService> = {}): StackService => ({
  alias: 'db',
  image: POSTGRES,
  env: { POSTGRES_DB: 'app' },
  ports: [5432],
  limits: { cpus: 1, memoryMb: 512 },
  ...overrides,
});

const mapping = (overrides: Partial<PortMapping> = {}): PortMapping => ({
  name: 'app',
  containerPort: 5432,
  hostPort: 15432,
  protocol: 'tcp',
  ...overrides,
});

interface FakeContainer {
  readonly id: string;
  readonly spec: ContainerSpec;
  state: 'running' | 'exited';
  exitCode?: number;
}

interface FakeEngine {
  readonly engine: ContainerEnginePort;
  readonly containers: FakeContainer[];
  readonly networks: NetworkSpec[];
  readonly attachCalls: AttachRequest[];
  /**
   * Exit codes the next `attachProcess` calls answer, in order; the LAST one repeats (set a single
   * entry to make every health command answer the same), `'hang'` waits for `stop()`. Empty: 0.
   */
  attachResults: ({ exitCode: number | null } | 'hang')[];
  readonly startCalls: string[];
  /** Containers whose `startContainer` fails, keyed by container name. */
  readonly startErrors: Map<string, PortError>;
  /** Containers that exit right after a successful start, keyed by container name. */
  readonly exitOnStart: Set<string>;
  /** Every `removeContainer` call with the options it was given. */
  readonly removeCalls: { id: string; removeVolumes: boolean | undefined }[];
  /** Report containers without any address (the fail-closed DNS path). */
  hideAddresses: boolean;
  /** Address the fake engine reports on every container network (drift simulation). */
  address: string;
}

/** In-memory engine that applies the real policy guard, like the Docker adapter would. */
function fakeEngine(): FakeEngine {
  const containers: FakeContainer[] = [];
  const networks: NetworkSpec[] = [];
  const attachCalls: AttachRequest[] = [];
  const startCalls: string[] = [];
  const startErrors = new Map<string, PortError>();
  const exitOnStart = new Set<string>();
  const removeCalls: { id: string; removeVolumes: boolean | undefined }[] = [];
  let nextId = 0;

  const matches = (labels: Readonly<Record<string, string>>, filter: ResourceFilter): boolean =>
    Object.entries(filter.labels ?? {}).every(([key, value]) => labels[key] === value) &&
    (filter.hasLabelKeys ?? []).every((key) => labels[key] !== undefined);

  const toInfo = (container: FakeContainer): ContainerInfo => {
    const addresses: Record<string, string> = {};
    if (!state.hideAddresses) {
      for (const network of [container.spec.network, ...(container.spec.extraNetworks ?? [])]) {
        if (network !== undefined) addresses[network] = state.address;
      }
    }
    return {
      id: container.id,
      name: container.spec.name,
      image: container.spec.image,
      state: container.state,
      ...(container.exitCode === undefined ? {} : { exitCode: container.exitCode }),
      ...(Object.keys(addresses).length === 0 ? {} : { addresses }),
      // Like Docker: a published port reports the loopback binding (port 0 gets a daemon-picked one).
      ...(container.spec.ports === undefined
        ? {}
        : {
            publishedPorts: container.spec.ports.map((port) => ({
              containerPort: port.containerPort,
              hostPort: port.hostPort === 0 ? 49153 : port.hostPort,
              protocol: port.protocol,
            })),
          }),
      labels: container.spec.labels,
    };
  };

  const engine = {
    hasImage: vi.fn(() => Promise.resolve(true)),
    createContainer: vi.fn((spec: ContainerSpec) => {
      assertContainerSpecAllowed(spec);
      const id = `c${String((nextId += 1))}`;
      containers.push({ id, spec, state: 'running' });
      return Promise.resolve(id);
    }),
    startContainer: vi.fn((id: string) => {
      startCalls.push(id);
      const container = containers.find((c) => c.id === id);
      const failure = container === undefined ? undefined : startErrors.get(container.spec.name);
      if (failure !== undefined) return Promise.reject(failure);
      if (container !== undefined && exitOnStart.has(container.spec.name)) {
        container.state = 'exited';
        container.exitCode = 1;
      }
      return Promise.resolve();
    }),
    inspectContainer: vi.fn((id: string) => {
      const container = containers.find((c) => c.id === id);
      if (container === undefined) {
        return Promise.reject(new PortError('not-found', `No such container: ${id}`));
      }
      return Promise.resolve(toInfo(container));
    }),
    removeContainer: vi.fn((id: string, options?: { force?: boolean; removeVolumes?: boolean }) => {
      removeCalls.push({ id, removeVolumes: options?.removeVolumes });
      const index = containers.findIndex((c) => c.id === id);
      if (index >= 0) containers.splice(index, 1);
      return Promise.resolve();
    }),
    listContainers: vi.fn((filter: ResourceFilter) =>
      Promise.resolve(containers.filter((c) => matches(c.spec.labels, filter)).map(toInfo)),
    ),
    createNetwork: vi.fn((spec: NetworkSpec) => {
      if (networks.some((n) => n.name === spec.name)) {
        return Promise.reject(new PortError('conflict', 'network already exists'));
      }
      networks.push(spec);
      return Promise.resolve(spec.name);
    }),
    inspectNetwork: vi.fn((name: string) => {
      const network = networks.find((n) => n.name === name);
      if (network === undefined) {
        return Promise.reject(new PortError('not-found', `Network "${name}" does not exist.`));
      }
      return Promise.resolve<NetworkInfo>({
        id: name,
        name,
        internal: network.internal,
        hostIsolated: network.hostIsolated === true,
        labels: network.labels,
      });
    }),
    listNetworks: vi.fn((filter: ResourceFilter) =>
      Promise.resolve<readonly ResourceRef[]>(
        networks
          .filter((n) => matches(n.labels, filter))
          .map((n) => ({ id: n.name, name: n.name, labels: n.labels })),
      ),
    ),
    attachProcess: vi.fn((request: AttachRequest) => {
      attachCalls.push(request);
      const next =
        state.attachResults.length > 1 ? state.attachResults.shift() : state.attachResults[0];
      const result = next ?? { exitCode: 0 };
      let settle!: (value: { exitCode: number | null }) => void;
      const done = new Promise<{ exitCode: number | null }>((resolve) => {
        settle = resolve;
      });
      const attached: AttachedProcess = {
        write: () => undefined,
        endInput: () => undefined,
        stop: () => {
          settle({ exitCode: null });
        },
        done,
      };
      if (result !== 'hang') settle(result);
      return Promise.resolve(attached);
    }),
  } as unknown as ContainerEnginePort;

  const state: FakeEngine = {
    engine,
    containers,
    networks,
    attachCalls,
    attachResults: [],
    startCalls,
    startErrors,
    exitOnStart,
    removeCalls,
    hideAddresses: false,
    address: FAKE_IP,
  };
  return state;
}

function supervisorOver(
  fake: FakeEngine,
  time = createFakeTime(),
  pollMs = 1_000,
  appNetwork?: ServiceSupervisorDeps['appNetwork'],
) {
  return {
    time,
    supervisor: createServiceSupervisor({
      engine: fake.engine,
      clock: time.clock,
      schedule: time.schedule,
      internalNetwork: (sessionId) => `tpi-egi-${sessionId}`,
      forwarderNetwork: serviceForwarderNetworkName,
      forwarderImage: () => Promise.resolve(FORWARDER_IMAGE),
      healthPollIntervalMs: pollMs,
      ...(appNetwork === undefined ? {} : { appNetwork }),
    }),
  };
}

const setup = () => {
  const fake = fakeEngine();
  const { supervisor, time } = supervisorOver(fake);
  return { ...fake, supervisor, time };
};

/** Moves the fake clock in steps so every scheduled health poll can run between steps. */
async function advanceBy(time: { advance(ms: number): void }, ms: number, stepMs = 1_000) {
  for (let elapsed = 0; elapsed < ms; elapsed += stepMs) {
    time.advance(stepMs);
    await flushPromises();
  }
}

/** Seeds a container the supervisor did not create (an orphan of an earlier stack). */
function seedContainer(
  fake: FakeEngine,
  name: string,
  role: string,
  labels: Readonly<Record<string, string>>,
): void {
  fake.containers.push({
    id: `seeded-${name}`,
    spec: {
      name,
      image: FORWARDER_IMAGE,
      network: serviceForwarderNetworkName('s1'),
      labels: sessionLabels('s1', { 'tpi.role': role, ...labels }),
    },
    state: 'running',
  });
}

describe('createServiceSupervisor (RUN-005, RUN-006, RUN-010)', () => {
  it('starts a declared service on the session internal network under its alias', async () => {
    const { supervisor, containers } = setup();
    await supervisor.ensureStarted('s1', [service()], []);

    expect(containers).toHaveLength(1);
    expect(containers[0]?.spec).toMatchObject({
      name: 'tpi-svc-s1-db',
      image: POSTGRES,
      env: { POSTGRES_DB: 'app' },
      network: 'tpi-egi-s1',
      networkAlias: 'db',
      limits: { cpus: 1, memoryMb: 512, pids: DEFAULT_SERVICE_PIDS_LIMIT },
      labels: {
        [SESSION_LABEL_KEY]: 's1',
        'tpi.role': 'service',
        [SERVICE_ALIAS_LABEL_KEY]: 'db',
      },
      noNewPrivileges: true,
    });
    // The service joins no further network, publishes nothing, mounts nothing (RUN-005, RUN-010)
    // and keeps the read-only/cap-drop exemption (the accepted envelope of a challenge image).
    expect(containers[0]?.spec.extraNetworks).toBeUndefined();
    expect(containers[0]?.spec.ports).toBeUndefined();
    expect(containers[0]?.spec.mounts).toBeUndefined();
    expect(containers[0]?.spec.readOnlyRootFs).toBeUndefined();
    expect(containers[0]?.spec.dropAllCapabilities).toBeUndefined();
    expect(containers[0]?.spec.labels[SPEC_LABEL_KEY]).toMatch(/^[0-9a-f]{16}$/);
  });

  it('publishes a declared port on loopback through one app-owned forwarder pinned to the service IP', async () => {
    const { supervisor, containers, networks } = setup();
    await supervisor.ensureStarted('s1', [service()], [mapping()]);

    expect(networks.map((n) => n.name)).toEqual([serviceForwarderNetworkName('s1')]);
    expect(networks[0]?.internal).toBe(false);
    expect(networks[0]?.labels).toMatchObject({ [SESSION_LABEL_KEY]: 's1' });

    const forwarder = containers.find(
      (c) => c.spec.name === serviceForwarderContainerName('s1', 15432),
    );
    expect(forwarder?.spec).toMatchObject({
      image: FORWARDER_IMAGE,
      user: '1000:1000',
      entrypoint: '/usr/local/bin/node',
      command: ['/opt/egress/forward.mjs'],
      network: serviceForwarderNetworkName('s1'),
      extraNetworks: ['tpi-egi-s1'],
      ports: [{ containerPort: 5432, hostPort: 15432, protocol: 'tcp', hostIp: '127.0.0.1' }],
      labels: {
        [SESSION_LABEL_KEY]: 's1',
        'tpi.role': 'service-forwarder',
        'tpi.port': '15432',
      },
    });
    // The upstream is the LITERAL address of the service on the session network: no DNS lookup
    // the Docker host or the LAN could answer (fail closed, RUN-006/RUN-015).
    expect(forwarder?.spec.env).toMatchObject({
      TPI_FORWARD_LISTEN_PORT: '5432',
      TPI_FORWARD_UPSTREAM_HOST: FAKE_IP,
      TPI_FORWARD_UPSTREAM_PORT: '5432',
    });
  });

  it('reuses a running service on the same declaration, and replaces one that stopped', async () => {
    const { supervisor, containers } = setup();
    await supervisor.ensureStarted('s1', [service()], [mapping()]);
    const before = containers.length;
    await supervisor.ensureStarted('s1', [service()], [mapping()]);
    expect(containers).toHaveLength(before);

    // The service died behind the app: the next run replaces it instead of reusing it.
    const running = containers.find((c) => c.spec.name === serviceContainerName('s1', 'db'));
    if (running === undefined) throw new Error('service not started');
    running.state = 'exited';
    running.exitCode = 1;
    await supervisor.ensureStarted('s1', [service()], [mapping()]);
    expect(containers.find((c) => c.spec.name === serviceContainerName('s1', 'db'))?.state).toBe(
      'running',
    );
  });

  it('runs parallel calls of one session once (the first creates, the rest reuse)', async () => {
    const { supervisor, containers } = setup();
    await Promise.all([
      supervisor.ensureStarted('s1', [service()], [mapping()]),
      supervisor.ensureStarted('s1', [service()], [mapping()]),
    ]);
    expect(containers.filter((c) => c.spec.name === serviceContainerName('s1', 'db'))).toHaveLength(
      1,
    );
    expect(
      containers.filter((c) => c.spec.name === serviceForwarderContainerName('s1', 15432)),
    ).toHaveLength(1);
  });

  it('rejects an invalid session id before touching the engine', async () => {
    const { supervisor, containers } = setup();
    await expect(supervisor.ensureStarted('bad id', [service()], [])).rejects.toMatchObject({
      code: 'denied',
    });
    expect(containers).toHaveLength(0);
  });

  describe('declaration drift and orphans (RUN-010)', () => {
    it('recreates the service when its declaration changes and reuses it when it does not', async () => {
      const { supervisor, containers, removeCalls } = setup();
      await supervisor.ensureStarted('s1', [service()], []);

      await supervisor.ensureStarted('s1', [service()], []);
      const first = containers.find((c) => c.spec.name === serviceContainerName('s1', 'db'));
      expect(first?.id).toBe('c1');

      // Environment drift: a different declaration must not reuse the old container.
      await supervisor.ensureStarted('s1', [service({ env: { POSTGRES_DB: 'other' } })], []);
      const second = containers.find((c) => c.spec.name === serviceContainerName('s1', 'db'));
      expect(second?.id).not.toBe('c1');
      expect(second?.state).toBe('running');
      // The replaced container was removed with its anonymous volumes (RUN-010: data is ephemeral).
      expect(removeCalls).toContainEqual({ id: 'c1', removeVolumes: true });

      // Limits drift is drift too.
      await supervisor.ensureStarted(
        's1',
        [service({ env: { POSTGRES_DB: 'other' }, limits: { cpus: 2, memoryMb: 1024 } })],
        [],
      );
      const third = containers.find((c) => c.spec.name === serviceContainerName('s1', 'db'));
      expect(third?.id).not.toBe(second?.id);
    });

    it('recreates the forwarder when its mapping or the service address changes', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);
      const forwarderName = serviceForwarderContainerName('s1', 15432);
      const current = () => fake.containers.find((c) => c.spec.name === forwarderName);

      await supervisor.ensureStarted('s1', [service()], [mapping()]);
      const first = current();
      expect(first?.id).toBeDefined();

      // Same mapping and address: reused.
      await supervisor.ensureStarted('s1', [service()], [mapping()]);
      expect(current()?.id).toBe(first?.id);

      // The mapping declaration changed: the old forwarder is stale and is replaced.
      await supervisor.ensureStarted('s1', [service()], [mapping({ name: 'web2' })]);
      const second = current();
      expect(second?.id).not.toBe(first?.id);

      // The service address changed (it came back on another IP): replace, never dial a stale one.
      fake.address = '172.18.0.99';
      await supervisor.ensureStarted('s1', [service()], [mapping({ name: 'web2' })]);
      const third = current();
      expect(third?.id).not.toBe(second?.id);
      expect(third?.spec.env?.['TPI_FORWARD_UPSTREAM_HOST']).toBe('172.18.0.99');
    });

    it('removes a stale service or forwarder the stack no longer declares', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);
      seedContainer(fake, 'tpi-svcf-s1-59999', 'service-forwarder', {
        [SPEC_LABEL_KEY]: 'deadbeef',
      });
      seedContainer(fake, 'tpi-svc-s1-old', 'service', { [SPEC_LABEL_KEY]: 'deadbeef' });

      await supervisor.ensureStarted('s1', [service()], [mapping()]);

      expect(fake.containers.some((c) => c.spec.name === 'tpi-svcf-s1-59999')).toBe(false);
      expect(fake.containers.some((c) => c.spec.name === 'tpi-svc-s1-old')).toBe(false);
      // Orphans are removed with their volumes too.
      expect(
        fake.removeCalls.filter((call) => call.removeVolumes === true).map((call) => call.id),
      ).toEqual(expect.arrayContaining(['seeded-tpi-svcf-s1-59999', 'seeded-tpi-svc-s1-old']));
    });
  });

  describe('stale resources (RUN-010)', () => {
    it('removes the service and its forwarder when a later run declares an empty stack', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);
      await supervisor.ensureStarted('s1', [service()], [mapping()]);
      expect(fake.containers).toHaveLength(2);

      await supervisor.ensureStarted('s1', [], []);

      expect(fake.containers).toHaveLength(0);
    });
  });

  describe('sessions that never declared a stack (availability)', () => {
    const listMock = (fake: FakeEngine): Mock =>
      (fake.engine as unknown as { listContainers: Mock }).listContainers;
    const engineCalls = (fake: FakeEngine): number =>
      Object.values(
        fake.engine as unknown as Record<string, { mock: { calls: unknown[] } }>,
      ).reduce((total, fn) => total + fn.mock.calls.length, 0);

    it('does nothing at all for an empty stack on a session that never started anything', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);

      await supervisor.ensureStarted('s1', [], []);

      expect(engineCalls(fake)).toBe(0);
    });

    it('does not fail an empty-stack run when the engine cannot list containers', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);
      listMock(fake).mockRejectedValue(new PortError('unknown', 'docker ps hangs'));

      await expect(supervisor.ensureStarted('s1', [], [])).resolves.toBeUndefined();
    });

    it('starts the services of run B after an empty-stack run A of the same fresh session', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);

      const runA = supervisor.ensureStarted('s1', [], []);
      const runB = supervisor.ensureStarted('s1', [service()], []);
      await Promise.all([runA, runB]);

      expect(fake.containers.map((c) => c.spec.name)).toEqual([serviceContainerName('s1', 'db')]);
    });

    it('does not let a pending empty-stack cleanup swallow the services of a concurrent run', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);
      await supervisor.ensureStarted('s1', [service()], [mapping()]);

      const runA = supervisor.ensureStarted('s1', [], []);
      const runB = supervisor.ensureStarted('s1', [service()], []);
      await Promise.all([runA, runB]);

      expect(fake.containers.map((c) => c.spec.name)).toEqual([serviceContainerName('s1', 'db')]);
    });

    it('stops tracking the session once an empty stack cleaned it up', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);
      await supervisor.ensureStarted('s1', [service()], []);
      await supervisor.ensureStarted('s1', [], []);
      const callsAfterCleanup = engineCalls(fake);

      await supervisor.ensureStarted('s1', [], []);

      expect(engineCalls(fake)).toBe(callsAfterCleanup);
    });

    it('lists the session containers only once (prune, no second reconcile) for an empty stack', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);
      await supervisor.ensureStarted('s1', [service()], []);
      listMock(fake).mockClear();

      await supervisor.ensureStarted('s1', [], []);

      expect(listMock(fake)).toHaveBeenCalledTimes(2);
    });

    it('stops pruning when the run is cancelled', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);
      await supervisor.ensureStarted('s1', [service()], []);
      const token = createCancellationToken();
      listMock(fake).mockImplementation(async () => {
        token.abort();
        return Promise.resolve(
          fake.containers.map((c) => ({
            id: c.id,
            name: c.spec.name,
            image: c.spec.image,
            state: c.state,
            labels: c.spec.labels,
          })),
        );
      });

      await expect(supervisor.ensureStarted('s1', [], [], token)).rejects.toMatchObject({
        code: 'timeout',
      });
      expect(fake.removeCalls).toHaveLength(0);
    });
  });

  describe('stale resources before the health wait (RUN-010)', () => {
    it('prunes a stale forwarder before the new service health wait, so a failed bring-up leaves none', async () => {
      const fake = fakeEngine();
      const { supervisor, time } = supervisorOver(fake);
      seedContainer(fake, 'tpi-svcf-s1-59999', 'service-forwarder', {
        [SPEC_LABEL_KEY]: 'deadbeef',
      });
      fake.attachResults = [{ exitCode: 1 }];
      const db = service({ health: { cmd: 'pg_isready', timeoutSec: 3 } });

      const pending = supervisor.ensureStarted('s1', [db], []);
      const settled = expect(pending).rejects.toThrow(/Service "db".*3 s/);
      await flushPromises();
      await advanceBy(time, 3_000);
      await settled;

      expect(fake.containers.some((c) => c.spec.name === 'tpi-svcf-s1-59999')).toBe(false);
    });

    it('leaves a forwarder with the right name but a stale hash to the later reconcile', async () => {
      const fake = fakeEngine();
      const { supervisor, time } = supervisorOver(fake);
      seedContainer(fake, serviceForwarderContainerName('s1', 15432), 'service-forwarder', {
        [SPEC_LABEL_KEY]: 'deadbeef',
      });
      fake.attachResults = [{ exitCode: 1 }];
      const db = service({ health: { cmd: 'pg_isready', timeoutSec: 3 } });

      const pending = supervisor.ensureStarted('s1', [db], [mapping()]);
      const settled = expect(pending).rejects.toThrow(/Service "db".*3 s/);
      await flushPromises();
      await advanceBy(time, 3_000);
      await settled;

      // The prune is name-based: only reconcile (after the address is known) compares hashes.
      expect(
        fake.containers.some((c) => c.spec.name === serviceForwarderContainerName('s1', 15432)),
      ).toBe(true);
    });

    it('keeps an expected, still-valid service and forwarder while pruning', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);
      await supervisor.ensureStarted('s1', [service()], [mapping()]);
      const before = fake.containers.map((c) => c.id);

      await supervisor.ensureStarted('s1', [service()], [mapping()]);

      expect(fake.containers.map((c) => c.id)).toEqual(before);
      expect(fake.removeCalls).toHaveLength(0);
    });
  });

  it('rejects two services whose aliases differ only by case (one DNS name)', async () => {
    const fake = fakeEngine();
    const { supervisor } = supervisorOver(fake);

    await expect(
      supervisor.ensureStarted('s1', [service({ alias: 'DB' }), service({ alias: 'db' })], []),
    ).rejects.toMatchObject({ code: 'configuration' });
    expect(fake.containers).toHaveLength(0);
  });

  describe('stack configuration (CON-400, RUN-006)', () => {
    const rejectsConfiguration = async (services: StackService[], ports: PortMapping[]) => {
      const { supervisor, containers, networks } = setup();
      await expect(supervisor.ensureStarted('s1', services, ports)).rejects.toMatchObject({
        code: 'configuration',
      });
      expect(containers).toHaveLength(0);
      expect(networks).toHaveLength(0);
    };

    it('rejects a port mapping no service declares', async () => {
      await rejectsConfiguration([service({ ports: [6432] })], [mapping()]);
    });

    it('rejects a port mapping more than one service declares', async () => {
      await rejectsConfiguration(
        [service(), service({ alias: 'db2', ports: [5432] })],
        [mapping()],
      );
    });

    it('rejects a mapping that a service declares and that also names a toolchain', async () => {
      const { supervisor, containers } = setup();
      await expect(
        supervisor.ensureStarted('s1', [service()], [mapping({ toolchain: 'node' })]),
      ).rejects.toThrow(/"app".*5432.*service "db".*toolchain "node".*never both/);
      expect(containers).toHaveLength(0);
    });

    it('accepts a mapping that names a toolchain and starts nothing for it here', async () => {
      const { supervisor, containers, networks } = setup();
      await supervisor.ensureStarted(
        's1',
        [],
        [mapping({ name: 'frontend', containerPort: 4200, hostPort: 14200, toolchain: 'node' })],
      );
      expect(containers).toHaveLength(0);
      expect(networks).toHaveLength(0);
    });

    it('still publishes the service mappings that sit next to a toolchain one', async () => {
      const { supervisor, containers } = setup();
      await supervisor.ensureStarted(
        's1',
        [service()],
        [
          mapping(),
          mapping({ name: 'frontend', containerPort: 4200, hostPort: 14200, toolchain: 'node' }),
        ],
      );
      const forwarders = containers
        .map((c) => c.spec.name)
        .filter((name) => name.startsWith('tpi-svcf-'));
      expect(forwarders).toEqual([serviceForwarderContainerName('s1', 15432)]);
    });

    it('rejects two mappings that want the same host port', async () => {
      await rejectsConfiguration([service()], [mapping(), mapping({ name: 'db-copy' })]);
    });

    it('lets several host_publication AUTO ports (host port 0) coexist: the engine allocates them', async () => {
      const { supervisor, containers } = setup();
      await supervisor.ensureStarted(
        's1',
        [],
        [
          mapping({ name: 'api-a', containerPort: 8080, hostPort: 0, toolchain: 'api-a' }),
          mapping({ name: 'api-b', containerPort: 8080, hostPort: 0, toolchain: 'api-b' }),
        ],
      );
      expect(containers).toHaveLength(0);
    });

    it('rejects a UDP mapping: the forwarder publishes TCP only', async () => {
      await rejectsConfiguration([service()], [mapping({ protocol: 'udp' })]);
    });

    it('rejects an alias that cannot be a Docker DNS name', async () => {
      await rejectsConfiguration([service({ alias: 'db/../x' })], []);
    });

    it('rejects the reserved aliases tpi-* and localhost', async () => {
      for (const alias of ['tpi-git-relay', 'tpi-anything', 'TPI-x', 'localhost', 'LocalHost']) {
        await rejectsConfiguration([service({ alias })], []);
      }
    });

    it('reports the mapping name and the container port it could not resolve', async () => {
      const { supervisor } = setup();
      await expect(
        supervisor.ensureStarted('s1', [service({ ports: [] })], [mapping()]),
      ).rejects.toThrow(/"app".*5432.*no service declares it/);
    });

    it('fails closed when the service has no address on the session network', async () => {
      const fake = fakeEngine();
      const { supervisor } = supervisorOver(fake);
      fake.hideAddresses = true;

      await expect(supervisor.ensureStarted('s1', [service()], [mapping()])).rejects.toMatchObject({
        code: 'configuration',
      });
      // The service started, but no forwarder exists and its network was never created.
      expect(
        fake.containers.some((c) => c.spec.name === serviceForwarderContainerName('s1', 15432)),
      ).toBe(false);
      expect(fake.networks).toHaveLength(0);
    });
  });

  describe('health gate (RUN-010)', () => {
    it('waits until the declared command exits 0, polling with the configured interval', async () => {
      const fake = fakeEngine();
      const { supervisor, time } = supervisorOver(fake);
      fake.attachResults = [{ exitCode: 1 }, { exitCode: 0 }];
      const db = service({ health: { cmd: 'pg_isready', timeoutSec: 30 } });

      const pending = supervisor.ensureStarted('s1', [db], []);
      await flushPromises();
      expect(fake.attachCalls).toHaveLength(1);
      time.advance(1_000);
      await expect(pending).resolves.toBeUndefined();
      expect(fake.attachCalls).toHaveLength(2);
      expect(fake.attachCalls[0]?.command).toEqual(['/bin/sh', '-c', 'pg_isready']);
      expect(fake.attachCalls[0]?.user).toBeUndefined();
    });

    it('fails with the service, its command and ITS configured timeout when it never turns healthy', async () => {
      const fake = fakeEngine();
      const { supervisor, time } = supervisorOver(fake);
      fake.attachResults = [{ exitCode: 1 }];
      const db = service({ health: { cmd: 'pg_isready', timeoutSec: 3 } });

      const pending = supervisor.ensureStarted('s1', [db], []);
      await flushPromises();
      // Not a global constant: the failure lands at the 3 s the stack configured.
      await advanceBy(time, 3_000);
      await expect(pending).rejects.toThrow(
        /Service "db".*3 s.*stack\.services\[\]\.health\.timeoutSec.*pg_isready/,
      );
    });

    it('honours each service timeout separately (RUN-010)', async () => {
      const fake = fakeEngine();
      const { supervisor, time } = supervisorOver(fake);
      fake.attachResults = [{ exitCode: 1 }];
      const quick = service({ alias: 'queue', health: { cmd: 'redis-cli ping', timeoutSec: 2 } });

      const pending = supervisor.ensureStarted('s1', [quick], []);
      await flushPromises();
      await advanceBy(time, 2_000);
      await expect(pending).rejects.toThrow(/Service "queue".*2 s.*redis-cli ping/);
    });

    it('fails fast when the service container exits while being waited on', async () => {
      const fake = fakeEngine();
      const { supervisor, time } = supervisorOver(fake);
      fake.attachResults = [{ exitCode: 1 }];
      const db = service({ health: { cmd: 'pg_isready', timeoutSec: 30 } });

      const pending = supervisor.ensureStarted('s1', [db], []);
      await flushPromises();
      const container = fake.containers[0];
      if (container === undefined) throw new Error('service not started');
      container.state = 'exited';
      container.exitCode = 1;
      time.advance(1_000);
      await expect(pending).rejects.toThrow(/Service "db" stopped before becoming healthy/);
    });

    it('does not exec anything for a service without health', async () => {
      const { supervisor, attachCalls } = setup();
      await supervisor.ensureStarted('s1', [service()], []);
      expect(attachCalls).toEqual([]);
    });

    it('settles promptly as cancelled when the run is cancelled while waiting (RUN-010)', async () => {
      const fake = fakeEngine();
      const { supervisor, time } = supervisorOver(fake);
      fake.attachResults = ['hang'];
      const db = service({ health: { cmd: 'pg_isready', timeoutSec: 30 } });
      const token = createCancellationToken();

      const pending = supervisor.ensureStarted('s1', [db], [], token);
      await flushPromises();
      expect(fake.attachCalls).toHaveLength(1);
      token.abort();

      await expect(pending).rejects.toThrow(/cancelled while the session services/);
      // Nothing is left scheduled: the health deadline was cancelled with the run.
      expect(time.pendingDelays()).toEqual([]);
    });

    it('refuses to start anything when the signal is already aborted', async () => {
      const { supervisor, containers } = setup();
      const token = createCancellationToken();
      token.abort();
      await expect(supervisor.ensureStarted('s1', [service()], [], token)).rejects.toMatchObject({
        code: 'timeout',
      });
      expect(containers).toHaveLength(0);
    });
  });

  it('fails when the forwarder stops right after starting (RUN-006)', async () => {
    const fake = fakeEngine();
    const { supervisor } = supervisorOver(fake);
    fake.exitOnStart.add(serviceForwarderContainerName('s1', 15432));

    await expect(supervisor.ensureStarted('s1', [service()], [mapping()])).rejects.toMatchObject({
      code: 'service',
    });
    // The dead forwarder is not left behind (with its volumes).
    expect(
      fake.containers.some((c) => c.spec.name === serviceForwarderContainerName('s1', 15432)),
    ).toBe(false);
  });

  it('fails with a clear conflict naming the host port and never picks another one', async () => {
    const fake = fakeEngine();
    const { supervisor } = supervisorOver(fake);
    fake.startErrors.set(
      serviceForwarderContainerName('s1', 15432),
      new PortError('conflict', 'Bind for 127.0.0.1:15432 failed: port is already allocated'),
    );

    await expect(supervisor.ensureStarted('s1', [service()], [mapping()])).rejects.toThrow(
      /Host port 15432.*"app".*already in use/,
    );
    // The forwarder was started once, no retry with another port, and it is not left behind.
    expect(
      fake.containers.some((c) => c.spec.name === serviceForwarderContainerName('s1', 15432)),
    ).toBe(false);
    expect(fake.startCalls).toHaveLength(2);
  });

  describe('toolchain server ports (RUN-006)', () => {
    const request = (ports: readonly PortMapping[]) => ({
      sessionId: 's1',
      runId: 'r1',
      containerId: 'toolchain-1',
      ports,
    });
    const api = (overrides: Partial<PortMapping> = {}): PortMapping =>
      mapping({ name: 'api', containerPort: 8080, hostPort: 0, toolchain: 'api', ...overrides });

    function withToolchain() {
      const fake = fakeEngine();
      fake.containers.push({
        id: 'toolchain-1',
        spec: {
          name: 'tpi-run-s1-r1',
          image: POSTGRES,
          network: 'tpi-egi-s1',
          extraNetworks: ['tpi-egt-s1'],
          labels: sessionLabels('s1'),
        },
        state: 'running',
      });
      return { fake, ...supervisorOver(fake) };
    }

    it('publishes an AUTO port through a forwarder to the toolchain IP and reads the real port back', async () => {
      const { fake, supervisor } = withToolchain();
      const publication = await supervisor.publishToolchainPorts(request([api()]));

      expect(publication.ports).toEqual([{ containerPort: 8080, hostPort: 49153 }]);
      const forwarder = fake.containers.find(
        (c) => c.spec.name === toolchainForwarderContainerName('s1', 'r1', 8080),
      );
      expect(forwarder?.spec).toMatchObject({
        network: serviceForwarderNetworkName('s1'),
        extraNetworks: ['tpi-egi-s1'],
        ports: [{ containerPort: 8080, hostPort: 0, protocol: 'tcp', hostIp: '127.0.0.1' }],
        labels: { 'tpi.role': 'toolchain-forwarder' },
      });
      expect(forwarder?.spec.env).toMatchObject({
        TPI_FORWARD_UPSTREAM_HOST: FAKE_IP,
        TPI_FORWARD_UPSTREAM_PORT: '8080',
      });
      // The toolchain itself publishes nothing: it is only on internal networks.
      expect(fake.containers[0]?.spec.ports).toBeUndefined();
    });

    it('keeps a fixed host port and removes the forwarders on release', async () => {
      const { fake, supervisor } = withToolchain();
      const publication = await supervisor.publishToolchainPorts(
        request([api({ hostPort: 18080 })]),
      );
      expect(publication.ports).toEqual([{ containerPort: 8080, hostPort: 18080 }]);

      await publication.release();
      expect(fake.containers.map((c) => c.spec.name)).toEqual(['tpi-run-s1-r1']);
      await expect(publication.release()).resolves.toBeUndefined();
    });

    describe('app endpoint (container mode)', () => {
      function withApp(join: () => Promise<boolean>) {
        const calls: string[] = [];
        const fake = fakeEngine();
        fake.containers.push({
          id: 'toolchain-1',
          spec: {
            name: 'tpi-run-s1-r1',
            image: POSTGRES,
            network: 'tpi-egi-s1',
            extraNetworks: ['tpi-egt-s1'],
            labels: sessionLabels('s1'),
          },
          state: 'running',
        });
        const { supervisor } = supervisorOver(fake, undefined, undefined, {
          join: (network, sessionId) => {
            calls.push(`join ${network} ${sessionId}`);
            return join();
          },
          leave: (network, sessionId) => {
            calls.push(`leave ${network} ${sessionId}`);
            return Promise.resolve();
          },
        });
        return { calls, supervisor, fake };
      }

      const secondRun = (fake: ReturnType<typeof fakeEngine>) => {
        fake.containers.push({
          id: 'toolchain-2',
          spec: {
            name: 'tpi-run-s1-r2',
            image: POSTGRES,
            network: 'tpi-egi-s1',
            extraNetworks: ['tpi-egt-s1'],
            labels: sessionLabels('s1'),
          },
          state: 'running',
        });
        return { ...request([api()]), runId: 'r2', containerId: 'toolchain-2' };
      };

      it('joins once for two servers of one session and leaves only when the last one is released', async () => {
        const { calls, supervisor, fake } = withApp(() => Promise.resolve(true));
        const web = await supervisor.publishToolchainPorts(request([api()]));
        const second = await supervisor.publishToolchainPorts(secondRun(fake));
        const network = serviceForwarderNetworkName('s1');

        expect(calls).toEqual([`join ${network} s1`]);

        await web.release();
        // The api server still runs: the app must keep its attachment.
        expect(calls).toEqual([`join ${network} s1`]);

        await second.release();
        expect(calls).toEqual([`join ${network} s1`, `leave ${network} s1`]);
      });

      it('joins once when two servers of one session start at the same time', async () => {
        const { calls, supervisor, fake } = withApp(() => Promise.resolve(true));
        await Promise.all([
          supervisor.publishToolchainPorts(request([api()])),
          supervisor.publishToolchainPorts(secondRun(fake)),
        ]);
        expect(calls).toEqual([`join ${serviceForwarderNetworkName('s1')} s1`]);
      });

      it('joins again after every server was released', async () => {
        const { calls, supervisor } = withApp(() => Promise.resolve(true));
        const first = await supervisor.publishToolchainPorts(request([api()]));
        await first.release();
        const again = await supervisor.publishToolchainPorts(request([api()]));
        await again.release();
        const network = serviceForwarderNetworkName('s1');
        expect(calls).toEqual([
          `join ${network} s1`,
          `leave ${network} s1`,
          `join ${network} s1`,
          `leave ${network} s1`,
        ]);
      });

      it('joins the app to the forwarder network and exposes the forwarder address until release', async () => {
        const { calls, supervisor } = withApp(() => Promise.resolve(true));
        const publication = await supervisor.publishToolchainPorts(request([api()]));

        expect(calls).toEqual([`join ${serviceForwarderNetworkName('s1')} s1`]);
        expect(supervisor.appEndpointOf?.(49153)).toEqual({ host: FAKE_IP, port: 8080 });
        expect(supervisor.appEndpointOf?.(1)).toBeUndefined();

        await publication.release();
        expect(supervisor.appEndpointOf?.(49153)).toBeUndefined();
        expect(calls).toEqual([
          `join ${serviceForwarderNetworkName('s1')} s1`,
          `leave ${serviceForwarderNetworkName('s1')} s1`,
        ]);
      });

      it('publishes without an app endpoint when no join is needed', async () => {
        const { calls, supervisor } = withApp(() => Promise.resolve(false));
        await supervisor.publishToolchainPorts(request([api()]));
        expect(supervisor.appEndpointOf?.(49153)).toBeUndefined();
        expect(calls).toHaveLength(1);
      });

      it('rejects, removes the forwarders and leaves nothing behind when the join fails', async () => {
        const { calls, supervisor } = withApp(() =>
          Promise.reject(new PortError('denied', 'cannot join')),
        );
        await expect(supervisor.publishToolchainPorts(request([api()]))).rejects.toThrow(
          /cannot join/,
        );
        expect(supervisor.appEndpointOf?.(49153)).toBeUndefined();
        expect(calls).toEqual([`join ${serviceForwarderNetworkName('s1')} s1`]);
      });
    });

    it('does nothing for a run without ports', async () => {
      const { fake, supervisor } = withToolchain();
      const publication = await supervisor.publishToolchainPorts(request([]));
      expect(publication.ports).toEqual([]);
      expect(fake.containers).toHaveLength(1);
    });

    it('fails closed without an address on the session network, leaving nothing behind', async () => {
      const { fake, supervisor } = withToolchain();
      fake.hideAddresses = true;
      await expect(supervisor.publishToolchainPorts(request([api()]))).rejects.toMatchObject({
        code: 'configuration',
      });
      expect(fake.containers).toHaveLength(1);
    });

    it('removes a forwarder that stops right after starting and fails the publication', async () => {
      const { fake, supervisor } = withToolchain();
      fake.exitOnStart.add(toolchainForwarderContainerName('s1', 'r1', 8080));
      await expect(supervisor.publishToolchainPorts(request([api()]))).rejects.toMatchObject({
        code: 'service',
      });
      expect(fake.containers).toHaveLength(1);
    });

    it('names the host port on a conflict, picks no other and cleans up the earlier forwarders', async () => {
      const { fake, supervisor } = withToolchain();
      fake.startErrors.set(
        toolchainForwarderContainerName('s1', 'r1', 9090),
        new PortError('conflict', 'port is already allocated'),
      );
      await expect(
        supervisor.publishToolchainPorts(
          request([api(), api({ name: 'admin', containerPort: 9090, hostPort: 19090 })]),
        ),
      ).rejects.toThrow(/Host port 19090.*"admin".*already in use/);
      expect(fake.containers).toHaveLength(1);
    });

    it('refuses a UDP mapping', async () => {
      const { supervisor } = withToolchain();
      await expect(
        supervisor.publishToolchainPorts(request([api({ protocol: 'udp' })])),
      ).rejects.toMatchObject({ code: 'configuration' });
    });

    it('is not touched by the service reconcile of the same session', async () => {
      const { fake, supervisor } = withToolchain();
      await supervisor.publishToolchainPorts(request([api()]));
      await supervisor.ensureStarted('s1', [service()], [mapping()]);
      expect(
        fake.containers.some(
          (c) => c.spec.name === toolchainForwarderContainerName('s1', 'r1', 8080),
        ),
      ).toBe(true);
    });
  });
});
