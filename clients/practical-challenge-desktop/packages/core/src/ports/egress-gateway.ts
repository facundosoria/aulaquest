import type { EgressPolicy, ProxyEndpoint } from '../egress-policy';

/** How a toolchain container of the session reaches (or is kept from) the outside world. */
export interface ToolchainNetworking {
  /** The session internal network: it has no route to the internet and no external DNS. */
  readonly network: string;
  /**
   * Further networks the toolchain joins: the `--internal` network it shares with the egress proxy
   * and with nobody else (the IDE is not on it). Present exactly when `proxy` is.
   */
  readonly extraNetworks?: readonly string[];
  /** Present under `ALLOWLIST`: the only way out. Absent under `NONE`. */
  readonly proxy?: ProxyEndpoint;
  /**
   * Read-only volume with the client configuration generated for the proxy (the Maven settings).
   * Present exactly when `proxy` is.
   */
  readonly configVolume?: string;
}

/**
 * Egress enforcement of a session (RUN-015): an `--internal` network for the toolchains plus, under
 * `ALLOWLIST`, an allowlist forward proxy that is their only way out and reports every denial.
 *
 * Serves: RUN-005, RUN-015, CON-110.
 */
export interface EgressGatewayPort {
  /**
   * Makes sure the session's internal network (and, for `ALLOWLIST`, the proxy) exists and is
   * ready, creating it on first use, and says how a toolchain container must connect. Concurrent
   * calls for one session share the work. Rejects with `PortError` when it cannot be brought up;
   * the caller must not start the toolchain then (fail closed).
   */
  prepare(sessionId: string, policy: EgressPolicy): Promise<ToolchainNetworking>;
  /**
   * Session end: stops watching the proxy and emits what is still pending. The containers and
   * networks themselves are removed by the session resource cleaner (every one carries the label).
   */
  shutdown(sessionId: string): Promise<void>;
}
