import { ATTEMPT_LABEL_KEY, SESSION_LABEL_KEY, type Labels } from '../labels';
import type { ContainerEnginePort, ResourceRef } from '../ports/container-engine';
import { ROLE_LABEL_KEY, WORKSPACE_ROLE, isWorkspaceVolume } from '../session-resource-cleaner';
import { m } from '../messages/index';

/** The kinds of local file the app owns (design 7.1). Only used to describe them to the student. */
export type LocalDataKind =
  'identity' | 'secret' | 'state' | 'log' | 'crash-dump' | 'notice' | 'other';

/** One thing the app keeps on the computer outside Docker. `id` is opaque to the core. */
export interface LocalDataEntry {
  readonly id: string;
  readonly label: string;
  readonly kind: LocalDataKind;
}

/** The files the app owns (user data folder, logs, crash dumps). Implemented by the main process. */
export interface LocalDataPort {
  list(): Promise<readonly LocalDataEntry[]>;
  remove(id: string): Promise<void>;
}

export interface DockerResourceItem {
  readonly id: string;
  readonly name: string;
  readonly sessionId: string;
}

/**
 * A workspace: the student's work, one overlay volume plus its backing volume. Removed only one unit
 * at a time, after a typed confirmation.
 */
export interface WorkspaceVolumeItem {
  /** The unit's name (its overlay volume): what the student selects. */
  readonly name: string;
  /** Every volume of the unit in removal order (overlay first, then the backing volume). */
  readonly volumes: readonly string[];
  readonly sessionId: string;
  readonly attemptKey?: string;
  /** What the student types the last 4 characters of: the attempt key, else the session id. */
  readonly confirmationKey: string;
}

export interface ImageItem {
  readonly ref: string;
  readonly present: boolean;
}

export interface RemovalInventory {
  readonly localData: readonly LocalDataEntry[];
  readonly docker: {
    readonly available: boolean;
    readonly containers: readonly DockerResourceItem[];
    readonly networks: readonly DockerResourceItem[];
    /** Session volumes that are NOT workspaces (scratch volumes). */
    readonly sessionVolumes: readonly DockerResourceItem[];
    readonly workspaceVolumes: readonly WorkspaceVolumeItem[];
  };
  /**
   * The platform images the app uses and whether Docker holds them. Listed only: the app has no
   * ledger of what it pulled (an image the student already had is indistinguishable), so it never
   * removes an image.
   */
  readonly images: readonly ImageItem[];
  /** Plain-language remarks (Docker not running, a listing that failed). */
  readonly notes: readonly string[];
}

export type InventoryEngine = Pick<
  ContainerEnginePort,
  'ping' | 'hasImage' | 'listContainers' | 'listNetworks' | 'listVolumes'
>;

export interface InventoryDeps {
  readonly engine: InventoryEngine;
  readonly localData: LocalDataPort;
  /** `repository@sha256:...` references of the platform images (from the bundled lock). */
  readonly imageRefs?: readonly string[];
}

const CONFIRMATION_LENGTH = 4;

/** What the student types to confirm removing a workspace: the last 4 characters of its key. */
export function confirmationSuffix(key: string): string {
  return key.slice(-CONFIRMATION_LENGTH);
}

const sessionOf = (labels: Labels): string | undefined => {
  const id = labels[SESSION_LABEL_KEY];
  return id === undefined || id.trim() === '' ? undefined : id;
};

const asItem = (ref: ResourceRef): DockerResourceItem | undefined => {
  const sessionId = sessionOf(ref.labels);
  return sessionId === undefined ? undefined : { id: ref.id, name: ref.name, sessionId };
};

const compact = <T>(items: readonly (T | undefined)[]): T[] =>
  items.filter((item): item is T => item !== undefined);

const byName = <T extends { readonly name: string }>(items: readonly T[]): T[] =>
  [...items].sort((a, b) => a.name.localeCompare(b.name));

