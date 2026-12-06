import {
  createServiceSupervisor,
  serviceForwarderNetworkName,
  type Clock,
  type ContainerEnginePort,
  type Schedule,
  type ServiceSupervisorDeps,
  type ServiceSupervisorPort,
} from '@tpi/core';
import { egressResourceNames } from './docker-egress-gateway';
import type { IdeImageSource } from './docker-ide-provider';

export interface DockerServiceSupervisorDeps {
  readonly engine: ContainerEnginePort;
  /**
   * Where the forwarder image comes from (`images/egress-proxy`, the platform node image): the
   * forwarder runs `forward.mjs` of that image. Defaults live in the runtime wiring.
   */
  readonly image: IdeImageSource;
  readonly clock: Pick<Clock, 'monotonicMs'>;
  readonly schedule: Schedule;
  /** Poll interval of a service health check. Default 500 ms; timeouts are per service. */
  readonly healthPollIntervalMs?: number;
  /** Container mode: the app joins the forwarder network to verify a published server port. */
  readonly appNetwork?: ServiceSupervisorDeps['appNetwork'];
}

/**
 * `ServiceSupervisorPort` over `ContainerEnginePort` (RUN-005, RUN-006, RUN-010). Wires the session
 * resource names of the desktop app: services join the session `--internal` network the IDE and the
 * toolchains already share; the app-owned forwarders publish through a regular network of the
 * session. The image is resolved once and reused for every forwarder of the process.
 */
export function createDockerServiceSupervisor(
  deps: DockerServiceSupervisorDeps,
): ServiceSupervisorPort {
  let resolved: Promise<string> | undefined;
  const forwarderImage = (): Promise<string> => {
    resolved ??= deps.image.resolve().catch((error: unknown) => {
      // A failed resolution is not cached: the next run tries again (a dev image may get built).
      resolved = undefined;
      throw error;
    });
    return resolved;
  };
  return createServiceSupervisor({
    engine: deps.engine,
    clock: deps.clock,
    schedule: deps.schedule,
    internalNetwork: (sessionId) => egressResourceNames(sessionId).internal,
    forwarderNetwork: serviceForwarderNetworkName,
    forwarderImage,
    ...(deps.appNetwork === undefined ? {} : { appNetwork: deps.appNetwork }),
    ...(deps.healthPollIntervalMs === undefined
      ? {}
      : { healthPollIntervalMs: deps.healthPollIntervalMs }),
  });
}
