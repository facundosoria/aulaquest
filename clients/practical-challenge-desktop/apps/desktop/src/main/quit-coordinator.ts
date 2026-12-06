/** The slice of Electron's `before-quit` event the coordinator needs. */
export interface QuitEvent {
  preventDefault(): void;
}

/** How long the whole release may take before the app is exited by force (H4). */
export const QUIT_DEADLINE_MS = 15_000;

export interface QuitCoordinatorDeps {
  /** Whether there is session state to release. When false the quit proceeds untouched. */
  readonly hasWork: () => boolean;
  /** Releases the session containers and networks; the workspace volume is kept. */
  readonly shutdown: () => Promise<void>;
  /** Quits the app once the release finished. */
  readonly quit: () => void;
  /**
   * Exits the app without asking anybody (`app.exit`), when the release is still running at the
   * deadline. Whatever it left behind is removed by the leftover scan of the next start (DSK-012).
   */
  readonly exit?: () => void;
  /** A timer: runs `callback` after `delayMs`, and returns the function that cancels it. */
  readonly schedule?: (callback: () => void, delayMs: number) => () => void;
  /** The overall deadline of the release. Default `QUIT_DEADLINE_MS`. */
  readonly deadlineMs?: number;
  readonly onError?: (error: unknown) => void;
}

export interface QuitCoordinator {
  /**
   * `before-quit` handler. The first call with work pending holds the quit and starts the release;
   * the quit Electron asks for again while the release runs is held too, and the app quits once
   * the release settled or, if it is wedged, exits when the deadline passes. Once done, later calls
   * let the quit through.
   */
  beforeQuit(event: QuitEvent): void;
}

/**
 * Coordinates a single session release across repeated `before-quit` events (quitting Electron
 * with a running IDE asks twice: once when the last window closes and once when the app quits).
 * The release is bounded: a daemon that hangs must not leave an app that can neither quit nor be
 * closed. Lives apart from `index.ts` so it is unit-tested.
 */
export function createQuitCoordinator(deps: QuitCoordinatorDeps): QuitCoordinator {
  let cleanup: 'pending' | 'running' | 'done' = 'pending';
  const deadlineMs = deps.deadlineMs ?? QUIT_DEADLINE_MS;
  const schedule =
    deps.schedule ??
    ((callback: () => void, delayMs: number) => {
      const timer = setTimeout(callback, delayMs);
      return () => {
        clearTimeout(timer);
      };
    });

  return {
    beforeQuit(event) {
      if (cleanup === 'done' || !deps.hasWork()) return;
      event.preventDefault();
      if (cleanup === 'running') return;
      cleanup = 'running';
      const cancelDeadline = schedule(() => {
        if (cleanup !== 'running') return;
        cleanup = 'done';
        deps.onError?.(new Error(`The release did not finish within ${String(deadlineMs)} ms.`));
        // `exit` skips `before-quit`; without it the (already released) quit is asked again.
        if (deps.exit === undefined) deps.quit();
        else deps.exit();
      }, deadlineMs);
      const finish = (): void => {
        if (cleanup !== 'running') return;
        cleanup = 'done';
        cancelDeadline();
        deps.quit();
      };
      void deps.shutdown().then(finish, (error: unknown) => {
        deps.onError?.(error);
        finish();
      });
    },
  };
}
