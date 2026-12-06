import { PortError } from './errors';
import type { NetworkInfo, NetworkSpec } from './ports/container-engine';

/** The bridge option that gives a network no address in the Docker host (`NetworkSpec.hostIsolated`). */
export const INHIBIT_IPV4_OPTION = 'com.docker.network.bridge.inhibit_ipv4';

/**
 * A network does not have the isolation that was asked for. A `PortError('denied')`, with its own
 * class so the setup can tell it from the other refusals of the policy guard (design 8, `workspace`
 * step: `network-isolation`).
 */
export class NetworkIsolationError extends PortError {
  constructor(message: string) {
    super('denied', message);
    this.name = 'NetworkIsolationError';
  }
}

/**
 * Checks a network the engine reports against what the app asked for, and throws `PortError('denied')`
 * when the isolation is not really there. An engine that does not know an option may accept the
 * `docker network create` and silently ignore it: the IDE would then sit on a network that can reach
 * the Docker host. Every network is therefore READ BACK after it is created and again when an
 * existing one is reused, and the session fails closed on any difference.
 *
 * Only what was asked is checked: `hostIsolated` matters for internal networks.
 */
export function assertNetworkIsolation(
  wanted: Pick<NetworkSpec, 'name' | 'internal' | 'hostIsolated'>,
  actual: NetworkInfo,
): void {
  if (wanted.internal !== actual.internal) {
    throw new NetworkIsolationError(
      wanted.internal
        ? `Network "${wanted.name}" is not internal: the Docker Engine did not apply --internal, so it would have a route out. Refusing to use it.`
        : `Network "${wanted.name}" is internal but a regular network was expected. Refusing to use it.`,
    );
  }
  if (wanted.internal && wanted.hostIsolated === true && !actual.hostIsolated) {
    throw new NetworkIsolationError(
      `Network "${wanted.name}" does not have ${INHIBIT_IPV4_OPTION} set: this Docker Engine ignored the option, so containers on it could reach the Docker host. Update Docker and retry.`,
    );
  }
}
