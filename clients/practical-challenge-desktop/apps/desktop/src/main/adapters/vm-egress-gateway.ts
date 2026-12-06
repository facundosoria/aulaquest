import type { EgressBlockedEvent } from '@tpi/contracts';
import {
  PortError,
  isValidSessionId,
  type EgressGatewayPort,
  type EgressPolicy,
  type ToolchainNetworking,
} from '@tpi/core';

export const VM_EGRESS_GATEWAY_ROLE = 'vm-egress-gateway';

export interface VmEgressGatewayDeps {
  /** Optional telemetry sink for blocked egress events (unused in null VM adapter). */
  readonly onEvent?: (event: EgressBlockedEvent) => void;
  readonly onWarning?: (message: string) => void;
}

/**
 * Null `EgressGatewayPort` adapter for the microVM runtime (TPI_RUNTIME=vm).
 *
 * In the microVM runtime (DSK-038, DSK-039), the guest has no NIC and no direct access to the host
 * network. Dependency egress uses the C6 guest loopback listener (`127.0.0.1:3128`) over vsock;
 * the host relay enforces the stack allowlist and emits `EGRESS_BLOCKED` for each denied attempt.
 * Kernel INET support for the loopback-only listener is in progress and unverified in a real VM.
 *
 * This adapter is null because the relay, rather than a container gateway, applies egress policy.
 */
export function createVmEgressGateway(deps?: VmEgressGatewayDeps): EgressGatewayPort {
  if (deps?.onEvent) {
    // Preserved for event sink wiring
  }

  return {
    prepare(sessionId: string, policy: EgressPolicy): Promise<ToolchainNetworking> {
      if (policy.mode === 'NONE') {
        // Egress policy is respected; guest has no NIC
      }

      if (!isValidSessionId(sessionId)) {
        return Promise.reject(new PortError('denied', `"${sessionId}" is not a valid session id.`));
      }

      return Promise.resolve({
        network: `vm-net-${sessionId}`,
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