/**
 * Lists what the app owns, without changing anything. Only resources that carry the app's own labels
 * are considered (`tpi.session`, or `tpi.role=workspace`); the rest of Docker is invisible to it.
 * Never rejects: a part that cannot be read becomes a note.
 */
export async function collectRemovalInventory(deps: InventoryDeps): Promise<RemovalInventory> {
  const notes: string[] = [];

  let localData: readonly LocalDataEntry[] = [];
  try {
    localData = await deps.localData.list();
  } catch {
    notes.push(m('dataRemovalInventory.no-se-pudo-leer-la'));
  }

  const empty = {
    available: false,
    containers: [] as DockerResourceItem[],
    networks: [] as DockerResourceItem[],
    sessionVolumes: [] as DockerResourceItem[],
    workspaceVolumes: [] as WorkspaceVolumeItem[],
  };
  let docker: RemovalInventory['docker'] = empty;
  const images: ImageItem[] = [];

  try {
    if (await deps.engine.ping()) {
      const filter = { hasLabelKeys: [SESSION_LABEL_KEY] };
      const [containers, networks, volumes, workspaceOnlyVolumes] = await Promise.all([
        deps.engine.listContainers(filter),
        deps.engine.listNetworks(filter),
        deps.engine.listVolumes(filter),
        deps.engine.listVolumes({ labels: { [ROLE_LABEL_KEY]: WORKSPACE_ROLE } }),
      ]);
      // A workspace volume is found by either label; it is listed once.
      const allVolumes = new Map<string, ResourceRef>();
      for (const volume of [...volumes, ...workspaceOnlyVolumes])
        allVolumes.set(volume.name, volume);

      // A workspace is TWO volumes (overlay + backing, both role=workspace and the same attempt key):
      // they are ONE unit for the student. Volumes without an attempt key stand alone.
      const groups = new Map<string, ResourceRef[]>();
      const sessionVolumes: DockerResourceItem[] = [];
      for (const volume of allVolumes.values()) {
        if (isWorkspaceVolume(volume.labels)) {
          const attempt = volume.labels[ATTEMPT_LABEL_KEY];
          const groupKey =
            attempt === undefined || attempt.trim() === ''
              ? `volume:${volume.name}`
              : `attempt:${attempt}`;
          groups.set(groupKey, [...(groups.get(groupKey) ?? []), volume]);
        } else {
          const item = asItem(volume);
          if (item !== undefined) sessionVolumes.push(item);
        }
      }
      const workspaceVolumes: WorkspaceVolumeItem[] = [];
      for (const members of groups.values()) {
        // The overlay is named after the backing volume's stem, so it has the shorter name: it goes first.
        const ordered = [...members].sort(
          (a, b) => a.name.length - b.name.length || a.name.localeCompare(b.name),
        );
        const primary = ordered[0];
        if (primary === undefined) continue;
        const sessionId = sessionOf(primary.labels) ?? '';
        const attempt = primary.labels[ATTEMPT_LABEL_KEY];
        const attemptKey = attempt === undefined || attempt.trim() === '' ? undefined : attempt;
        workspaceVolumes.push({
          name: primary.name,
          volumes: ordered.map((member) => member.name),
          sessionId,
          ...(attemptKey === undefined ? {} : { attemptKey }),
          confirmationKey: attemptKey ?? (sessionId === '' ? primary.name : sessionId),
        });
      }
      docker = {
        available: true,
        containers: byName(compact(containers.map(asItem))),
        networks: byName(compact(networks.map(asItem))),
        sessionVolumes: byName(sessionVolumes),
        workspaceVolumes: byName(workspaceVolumes),
      };
      for (const ref of deps.imageRefs ?? []) {
        images.push({ ref, present: await deps.engine.hasImage(ref).catch(() => false) });
      }
    } else {
      notes.push(m('dataRemovalInventory.docker-no-esta-corriendo-asi'));
    }
  } catch {
    docker = empty;
    notes.push(m('dataRemovalInventory.no-se-pudo-leer-docker'));
  }

  return { localData, docker, images, notes };
}
