import type { EgressBlockedEvent } from '@tpi/contracts';
import { IDE_PROXY_LIMITS, type IdeEgressNetworking, type IdeEgressPort } from '@tpi/core';
import { egressResourceNames, type DockerEgressGatewayDeps } from './docker-egress-gateway';
import { createProxyChannel } from './egress-proxy-channel';

export interface DockerIdeEgressDeps extends Omit<DockerEgressGatewayDeps, 'onEvent'> {
  /** Receives `EGRESS_BLOCKED` (CON-110), `origin=IDE`: the same run-event path as the Runner. */
  readonly onEvent: (event: EgressBlockedEvent) => void;
}

/**
 * `IdeEgressPort` over `ContainerEnginePort` (IDE-009): the only exit of the IDE container. The
 * proxy lives on a DEDICATED `--internal` network that only the IDE, the proxy and the editor gateway
 * share; the toolchains are never attached to it, so even a toolchain under policy `NONE` has no
 * route to the proxy. The IDE also joins the network it shares with the toolchains (RUN-005), which
 * has no proxy. The proxy also sits on the outbound network and only lets the backend through. Its
 * denials become `EGRESS_BLOCKED` with `origin=IDE`.
 */
export function createDockerIdeEgress(deps: DockerIdeEgressDeps): IdeEgressPort {
  const channel = createProxyChannel<IdeEgressNetworking>(deps, {
    origin: 'IDE',
    names: (sessionId) => {
      const names = egressResourceNames(sessionId);
      return { proxy: names.ideProxy, config: names.ideConfig, init: names.ideInit };
    },
    baseNetworks: (sessionId) => {
      const names = egressResourceNames(sessionId);
      return [
        { name: names.internal, internal: true },
        { name: names.ideProxyNetwork, internal: true },
        { name: names.gitNetwork, internal: true, hostIsolated: true },
      ];
    },
    proxyNetworks: (sessionId) => {
      const names = egressResourceNames(sessionId);
      return [
        { name: names.ideProxyNetwork, internal: true },
        { name: names.outbound, internal: false },
      ];
    },
    limits: IDE_PROXY_LIMITS,
    clientFiles: () => ({}),
    networking: (sessionId, endpoint) => {
      const { internal, ideProxyNetwork, gitNetwork } = egressResourceNames(sessionId);
      return endpoint === undefined
        ? { network: internal, proxyNetwork: ideProxyNetwork, gitNetwork }
        : { network: internal, proxyNetwork: ideProxyNetwork, gitNetwork, proxy: endpoint };
    },
  });
  return {
    prepare: (sessionId, policy) => channel.prepare(sessionId, policy),
    shutdown: (sessionId) => channel.shutdown(sessionId),
  };
}
