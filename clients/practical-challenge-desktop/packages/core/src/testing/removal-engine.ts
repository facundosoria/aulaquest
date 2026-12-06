import { PortError } from '../errors';
import type { Labels } from '../labels';
import type { ContainerInfo, ResourceFilter, ResourceRef } from '../ports/container-engine';

export interface RemovalEngineOptions {
  containers?: ContainerInfo[];
  networks?: ResourceRef[];
  volumes?: ResourceRef[];
  /** `ping` answers false (the daemon is not running). */
  down?: boolean;
  /** Names whose removal fails with a conflict. */
  failOn?: readonly string[];
  /** Names that were already removed by somebody else (`not-found`). */
  goneOn?: readonly string[];
  /** Every removal call waits this promise first (to simulate a wedged daemon). */
  stall?: Promise<void>;
}

export const containerOf = (
  name: string,
  labels: Labels,
  state: ContainerInfo['state'] = 'running',
): ContainerInfo => ({ id: `id-${name}`, name, image: 'img', state, labels });

export const refOf = (name: string, labels: Labels): ResourceRef => ({
  id: `id-${name}`,
  name,
  labels,
});

/** In-memory engine that filters by label like Docker does and records what was removed. */
export function createRemovalEngine(initial: RemovalEngineOptions = {}) {
  const state = {
    containers: [...(initial.containers ?? [])],
    networks: [...(initial.networks ?? [])],
    volumes: [...(initial.volumes ?? [])],
  };
  const removals: string[] = [];
  const matches = (labels: Labels, filter: ResourceFilter): boolean =>
    Object.entries(filter.labels ?? {}).every(([k, v]) => labels[k] === v) &&
    (filter.hasLabelKeys ?? []).every((k) => k in labels);
  const guard = async (name: string, options?: { removeVolumes?: boolean }): Promise<void> => {
    if (initial.stall !== undefined) await initial.stall;
    if (options?.removeVolumes === true) throw new Error('removing volumes was not asked for');
    if (initial.failOn?.includes(name) === true) {
      throw new PortError('conflict', `${name} is in use`);
    }
    if (initial.goneOn?.includes(name) === true) {
      throw new PortError('not-found', `${name} is gone`);
    }
  };
  return {
    state,
    removals,
    ping: () => Promise.resolve(initial.down !== true),
    hasImage: (image: string) => Promise.resolve(image.startsWith('present/')),
    listContainers: (f: ResourceFilter) =>
      Promise.resolve(state.containers.filter((c) => matches(c.labels, f))),
    listNetworks: (f: ResourceFilter) =>
      Promise.resolve(state.networks.filter((n) => matches(n.labels, f))),
    listVolumes: (f: ResourceFilter) =>
      Promise.resolve(state.volumes.filter((v) => matches(v.labels, f))),
    removeContainer: async (id: string, options?: { force?: boolean; removeVolumes?: boolean }) => {
      await guard(id.replace('id-', ''), options);
      removals.push(`container:${id.replace('id-', '')}`);
      state.containers = state.containers.filter((c) => c.id !== id);
    },
    removeNetwork: async (id: string) => {
      await guard(id.replace('id-', ''));
      removals.push(`network:${id.replace('id-', '')}`);
      state.networks = state.networks.filter((n) => n.id !== id);
    },
    removeVolume: async (name: string) => {
      await guard(name);
      removals.push(`volume:${name}`);
      state.volumes = state.volumes.filter((v) => v.name !== name);
    },
  };
}
