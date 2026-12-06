import { readdir, stat, unlink, mkdir } from 'node:fs/promises';
import { join } from 'node:path';
import { vmWorkspaceDiskViewSchema, type VmWorkspaceDiskView } from '@tpi/contracts';
import {
  confirmationSuffix,
  isValidSessionId,
  type CleanupFailure,
  type CleanupReport,
  type GuestVmPort,
  type LeftoverSession,
  type SecureStoragePort,
  type SessionResourceCleaner,
} from '@tpi/core';

export interface VmDiskFs {
  readdir(path: string): Promise<string[]>;
  stat(path: string): Promise<{ size: number; isFile(): boolean }>;
  unlink(path: string): Promise<void>;
  mkdir?(path: string, options?: { recursive?: boolean }): Promise<void>;
}

export interface VmSessionResourceCleanerDeps {
  /** Optional GuestVmPort to stop running VM instances during cleanup. */
  readonly guestVm?: Pick<GuestVmPort, 'stop' | 'health'>;
  /** Directory where attempt workspace disks and ephemeral scratch disks reside. */
  readonly disksDir?: string;
  /** Optional secure storage to remove credentials during cleanup. */
  readonly secureStorage?: Pick<
    SecureStoragePort,
    'getSession' | 'clearSession' | 'clearSessionToken'
  >;
  /** Optional filesystem abstraction for testing. */
  readonly fs?: VmDiskFs;
}

export interface VmSessionResourceCleaner extends SessionResourceCleaner {
  /** Lists all persistent attempt workspace disks. */
  listWorkspaceDisks(): Promise<readonly VmWorkspaceDiskView[]>;
  /** Removes the persistent workspace disk for a given attempt key (DSK-040 data removal). */
  removeAttemptDisk(attemptKey: string): Promise<boolean>;
  /** Removes a persistent workspace disk by its filename. */
  removeWorkspaceDisk(diskName: string): Promise<boolean>;
  /** Clears stored session secrets and credentials from safe secure storage. */
  clearSessionCredentials(sessionId?: string): Promise<void>;
}

const defaultFs: VmDiskFs = {
  readdir: (p) => readdir(p),
  stat: async (p) => {
    const s = await stat(p);
    return { size: s.size, isFile: () => s.isFile() };
  },
  unlink: (p) => unlink(p),
  mkdir: (p, opts) => mkdir(p, opts).then(() => undefined),
};

const WORKSPACE_DISK_PATTERN = /^(?:workspace-|vm-ws-)([A-Za-z0-9_-]+)(?:\.(?:raw|qcow2|img))?$/;
const EPHEMERAL_DISK_PATTERN =
  /^(?:scratch-|overlay-|session-)([A-Za-z0-9_-]+)(?:\.(?:raw|qcow2|tmp))?$/;

/**
 * Creates the `VmSessionResourceCleaner` for microVM runtime (TPI_RUNTIME=vm).
 *
 * Implements:
 * 1. `SessionResourceCleaner`: Cleans ephemeral session files and VM processes while
 *    PRESERVING persistent attempt workspace disks (DSK-040).
 * 2. Per-attempt disk removal: Allows explicit removal of attempt workspace disks for
 *    "Remove app data" inventory and actions.
 * 3. Secure storage integration: Integrates with `SafeSecureStorage` to clean session
 *    tokens and cached sessions.
 */
