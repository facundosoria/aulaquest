import type { StartupRecoveryCoordinator } from './startup-recovery-coordinator';

/**
 * What runs when the container engine comes back after being down: the general leftover scan, then
 * the tutorial's own recovery. The scan skips the tutorial's session ids, so without the second step
 * a tutorial run left behind while Docker was down would stay until the student opened the tutorial.
 */
export function createEngineReturnedRecovery(deps: {
  recovery: () => Pick<StartupRecoveryCoordinator, 'rescanAfterDaemonReturn'> | null;
  /** The session running right now, which a scan never cleans. */
  liveSessionId: () => string | undefined;
  tutorial: () => { recover(): Promise<void> } | null;
}): () => Promise<void> {
  return async () => {
    await deps.recovery()?.rescanAfterDaemonReturn(deps.liveSessionId());
    await deps.tutorial()?.recover();
  };
}
