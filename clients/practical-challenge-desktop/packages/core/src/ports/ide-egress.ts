import type { EgressPolicy, ProxyEndpoint } from '../egress-policy';

/** How the IDE container of a session connects: its networks and, if any, its only way out. */
export interface IdeEgressNetworking {
  /**
   * The session `--internal` network the IDE shares with the toolchains (RUN-005, they reach the
   * IDE by name there): no route to the internet, the LAN or the Docker host, no external DNS and
   * no proxy of any kind.
   */
  readonly network: string;
  /**
   * The dedicated `--internal` network shared ONLY by the IDE, the IDE proxy and the editor
   * gateway. No toolchain joins it, so the proxy is out of their reach. The IDE joins `network`
   * and this one, and no other; the editor gateway joins this one (to reach the editor).
   */
  readonly proxyNetwork: string;
  /** Dedicated internal, host-isolated network for persistent IDE and app-owned relay only. */
  readonly gitNetwork?: string;
  /** Present under `ALLOWLIST`: the allowlist proxy, on `proxyNetwork`, that is the IDE's only exit. */
  readonly proxy?: ProxyEndpoint;
}

/**
 * Egress enforcement of the IDE (IDE-009): the session `--internal` network plus an allowlist proxy
 * that reports every denial as `EGRESS_BLOCKED` with `origin=IDE` (CON-110).
 *
 * Serves: IDE-009, RUN-005, CON-110.
 */
export interface IdeEgressPort {
  /**
   * Makes sure the network and the proxy exist and are ready, creating them on first use. Rejects
   * with `PortError` when they cannot be brought up: the IDE must not start then (fail closed).
   */
  prepare(sessionId: string, policy: EgressPolicy): Promise<IdeEgressNetworking>;
  /**
   * Session end: stops watching the proxy and emits what is still pending. The containers and
   * networks are removed by the session resource cleaner (every one carries the label).
   */
  shutdown(sessionId: string): Promise<void>;
}
