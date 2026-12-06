import type { EgressBlockedEvent } from '@tpi/contracts';
import {
  PortError,
  isValidSessionId,
  type EgressPolicy,
  type IdeEgressNetworking,
  type IdeEgressPort,
} from '@tpi/core';

export const VM_IDE_EGRESS_ROLE = 'vm-ide-egress';

export interface VmIdeEgressDeps {
  /** Optional telemetry sink for blocked IDE egress events (unused in null VM adapter). */
  readonly onEvent?: (event: EgressBlockedEvent) => void;
  readonly onWarning?: (message: string) => void;
}

/**
 * Null `IdeEgressPort` adapter for the microVM runtime (TPI_RUNTIME=vm).
 *
 * In the microVM runtime, the IDE is the native Monaco workbench running inside the
 * Electron host renderer, and the guest has no NIC or direct access to the host network.
 * Dependency egress uses the C6 guest loopback listener (`127.0.0.1:3128`) over vsock; the host
 * relay enforces the stack allowlist and emits `EGRESS_BLOCKED` for each denied attempt. Kernel
 * INET support for this loopback-only listener is in progress and unverified in a real VM.
 *
 * This adapter is null because the relay, rather than a container gateway, applies egress policy.
 */
export function createVmIdeEgress(deps?: VmIdeEgressDeps): IdeEgressPort {
  if (deps?.onEvent) {
    // Preserved for event sink wiring
  }

  return {
    prepare(sessionId: string, policy: EgressPolicy): Promise<IdeEgressNetworking> {
      if (policy.mode === 'NONE') {
        // IDE egress policy is respected; guest has no NIC
      }

      if (!isValidSessionId(sessionId)) {
        return Promise.reject(new PortError('denied', `"${sessionId}" is not a valid session id.`));
      }

      return Promise.resolve({
        network: `vm-net-${sessionId}`,
        proxyNetwork: `vm-proxy-net-${sessionId}`,
        gitNetwork: `vm-git-net-${sessionId}`,
      });
    },

    shutdown(sessionId: string): Promise<void> {
      if (!isValidSessionId(sessionId)) {
        return Promise.reject(new PortError('denied', `"${sessionId}" is not a valid session id.`));
      }

      return Promise.resolve();
    },
  };
}
