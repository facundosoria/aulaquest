import type { PortMapping, StackService } from '@tpi/contracts';
import type { CancellationToken } from '../cancellation';
import type { PublishedPort } from './toolchain-executor';

/**
 * The declared services of a session `stack` (CON-400, RUN-010) and the host ports published for
 * them (RUN-006).
 *
 * Serves: RUN-005, RUN-006, RUN-010, RUN-013.
 */
export interface ServiceSupervisorPort {
  /**
   * Makes sure every declared service runs on the session `--internal` network under its declared
   * alias (RUN-005), waits for the ones that declare a health check (each with its own
   * `health.timeoutSec`, never a shared constant) and publishes every declared port mapping on
   * `127.0.0.1` (RUN-006). Idempotent per session: a service is reused only while it still matches
   * the declaration it was created from (drift recreates it, and service/forwarder containers whose
   * declaration is no longer in the stack are removed). The session internal network must already
   * exist (the egress gateway prepares it before the first run).
   *
   * An aborted `signal` (the run was cancelled or timed out) interrupts the bring-up at once: this
   * rejects without waiting out a service health timeout, so a cancel never appears hung.
   *
   * Rejects with `PortError`:
   * - `configuration` for a stack that cannot be served (a mapping no service or several declare,
   *   a duplicated host port, a UDP mapping, an invalid or reserved alias, a service without a
   *   usable address on the session network);
   * - `service` for a service that exited or did not become healthy within its timeout, or a
   *   forwarder that stopped right after starting;
   * - `conflict` for a declared host port that is already taken (no other port is picked);
   * - `timeout` when the signal aborts the bring-up;
   * - whatever the engine reports for anything else. Nothing is retried: a run that needs the
   *   services either starts with all of them ready or fails with the reason.
   */
  ensureStarted(
    sessionId: string,
    services: readonly StackService[],
    ports: readonly PortMapping[],
    signal?: CancellationToken,
  ): Promise<void>;

  /**
   * Publishes the declared ports of ONE running toolchain server container on `127.0.0.1` (RUN-006).
   * Docker never publishes a port of a container that sits only on `--internal` networks (every
   * toolchain), so each port gets an app-owned TCP forwarder that joins the session internal network
   * and the forwarder network, exactly like the ports of declared services. A host port of 0 is
   * `host_publication: AUTO`: the engine picks a free loopback port and it is read back.
   *
   * Rejects with `PortError` (`configuration` for a container without an address on the session
   * network or a UDP mapping, `service` for a forwarder that did not stay running, `conflict` for a
   * taken host port); anything it created is removed before it rejects. Nothing falls back.
   */
  publishToolchainPorts(
    request: ToolchainPublicationRequest,
    signal?: CancellationToken,
  ): Promise<ToolchainPublication>;

  /**
   * Where the APP itself can dial a published toolchain port when the host loopback is not its own
   * (container mode: the app runs in a bridge container, so `127.0.0.1:<hostPort>` is not where the
   * forwarder publishes). Defined only while a publication is live and the app container joined the
   * forwarder network; `undefined` means the loopback port is the right place to dial.
   */
  appEndpointOf?(hostPort: number): AppEndpoint | undefined;
}

/** An address on the session forwarder network, reachable from the app container. */
export interface AppEndpoint {
  readonly host: string;
  readonly port: number;
}

export interface ToolchainPublicationRequest {
  readonly sessionId: string;
  readonly runId: string;
  /** The running toolchain container whose ports are published. */
  readonly containerId: string;
  readonly ports: readonly PortMapping[];
}

export interface ToolchainPublication {
  /** The loopback ports really published, read back from the engine. */
  readonly ports: readonly PublishedPort[];
  /** Removes the forwarders; idempotent and never rejects. */
  release(): Promise<void>;
}
