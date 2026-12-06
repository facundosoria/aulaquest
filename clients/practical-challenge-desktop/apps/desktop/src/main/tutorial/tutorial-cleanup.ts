import {
  ATTEMPT_LABEL_KEY,
  PortError,
  hasSessionLabel,
  isWorkspaceVolume,
  sessionLabels,
  type CleanupFailure,
  type CleanupReport,
  type ContainerEnginePort,
  type LeftoverSession,
  type SessionResourceCleaner,
} from '@tpi/core';
import {
  isTutorialAttemptKey,
  isTutorialSessionId,
  isTutorialWorkspaceVolume,
} from './tutorial-ids';

/**
 * Removes what the tutorial left behind, and nothing else. The general session cleaner is reused for
 * containers, networks and volumes; this module adds the one thing it keeps on purpose (the workspace
 * volume) and only for tutorial attempts. Every entry point refuses a session id that is not the
 * tutorial's, so a real assessment session can never be touched from here.
 */

export interface TutorialCleanerDeps {
  readonly engine: Pick<ContainerEnginePort, 'listVolumes' | 'removeVolume'>;
  readonly cleaner: Pick<SessionResourceCleaner, 'cleanup' | 'scanLeftovers'>;
  /** A line for the developer log; never shown to the student. */
  readonly log: (message: string) => void;
}

export interface TutorialRemovedCounts {
  readonly containers: number;
  readonly networks: number;
  readonly volumes: number;
}

export interface TutorialCleanupFailure {
  /** The tutorial session the failure belongs to; absent when the scan itself failed. */
  readonly sessionId?: string;
  readonly kind: CleanupFailure['kind'] | 'engine';
  readonly name: string;
  readonly message: string;
}

export interface TutorialCleanupReport {
  readonly sessionId: string;
  readonly removed: TutorialRemovedCounts;
  readonly failures: readonly TutorialCleanupFailure[];
}

export interface TutorialRecoveryReport {
  /** Tutorial sessions found by the scan and cleaned. */
  readonly sessionsCleaned: number;
  readonly removed: TutorialRemovedCounts;
  readonly failures: readonly TutorialCleanupFailure[];
}

export interface TutorialCleaner {
  /** Throws RangeError for anything that is not a tutorial session id; never throws for Docker. */
  cleanup(sessionId: string): Promise<TutorialCleanupReport>;
  /** Cleans the tutorial sessions the scan finds; every other leftover is left alone. */
  recoverLeftovers(): Promise<TutorialRecoveryReport>;
}

const NOTHING_REMOVED: TutorialRemovedCounts = { containers: 0, networks: 0, volumes: 0 };

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

export function createTutorialCleaner(deps: TutorialCleanerDeps): TutorialCleaner {
  /** Removes the tutorial's workspace volumes that the general cleaner preserved. */
  async function removePreservedWorkspaces(
    sessionId: string,
    preserved: readonly string[],
    failures: TutorialCleanupFailure[],
  ): Promise<number> {
    let removed = 0;
    const found = await deps.engine.listVolumes({ labels: sessionLabels(sessionId) });
    const byName = new Map(found.map((volume) => [volume.name, volume] as const));
    for (const name of preserved) {
      const volume = byName.get(name);
      const owned =
        isTutorialWorkspaceVolume(name) &&
        volume !== undefined &&
        hasSessionLabel(volume.labels, sessionId) &&
        isWorkspaceVolume(volume.labels) &&
        isTutorialAttemptKey(volume.labels[ATTEMPT_LABEL_KEY]);
      if (!owned) {
        deps.log(`tutorial cleanup kept volume ${name}: not a tutorial workspace of this session`);
        continue;
      }
      try {
        await deps.engine.removeVolume(name);
        removed += 1;
      } catch (error) {
        if (error instanceof PortError && error.code === 'not-found') {
          removed += 1;
          continue;
        }
        failures.push({ sessionId, kind: 'volume', name, message: messageOf(error) });
      }
    }
    return removed;
  }

  async function cleanup(sessionId: string): Promise<TutorialCleanupReport> {
    if (!isTutorialSessionId(sessionId)) {
      throw new RangeError('only a tutorial session id can be cleaned by the tutorial cleaner');
    }
    const failures: TutorialCleanupFailure[] = [];

    let report: CleanupReport;
    try {
      report = await deps.cleaner.cleanup(sessionId);
    } catch (error) {
      failures.push({ sessionId, kind: 'engine', name: sessionId, message: messageOf(error) });
      deps.log(`tutorial cleanup of ${sessionId} failed: ${messageOf(error)}`);
      return { sessionId, removed: NOTHING_REMOVED, failures };
    }

    for (const failure of report.failures) {
      failures.push({
        sessionId,
        kind: failure.kind,
        name: failure.name,
        message: failure.message,
      });
    }

    let workspaceVolumes = 0;
    if (report.preservedVolumes.length > 0) {
      try {
        workspaceVolumes = await removePreservedWorkspaces(
          sessionId,
          report.preservedVolumes,
          failures,
        );
      } catch (error) {
        failures.push({ sessionId, kind: 'engine', name: sessionId, message: messageOf(error) });
      }
    }

    for (const failure of failures) {
      deps.log(
        `tutorial cleanup of ${sessionId}: ${failure.kind} ${failure.name} - ${failure.message}`,
      );
    }

    return {
      sessionId,
      removed: {
        containers: report.removed.containers.length,
        networks: report.removed.networks.length,
        volumes: report.removed.volumes.length + workspaceVolumes,
      },
      failures,
    };
  }

  async function recoverLeftovers(): Promise<TutorialRecoveryReport> {
    let leftovers: readonly LeftoverSession[];
    try {
      leftovers = await deps.cleaner.scanLeftovers();
    } catch (error) {
      const failure: TutorialCleanupFailure = {
        kind: 'engine',
        name: 'scan',
        message: messageOf(error),
      };
      deps.log(`tutorial recovery could not scan leftovers: ${failure.message}`);
      return { sessionsCleaned: 0, removed: NOTHING_REMOVED, failures: [failure] };
    }

    let sessionsCleaned = 0;
    const removed = { containers: 0, networks: 0, volumes: 0 };
    const failures: TutorialCleanupFailure[] = [];
    for (const leftover of leftovers) {
      if (!isTutorialSessionId(leftover.sessionId)) continue;
      const report = await cleanup(leftover.sessionId);
      sessionsCleaned += 1;
      removed.containers += report.removed.containers;
      removed.networks += report.removed.networks;
      removed.volumes += report.removed.volumes;
      failures.push(...report.failures);
    }
    return { sessionsCleaned, removed, failures };
  }

  return { cleanup, recoverLeftovers };
}
