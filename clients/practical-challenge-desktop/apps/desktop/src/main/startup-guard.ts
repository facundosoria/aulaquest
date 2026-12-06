import { m } from '@tpi/core';
/**
 * Startup and fatal-error handling that must never leave a hidden app behind (review F3). Pure: the
 * Electron pieces (error box, single-instance lock, exit) come in as dependencies.
 */

export interface StartupGuardDeps {
  readonly log: { error(message: string, fields?: Record<string, unknown>): void };
  /** A native error box with a short code. Blocking is fine here: the app is about to exit. */
  readonly showError: (title: string, content: string) => void;
  /** Releases the single-instance lock so the next launch is not turned away by a dead process. */
  readonly releaseLock: () => void;
  readonly exit: (code: number) => void;
  readonly describeError: (error: unknown) => Record<string, unknown>;
}

/** A short, stable code the student can read to support: derived from the error name only. */
export function startupErrorCode(error: unknown): string {
  const name = error instanceof Error ? error.name : 'NonError';
  let hash = 0;
  for (const char of name) hash = (hash * 31 + char.charCodeAt(0)) % 0xffff;
  return `TPI-START-${hash.toString(16).padStart(4, '0').toUpperCase()}`;
}

/**
 * Runs `start`. If it throws or rejects: logs it, shows an error box with a short code, releases the
 * single-instance lock and exits 1. Without this the app would stay alive with no window and block
 * every later launch (the lock is held by a process nobody can see).
 */
export async function runGuardedStart(
  start: () => void | Promise<void>,
  deps: StartupGuardDeps,
): Promise<void> {
  try {
    await start();
  } catch (error) {
    const code = startupErrorCode(error);
    deps.log.error('startup failed', { ...deps.describeError(error), code });
    try {
      deps.showError(
        m('startupGuard.tpi-assessment-no-pudo-iniciar'),
        m('startupGuard.la-app-no-pudo-iniciar', { code: code }),
      );
    } finally {
      try {
        deps.releaseLock();
      } finally {
        deps.exit(1);
      }
    }
  }
}

export interface FatalErrorHandlers {
  readonly onUncaughtException: (error: unknown, origin?: string) => void;
  readonly onUnhandledRejection: (reason: unknown) => void;
}

/**
 * Handlers for `uncaughtException` / `unhandledRejection`. They only LOG: registering a listener also
 * stops Electron from opening its own blocking native "A JavaScript error occurred" dialog over an
 * app that is still running.
 */
export function createFatalErrorHandlers(deps: {
  readonly log: StartupGuardDeps['log'];
  readonly describeError: StartupGuardDeps['describeError'];
  readonly flush: () => void;
}): FatalErrorHandlers {
  return {
    onUncaughtException: (error, origin) => {
      deps.log.error('uncaught exception', {
        ...deps.describeError(error),
        ...(origin === undefined ? {} : { origin }),
      });
      deps.flush();
    },
    onUnhandledRejection: (reason) => {
      deps.log.error('unhandled rejection', deps.describeError(reason));
      deps.flush();
    },
  };
}
