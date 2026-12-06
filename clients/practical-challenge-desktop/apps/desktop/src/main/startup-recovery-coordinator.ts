import type { LeftoverSession, SetupView } from '@tpi/core';
import {
  awaitStartupRecovery,
  recoverLeftoverSessions,
  type LeftoverCleaner,
  type RecoveryLogger,
  type StartupRecoveryResult,
} from './startup-recovery';
import { isTutorialSessionId } from './tutorial/tutorial-ids';

export interface StartupRecoveryCoordinator {
  start(): Promise<StartupRecoveryResult>;
  ready(): Promise<void>;
  refreshIfFailed(): Promise<void>;
  /** True when the last scan failed and none is running now: a retry is due (DSK-012). */
  needsRefresh(): boolean;
  /**
   * The engine went away and came back while the app was running (review F16): leftovers may exist even
   * though the startup scan had succeeded, so scan and clean again. `liveSessionId` (the session that is
   * running right now) is never cleaned. A scan already in flight is awaited instead.
   */
  rescanAfterDaemonReturn(liveSessionId: string | undefined): Promise<void>;
}

/** Bounds only read-only scanning. Once cleanup starts, every setup waits for its owner. */
export function createStartupRecoveryCoordinator(options: {
  cleaner: LeftoverCleaner;
  schedule(callback: () => void, delayMs: number): () => void;
  log: RecoveryLogger;
}): StartupRecoveryCoordinator {
  let latest: StartupRecoveryResult | undefined;
  let inFlight: Promise<StartupRecoveryResult> | undefined;
  let generation = 0;
  const say = (message: string): void => {
    try {
      options.log(message);
    } catch {
      /* Logging cannot prevent recovery. */
    }
  };

  function begin(sparedSessionId?: string): Promise<StartupRecoveryResult> {
    if (inFlight !== undefined) return inFlight;
    const owner = ++generation;
    let valid = true;
    const scan = (): Promise<readonly LeftoverSession[]> =>
      new Promise((resolve, reject) => {
        const stop = options.schedule(() => {
          valid = false;
          reject(new Error('scan-timeout'));
        }, 10_000);
        const success = (sessions: readonly LeftoverSession[]): void => {
          stop();
          // A rescan in the middle of a session must never clean the session that is running.
          if (valid && owner === generation) {
            // A tutorial run in progress owns its resources: it tears them down itself, or fails
            // and cleans on its own. Its leftovers are recovered by the tutorial itself (also after a failed scan retry).
            resolve(
              sessions.filter(
                (found) =>
                  found.sessionId !== sparedSessionId && !isTutorialSessionId(found.sessionId),
              ),
            );
          }
        };
        const failure = (): void => {
          stop();
          valid = false;
          reject(new Error('scan-failed'));
        };
        try {
          options.cleaner.scanLeftovers().then(success, failure);
        } catch {
          failure();
        }
      });
    const recovering = recoverLeftoverSessions(
      {
        scanLeftovers: scan,
        async cleanup(id) {
          try {
            return await options.cleaner.cleanup(id);
          } catch (error) {
            say('Crash recovery: a leftover session could not be cleaned; its workspace was kept.');
            throw error;
          }
        },
      },
      () => undefined,
      () => valid && owner === generation,
    ).then((result) => {
      latest = result;
      say(
        result.scanFailed
          ? 'Crash recovery: scan failed or timed out; no late scan cleanup will run.'
          : 'Crash recovery: leftover scan and cleanup finished; workspace volumes were kept.',
      );
      return result;
    });
    inFlight = recovering;
    void recovering.then(() => {
      if (inFlight === recovering) inFlight = undefined;
    });
    return recovering;
  }

  const start = (): Promise<StartupRecoveryResult> =>
    inFlight ?? (latest === undefined ? begin() : Promise.resolve(latest));
  return {
    start,
    ready: () => awaitStartupRecovery(start()),
    needsRefresh: () => inFlight === undefined && latest?.scanFailed === true,
    async rescanAfterDaemonReturn(liveSessionId) {
      // A scan already running will see the current state: wait for it instead of starting another.
      if (inFlight !== undefined) {
        await inFlight;
        return;
      }
      await begin(liveSessionId);
    },
    async refreshIfFailed() {
      if (inFlight !== undefined) {
        await inFlight;
        return;
      }
      if (latest?.scanFailed === true) await begin();
    },
  };
}

export function createRecoveryChecksRecorded(options: {
  recovery: StartupRecoveryCoordinator;
  checksPassed(): boolean;
  setup(): { view(): SetupView; checksChanged(): void } | null;
}): () => Promise<void> {
  return async () => {
    const view = options.setup()?.view();
    const mayRefresh =
      view === undefined ||
      (view.state !== 'running' && view.state !== 'ready' && view.cancelling !== true);
    if (options.checksPassed() && mayRefresh) await options.recovery.refreshIfFailed();
    options.setup()?.checksChanged();
  };
}
