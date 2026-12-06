import { parsePinnedImage, type PortMapping, type StackService } from '@tpi/contracts';
import {
  PortError,
  type CancellationToken,
  type GuestVmPort,
  type ServiceSupervisorPort,
} from '@tpi/core';

export interface VmServiceSupervisorDeps {
  readonly guestVm: GuestVmPort;
  readonly getVmId?: (sessionId: string) => string;
  readonly onPortNotice?: (notice: string) => void;
}

/**
 * `ServiceSupervisorPort` for microVM runtime (RUN-018, RUN-019).
 *
 * Runs declared stack services inside the guest from images pinned by digest.
 * Conforms to RUN-019: never publishes host ports on loopback or binds host sockets.
 */
export function createVmServiceSupervisor(deps: VmServiceSupervisorDeps): ServiceSupervisorPort {
  const getVmId = deps.getVmId ?? ((sessionId: string) => `vm-${sessionId}`);

  return {
    async ensureStarted(
      sessionId: string,
      services: readonly StackService[],
      ports: readonly PortMapping[],
      signal?: CancellationToken,
    ): Promise<void> {
      if (signal?.aborted) {
        throw new PortError('timeout', 'The service bring-up was cancelled.');
      }

      // RUN-019: In the VM runtime the app MUST NOT publish any guest port on the host.
      if (ports.length > 0 && deps.onPortNotice) {
        deps.onPortNotice('Port preview is not available in the VM runtime (RUN-019).');
      }

      // RUN-018: Validate service definitions and image digests.
      const seenAliases = new Set<string>();
      for (const svc of services) {
        if (!svc.alias || svc.alias.trim() === '') {
          throw new PortError('configuration', 'Service alias cannot be empty.');
        }
        if (seenAliases.has(svc.alias)) {
          throw new PortError('configuration', `Duplicate service alias: "${svc.alias}"`);
        }
        seenAliases.add(svc.alias);

        const pinned = parsePinnedImage(svc.image);
        if (!pinned.ok) {
          throw new PortError('denied', pinned.error);
        }
      }

      const vmId = getVmId(sessionId);
      const health = await deps.guestVm.health(vmId);
      if (health === 'unhealthy' || health === 'stopped') {
        throw new PortError('service', `Guest VM is ${health}`);
      }

      if (signal?.aborted) {
        throw new PortError('timeout', 'The service bring-up was cancelled.');
      }

      const channel = deps.guestVm.channel(vmId);
      await channel.send({
        v: 1,
        s: 'sys',
        t: 'services-ensure',
        sessionId,
        services: services.map((s) => ({
          alias: s.alias,
          image: s.image,
          env: s.env,
          ports: s.ports,
          limits: s.limits,
          health: s.health,
        })),
      });
    },
    // RUN-019: the guest never publishes ports on the host, so a toolchain server run has nothing to
    // forward. This is a Docker-runtime feature; refuse loudly rather than pretend.
    publishToolchainPorts(): Promise<never> {
      return Promise.reject(
        new PortError(
          'configuration',
          'Publishing toolchain ports is not available in the VM runtime.',
        ),
      );
    },
  };
}
