import type { PortMapping, StackService } from '@tpi/contracts';
import type { CancellationToken } from './cancellation';
import { isSafeResourceRef, isServiceAlias } from './container-policy';
import { PortError } from './errors';
import {
  ROLE_LABEL_KEY,
  SERVICE_FORWARDER_ROLE,
  SERVICE_ROLE,
  TOOLCHAIN_FORWARDER_ROLE,
} from './session-resource-cleaner';
import { sessionLabels } from './labels';
import { assertNetworkIsolation } from './network-isolation';
import { isValidSessionId, STUDENT_USER } from './session';
import type { Clock } from './ports/clock';
import type {
  AttachedProcess,
  ContainerEnginePort,
  ContainerInfo,
  ContainerSpec,
} from './ports/container-engine';
import type { Schedule } from './ports/scheduler';
import type {
  AppEndpoint,
  ServiceSupervisorPort,
  ToolchainPublication,
  ToolchainPublicationRequest,
} from './ports/service-supervisor';

/** Role of the per-session network the forwarders publish through. */
export const SERVICE_FORWARDER_NETWORK_ROLE = 'service-forwarder-network';
/** Label that ties a service container to the alias it serves on the session network. */
export const SERVICE_ALIAS_LABEL_KEY = 'tpi.service';
/** Label that ties a forwarder container to the host port it publishes. */
export const SERVICE_PORT_LABEL_KEY = 'tpi.port';
/** Label carrying the hash of the exact declaration a container was created from (RUN-010 drift). */
export const SPEC_LABEL_KEY = 'tpi.spec';

/**
 * App-side pids cap of a declared service: the CON-400 schema has no pids for services, and an
 * uncapped container could fork unbounded. It is a limit of this app, not a stack field.
 */
export const DEFAULT_SERVICE_PIDS_LIMIT = 512;

/** Entrypoint of the forwarder inside its image: the platform node runtime of the proxy image. */
export const SERVICE_FORWARDER_ENTRYPOINT = '/usr/local/bin/node';
/** The forwarder script inside that image (`images/egress-proxy/forward.mjs`). */
export const SERVICE_FORWARDER_SCRIPT = '/opt/egress/forward.mjs';

/** Poll interval of a service health check. Default 500 ms. */
export const DEFAULT_SERVICE_HEALTH_POLL_MS = 500;

/** Name of the container of one declared service. */
export function serviceContainerName(sessionId: string, alias: string): string {
  return `tpi-svc-${sessionId}-${alias}`;
}

/** Name of the app-owned forwarder that publishes one declared host port. */
export function serviceForwarderContainerName(sessionId: string, hostPort: number): string {
  return `tpi-svcf-${sessionId}-${hostPort}`;
}

/** Name of the forwarder that publishes one port of one toolchain server run. */
export function toolchainForwarderContainerName(
  sessionId: string,
  runId: string,
  containerPort: number,
): string {
  return `tpi-tcf-${sessionId}-${runId}-${containerPort}`;
}

/**
 * Regular (non-internal) network of the session that only the app-owned forwarders join: Docker
 * publishes a container port through a regular network, and the services themselves stay on the
 * `--internal` one, where they have no route out at all (RUN-006, RUN-015). It is one per session
 * so the network carries the session label and cleanup finds it (RUN-013).
 */
export function serviceForwarderNetworkName(sessionId: string): string {
  return `tpi-svcp-${sessionId}`;
}

type ServiceEngine = Pick<
  ContainerEnginePort,
  | 'createContainer'
  | 'startContainer'
  | 'inspectContainer'
  | 'removeContainer'
  | 'listContainers'
  | 'createNetwork'
  | 'inspectNetwork'
  | 'listNetworks'
  | 'hasImage'
  | 'attachProcess'
>;

export interface ServiceSupervisorDeps {
  readonly engine: ServiceEngine;
  readonly clock: Pick<Clock, 'monotonicMs'>;
  readonly schedule: Schedule;
  /** The session `--internal` network every service joins (RUN-005). */
  readonly internalNetwork: (sessionId: string) => string;
  /** Regular network of the session the app-owned forwarders publish through (RUN-006). */
  readonly forwarderNetwork: (sessionId: string) => string;
  /** Resolves the pinned reference of the forwarder image (the platform proxy image). */
  readonly forwarderImage: () => Promise<string>;
  /** Poll interval of a health check. Default 500 ms; the timeout itself is per service. */
  readonly healthPollIntervalMs?: number;
  /**
   * Container mode: lets the app container join (and leave) the forwarder network of a session, so
   * its readiness probe can dial the forwarder by address (the host loopback where the forwarder
   * publishes is not the app's own). `join` resolves `false` when no join is needed (the app shares
   * the host network); it rejects when it is needed and failed, which fails the publication.
   */
  readonly appNetwork?: {
    readonly join: (network: string, sessionId: string) => Promise<boolean>;
    readonly leave: (network: string, sessionId: string) => Promise<void>;
  };
}

