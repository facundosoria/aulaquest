import type { EgressBlockedEvent } from '@tpi/contracts';
import {
  MAVEN_SETTINGS_FILE,
  mavenSettingsXml,
  type ContainerEnginePort,
  type EgressGatewayPort,
  type ProxyEndpoint,
  type ToolchainNetworking,
} from '@tpi/core';
import type { IdeImageSource } from './docker-ide-provider';
import { createProxyChannel } from './egress-proxy-channel';
import { runIdOfToolchain } from './toolchain-names';

export { EGRESS_CONFIG_ROLE, EGRESS_PROXY_ROLE } from './egress-proxy-channel';

export interface DockerEgressGatewayDeps {
  readonly engine: ContainerEnginePort;
  /** Where the egress proxy image comes from (`images/egress-proxy`). */
  readonly image: IdeImageSource;
  /** Runs `callback` once after `delayMs`; returns the function that cancels it. */
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  /** Receives `EGRESS_BLOCKED` (CON-110), `origin=RUNNER`. */
  readonly onEvent: (event: EgressBlockedEvent) => void;
  /** Anomalies: a log stream that ended, dropped destinations, oversized lines. */
  readonly onWarning?: (message: string) => void;
  /** The proxy's denials can no longer be reported (its log follower gave up); called once. */
  readonly onDegraded?: (message: string) => void;
  /** Milliseconds clock. Default `Date.now`. */
  readonly now?: () => number;
  /** CON-110 aggregation window. Default 5 s. */
  readonly windowMs?: number;
  /** How long to wait for the proxy to listen. Default 20 s. */
  readonly readyTimeoutMs?: number;
}

/** Names of every egress resource of one session (toolchain proxy and IDE proxy). */
export function egressResourceNames(sessionId: string) {
  return {
    /**
     * `--internal`, shared by the IDE and the toolchains and by nothing else: they reach each other
     * by name there (RUN-005). No route out, no external DNS and NO PROXY on it, so under toolchain
     * policy `NONE` there is nothing on this network that leads out.
     */
    internal: `tpi-egi-${sessionId}`,
    /**
     * `--internal`, shared ONLY by the IDE, the IDE proxy and the editor gateway. No toolchain is
     * ever attached to it: the proxy that is the IDE's way out is not reachable from a toolchain,
     * whatever the toolchain policy is.
     */
    ideProxyNetwork: `tpi-egd-${sessionId}`,
    gitNetwork: `tpi-git-${sessionId}`,
    /**
     * `--internal`, only the toolchain proxy and the toolchains: the IDE is NOT on it, so a student
     * in the IDE terminal cannot use the (wider) allowlist of the toolchains.
     */
    toolchain: `tpi-egt-${sessionId}`,
    /** Regular bridge: only the proxies are attached, they are the way out. */
    outbound: `tpi-ego-${sessionId}`,
    proxy: `tpi-egress-${sessionId}`,
    config: `tpi-egcfg-${sessionId}`,
    init: `tpi-egcfg-init-${sessionId}`,
    /** The allowlist proxy of the IDE (`docker-ide-egress.ts`). */
    ideProxy: `tpi-egide-${sessionId}`,
    ideConfig: `tpi-egidecfg-${sessionId}`,
    ideInit: `tpi-egidecfg-init-${sessionId}`,
  };
}

/**
 * `EgressGatewayPort` over `ContainerEnginePort` (RUN-015). Per session: the `--internal` network
 * the toolchains share with the IDE (no proxy on it), a second `--internal` network that only the toolchains and their proxy share and, under
 * `ALLOWLIST`, a hardened proxy container on it plus a separate outbound network. The allowlist
 * reaches the proxy as a read-only file; the proxy's denials become `EGRESS_BLOCKED` (CON-110) with
 * `origin=RUNNER`, tied to the run through the name of the container that made the attempt.
 *
 * Fails closed: if the proxy cannot be brought up, `prepare` rejects and no toolchain starts.
 */
export function createDockerEgressGateway(deps: DockerEgressGatewayDeps): EgressGatewayPort {
  const channel = createProxyChannel<ToolchainNetworking>(deps, {
    origin: 'RUNNER',
    names: (sessionId) => {
      const names = egressResourceNames(sessionId);
      return { proxy: names.proxy, config: names.config, init: names.init };
    },
    baseNetworks: (sessionId) => [
      { name: egressResourceNames(sessionId).internal, internal: true },
    ],
    proxyNetworks: (sessionId) => {
      const names = egressResourceNames(sessionId);
      return [
        { name: names.toolchain, internal: true },
        { name: names.outbound, internal: false },
      ];
    },
    clientFiles: (_sessionId, endpoint: ProxyEndpoint) => ({
      [MAVEN_SETTINGS_FILE]: mavenSettingsXml(endpoint),
    }),
    runIdOf: runIdOfToolchain,
    networking: (sessionId, endpoint) => {
      const names = egressResourceNames(sessionId);
      return endpoint === undefined
        ? { network: names.internal }
        : {
            network: names.internal,
            extraNetworks: [names.toolchain],
            proxy: endpoint,
            configVolume: names.config,
          };
    },
  });
  return {
    prepare: (sessionId, policy) => channel.prepare(sessionId, policy),
    shutdown: (sessionId) => channel.shutdown(sessionId),
  };
}
