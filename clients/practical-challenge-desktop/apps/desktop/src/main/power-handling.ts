/** The two Electron `powerMonitor` events the app cares about (a fake in tests). */
export interface PowerSource {
  on(event: 'suspend' | 'resume', listener: () => void): void;
}

export const POST_WAKE_GRACE_MS = 30_000;

/**
 * Wraps Electron's `powerMonitor` so that subscribing never throws. In container mode (Electron in a
 * Docker container shown through WSLg) there is no logind and usually no system D-Bus: the monitor
 * may be missing, may refuse a subscription, or may simply never emit. Supervision then runs without
 * sleep and wake hints (its own failure thresholds still apply). Logs once, in fixed words.
 */
export function guardPowerSource(
  load: () => PowerSource | undefined,
  log?: (message: string) => void,
): PowerSource {
  let warned = false;
  const warn = (what: string): void => {
    if (warned) return;
    warned = true;
    try {
      log?.(`Sleep and wake events are not available (${what}): supervision runs without them.`);
    } catch {
      /* Logging never breaks the power handling. */
    }
  };
  let monitor: PowerSource | undefined;
  try {
    monitor = load();
  } catch {
    monitor = undefined;
  }
  if (monitor === undefined || typeof monitor.on !== 'function') {
    return {
      on() {
        warn('no power monitor');
      },
    };
  }
  const source = monitor;
  return {
    on(event, listener) {
      try {
        source.on(event, listener);
      } catch {
        warn(event);
      }
    },
  };
}

export interface PowerHandlingDeps {
  readonly source: PowerSource;
  readonly controller: {
    powerSuspended(): void;
    powerResumed(): void;
  };
  readonly daemonWatcher: { stop(): void; kick(): void };
  /** Asks the session keeper whether the session still stands (the token may have expired while asleep). */
  readonly resyncSession: () => Promise<void>;
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  readonly log?: (message: string) => void;
  /** How long after a wake the engine VM and the network are given. Default 30 s. */
  readonly graceMs?: number;
}

export interface PowerHandling {
  dispose(): void;
}

/**
 * Sleep and wake (DSK-015, DSK-024). On `suspend` the probes pause; on `resume` they restart at once
 * (the policy itself ignores failures during its grace period) and, once the grace period has
 * passed, the leftover scan is retried when it was waiting for Docker and the session is re-checked
 * (an expired token or a changed clock makes the keeper re-sync). Never throws.
 */
export function createPowerHandling(deps: PowerHandlingDeps): PowerHandling {
  const graceMs = deps.graceMs ?? POST_WAKE_GRACE_MS;
  let cancelPending: (() => void) | undefined;
  let disposed = false;

  const say = (message: string): void => {
    try {
      deps.log?.(message);
    } catch {
      /* Logging never breaks the power handling. */
    }
  };
  const clearPending = (): void => {
    cancelPending?.();
    cancelPending = undefined;
  };

  deps.source.on('suspend', () => {
    if (disposed) return;
    clearPending();
    deps.controller.powerSuspended();
    deps.daemonWatcher.stop();
    say('Suspend: supervision paused.');
  });

  deps.source.on('resume', () => {
    if (disposed) return;
    clearPending();
    deps.controller.powerResumed();
    say('Resume: supervision restarts after the grace period.');
    cancelPending = deps.schedule(() => {
      cancelPending = undefined;
      if (disposed) return;
      deps.daemonWatcher.kick();
      deps.resyncSession().then(
        () => {
          say('Session re-checked after the wake.');
        },
        () => {
          say('The session could not be re-checked after the wake; it is retried by the keeper.');
        },
      );
    }, graceMs);
  });

  return {
    dispose() {
      disposed = true;
      clearPending();
    },
  };
}