export function createVmSessionResourceCleaner(
  deps: VmSessionResourceCleanerDeps = {},
): VmSessionResourceCleaner {
  const fs = deps.fs ?? defaultFs;
  const disksDir = deps.disksDir;

  async function getDiskEntries(): Promise<
    { name: string; key: string; isWorkspace: boolean; isEphemeral: boolean }[]
  > {
    if (!disksDir) return [];
    try {
      const files = await fs.readdir(disksDir);
      const results: {
        name: string;
        key: string;
        isWorkspace: boolean;
        isEphemeral: boolean;
      }[] = [];

      for (const name of files) {
        const wsMatch = WORKSPACE_DISK_PATTERN.exec(name);
        if (wsMatch && wsMatch[1]) {
          results.push({
            name,
            key: wsMatch[1],
            isWorkspace: true,
            isEphemeral: false,
          });
          continue;
        }

        const ephMatch = EPHEMERAL_DISK_PATTERN.exec(name);
        if (ephMatch && ephMatch[1]) {
          results.push({
            name,
            key: ephMatch[1],
            isWorkspace: false,
            isEphemeral: true,
          });
        }
      }
      return results;
    } catch {
      return [];
    }
  }

  async function clearSessionCredentials(sessionId?: string): Promise<void> {
    if (!deps.secureStorage) return;
    try {
      if (sessionId !== undefined) {
        const stored = await deps.secureStorage.getSession();
        if (stored && stored.sessionId !== sessionId) {
          return;
        }
      }
      await deps.secureStorage.clearSessionToken();
      await deps.secureStorage.clearSession();
    } catch {
      // Best-effort cleanup
    }
  }

  return {
    async cleanup(sessionId: string): Promise<CleanupReport> {
      if (
        typeof sessionId !== 'string' ||
        !isValidSessionId(sessionId) ||
        sessionId.trim() === ''
      ) {
        throw new RangeError(`"${sessionId}" is not a valid session id.`);
      }

      const failures: CleanupFailure[] = [];
      const removedVolumes: string[] = [];
      const preservedVolumes: string[] = [];

      // 1. Stop VM instance if guestVm port is available
      if (deps.guestVm) {
        try {
          await deps.guestVm.stop(`vm-${sessionId}`);
        } catch (error) {
          failures.push({
            kind: 'container',
            name: `vm-${sessionId}`,
            message: error instanceof Error ? error.message : 'failed to stop VM',
          });
        }
      }

      // 2. Scan and manage disks
      if (disksDir) {
        const entries = await getDiskEntries();
        for (const entry of entries) {
          if (entry.key === sessionId) {
            if (entry.isWorkspace) {
              // Persistent attempt workspace disks are preserved during session cleanup
              preservedVolumes.push(entry.name);
            } else if (entry.isEphemeral) {
              // Ephemeral session files are removed
              try {
                await fs.unlink(join(disksDir, entry.name));
                removedVolumes.push(entry.name);
              } catch (error) {
                failures.push({
                  kind: 'volume',
                  name: entry.name,
                  message: error instanceof Error ? error.message : 'failed to remove disk',
                });
              }
            }
          }
        }
      }

      return {
        sessionId,
        removed: {
          containers: deps.guestVm ? [`vm-${sessionId}`] : [],
          networks: [],
          volumes: removedVolumes,
        },
        preservedVolumes,
        failures,
      };
    },

    async scanLeftovers(): Promise<readonly LeftoverSession[]> {
      const entries = await getDiskEntries();
      const sessionMap = new Map<
        string,
        {
          attemptKeys: Set<string>;
          hasWorkspace: boolean;
          hasEphemeral: boolean;
        }
      >();

      for (const entry of entries) {
        let rec = sessionMap.get(entry.key);
        if (!rec) {
          rec = { attemptKeys: new Set(), hasWorkspace: false, hasEphemeral: false };
          sessionMap.set(entry.key, rec);
        }
        if (entry.isWorkspace) {
          rec.hasWorkspace = true;
          rec.attemptKeys.add(entry.key);
        }
        if (entry.isEphemeral) {
          rec.hasEphemeral = true;
        }
      }

      const leftovers: LeftoverSession[] = [];
      for (const [key, rec] of sessionMap.entries()) {
        const volumes = rec.hasWorkspace
          ? [{ id: `vm-ws-${key}`, name: `vm-ws-${key}`, labels: {} }]
          : [];
        leftovers.push({
          sessionId: key,
          containers: [],
          networks: [],
          volumes,
          running: false,
          attemptKeys: Array.from(rec.attemptKeys).sort(),
          workspaceOnly: rec.hasWorkspace && !rec.hasEphemeral,
        });
      }

      return leftovers;
    },

    async listWorkspaceDisks(): Promise<readonly VmWorkspaceDiskView[]> {
      if (!disksDir) return [];
      const entries = await getDiskEntries();
      const views: VmWorkspaceDiskView[] = [];

      for (const entry of entries) {
        if (!entry.isWorkspace) continue;
        let sizeBytes: number | undefined;
        try {
          const s = await fs.stat(join(disksDir, entry.name));
          sizeBytes = s.size;
        } catch {
          // ignore stat errors
        }

        const rawView = {
          name: entry.name,
          keySuffix: confirmationSuffix(entry.key),
          sizeBytes,
          encrypted: false,
        };
        views.push(vmWorkspaceDiskViewSchema.parse(rawView));
      }

      return views;
    },

    async removeAttemptDisk(attemptKey: string): Promise<boolean> {
      if (!disksDir) return false;
      const entries = await getDiskEntries();
      let removed = false;

      for (const entry of entries) {
        if (entry.isWorkspace && entry.key === attemptKey) {
          try {
            await fs.unlink(join(disksDir, entry.name));
            removed = true;
          } catch {
            // failed
          }
        }
      }
      return removed;
    },

    async removeWorkspaceDisk(diskName: string): Promise<boolean> {
      if (!disksDir) return false;
      try {
        await fs.unlink(join(disksDir, diskName));
        return true;
      } catch {
        return false;
      }
    },

    clearSessionCredentials,
  };
}