interface PortTarget {
  readonly mapping: PortMapping;
  /** The service alias, or the toolchain alias when `kind` is `toolchain`. */
  readonly alias: string;
  readonly kind: 'service' | 'toolchain';
}

interface ForwarderPlan {
  readonly name: string;
  readonly target: PortTarget;
  /** Literal IPv4 of the service on the session internal network (never a DNS lookup). */
  readonly address: string;
  readonly hash: string;
  readonly image: string;
}

const MAX_HEALTH_OUTPUT_CHARS = 200;

function appendTail(current: string, text: string): string {
  const combined = current + text;
  return combined.length <= MAX_HEALTH_OUTPUT_CHARS
    ? combined
    : combined.slice(combined.length - MAX_HEALTH_OUTPUT_CHARS);
}

/**
 * Stable, dependency-free hash of a container declaration (FNV-1a with two seeds), used to detect
 * drift between a running container and the declaration it should match. It is a comparison key,
 * not a security primitive; the objects it hashes are built here with a fixed key order, so the
 * JSON text is deterministic.
 */
function declarationHash(value: unknown): string {
  const text = JSON.stringify(value);
  const run = (seed: number): string => {
    let hash = seed;
    for (let index = 0; index < text.length; index += 1) {
      hash ^= text.charCodeAt(index);
      hash = Math.imul(hash, 0x01000193) >>> 0;
    }
    return hash.toString(16).padStart(8, '0');
  };
  return `${run(0x811c9dc5)}${run(0x01000193)}`;
}

/** Everything of a service declaration that shapes its container. */
function serviceSpecHash(service: StackService): string {
  return declarationHash({
    alias: service.alias,
    image: service.image,
    env: service.env,
    limits: {
      cpus: service.limits.cpus,
      memoryMb: service.limits.memoryMb,
      pids: DEFAULT_SERVICE_PIDS_LIMIT,
    },
  });
}

/** Everything of a mapping that shapes its forwarder, including the resolved service address. */
function forwarderSpecHash(target: PortTarget, address: string, image: string): string {
  return declarationHash({
    name: target.mapping.name,
    containerPort: target.mapping.containerPort,
    hostPort: target.mapping.hostPort,
    protocol: target.mapping.protocol,
    alias: target.alias,
    address,
    image,
  });
}

/**
 * Resolves every `stack.ports` entry against `stack.services` (CON-400). The contract does not say
 * what `portMapping.name` names, so it is treated as a human label and the target service is the one
 * that declares the mapping's container port. A mapping that no service, or more than one, could
 * serve is a stack the app cannot execute: it fails before anything starts, never guessing.
 */
function resolvePortTargets(
  services: readonly StackService[],
  ports: readonly PortMapping[],
): readonly PortTarget[] {
  const seenHostPorts = new Map<number, string>();
  return ports.map((mapping) => {
    // Host port 0 is a v2 `host_publication: AUTO` port: the engine allocates it, so it cannot collide.
    const previous = mapping.hostPort === 0 ? undefined : seenHostPorts.get(mapping.hostPort);
    if (previous !== undefined) {
      throw new PortError(
        'configuration',
        `stack.ports declares host port ${mapping.hostPort} more than once ("${previous}" and "${mapping.name}").`,
      );
    }
    seenHostPorts.set(mapping.hostPort, mapping.name);
    if (mapping.protocol !== 'tcp') {
      throw new PortError(
        'configuration',
        `stack.ports entry "${mapping.name}" uses ${mapping.protocol}: published ports are TCP only (the app-owned forwarder is a TCP proxy).`,
      );
    }
    const owners = services.filter((service) => service.ports.includes(mapping.containerPort));
    const [owner] = owners;
    if (mapping.toolchain !== undefined) {
      // A toolchain port is served by that toolchain's own run, not by a service: a service that
      // also declares the container port makes the target ambiguous, so it fails before anything starts.
      if (owner !== undefined) {
        throw new PortError(
          'configuration',
          `stack.ports entry "${mapping.name}" (container port ${mapping.containerPort}) is declared by service "${owner.alias}" and also targets toolchain "${mapping.toolchain}": a port targets a service or a toolchain, never both.`,
        );
      }
      return { mapping, alias: mapping.toolchain, kind: 'toolchain' };
    }
    if (owner === undefined || owners.length > 1) {
      const who =
        owner === undefined ? 'no service declares it' : `${owners.length} services declare it`;
      throw new PortError(
        'configuration',
        `stack.ports entry "${mapping.name}" (container port ${mapping.containerPort}) cannot be resolved: ${who}. The mapping name is a human label; exactly one service must declare the container port in stack.services[].ports.`,
      );
    }
    assertServiceAlias(owner.alias);
    return { mapping, alias: owner.alias, kind: 'service' };
  });
}

