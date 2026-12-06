/** Stable machine-readable failure categories shared by every port. */
export type PortErrorCode =
  | 'unavailable'
  | 'timeout'
  | 'not-found'
  | 'conflict'
  | 'denied'
  /**
   * The user may not use the Docker daemon socket (Linux, user outside the `docker` group). Not the
   * generic `denied` and not a stopped daemon; never retried: only the student can fix it (DSK-031).
   */
  | 'permission'
  | 'integrity'
  | 'invalid-response'
  /** The registry, or the network on the way to it, could not be reached (image pulls). */
  | 'network'
  /** The registry answered 429 or 5xx: temporary, retried with backoff (image pulls). */
  | 'rate-limited'
  /** The engine ran out of disk space (image pulls). */
  | 'disk-full'
  /**
   * Docker has no free subnet left for a new network (`all predefined address pools have been fully
   * subnetted`): other projects hold too many networks. Only the user can free pools or shrink them.
   */
  | 'address-pool-exhausted'
  /**
   * The session `stack` is internally inconsistent (a declared port that no service, or more than
   * one, could serve). Detected before anything starts (CON-400, RUN-006).
   */
  | 'configuration'
  /** A declared service of the session could not be started or did not become healthy (RUN-010). */
  | 'service'
  | 'unknown';

/**
 * Error raised by port adapters. Adapters translate library-specific failures into this type
 * so the domain never depends on Docker, HTTP or OS error shapes.
 */
export class PortError extends Error {
  readonly code: PortErrorCode;
  readonly retryable: boolean;
  /** Seconds the remote asked to wait (`Retry-After`), when it said so. */
  readonly retryAfterSec?: number;

  constructor(
    code: PortErrorCode,
    message: string,
    options?: { retryable?: boolean; cause?: unknown; retryAfterSec?: number },
  ) {
    super(message, options?.cause === undefined ? undefined : { cause: options.cause });
    this.name = 'PortError';
    this.code = code;
    this.retryable =
      options?.retryable ??
      (code === 'unavailable' ||
        code === 'timeout' ||
        code === 'network' ||
        code === 'rate-limited');
    if (options?.retryAfterSec !== undefined) this.retryAfterSec = options.retryAfterSec;
  }
}

/** Typed IDE startup failures: classify by reason, never by adapter output. */
export class IdeStartupError extends PortError {
  constructor(
    readonly reason: 'ide-exited' | 'runner-bridge',
    message: string,
    options?: { code?: PortErrorCode; cause?: unknown },
  ) {
    super(options?.code ?? 'unknown', message, {
      retryable: reason === 'runner-bridge',
      ...(options?.cause === undefined ? {} : { cause: options.cause }),
    });
    this.name = 'IdeStartupError';
  }
}

/**
 * The session is no longer `active` (lost, revoked, logged out): there is no token to hand out any
 * more. Rejected by the in-memory token accessor of the provisioning port (DSK-018, DSK-006); the
 * adapter maps it to the `session-ended` failure reason.
 */
export class SessionEndedError extends Error {
  constructor(message = 'The session has ended.') {
    super(message);
    this.name = 'SessionEndedError';
  }
}

/**
 * The session is still active but cannot hand out a token with the validity that was asked for: the
 * renewal failed for now (network, throttling) or the server cannot extend the token far enough
 * (the attempt is about to end). Not the end of the session: the caller retries later. Rejected by
 * the in-memory token accessor of the provisioning port; the adapter maps it to `unavailable`.
 */
export class SessionTokenUnavailableError extends Error {
  constructor(message = 'The session token cannot be made valid long enough right now.') {
    super(message);
    this.name = 'SessionTokenUnavailableError';
  }
}
