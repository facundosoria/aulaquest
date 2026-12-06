import type { CleanupReport, LeftoverSession, SessionResourceCleaner } from '@tpi/core';

/** Smallest slice of the cleaner the recovery needs, so tests can fake it. */
export type LeftoverCleaner = Pick<SessionResourceCleaner, 'scanLeftovers' | 'cleanup'>;

export interface StartupRecoveryResult {
  readonly scanFailed: boolean;
  readonly reports: readonly CleanupReport[];
}

export type RecoveryLogger = (message: string) => void;

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

const describeSession = (session: LeftoverSession): string =>
  `${String(session.containers.length)} container(s), ${String(session.networks.length)} network(s), ` +
  `${String(session.volumes.length)} volume(s)${session.running ? ', still running' : ''}`;

const describeAttempts = (session: LeftoverSession): string =>
  session.attemptKeys.length === 0
    ? `session ${session.sessionId}`
    : `attempt ${session.attemptKeys.join(', ')}`;

/**
 * Crash recovery at app start (DSK-012): finds every resource a previous run left behind
 * (labelled `tpi.session=<id>`) and removes it, keeping the workspace volumes (those belong to the
 * attempt, `tpi.attempt`, and a session left with nothing else is not cleaned at all). Never rejects:
 * a Docker daemon that is down or a session that cannot be cleaned is logged and skipped so the
 * app still starts and the requirement checks can report the real state.
 */
export async function recoverLeftoverSessions(
  cleaner: LeftoverCleaner,
  log: RecoveryLogger = () => undefined,
  mayClean: () => boolean = () => true,
): Promise<StartupRecoveryResult> {
  let leftovers: readonly LeftoverSession[];
  try {
    leftovers = await cleaner.scanLeftovers();
  } catch (error) {
    log(`Crash recovery: scan failed, nothing was cleaned: ${messageOf(error)}`);
    return { scanFailed: true, reports: [] };
  }

  const reports: CleanupReport[] = [];
  for (const session of leftovers) {
    if (!mayClean()) return { scanFailed: true, reports };
    // Nothing but workspace volumes: the work of an attempt, never removed. There is nothing to clean.
    if (session.workspaceOnly) {
      log(
        `Crash recovery: keeping the workspace of ${describeAttempts(session)} (${String(session.volumes.length)} volume(s))`,
      );
      continue;
    }
    log(
      `Crash recovery: cleaning leftover session ${session.sessionId} (${describeSession(session)})`,
    );
    try {
      reports.push(await cleaner.cleanup(session.sessionId));
    } catch (error) {
      log(`Crash recovery: session ${session.sessionId} could not be cleaned: ${messageOf(error)}`);
    }
  }
  return { scanFailed: false, reports };
}

/** Setup adapter for the recovery promise; startup itself remains failure tolerant. */
export async function awaitStartupRecovery(
  scan: ReturnType<typeof recoverLeftoverSessions>,
): Promise<void> {
  const recovery = await scan;
  if (recovery.scanFailed)
    throw new Error('Startup leftover scan failed; session cleanup is required.');
}
