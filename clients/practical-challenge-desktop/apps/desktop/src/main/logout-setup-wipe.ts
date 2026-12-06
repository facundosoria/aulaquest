import type { SetupOrchestrator, SetupStateStorePort } from '@tpi/core';

/**
 * Logout wipes the session's setup state too (DSK-009, U9.2): the token, the session record and the
 * device key are wiped by the logout itself; this removes the stored setup record once the setup has
 * observed the end of the session (a run in flight must not write it back). The `installId`, the
 * workspace volume, the pulled images and the logs are deliberately not touched. Never throws.
 */
export async function wipeSetupStateAfterLogout(
  setup: Pick<SetupOrchestrator, 'whenSessionEnded'> | undefined,
  store: Pick<SetupStateStorePort, 'clear'>,
): Promise<void> {
  try {
    await setup?.whenSessionEnded();
    await store.clear();
  } catch {
    // A leftover record is overwritten by the next setup: it must not break the logout.
  }
}

/**
 * Whether going to `unpaired` must also wipe the stored setup state: after a session the app saw
 * active (a logout), and after a `lost` session that is discarded straight to `unpaired` (a stored
 * session found ended at launch). A pairing that is declined or fails has no session behind it and
 * must not wipe the record a lost session keeps for a resume.
 */
export function shouldWipeSetupState(input: {
  readonly endedSessionId: string | undefined;
  readonly previousKind: string | undefined;
}): boolean {
  return input.endedSessionId !== undefined || input.previousKind === 'lost';
}
