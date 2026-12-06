import type { PortMapping, RunKind, StackService, Toolchain } from '@tpi/contracts';
import type { CancellationToken } from '../cancellation';
import type { EgressPolicy } from '../egress-policy';
import type { LogChunk } from './container-engine';

/** What the executor needs to run one toolchain command. Already validated by the Runner. */
export interface ToolchainRunSpec {
  readonly sessionId: string;
  /**
   * The attempt whose workspace volume the container mounts (DSK-017): the container carries
   * `tpi.attempt` so the engine guard accepts a workspace that an earlier session created. Absent:
   * the session-keyed workspace (`s-<sessionId>`).
   */
  readonly attemptKey?: string;
  readonly runId: string;
  /** What the run is. Explicit, so an executor never infers it from the command text. */
  readonly kind: RunKind;
  /** The allowlisted toolchain from the session `stack` (image pinned by digest, limits). */
  readonly toolchain: Toolchain;
  /** Full argv, run inside the toolchain image. Never interpreted by a shell. */
  readonly command: readonly string[];
  /** Absolute working directory inside the toolchain container (under `toolchain.workdir`). */
  readonly workdir: string;
  /** What the container may reach, derived from `stack.network` (RUN-015). */
  readonly egress: EgressPolicy;
  /** The declared services of the session `stack`: started (and waited on) before the run. */
  readonly services: readonly StackService[];
  /** The host ports the session `stack` publishes for its services (RUN-006). */
  readonly ports: readonly PortMapping[];
  /** Docker DNS alias, present only for a RUN whose toolchain owns a declared stack port. */
  readonly networkAlias?: string;
  /**
   * Extra container environment derived from the stack (`componentRunEnvOf`): the backend URLs of a
   * frontend dev server. The platform environment (HOME, proxy, profile) always wins over it.
   * Honoured by the Docker executor only; the VM executor ignores it.
   */
  readonly env?: Readonly<Record<string, string>>;
}

export interface ToolchainOutcome {
  /** Exit code of the toolchain process (137 when it was killed). */
  readonly exitCode: number;
  /** The container was killed for exceeding its memory limit. */
  readonly oomKilled: boolean;
}

/** A port the engine published for a run on the host loopback. */
export interface PublishedPort {
  readonly containerPort: number;
  readonly hostPort: number;
}

export interface ToolchainExecution {
  /** Executor-owned inspection of this exact live run; never accepts container IDs or commands. */
  discoverFrontendListener?(): Promise<{
    readonly host: string;
    readonly port: number;
    readonly internalNetwork: string;
    readonly sessionId: string;
    readonly runId: string;
    readonly containerId: string;
  }>;
  /**
   * Settles once the container ended AND was removed. Rejects with `PortError` when the container
   * engine failed while the run was in progress (RUN-009: `DAEMON_ERROR`).
   */
  readonly finished: Promise<ToolchainOutcome>;
  /** Kills the container. Safe to call more than once. */
  kill(): Promise<void>;
  /**
   * The loopback ports the engine really published, read back from it. This is how a port the stack
   * left to the engine (`host_publication: AUTO`) becomes known. Absent when the executor cannot say.
   */
  publishedPorts?(): Promise<readonly PublishedPort[]>;
}

/**
 * Runs one command in a hardened, throwaway toolchain container on the session workspace volume
 * and streams what it prints. Every limit comes from the stack; the Runner owns the timeout.
 *
 * Serves: RUN-003, RUN-004, RUN-005, RUN-007, RUN-008, RUN-013, RUN-015.
 */
export interface ToolchainExecutorPort {
  /**
   * Makes sure the pinned image is present (pulling and verifying its digest when needed), starts
   * the container and resolves once it runs. `onOutput` receives stdout/stderr as it is produced.
   * Rejects with `PortError` when nothing could be started; no resource is left behind then.
   * An aborted `signal` cancels a pull that is still in flight and refuses to start the container.
   */
  start(
    spec: ToolchainRunSpec,
    onOutput: (chunk: LogChunk) => void,
    signal?: CancellationToken,
  ): Promise<ToolchainExecution>;
}
