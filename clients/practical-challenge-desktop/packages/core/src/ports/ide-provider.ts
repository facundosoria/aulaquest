import type { Stack } from '@tpi/contracts';
import type { CleanupReport } from '../session-resource-cleaner';

/** Coarse steps reported while the IDE is being prepared (shown to the student). */
export type IdeStartStep = 'image' | 'workspace' | 'container' | 'waiting';

export interface IdeStartRequest {
  /** Label value shared by every resource of the session (`tpi.session=<id>`): the PAIRED session id. */
  readonly sessionId: string;
  /**
   * The attempt this session works on (`a-<attemptId>`, or `s-<sessionId>` while the exchange carries
   * no attempt id; DSK-017). The workspace volume is named after it (`tpi-ws-<attemptKey>`) and
   * labelled `tpi.attempt=<attemptKey>`, so a later session of the same attempt finds the same work.
   * Defaults to `s-<sessionId>` (demos and tests that have no attempt).
   */
  readonly attemptKey?: string;
  /**
   * The stack of this session as delivered by the pairing exchange and validated by the setup
   * (DSK-016): the Runner and the toolchain egress policy of THIS session use it. Absent only in
   * demos and tests, which fall back to the provider's own default.
   */
  readonly stack?: Stack;
  /** Exact pairing stack for the CON-101 wire stack hash. */
  readonly reportedStack?: Readonly<Record<string, unknown>>;
  /** Called as preparation moves through its steps. Must not throw. */
  readonly onProgress?: (step: IdeStartStep) => void;
}

/**
 * What `prepare` leaves ready (DSK-005, DSK-017): the attempt's workspace volume exists (empty or with
 * the student's work: the provider never looks inside), the session networks and the IDE egress proxy
 * are up, and no container of this attempt mounts the volume. The repository provisioner works on it
 * next (preconditions P3 to P5 of the port); `launch` then starts the IDE over the same volume.
 */
export interface PreparedWorkspace {
  readonly sessionId: string;
  readonly attemptKey: string;
  /** `tpi-ws-<attemptKey>`: the overlay volume, mounted `nosuid,nodev` (IDE-018). */
  readonly volume: string;
  /** The IDE image that will run, `repository@sha256:<digest>`, present locally. */
  readonly ideImage: string;
  /** The IDE's only exit (P5): its dedicated internal network and the allowlist proxy on it. */
  readonly ideEgress?: { readonly network: string; readonly proxyUrl: string };
}

export interface IdeHandle {
  readonly sessionId: string;
  readonly containerId: string;
  /** Loopback URL where the IDE is reachable, with a trailing slash. */
  readonly url: string;
  readonly port: number;
  /**
   * The per-session editor secret (IDE-016). It stays in the main process: never send it over IPC,
   * to the renderer or into a log.
   */
  readonly secret: string;
  /** The display language (`es`, `en`, `pt-br`) the container was created with, when one was set. */
  readonly language?: string;
  /** Versioning for microVM runtime (TPI_RUNTIME=vm). */
  readonly runtime?: 'docker' | 'vm';
  readonly vmId?: string;
}

export type DockerIdeHandle = IdeHandle & { readonly runtime?: 'docker' };

/** MicroVM version of IdeHandle where code-server URL/port/secret/containerId are optional. */
export interface VmIdeHandle {
  readonly runtime: 'vm';
  readonly sessionId: string;
  readonly vmId: string;
  readonly url?: string;
  readonly port?: number;
  readonly secret?: string;
  readonly containerId?: string;
}

export function isDockerIdeHandle(handle: {
  readonly runtime?: string;
}): handle is DockerIdeHandle {
  return handle.runtime !== 'vm';
}

export function isVmIdeHandle(handle: { readonly runtime?: string }): handle is VmIdeHandle {
  return handle.runtime === 'vm';
}

export type IdeHealth = 'starting' | 'healthy' | 'unhealthy' | 'stopped';

/**
 * The part of a running IDE that stopped working, so the student is told what actually broke
 * instead of "the editor stopped" for everything: the editor itself, the editor gateway that
 * publishes it, or the proxy that is the IDE's only way to the backend.
 */
export type IdeFailingPart = 'editor' | 'editor-gateway' | 'ide-proxy' | 'git-relay';

/** `health` plus, when it is `unhealthy`, the part that failed. */
export interface IdeHealthReport {
  readonly health: IdeHealth;
  readonly failing?: IdeFailingPart;
}

/**
 * Starts and supervises the student's IDE container (code-server image).
 *
 * `stop` and `resume` keep the workspace: stopping halts the container, resuming starts a fresh
 * container (possibly on another free port) over the same workspace volume. `shutdown` removes
 * every session resource except the workspace volume (DSK-006, DSK-012, DSK-015).
 *
 * Serves: DSK-005, DSK-006 (session control), IDE-001..IDE-003, IDE-015..IDE-018.
 */
export interface IdeProviderPort {
  /**
   * First half of a start: resolves the images, removes this session's leftovers and the containers
   * of any OTHER session that holds the attempt's workspace, prepares the networks and the IDE
   * proxy (fail closed) and ensures the attempt's workspace volumes. Creates no IDE container.
   * Never deletes a workspace volume. On failure it removes what it created (the workspace stays).
   */
  prepare(request: IdeStartRequest): Promise<PreparedWorkspace>;
  /**
   * Second half: starts the IDE and its gateway over the prepared workspace and resolves once the
   * editor answers HTTP. Rejects with `not-found` when `prepare` did not run for the session. On
   * failure it removes the session's containers and networks (the workspace stays).
   */
  launch(sessionId: string, onProgress?: (step: IdeStartStep) => void): Promise<IdeHandle>;
  /** `prepare` followed by `launch`, for callers that have nothing to do in between. */
  start(request: IdeStartRequest): Promise<IdeHandle>;
  health(sessionId: string): Promise<IdeHealth>;
  /**
   * Like `health`, and says which part failed. Dead helpers (the editor gateway, the IDE proxy) are
   * brought back first, a bounded number of times, so `unhealthy` means "could not be recovered".
   */
  healthReport(sessionId: string): Promise<IdeHealthReport>;
  /**
   * Changes the display language of the running IDE (`es`, `en` or `pt-br`). The editor reads it on
   * every page load, so the student sees it after reloading the editor; nothing restarts. Absent in
   * providers that have no IDE of their own. Rejects with `PortError` when the IDE is not running.
   */
  setLanguage?(sessionId: string, language: string): Promise<void>;
  /** Stops the IDE container; the workspace and the session secret are kept. */
  stop(sessionId: string): Promise<void>;
  /** Starts the IDE again over the same workspace; the handle may carry a new port. */
  resume(sessionId: string): Promise<IdeHandle>;
  /** Removes the session's containers and networks; the workspace volume survives. */
  shutdown(sessionId: string): Promise<CleanupReport>;
}
