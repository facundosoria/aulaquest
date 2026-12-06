import {
  buildRemovalPlan,
  collectRemovalInventory,
  confirmationSuffix,
  executeRemovalPlan,
  type InventoryEngine,
  type LocalDataPort,
  type RemovalEngine,
  type RemovalSelection,
} from '@tpi/core';
import { isPendingEvidenceId } from './adapters/local-data-store';
import type {
  DataRemovalInventoryView,
  DataRemovalRequest,
  DataRemovalResultView,
} from '../shared/ipc';
import { m } from '@tpi/core';

export interface CleanupCommandDeps {
  readonly engine: InventoryEngine & RemovalEngine;
  readonly localData: LocalDataPort;
  /** `repository@sha256:...` of the platform images, to list them (never to remove them). */
  readonly imageRefs: readonly string[];
  /** True while an assessment session is active: the command is refused. */
  readonly sessionActive: () => boolean;
  readonly log: {
    info(message: string, fields?: Record<string, unknown>): void;
    warn(message: string, fields?: Record<string, unknown>): void;
  };
  /** Ends the app once the student has read the result. */
  readonly quit: () => void;
}

export interface CleanupCommand {
  inventory(): Promise<DataRemovalInventoryView>;
  run(request: DataRemovalRequest): Promise<DataRemovalResultView>;
  finish(): Promise<void>;
}

const MAX_SELECTIONS = 100;
const MAX_TEXT = 200;
const INVALID = 'Invalid data removal request';

const isText = (value: unknown): value is string =>
  typeof value === 'string' && value.length > 0 && value.length <= MAX_TEXT;

/**
 * Strict validation of the only thing the renderer sends: which workspaces the student ticked and
 * what they typed. Unknown keys, wrong types and oversized input are refused outright.
 */
export function parseRemovalRequest(value: unknown): DataRemovalRequest {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) throw new Error(INVALID);
  const keys = Object.keys(value);
  const chosen = (value as Record<string, unknown>)['workspaceVolumes'];
  if (keys.length !== 1 || !Array.isArray(chosen) || chosen.length > MAX_SELECTIONS) {
    throw new Error(INVALID);
  }
  const workspaceVolumes = (chosen as unknown[]).map((entry) => {
    if (typeof entry !== 'object' || entry === null || Array.isArray(entry))
      throw new Error(INVALID);
    const fields = entry as Record<string, unknown>;
    const name = fields['name'];
    const confirmation = fields['confirmation'];
    if (
      Object.keys(fields).length !== 2 ||
      !isText(name) ||
      typeof confirmation !== 'string' ||
      confirmation.length > MAX_TEXT
    ) {
      throw new Error(INVALID);
    }
    return { name, confirmation };
  });
  return { workspaceVolumes };
}

/**
 * "Remove app data" (DSK-009, design 7.3): a dry-run inventory for the screen, then the same plan
 * executed. The inventory is read again at run time, so what is removed is what exists now; only
 * resources that carry the app's labels are ever listed, and a workspace goes only when it was chosen
 * and confirmed by typing the end of its key. Refused while a session is active.
 */
export function createCleanupCommand(deps: CleanupCommandDeps): CleanupCommand {
  const read = () =>
    collectRemovalInventory({
      engine: deps.engine,
      localData: deps.localData,
      imageRefs: deps.imageRefs,
    });

  return {
    async inventory() {
      const found = await read();
      const plan = buildRemovalPlan(found, { workspaceVolumes: [] }, { sessionActive: false });
      return {
        sessionActive: deps.sessionActive(),
        dockerAvailable: found.docker.available,
        appData: found.localData.map((entry) => entry.label),
        pendingEvidence: found.localData.filter((entry) => isPendingEvidenceId(entry.id)).length,
        containers: found.docker.containers.length,
        networks: found.docker.networks.length,
        scratchVolumes: found.docker.sessionVolumes.length,
        workspaces: found.docker.workspaceVolumes.map((volume) => ({
          name: volume.name,
          keySuffix: confirmationSuffix(volume.confirmationKey),
        })),
        images: found.images,
        warning: plan.warnings[0] ?? null,
        notes: found.notes,
      };
    },

    async run(request) {
      const selection: RemovalSelection = parseRemovalRequest(request);
      const found = await read();
      const plan = buildRemovalPlan(found, selection, { sessionActive: deps.sessionActive() });
      if (plan.refused !== undefined) {
        deps.log.warn('remove app data refused', { reason: plan.refused.reason });
        return { kind: 'refused', message: plan.refused.message };
      }
      const report = await executeRemovalPlan(plan, {
        engine: deps.engine,
        localData: deps.localData,
      });
      // Counts only: names of volumes and attempt keys stay out of the log.
      deps.log.info('app data removed', {
        removed: report.removed,
        failed: report.failed,
        skipped: report.skipped,
        workspacesKept: plan.keptWorkspaceVolumes.length,
        selectionsRejected: plan.rejectedSelections.length,
      });
      return {
        kind: 'done',
        removed: report.removed,
        failures: report.outcomes
          .filter((outcome) => outcome.status !== 'removed')
          .map((outcome) => ({
            name: outcome.item.name,
            message: outcome.message ?? m('cleanupCommand.no-se-pudo-quitar'),
          })),
        keptWorkspaces: plan.keptWorkspaceVolumes.map((volume) => volume.name),
        rejected: plan.rejectedSelections.map((entry) => ({
          name: entry.name,
          reason: entry.reason,
        })),
      };
    },

    finish() {
      deps.quit();
      return Promise.resolve();
    },
  };
}
