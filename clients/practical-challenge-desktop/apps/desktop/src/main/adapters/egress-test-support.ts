import { vi } from 'vitest';
import {
  PortError,
  assertContainerSpecAllowed,
  type ContainerEnginePort,
  type ContainerInfo,
  type ContainerSpec,
  type LogChunk,
  type NetworkSpec,
  type VolumeSpec,
} from '@tpi/core';

/** Fakes shared by the tests of the egress proxy channels (toolchain proxy and IDE proxy). */

export interface FakeOptions {
  /** The proxy prints LISTENING when its logs are followed. Default true. */
  listening?: boolean;
  /** The proxy container is dead as soon as it is started. */
  proxyDies?: boolean;
  initExit?: number;
  hasImage?: boolean;
  /** The log stream ends immediately (as if `docker logs -f` dropped) instead of staying open. */
  streamEnds?: boolean;
  /** The engine reports its networks without `inhibit_ipv4` (it ignored the option). */
  ignoresHostIsolation?: boolean;
}

/** An in-memory engine that applies the real policy guard and records everything. */
export function fakeEngine(options: FakeOptions = {}, proxyName = 'tpi-egress-s1') {
  const containers = new Map<string, { spec: ContainerSpec; state: ContainerInfo['state'] }>();
  const networks: NetworkSpec[] = [];
  const volumes: VolumeSpec[] = [];
  const removed: string[] = [];
  const handlers = new Map<string, (chunk: LogChunk) => void>();
  const stops: string[] = [];
  /** Ends the newest log stream of each container (as if `docker logs -f` dropped). */
  const enders = new Map<string, () => void>();

  const idOf = (name: string): string => name.padEnd(64, '0');
  const nameOf = (id: string): string => id.replace(/0+$/, '');

  const engine = {
    hasImage: vi.fn(() => Promise.resolve(options.hasImage ?? true)),
    listNetworks: vi.fn(() =>
      Promise.resolve(networks.map((n) => ({ id: n.name, name: n.name, labels: n.labels }))),
    ),
    createNetwork: vi.fn((spec: NetworkSpec) => {
      // The port contract: an engine that ignored the isolation fails the create (and cleans up).
      if (spec.hostIsolated === true && options.ignoresHostIsolation === true) {
        return Promise.reject(new PortError('denied', 'inhibit_ipv4 was not applied'));
      }
      networks.push(spec);
      return Promise.resolve(spec.name);
    }),
    inspectNetwork: vi.fn((name: string) => {
      const found = networks.find((n) => n.name === name);
      if (found === undefined) return Promise.reject(new PortError('not-found', 'gone'));
      return Promise.resolve({
        id: found.name,
        name: found.name,
        internal: found.internal,
        hostIsolated: found.hostIsolated === true && options.ignoresHostIsolation !== true,
        labels: found.labels,
      });
    }),
    listVolumes: vi.fn(() =>
      Promise.resolve(volumes.map((v) => ({ id: v.name, name: v.name, labels: v.labels }))),
    ),
    createVolume: vi.fn((spec: VolumeSpec) => {
      volumes.push(spec);
      return Promise.resolve(spec.name);
    }),
    removeVolume: vi.fn((name: string) => {
      removed.push(`volume:${name}`);
      volumes.splice(
        volumes.findIndex((v) => v.name === name),
        1,
      );
      return Promise.resolve();
    }),
    listContainers: vi.fn(() =>
      Promise.resolve(
        [...containers.entries()].map(([name, c]) => ({
          id: idOf(name),
          name,
          image: c.spec.image,
          state: c.state,
          labels: c.spec.labels,
        })),
      ),
    ),
    createContainer: vi.fn((spec: ContainerSpec) => {
      assertContainerSpecAllowed(spec);
      containers.set(spec.name, { spec, state: 'created' });
      return Promise.resolve(idOf(spec.name));
    }),
    startContainer: vi.fn((id: string) => {
      const entry = containers.get(nameOf(id));
      if (entry !== undefined) {
        entry.state = entry.spec.name === proxyName && options.proxyDies ? 'exited' : 'running';
      }
      return Promise.resolve();
    }),
    waitContainer: vi.fn(() => Promise.resolve(options.initExit ?? 0)),
    containerLogs: vi.fn(() => Promise.resolve({ stdout: '', stderr: 'bad policy' })),
    streamLogs: vi.fn((id: string, onChunk: (chunk: LogChunk) => void) => {
      handlers.set(nameOf(id), onChunk);
      if (options.listening !== false) {
        onChunk({ stream: 'stdout', text: '{"ev":"LISTENING","port":3128}\n' });
      }
      return {
        stop: vi.fn(() => {
          stops.push(nameOf(id));
        }),
        done:
          options.streamEnds === true
            ? Promise.resolve()
            : new Promise<void>((resolve) => {
                enders.set(nameOf(id), resolve);
              }),
      };
    }),
    inspectContainer: vi.fn((id: string) => {
      const entry = containers.get(nameOf(id));
      if (entry === undefined) return Promise.reject(new PortError('not-found', 'gone'));
      return Promise.resolve({
        id,
        name: entry.spec.name,
        state: entry.state,
        addresses: { 'tpi-egi-s1': '172.20.0.3' },
      } as unknown as ContainerInfo);
    }),
    removeContainer: vi.fn((id: string) => {
      removed.push(`container:${nameOf(id)}`);
      containers.delete(nameOf(id));
      return Promise.resolve();
    }),
  };
  return {
    engine: engine as unknown as ContainerEnginePort,
    mocks: engine,
    containers,
    networks,
    volumes,
    removed,
    stops,
    /** Makes the proxy print `text`. */
    print: (text: string) => {
      handlers.get(proxyName)?.({ stream: 'stdout', text });
    },
    /** The newest log stream of `name` ends. */
    endStream: (name: string) => {
      enders.get(name)?.();
    },
    kill: (name: string) => {
      const entry = containers.get(name);
      if (entry !== undefined) entry.state = 'exited';
    },
  };
}

/** Manual timers; `elapse` also lets pending promise callbacks (the readiness poll) run. */
export function manualClock() {
  const timers = new Map<number, { at: number; callback: () => void }>();
  let now = 0;
  let next = 0;
  const settle = async (): Promise<void> => {
    for (let i = 0; i < 10; i += 1) await Promise.resolve();
  };
  return {
    /** The manual time, in ms since the clock started. */
    now: () => now,
    schedule: (callback: () => void, delayMs: number) => {
      const id = next++;
      timers.set(id, { at: now + delayMs, callback });
      return () => {
        timers.delete(id);
      };
    },
    async elapse(ms: number) {
      const target = now + ms;
      for (;;) {
        const due = [...timers.entries()]
          .filter(([, t]) => t.at <= target)
          .sort(([, a], [, b]) => a.at - b.at)[0];
        if (due === undefined) break;
        now = Math.max(now, due[1].at);
        timers.delete(due[0]);
        due[1].callback();
        await settle();
      }
      now = target;
      await settle();
    },
  };
}

/** Advances the clock until `promise` settles (the setup waits on timers and on the engine). */
export async function drive<T>(
  clock: { elapse(ms: number): Promise<void> },
  promise: Promise<T>,
): Promise<PromiseSettledResult<T> | undefined> {
  let outcome: PromiseSettledResult<T> | undefined;
  void promise.then(
    (value) => {
      outcome = { status: 'fulfilled', value };
    },
    (reason: unknown) => {
      outcome = { status: 'rejected', reason };
    },
  );
  for (let i = 0; i < 200 && outcome === undefined; i += 1) await clock.elapse(300);
  return outcome;
}