/**
 * The alias becomes a Docker DNS name and part of a container name: plain and bounded, and never a
 * name the app or Docker already owns (`tpi-*`, `localhost`).
 */
export function assertServiceAlias(alias: string): void {
  if (!isServiceAlias(alias) || !isSafeResourceRef(alias)) {
    throw new PortError(
      'configuration',
      `Service alias "${alias}" is not usable as a Docker DNS alias: use letters, digits and dashes, starting and ending with an alphanumeric, and nothing in the app's reserved tpi- namespace or "localhost".`,
    );
  }
}

/** DNS aliases are case-insensitive: "DB" and "db" would be two containers on one name. */
function assertDistinctAliases(services: readonly StackService[]): void {
  const seen = new Set<string>();
  for (const service of services) {
    const key = service.alias.toLowerCase();
    if (seen.has(key)) {
      throw new PortError(
        'configuration',
        `stack.services declares the alias "${service.alias}" more than once (aliases are case-insensitive).`,
      );
    }
    seen.add(key);
  }
}

/**
 * `ServiceSupervisorPort` over `ContainerEnginePort` (RUN-005, RUN-006, RUN-010, RUN-013).
 *
 * Per session and idempotently: every declared service runs on the session `--internal` network
 * under its declared alias, with its own image, env and limits and no named volume (data is
 * ephemeral and removed with the container); every declared port is published on `127.0.0.1` by an
 * app-owned forwarder container (the service itself stays internal-only, so it has no route out and
 * cannot publish anything undeclared). The forwarder is a TCP proxy to the one fixed
 * `address:port` the mapping names: it gets the literal IP of the service on the session network,
 * so it never performs a DNS lookup that a host or LAN resolver could answer, and no other host
 * port is ever tried.
 *
 * Drift (RUN-010): a service or forwarder container carries the hash of the declaration it was
 * created from; it is reused only while the hash matches. Anything of the session whose hash is no
 * longer declared is removed when the session is ensured, so a forwarder can never keep publishing
 * a port a later stack does not declare.
 *
 * What is not waited on: a service without `health` is started and the run proceeds (RUN-010 only
 * defines the wait for services that declare one). What is not removed here: the containers and the
 * network carry `tpi.session`, so the session resource cleaner removes them at session end.
 */
