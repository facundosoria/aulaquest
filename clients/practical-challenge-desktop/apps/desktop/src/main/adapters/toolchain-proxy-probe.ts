import {
  PortError,
  isValidSessionId,
  sessionLabels,
  type ContainerEnginePort,
  type ContainerInfo,
} from '@tpi/core';
import type { ComponentProbe } from '../ide-controller';
import { egressResourceNames } from './docker-egress-gateway';

export interface ToolchainProxyProbeDeps {
  readonly engine: Pick<ContainerEnginePort, 'listContainers' | 'removeContainer'>;
}

/**
 * Supervises the allowlist proxy of the toolchains (DSK-024). It only exists after the first
 * toolchain run, and every run goes through `EgressGatewayPort.prepare`, which rebuilds a proxy that
 * died with the same policy. So "recovering" it is removing the dead container: nothing runs on it
 * between two runs, and the next run starts a fresh one. A session without that proxy is healthy.
 */
export function createToolchainProxyProbe(deps: ToolchainProxyProbeDeps): ComponentProbe {
  async function find(sessionId: string): Promise<ContainerInfo | undefined> {
    if (!isValidSessionId(sessionId)) {
      throw new PortError('denied', `"${sessionId}" is not a valid session id.`);
    }
    const name = egressResourceNames(sessionId).proxy;
    const containers = await deps.engine.listContainers({ labels: sessionLabels(sessionId) });
    return containers.find((container) => container.name === name);
  }
  const isDead = (container: ContainerInfo): boolean =>
    container.state === 'exited' || container.state === 'dead';

  return {
    component: 'toolchain-proxy',

    async check(sessionId) {
      const proxy = await find(sessionId);
      return proxy === undefined || !isDead(proxy);
    },

    async recover(sessionId) {
      try {
        const proxy = await find(sessionId);
        if (proxy === undefined || !isDead(proxy)) return false;
        await deps.engine.removeContainer(proxy.id, { force: true });
        return true;
      } catch {
        return false;
      }
    },
  };
}
