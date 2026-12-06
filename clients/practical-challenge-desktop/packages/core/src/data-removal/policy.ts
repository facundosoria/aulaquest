import { confirmationSuffix, type RemovalInventory, type WorkspaceVolumeItem } from './inventory';
import { m } from '../messages/index';

export type RemovalItemKind =
  'container' | 'network' | 'volume' | 'workspace-volume' | 'local-data';

export interface RemovalItem {
  readonly kind: RemovalItemKind;
  /** Engine id, volume name or local-data id: what the executor acts on. */
  readonly id: string;
  /** What the student reads. */
  readonly name: string;
  /** Only on `workspace-volume`: the typed confirmation matched. */
  readonly confirmed?: boolean;
  /**
   * Only on `workspace-volume`: the workspace unit (overlay + backing volume) the item belongs to. If one
   * item of a unit fails, the executor skips the rest of that unit instead of splitting it.
   */
  readonly unit?: string;
}

/** One workspace the student ticked, with what they typed to confirm it. */
export interface WorkspaceSelection {
  readonly name: string;
  readonly confirmation: string;
}

export interface RemovalSelection {
  readonly workspaceVolumes: readonly WorkspaceSelection[];
}

export interface RejectedSelection {
  readonly name: string;
  readonly reason: 'not-in-inventory' | 'confirmation-mismatch';
}

/** The dry run: everything the removal WOULD do, decided before anything is touched. */
export interface RemovalPlan {
  readonly refused?: { readonly reason: 'session-active'; readonly message: string };
  readonly items: readonly RemovalItem[];
  /** Workspaces that stay (not selected, or selected without a matching confirmation). */
  readonly keptWorkspaceVolumes: readonly WorkspaceVolumeItem[];
  readonly rejectedSelections: readonly RejectedSelection[];
  readonly warnings: readonly string[];
}

export const UNPUSHED_WORK_WARNING = (): string =>
  m('dataRemovalPolicy.este-espacio-de-trabajo-puede');

export const SESSION_ACTIVE_MESSAGE = (): string =>
  m('dataRemovalPolicy.hay-una-sesion-de-evaluacion');

/**
 * Turns an inventory and the student's selection into a plan (design 7.3). Workspace volumes are
 * never part of it unless the student selected that very volume AND typed the last 4 characters of its
 * attempt (or session) key. We cannot know whether a workspace holds unpushed work, so the warning is
 * always raised when there is one. Nothing is refused or planned for a selection that names something
 * outside the inventory: a volume name typed by hand never reaches the engine.
 */
export function buildRemovalPlan(
  inventory: RemovalInventory,
  selection: RemovalSelection,
  context: { readonly sessionActive: boolean },
): RemovalPlan {
  const workspaces = inventory.docker.workspaceVolumes;
  const warnings = workspaces.length > 0 ? [UNPUSHED_WORK_WARNING()] : [];

  if (context.sessionActive) {
    return {
      refused: { reason: 'session-active', message: SESSION_ACTIVE_MESSAGE() },
      items: [],
      keptWorkspaceVolumes: workspaces,
      rejectedSelections: [],
      warnings,
    };
  }

  const confirmed = new Set<string>();
  const rejected: RejectedSelection[] = [];
  for (const chosen of selection.workspaceVolumes) {
    const volume = workspaces.find((candidate) => candidate.name === chosen.name);
    if (volume === undefined) {
      rejected.push({ name: chosen.name, reason: 'not-in-inventory' });
    } else if (chosen.confirmation.trim() !== confirmationSuffix(volume.confirmationKey)) {
      rejected.push({ name: chosen.name, reason: 'confirmation-mismatch' });
    } else {
      confirmed.add(volume.name);
    }
  }

  const items: RemovalItem[] = [
    ...inventory.docker.containers.map((c): RemovalItem => ({
      kind: 'container',
      id: c.id,
      name: c.name,
    })),
    ...inventory.docker.networks.map((n): RemovalItem => ({
      kind: 'network',
      id: n.id,
      name: n.name,
    })),
    ...inventory.docker.sessionVolumes.map((v): RemovalItem => ({
      kind: 'volume',
      id: v.name,
      name: v.name,
    })),
    ...workspaces
      .filter((v) => confirmed.has(v.name))
      .flatMap((v) =>
        v.volumes.map((volumeName): RemovalItem => ({
          kind: 'workspace-volume',
          id: volumeName,
          name: volumeName,
          confirmed: true,
          unit: v.name,
        })),
      ),
    // The files go last: the log of what happened above is still writable while it runs.
    ...inventory.localData.map((e): RemovalItem => ({
      kind: 'local-data',
      id: e.id,
      name: e.label,
    })),
  ];

  return {
    items,
    keptWorkspaceVolumes: workspaces.filter((v) => !confirmed.has(v.name)),
    rejectedSelections: rejected,
    warnings,
  };
}
