/**
 * A `ContainerEnginePort` wrapper for tests: it records what an adapter creates and runs, and it can
 * simulate the daemon (or the whole app) dying after N operations. Used by the shared conformance
 * suite of the repository provisioning port, and available to any adapter-specific test that wants
 * to inspect argument vectors, environments and labels. Not part of the production build.
 */
import { PortError } from '../errors';
import type {
  AttachRequest,
  ContainerEnginePort,
  ContainerSpec,
  NetworkSpec,
  VolumeSpec,
} from '../ports/container-engine';

/** What an `attachProcess` call asked for (the output callbacks are not kept). */
export interface RecordedAttach {
  readonly containerId: string;
  readonly sessionId: string;
  /** Absent when the container's own user was requested (the service health check). */
  readonly user: string | undefined;
  readonly command: readonly string[];
}

export interface RecordingEngine extends ContainerEnginePort {
  /** Every spec handed to `createContainer`, `createNetwork` and `createVolume`, in order. */
  readonly created: {
    readonly containers: ContainerSpec[];
    readonly networks: NetworkSpec[];
    readonly volumes: VolumeSpec[];
  };
  readonly attached: RecordedAttach[];
  /** Number of engine calls so far (killed ones included). */
  operations(): number;
  /**
   * Simulates the daemon dying (or the app being killed, whatever the adapter was doing): the next
   * `count` calls still go through, every call after them rejects with `PortError('unavailable')`
   * and `ping` answers false. `0` kills it right away.
   */
  killAfter(count: number): void;
  /** Brings the engine back; what existed before the kill is still there. */
  revive(): void;
  /** Forgets what was recorded (not the operation counter). */
  resetRecords(): void;
}

const METHODS = [
  'ping',
  'version',
  'dataRoot',
  'pullByDigest',
  'hasImage',
  'inspectImage',
  'createContainer',
  'startContainer',
  'stopContainer',
  'killContainer',
  'waitContainer',
  'containerLogs',
  'streamLogs',
  'inspectContainer',
  'removeContainer',
  'listContainers',
  'attachProcess',
  'attachGitControl',
  'createNetwork',
  'inspectNetwork',
  'removeNetwork',
  'listNetworks',
  'createVolume',
  'inspectVolume',
  'removeVolume',
  'listVolumes',
] as const satisfies readonly (keyof ContainerEnginePort)[];

const DEAD = 'The container engine is not running (simulated).';

export function createRecordingEngine(inner: ContainerEnginePort): RecordingEngine {
  const created = {
    containers: [] as ContainerSpec[],
    networks: [] as NetworkSpec[],
    volumes: [] as VolumeSpec[],
  };
  const attached: RecordedAttach[] = [];
  let operations = 0;
  let dieAt: number | undefined;

  const dead = (): boolean => dieAt !== undefined && operations > dieAt;

  // Methods are copied by name so the wrapper stays a plain object (no Proxy, no `this` surprises).
  const target: Record<string, unknown> = {};
  for (const name of METHODS) {
    target[name] = (...args: unknown[]): unknown => {
      operations += 1;
      if (dead()) {
        if (name === 'ping') return Promise.resolve(false);
        if (name === 'streamLogs') throw new PortError('unavailable', DEAD);
        return Promise.reject(new PortError('unavailable', DEAD));
      }
      if (name === 'createContainer') created.containers.push(args[0] as ContainerSpec);
      if (name === 'createNetwork') created.networks.push(args[0] as NetworkSpec);
      if (name === 'createVolume') created.volumes.push(args[0] as VolumeSpec);
      if (name === 'attachProcess') {
        const { containerId, sessionId, user, command } = args[0] as AttachRequest;
        attached.push({ containerId, sessionId, user, command: [...command] });
      }
      if (name === 'attachGitControl') {
        const { containerId, sessionId, user, command } = args[0] as AttachRequest;
        attached.push({ containerId, sessionId, user, command: [...command] });
      }
      const method = (inner as unknown as Record<string, (...a: unknown[]) => unknown>)[name];
      return method?.apply(inner, args);
    };
  }

  const extras = {
    created,
    attached,
    operations: () => operations,
    killAfter(count: number) {
      dieAt = operations + count;
    },
    revive() {
      dieAt = undefined;
    },
    resetRecords() {
      created.containers.length = 0;
      created.networks.length = 0;
      created.volumes.length = 0;
      attached.length = 0;
    },
  };
  return Object.assign(target, extras) as unknown as RecordingEngine;
}