export function createServiceSupervisor(deps: ServiceSupervisorDeps): ServiceSupervisorPort {
  const engine = deps.engine;
  const pollIntervalMs = deps.healthPollIntervalMs ?? DEFAULT_SERVICE_HEALTH_POLL_MS;
  /** Live toolchain publications: host port -> where the app dials it (container mode only). */
  const appEndpoints = new Map<number, AppEndpoint>();
  const inflight = new Map<string, { readonly promise: Promise<void>; readonly empty: boolean }>();
  /**
   * Sessions this process started services or forwarders for. An empty stack on any other session
   * has nothing to clean up, so it must not touch Docker at all (a hung `docker ps` must never
   * fail a run that never needed services).
   */
  const tracked = new Set<string>();
  /**
   * The app container joins a session's forwarder network once, however many toolchain server runs
   * publish ports on it: `count` is the runs that hold the attachment, and the last one leaving
   * detaches it. Join/leave of one network run one at a time (`appNetworkLocks`).
   */
  const appNetworkHolds = new Map<string, number>();
  const appNetworkLocks = new Map<string, Promise<unknown>>();

  function underAppNetworkLock<T>(key: string, work: () => Promise<T>): Promise<T> {
    const run = (appNetworkLocks.get(key) ?? Promise.resolve()).then(work, work);
    const tail = run.catch(() => undefined);
    appNetworkLocks.set(key, tail);
    void tail.then(() => {
      if (appNetworkLocks.get(key) === tail) appNetworkLocks.delete(key);
    });
    return run;
  }

  /** Resolves `true` when this run now holds the app's attachment to `network`. */
  function holdAppNetwork(network: string, sessionId: string): Promise<boolean> {
    const key = `${sessionId}\u0000${network}`;
    return underAppNetworkLock(key, async () => {
      const count = appNetworkHolds.get(key);
      if (count !== undefined) {
        appNetworkHolds.set(key, count + 1);
        return true;
      }
      if (!(await deps.appNetwork?.join(network, sessionId))) return false;
      appNetworkHolds.set(key, 1);
      return true;
    });
  }

  /** Drops this run's hold; the app leaves the network only when no other run holds it. */
  function releaseAppNetwork(network: string, sessionId: string): Promise<void> {
    const key = `${sessionId}\u0000${network}`;
    return underAppNetworkLock(key, async () => {
      const count = appNetworkHolds.get(key);
      if (count === undefined) return;
      if (count > 1) {
        appNetworkHolds.set(key, count - 1);
        return;
      }
      appNetworkHolds.delete(key);
      await deps.appNetwork?.leave(network, sessionId);
    });
  }

  const sleep = (ms: number): Promise<void> =>
    new Promise((resolve) => {
      deps.schedule(resolve, ms);
    });

  /** Resolves when the signal aborts; never settles without one. */
  const cancellationOf = (signal?: CancellationToken): Promise<'cancelled'> | undefined =>
    signal === undefined
      ? undefined
      : new Promise((resolve) => {
          signal.onAbort(() => {
            resolve('cancelled');
          });
        });

  const abortError = (): PortError =>
    new PortError(
      'timeout',
      'The run was cancelled while the session services were being brought up.',
    );

  function throwIfAborted(signal?: CancellationToken): void {
    if (signal?.aborted === true) throw abortError();
  }

  async function findContainer(
    sessionId: string,
    role: string,
    name: string,
  ): Promise<ContainerInfo | undefined> {
    const found = await engine.listContainers({
      labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: role }),
    });
    return found.find((container) => container.name === name);
  }

  /** Removal always takes the anonymous volumes along: service/forwarder data is ephemeral. */
  const removeQuietly = (id: string): Promise<void> =>
    engine.removeContainer(id, { force: true, removeVolumes: true }).catch(() => undefined);

  function serviceContainerSpec(sessionId: string, service: StackService): ContainerSpec {
    return {
      name: serviceContainerName(sessionId, service.alias),
      image: service.image,
      env: service.env,
      network: deps.internalNetwork(sessionId),
      networkAlias: service.alias,
      limits: {
        cpus: service.limits.cpus,
        memoryMb: service.limits.memoryMb,
        pids: DEFAULT_SERVICE_PIDS_LIMIT,
      },
      labels: sessionLabels(sessionId, {
        [ROLE_LABEL_KEY]: SERVICE_ROLE,
        [SERVICE_ALIAS_LABEL_KEY]: service.alias,
        [SPEC_LABEL_KEY]: serviceSpecHash(service),
      }),
      // ACCEPTED EXEMPTION (see README): a challenge-declared image keeps a writable root
      // filesystem and its capabilities (a database writes its data directory as root before
      // dropping privileges). Everything else still applies: internal network only, no host
      // mounts, no socket, limits, and no-new-privileges (set below) so no binary can gain
      // privileges inside the container after it starts.
      noNewPrivileges: true,
    };
  }

  function healthTimeoutError(service: StackService, output: string): PortError {
    const health = service.health;
    const detail = output.trim() === '' ? '' : ` Last output: ${JSON.stringify(output.trim())}.`;
    return new PortError(
      'service',
      `Service "${service.alias}" did not become healthy within the ${health?.timeoutSec ?? 0} s configured in stack.services[].health.timeoutSec (health.cmd: ${JSON.stringify(health?.cmd ?? '')}).${detail}`,
    );
  }

  /** Runs the declared health command inside the container until it exits 0 or the timeout ends. */
  async function waitForHealth(
    sessionId: string,
    service: StackService,
    containerId: string,
    signal?: CancellationToken,
  ): Promise<void> {
    const health = service.health;
    if (health === undefined) return;
    const cancelled = cancellationOf(signal);
    const deadline = deps.clock.monotonicMs() + health.timeoutSec * 1000;
    let output = '';
    for (;;) {
      throwIfAborted(signal);
      const remainingMs = deadline - deps.clock.monotonicMs();
      if (remainingMs <= 0) throw healthTimeoutError(service, output);
      let attached: AttachedProcess;
      try {
        attached = await engine.attachProcess({
          containerId,
          sessionId,
          // No user: the health command runs as the container's own user, whatever the image set.
          command: ['/bin/sh', '-c', health.cmd],
          onStdout: (text) => {
            output = appendTail(output, text);
          },
          onStderr: (text) => {
            output = appendTail(output, text);
          },
        });
      } catch (error) {
        if (
          error instanceof PortError &&
          (error.code === 'conflict' || error.code === 'not-found')
        ) {
          throw new PortError(
            'service',
            `Service "${service.alias}" is not running, so its health check (${JSON.stringify(health.cmd)}) could not be run: ${error.message}`,
            { cause: error },
          );
        }
        throw error;
      }
      let markExpired!: () => void;
      const expired = new Promise<'expired'>((resolve) => {
        markExpired = () => {
          resolve('expired');
        };
      });
      const cancel = deps.schedule(() => {
        markExpired();
        attached.stop();
      }, remainingMs);
      let outcome: { readonly exitCode: number | null } | 'expired' | 'cancelled';
      try {
        outcome = await Promise.race([
          attached.done,
          expired,
          cancelled ?? new Promise<never>(() => undefined),
        ]);
      } finally {
        cancel();
      }
      if (outcome === 'cancelled') {
        attached.stop();
        throw abortError();
      }
      if (outcome === 'expired') throw healthTimeoutError(service, output);
      if (outcome.exitCode === 0) return;
      const info = await engine.inspectContainer(containerId);
      if (info.state !== 'running') {
        throw new PortError(
          'service',
          `Service "${service.alias}" stopped before becoming healthy (state ${info.state}${info.exitCode === undefined ? '' : `, exit code ${String(info.exitCode)}`}): ${output.trim() || 'no output'}`,
        );
      }
      await Promise.race([sleep(pollIntervalMs), cancelled ?? new Promise<never>(() => undefined)]);
      throwIfAborted(signal);
    }
  }

  async function ensureService(
    sessionId: string,
    service: StackService,
    signal?: CancellationToken,
  ): Promise<string> {
    assertServiceAlias(service.alias);
    const name = serviceContainerName(sessionId, service.alias);
    const hash = serviceSpecHash(service);
    const existing = await findContainer(sessionId, SERVICE_ROLE, name);
    let id: string;
    if (
      existing !== undefined &&
      existing.state === 'running' &&
      existing.labels[SPEC_LABEL_KEY] === hash
    ) {
      // Idempotent: the service of an earlier run of this session matches the declaration exactly.
      id = existing.id;
    } else {
      if (existing !== undefined) await removeQuietly(existing.id);
      id = await engine.createContainer(serviceContainerSpec(sessionId, service));
      try {
        await engine.startContainer(id);
      } catch (error) {
        await removeQuietly(id);
        throw error;
      }
    }
    await waitForHealth(sessionId, service, id, signal);
    return id;
  }

  /**
   * Removes every session-labelled service and forwarder container whose declaration hash is not
   * among the ones about to be ensured: a stack change (or the removal of a mapping) must not leave
   * a stale container behind, least of all a forwarder still publishing an undeclared port.
   */
  async function reconcile(
    sessionId: string,
    expected: ReadonlyMap<string, string>,
  ): Promise<void> {
    const [services, forwarders] = await Promise.all([
      engine.listContainers({
        labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: SERVICE_ROLE }),
      }),
      engine.listContainers({
        labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: SERVICE_FORWARDER_ROLE }),
      }),
    ]);
    for (const container of [...services, ...forwarders]) {
      const wanted = expected.get(container.name);
      if (wanted === undefined || container.labels[SPEC_LABEL_KEY] !== wanted) {
        await removeQuietly(container.id);
      }
    }
  }

  /**
   * Name-based prune that needs no forwarder plan, so it can run BEFORE the health waits: a failed
   * or cancelled bring-up must not leave a stale forwarder publishing an undeclared port. It only
   * removes containers whose name is not declared (forwarder hashes depend on the service address
   * and are checked by the later full `reconcile`), so a still-valid container is never touched.
   */
  async function pruneUndeclared(
    sessionId: string,
    expected: ReadonlyMap<string, string>,
    forwarderNames: ReadonlySet<string>,
    signal?: CancellationToken,
  ): Promise<void> {
    throwIfAborted(signal);
    const [services, forwarders] = await Promise.all([
      engine.listContainers({
        labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: SERVICE_ROLE }),
      }),
      engine.listContainers({
        labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: SERVICE_FORWARDER_ROLE }),
      }),
    ]);
    for (const container of services) {
      throwIfAborted(signal);
      if (!expected.has(container.name)) await removeQuietly(container.id);
    }
    for (const container of forwarders) {
      throwIfAborted(signal);
      if (!forwarderNames.has(container.name)) await removeQuietly(container.id);
    }
  }

  async function ensureForwarderNetwork(sessionId: string): Promise<void> {
    const name = deps.forwarderNetwork(sessionId);
    if (!isSafeResourceRef(name)) {
      throw new PortError('denied', `"${name}" is not a valid Docker network name.`);
    }
    const wanted = { name, internal: false };
    const existing = await engine.listNetworks({ labels: sessionLabels(sessionId) });
    if (!existing.some((network) => network.name === name)) {
      try {
        await engine.createNetwork({
          ...wanted,
          labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: SERVICE_FORWARDER_NETWORK_ROLE }),
        });
        return;
      } catch (error) {
        // Lost a race with another creation of the same network: check it below.
        if (!(error instanceof PortError && error.code === 'conflict')) throw error;
      }
    }
    assertNetworkIsolation(wanted, await engine.inspectNetwork(name));
  }

  /**
   * The literal IPv4 of a service on the session internal network. The forwarder must never dial a
   * NAME: on a network with a DNS search domain, an unresolvable alias would be retried as
   * `<alias>.<search-suffix>` against a host or LAN resolver. Without an address there is no
   * forwarder and the run fails closed.
   */
  async function internalAddressOf(
    sessionId: string,
    serviceId: string,
    alias: string,
  ): Promise<string> {
    const info = await engine.inspectContainer(serviceId);
    const address = info.addresses?.[deps.internalNetwork(sessionId)];
    if (address === undefined || address === '') {
      throw new PortError(
        'configuration',
        `Service "${alias}" has no IPv4 address on the session internal network, so no declared port can be published for it safely (the forwarder refuses to resolve names).`,
      );
    }
    return address;
  }

  function forwarderContainerSpec(
    sessionId: string,
    plan: ForwarderPlan,
    role: string = SERVICE_FORWARDER_ROLE,
  ): ContainerSpec {
    const { mapping } = plan.target;
    return {
      name: plan.name,
      image: plan.image,
      user: STUDENT_USER,
      entrypoint: SERVICE_FORWARDER_ENTRYPOINT,
      command: [SERVICE_FORWARDER_SCRIPT],
      // Not secrets: where to listen and the ONE fixed upstream (a literal IP) it may reach.
      env: {
        TPI_FORWARD_LISTEN_PORT: String(mapping.containerPort),
        TPI_FORWARD_UPSTREAM_HOST: plan.address,
        TPI_FORWARD_UPSTREAM_PORT: String(mapping.containerPort),
      },
      // Regular network first (that is what makes the published port possible); the internal one is
      // joined before the container starts and is how it reaches the service.
      network: deps.forwarderNetwork(sessionId),
      extraNetworks: [deps.internalNetwork(sessionId)],
      ports: [
        {
          containerPort: mapping.containerPort,
          hostPort: mapping.hostPort,
          protocol: 'tcp',
          hostIp: '127.0.0.1',
        },
      ],
      tmpfs: [{ target: '/tmp', sizeMb: 4, mode: '1777' }],
      limits: { cpus: 0.25, memoryMb: 64, pids: 64 },
      labels: sessionLabels(sessionId, {
        [ROLE_LABEL_KEY]: role,
        [SERVICE_PORT_LABEL_KEY]: String(mapping.hostPort),
        [SPEC_LABEL_KEY]: plan.hash,
      }),
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
    };
  }

  async function ensureForwarder(sessionId: string, plan: ForwarderPlan): Promise<void> {
    const existing = await findContainer(sessionId, SERVICE_FORWARDER_ROLE, plan.name);
    if (
      existing !== undefined &&
      existing.state === 'running' &&
      existing.labels[SPEC_LABEL_KEY] === plan.hash
    ) {
      return;
    }
    if (existing !== undefined) await removeQuietly(existing.id);
    const id = await engine.createContainer(forwarderContainerSpec(sessionId, plan));
    try {
      await engine.startContainer(id);
    } catch (error) {
      await removeQuietly(id);
      if (error instanceof PortError && error.code === 'conflict') {
        // Never fall back to another port: the declared one is either published or the run fails.
        throw new PortError(
          'conflict',
          `Host port ${plan.target.mapping.hostPort} (stack.ports entry "${plan.target.mapping.name}") is already in use, so the mapping cannot be published: free that port or change it in stack.ports. No other port is picked. ${error.message}`,
          { cause: error },
        );
      }
      throw error;
    }
    // A forwarder that exits right after starting would leave the declared port dark with the run
    // none the wiser: verify it is really running, and fail closed when it is not.
    let live: ContainerInfo | undefined;
    try {
      live = await engine.inspectContainer(id);
    } catch {
      live = undefined;
    }
    if (live?.state !== 'running') {
      await removeQuietly(id);
      throw new PortError(
        'service',
        `The forwarder of host port ${plan.target.mapping.hostPort} (stack.ports entry "${plan.target.mapping.name}") is not running after starting (state ${live?.state ?? 'unknown'}${live?.exitCode === undefined ? '' : `, exit code ${String(live.exitCode)}`}), so the declared port is not published.`,
      );
    }
  }

  async function ensure(
    sessionId: string,
    services: readonly StackService[],
    ports: readonly PortMapping[],
    signal?: CancellationToken,
  ): Promise<void> {
    throwIfAborted(signal);
    assertDistinctAliases(services);
    // Toolchain targets are validated above and published by the run of that toolchain, so only the
    // service targets get a forwarder here.
    const targets = resolvePortTargets(services, ports).filter(
      (target) => target.kind === 'service',
    );
    const expected = new Map<string, string>();
    for (const service of services) {
      expected.set(serviceContainerName(sessionId, service.alias), serviceSpecHash(service));
    }

    // Before any health wait (which can fail or be cancelled): undeclared containers go first.
    await pruneUndeclared(
      sessionId,
      expected,
      new Set(targets.map((t) => serviceForwarderContainerName(sessionId, t.mapping.hostPort))),
      signal,
    );
    if (services.length === 0 && ports.length === 0) {
      // Nothing is declared: the prune removed everything of the session, no reconcile needed.
      tracked.delete(sessionId);
      return;
    }

    const serviceIds = new Map<string, string>();
    for (const service of services) {
      throwIfAborted(signal);
      serviceIds.set(service.alias, await ensureService(sessionId, service, signal));
    }

    const plans: ForwarderPlan[] = [];
    if (targets.length > 0) {
      const image = await deps.forwarderImage();
      if (!(await engine.hasImage(image))) {
        throw new PortError('not-found', `The service forwarder image ${image} is not available.`);
      }
      for (const target of targets) {
        throwIfAborted(signal);
        const serviceId = serviceIds.get(target.alias);
        if (serviceId === undefined) {
          throw new PortError(
            'configuration',
            `The service "${target.alias}" behind stack.ports entry "${target.mapping.name}" was not started.`,
          );
        }
        const address = await internalAddressOf(sessionId, serviceId, target.alias);
        plans.push({
          name: serviceForwarderContainerName(sessionId, target.mapping.hostPort),
          target,
          address,
          hash: forwarderSpecHash(target, address, image),
          image,
        });
      }
    }
    for (const plan of plans) expected.set(plan.name, plan.hash);

    // Before anything new starts: drop every service/forwarder of the session that is not declared
    // (or no longer matches), so a stale forwarder cannot keep publishing an undeclared port.
    await reconcile(sessionId, expected);

    if (plans.length > 0) {
      await ensureForwarderNetwork(sessionId);
      for (const plan of plans) {
        throwIfAborted(signal);
        await ensureForwarder(sessionId, plan);
      }
    }
  }

  /** Forwarders of one toolchain server run: they live exactly as long as the run. */
  async function publishToolchainPorts(
    request: ToolchainPublicationRequest,
    signal?: CancellationToken,
  ): Promise<ToolchainPublication> {
    const { sessionId, runId, containerId, ports } = request;
    if (!isValidSessionId(sessionId) || sessionId.trim() === '') {
      throw new PortError('denied', `"${sessionId}" is not a valid session id.`);
    }
    const created: string[] = [];
    const release = async (): Promise<void> => {
      await Promise.all(created.splice(0).map((id) => removeQuietly(id)));
    };
    if (ports.length === 0) return { ports: [], release };
    const appHostPorts: number[] = [];
    let joined: string | undefined;
    const releaseAll = async (): Promise<void> => {
      for (const hostPort of appHostPorts.splice(0)) appEndpoints.delete(hostPort);
      await release();
      const network = joined;
      joined = undefined;
      if (network !== undefined) {
        await releaseAppNetwork(network, sessionId).catch(() => undefined);
      }
    };
    try {
      throwIfAborted(signal);
      const image = await deps.forwarderImage();
      if (!(await engine.hasImage(image))) {
        throw new PortError('not-found', `The service forwarder image ${image} is not available.`);
      }
      const address = await internalAddressOf(sessionId, containerId, `toolchain run ${runId}`);
      await ensureForwarderNetwork(sessionId);
      const published: { containerPort: number; hostPort: number }[] = [];
      for (const mapping of ports) {
        throwIfAborted(signal);
        if (mapping.protocol !== 'tcp') {
          throw new PortError(
            'configuration',
            `stack.ports entry "${mapping.name}" uses ${mapping.protocol}: published ports are TCP only (the app-owned forwarder is a TCP proxy).`,
          );
        }
        const name = toolchainForwarderContainerName(sessionId, runId, mapping.containerPort);
        if (!isSafeResourceRef(name)) {
          throw new PortError('denied', `"${name}" is not a valid container name.`);
        }
        const spec = forwarderContainerSpec(
          sessionId,
          {
            name,
            target: { mapping, alias: mapping.toolchain ?? '', kind: 'toolchain' },
            address,
            hash: forwarderSpecHash(
              { mapping, alias: mapping.toolchain ?? '', kind: 'toolchain' },
              address,
              image,
            ),
            image,
          },
          TOOLCHAIN_FORWARDER_ROLE,
        );
        const id = await engine.createContainer(spec);
        created.push(id);
        try {
          await engine.startContainer(id);
        } catch (error) {
          if (error instanceof PortError && error.code === 'conflict') {
            throw new PortError(
              'conflict',
              `Host port ${mapping.hostPort} (stack.ports entry "${mapping.name}") is already in use, so the mapping cannot be published: free that port or change it in stack.ports. No other port is picked. ${error.message}`,
              { cause: error },
            );
          }
          throw error;
        }
        const live = await engine.inspectContainer(id).catch(() => undefined);
        if (live?.state !== 'running') {
          throw new PortError(
            'service',
            `The forwarder of container port ${mapping.containerPort} (stack.ports entry "${mapping.name}") is not running after starting (state ${live?.state ?? 'unknown'}), so the port is not published.`,
          );
        }
        const real = (live.publishedPorts ?? []).find(
          (port) => port.protocol === 'tcp' && port.containerPort === mapping.containerPort,
        );
        const hostPort = mapping.hostPort === 0 ? real?.hostPort : mapping.hostPort;
        if (hostPort === undefined || hostPort <= 0) {
          throw new PortError(
            'service',
            `The engine did not report the host port of stack.ports entry "${mapping.name}" (container port ${mapping.containerPort}).`,
          );
        }
        published.push({ containerPort: mapping.containerPort, hostPort });
        if (deps.appNetwork !== undefined) {
          const network = deps.forwarderNetwork(sessionId);
          if (joined === undefined && (await holdAppNetwork(network, sessionId))) {
            joined = network;
          }
          const host = live.addresses?.[network];
          if (joined !== undefined) {
            if (host === undefined || host === '') {
              throw new PortError(
                'service',
                `The forwarder of container port ${mapping.containerPort} has no address on the forwarder network, so the app cannot verify it.`,
              );
            }
            appEndpoints.set(hostPort, { host, port: mapping.containerPort });
            appHostPorts.push(hostPort);
          }
        }
      }
      return { ports: published, release: releaseAll };
    } catch (error) {
      await releaseAll();
      throw error;
    }
  }

  return {
    publishToolchainPorts,
    appEndpointOf: (hostPort) => appEndpoints.get(hostPort),
    ensureStarted(sessionId, services, ports, signal) {
      const empty = services.length === 0 && ports.length === 0;
      // Never started anything here: nothing to reconcile, no Docker call, no shared bring-up.
      if (empty && !tracked.has(sessionId)) return Promise.resolve();
      if (!isValidSessionId(sessionId) || sessionId.trim() === '') {
        return Promise.reject(new PortError('denied', `"${sessionId}" is not a valid session id.`));
      }
      if (!empty) tracked.add(sessionId);
      // Parallel runs of one session share one bring-up: the first one creates, the rest reuse.
      // A cleanup (empty stack) is never joined by a run that declares services: it waits instead.
      const pending = inflight.get(sessionId);
      if (pending !== undefined && (empty || !pending.empty)) return pending.promise;
      const start = (): Promise<void> => ensure(sessionId, services, ports, signal);
      const work = (pending === undefined ? start() : pending.promise.then(start, start)).finally(
        () => {
          if (inflight.get(sessionId) === entry) inflight.delete(sessionId);
        },
      );
      const entry = { promise: work, empty };
      inflight.set(sessionId, entry);
      return work;
    },
  };
}
