import type { StartupRecoveryCoordinator } from './startup-recovery-coordinator';

export const DAEMON_WATCH_INTERVAL_MS = 5_000;
/** Polls at the base interval for this long (12 x 5 s = a minute), then the wait doubles. */
export const DAEMON_WATCH_FAST_ATTEMPTS = 12;
/** A Docker that stays away for hours is polled once a minute, not twelve times a minute. */
export const DAEMON_WATCH_MAX_INTERVAL_MS = 60_000;

export interface DaemonReturnWatcherDeps {
  /** True when the container engine answers. */
  readonly ping: () => Promise<boolean>;
  readonly recovery: Pick<StartupRecoveryCoordinator, 'needsRefresh' | 'refreshIfFailed'>;
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  readonly log?: (message: string) => void;
  readonly intervalMs?: number;
}

export interface DaemonReturnWatcher {
  /** Starts watching when a startup scan failed; does nothing otherwise. */
  start(): void;
  /** Tries now instead of waiting for the next turn (the machine just woke up). */
  kick(): void;
  stop(): void;
}

/**
 * Docker was down when the app started (DSK-012): the leftover scan could not run. This waits for the
 * engine to answer and repeats the scan, so what a previous run left behind is cleaned before any
 * preparation, without the student having to press "Run checks again". It stops by itself once a
 * scan has worked. One attempt at a time; it never rejects.
 */
export function createDaemonReturnWatcher(deps: DaemonReturnWatcherDeps): DaemonReturnWatcher {
  const intervalMs = deps.intervalMs ?? DAEMON_WATCH_INTERVAL_MS;
  let cancel: (() => void) | undefined;
  let watching = false;
  let attempting = false;
  /** Pings in a row that found no daemon: the wait grows after the fast attempts. */
  let misses = 0;

  const nextDelay = (): number =>
    Math.min(
      DAEMON_WATCH_MAX_INTERVAL_MS,
      intervalMs * 2 ** Math.max(0, misses - DAEMON_WATCH_FAST_ATTEMPTS),
    );

  const say = (message: string): void => {
    try {
      deps.log?.(message);
    } catch {
      /* Logging never stops the watcher. */
    }
  };

  function arm(): void {
    if (!watching || cancel !== undefined) return;
    cancel = deps.schedule(() => {
      cancel = undefined;
      void attempt();
    }, nextDelay());
  }

  async function attempt(): Promise<void> {
    if (!watching || attempting) return;
    attempting = true;
    try {
      if (!deps.recovery.needsRefresh()) {
        watching = false;
        return;
      }
      if (!(await deps.ping().catch(() => false))) misses += 1;
      else {
        misses = 0;
        say('Docker answers again: repeating the leftover scan.');
        await deps.recovery.refreshIfFailed();
        if (!deps.recovery.needsRefresh()) {
          say('The leftover scan finished after Docker returned.');
          watching = false;
          return;
        }
      }
    } finally {
      attempting = false;
    }
    arm();
  }

  return {
    start() {
      if (watching || !deps.recovery.needsRefresh()) return;
      watching = true;
      arm();
    },
    kick() {
      misses = 0;
      if (!watching) {
        if (!deps.recovery.needsRefresh()) return;
        watching = true;
      }
      cancel?.();
      cancel = undefined;
      void attempt();
    },
    stop() {
      watching = false;
      cancel?.();
      cancel = undefined;
    },
  };
}
