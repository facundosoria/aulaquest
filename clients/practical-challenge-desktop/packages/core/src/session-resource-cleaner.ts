import { PortError } from './errors';
import {
  ATTEMPT_LABEL_KEY,
  SESSION_LABEL_KEY,
  attemptLabels,
  hasSessionLabel,
  sessionLabels,
  type Labels,
} from './labels';
import type { ContainerEnginePort, ContainerInfo, ResourceRef } from './ports/container-engine';

/** Label that marks the workspace volume, which cleanup never removes (DSK-012, IDE-018). */
export const ROLE_LABEL_KEY = 'tpi.role';
export const WORKSPACE_ROLE = 'workspace';
/** Role of the containers that run the declared services (RUN-010). */
export const SERVICE_ROLE = 'service';
/** Role of the app-owned forwarder containers that publish the declared ports (RUN-006). */
export const SERVICE_FORWARDER_ROLE = 'service-forwarder';
/**
 * Role of the forwarders that publish the ports of ONE toolchain server run. Distinct from the
 * service forwarders: the service reconcile removes every undeclared `service-forwarder`, and it
 * must never remove the forwarder of a server that is running right now.
 */
export const TOOLCHAIN_FORWARDER_ROLE = 'toolchain-forwarder';

/**
 * Containers whose image may declare `VOLUME`: removing them must also remove their anonymous
 * volumes, or the "ephemeral data" of RUN-010/RUN-013 leaks onto the host disk. Declared services
 * and their forwarders are the only app containers that mount no named volume by design.
 */
const CONTAINERS_WITH_ANONYMOUS_VOLUMES: ReadonlySet<string> = new Set([
  SERVICE_ROLE,
  SERVICE_FORWARDER_ROLE,
]);

/**
 * Labels for a workspace volume: the session label (the session that CREATED it, kept for DSK-012),
 * the workspace role and, when the volume belongs to an attempt (DSK-017), `tpi.attempt=<key>`.
 */
export function workspaceVolumeLabels(sessionId: string, attemptKey?: string): Labels {
  const role = { [ROLE_LABEL_KEY]: WORKSPACE_ROLE };
  return attemptKey === undefined
    ? sessionLabels(sessionId, role)
    : attemptLabels(sessionId, attemptKey, role);
}

export function isWorkspaceVolume(labels: Labels): boolean {
  return labels[ROLE_LABEL_KEY] === WORKSPACE_ROLE;
}

export type CleanupResourceKind = 'container' | 'network' | 'volume';

export interface CleanupFailure {
  readonly kind: CleanupResourceKind;
  readonly name: string;
  readonly message: string;
}

export interface CleanupReport {
  readonly sessionId: string;
  readonly removed: {
    readonly containers: readonly string[];
    readonly networks: readonly string[];
    readonly volumes: readonly string[];
  };
  /** Workspace volumes found and deliberately kept. */
  readonly preservedVolumes: readonly string[];
  /** Resources that could not be removed; cleanup carries on past them. */
  readonly failures: readonly CleanupFailure[];
}

/** Everything labelled with one session id, as found by a crash-recovery scan. */
export interface LeftoverSession {
  readonly sessionId: string;
  readonly containers: readonly ContainerInfo[];
  readonly networks: readonly ResourceRef[];
  readonly volumes: readonly ResourceRef[];
  /** True when at least one container is still running (candidate for reattach). */
  readonly running: boolean;
  /** The distinct `tpi.attempt` values its resources carry (sorted): the attempts it worked on. */
  readonly attemptKeys: readonly string[];
  /**
   * Nothing but workspace volumes is left: no container, no network, no other volume. There is
   * nothing to clean (a workspace is never removed), only work of an attempt to keep.
   */
  readonly workspaceOnly: boolean;
}

export interface SessionResourceCleaner {
  /**
   * Removes every container, network and volume labelled `tpi.session=<sessionId>`, except the
   * workspace volume. Resources without the label are never listed, let alone touched
   * (DSK-012, RUN-013). Idempotent: a resource that is already gone counts as removed.
   */
  cleanup(sessionId: string): Promise<CleanupReport>;
  /** Finds resources of ANY session (label key present), grouped by session id (DSK-012). */
  scanLeftovers(): Promise<readonly LeftoverSession[]>;
}

