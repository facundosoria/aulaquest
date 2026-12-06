import type { Stack } from '@tpi/contracts';
import { PortError, toolchainFamily, type GuestVmPort } from '@tpi/core';
import { getVmPortMux } from './vm-port-mux';

/** At most this many ports per `allow` frame (C1). */
export const MAX_DECLARED_NODE_PORTS = 8;

/**
 * The container ports the session stack declares for a node toolchain: the only ports a guest
 * server may bind (C1 `allow`). Ports of Maven toolchains and of services are not in this set.
 */
export function nodeDeclaredPorts(stack: Pick<Stack, 'toolchains' | 'ports'>): number[] {
  const nodeAliases = new Set(
    stack.toolchains
      .filter((toolchain) => toolchainFamily(toolchain) === 'node')
      .map((toolchain) => toolchain.alias.toLowerCase()),
  );
  const ports = stack.ports
    .filter(
      (mapping) =>
        mapping.toolchain !== undefined && nodeAliases.has(mapping.toolchain.toLowerCase()),
    )
    .map((mapping) => mapping.containerPort);
  return [...new Set(ports)];
}

/**
 * Sends the C1 `allow` frame at session start with the node ports of the SESSION stack (the one the
 * pairing exchange delivered for this attempt). A stack without node ports sends an empty allow, which
 * replaces whatever an earlier session left. A session whose stack is not known sends an empty allow
 * too: the guest then serves no port (fail closed).
 */
export async function allowDeclaredNodePorts({
  guestVm,
  vmId,
  stack,
}: {
  readonly guestVm: Pick<GuestVmPort, 'channel'>;
  readonly vmId: string;
  readonly stack: Pick<Stack, 'toolchains' | 'ports'> | undefined;
}): Promise<readonly number[]> {
  const ports = stack === undefined ? [] : nodeDeclaredPorts(stack);
  if (ports.length > MAX_DECLARED_NODE_PORTS) {
    throw new PortError(
      'denied',
      `A session may declare at most ${MAX_DECLARED_NODE_PORTS} node ports.`,
    );
  }
  if (ports.some((port) => port < 1024 || port > 65535)) {
    throw new PortError('denied', 'Declared node ports must be between 1024 and 65535.');
  }
  await getVmPortMux(guestVm, vmId).allow(ports);
  return ports;
}