type CleanerEngine = Pick<
  ContainerEnginePort,
  | 'listContainers'
  | 'listNetworks'
  | 'listVolumes'
  | 'removeContainer'
  | 'removeNetwork'
  | 'removeVolume'
>;

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

export function createSessionResourceCleaner(engine: CleanerEngine): SessionResourceCleaner {
  async function cleanup(sessionId: string): Promise<CleanupReport> {
    const filter = { labels: sessionLabels(sessionId) };
    const failures: CleanupFailure[] = [];

    async function remove(
      kind: CleanupResourceKind,
      name: string,
      action: () => Promise<void>,
    ): Promise<boolean> {
      try {
        await action();
        return true;
      } catch (error) {
        if (error instanceof PortError && error.code === 'not-found') {
          return true;
        }
        failures.push({ kind, name, message: messageOf(error) });
        return false;
      }
    }

    // The engine filters by label, but the label is checked again here: removal is destructive
    // and a loose adapter filter must never widen it.
    const containers = (await engine.listContainers(filter)).filter((c) =>
      hasSessionLabel(c.labels, sessionId),
    );
    const networks = (await engine.listNetworks(filter)).filter((n) =>
      hasSessionLabel(n.labels, sessionId),
    );
    const volumes = (await engine.listVolumes(filter)).filter((v) =>
      hasSessionLabel(v.labels, sessionId),
    );

    const removed = {
      containers: [] as string[],
      networks: [] as string[],
      volumes: [] as string[],
    };
    const preservedVolumes: string[] = [];

    // Containers first: a network or volume in use cannot be removed.
    for (const container of containers) {
      const removeVolumes = CONTAINERS_WITH_ANONYMOUS_VOLUMES.has(
        container.labels[ROLE_LABEL_KEY] ?? '',
      );
      if (
        await remove('container', container.name, () =>
          engine.removeContainer(container.id, { force: true, removeVolumes }),
        )
      ) {
        removed.containers.push(container.name);
      }
    }
    for (const network of networks) {
      if (await remove('network', network.name, () => engine.removeNetwork(network.id))) {
        removed.networks.push(network.name);
      }
    }
    for (const volume of volumes) {
      if (isWorkspaceVolume(volume.labels)) {
        preservedVolumes.push(volume.name);
      } else if (await remove('volume', volume.name, () => engine.removeVolume(volume.name))) {
        removed.volumes.push(volume.name);
      }
    }

    return { sessionId, removed, preservedVolumes, failures };
  }

  async function scanLeftovers(): Promise<readonly LeftoverSession[]> {
    const filter = { hasLabelKeys: [SESSION_LABEL_KEY] };
    const [containers, networks, volumes] = await Promise.all([
      engine.listContainers(filter),
      engine.listNetworks(filter),
      engine.listVolumes(filter),
    ]);

    const sessions = new Map<
      string,
      { containers: ContainerInfo[]; networks: ResourceRef[]; volumes: ResourceRef[] }
    >();
    const bucket = (labels: Labels) => {
      const id = labels[SESSION_LABEL_KEY];
      if (id === undefined || id.trim() === '') {
        return undefined;
      }
      let entry = sessions.get(id);
      if (entry === undefined) {
        entry = { containers: [], networks: [], volumes: [] };
        sessions.set(id, entry);
      }
      return entry;
    };

    for (const c of containers) bucket(c.labels)?.containers.push(c);
    for (const n of networks) bucket(n.labels)?.networks.push(n);
    for (const v of volumes) bucket(v.labels)?.volumes.push(v);

    return [...sessions.entries()]
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([sessionId, found]) => {
        const attempts = new Set<string>();
        for (const labels of [
          ...found.containers.map((c) => c.labels),
          ...found.networks.map((n) => n.labels),
          ...found.volumes.map((v) => v.labels),
        ]) {
          const attempt = labels[ATTEMPT_LABEL_KEY];
          if (attempt !== undefined && attempt.trim() !== '') attempts.add(attempt);
        }
        return {
          sessionId,
          ...found,
          running: found.containers.some((c) => c.state === 'running'),
          attemptKeys: [...attempts].sort(),
          workspaceOnly:
            found.containers.length === 0 &&
            found.networks.length === 0 &&
            found.volumes.length > 0 &&
            found.volumes.every((v) => isWorkspaceVolume(v.labels)),
        };
      });
  }

  return { cleanup, scanLeftovers };
}
