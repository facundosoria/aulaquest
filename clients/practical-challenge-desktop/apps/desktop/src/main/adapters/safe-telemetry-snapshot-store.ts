import { mkdir, open, readFile, rename, rm } from 'node:fs/promises';
import { join } from 'node:path';

import { PortError } from '@tpi/core';
import type { AgentSnapshot, AgentSnapshotStore } from '@tpi/agent';
import type { SafeStorageLike } from './safe-secure-storage';

export interface SafeTelemetrySnapshotStoreDeps {
  readonly dir: string;
  readonly safeStorage: SafeStorageLike;
  readonly maxBytes?: number;
}

const SESSION_UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const MAX_TELEMETRY_SNAPSHOT_BYTES = 64 * 1024 * 1024;

/** OS-encrypted, atomic durable snapshots for the container telemetry agent. */
export function createSafeTelemetrySnapshotStore(
  deps: SafeTelemetrySnapshotStoreDeps,
): AgentSnapshotStore {
  const maxBytes = deps.maxBytes ?? MAX_TELEMETRY_SNAPSHOT_BYTES;
  const file = (sessionId: string): string => {
    if (!SESSION_UUID.test(sessionId))
      throw new PortError('denied', 'Invalid telemetry session id.');
    return join(deps.dir, `assessment-telemetry-${sessionId}.bin`);
  };
  const encryptionAvailable = (): boolean =>
    deps.safeStorage.isEncryptionAvailable() &&
    deps.safeStorage.getSelectedStorageBackend?.() !== 'basic_text';

  return {
    async load(sessionId) {
      let encrypted: Buffer;
      try {
        encrypted = await readFile(file(sessionId));
      } catch (error) {
        if (isMissing(error)) return undefined;
        throw new PortError('unavailable', 'The protected telemetry buffer could not be read.', {
          cause: error,
        });
      }
      if (!encryptionAvailable()) {
        throw new PortError(
          'unavailable',
          'Operating-system encryption is unavailable for telemetry.',
        );
      }
      try {
        const decoded = JSON.parse(deps.safeStorage.decryptString(encrypted)) as unknown;
        if (!isSnapshot(decoded) || decoded.sessionId !== sessionId) {
          throw new Error('snapshot-shape');
        }
        return decoded;
      } catch (error) {
        throw new PortError(
          'integrity',
          'The protected telemetry buffer failed integrity checks.',
          {
            cause: error,
          },
        );
      }
    },

    async save(snapshot) {
      if (!encryptionAvailable()) {
        throw new PortError(
          'unavailable',
          'Operating-system encryption is unavailable for telemetry.',
        );
      }
      const serialized = JSON.stringify(snapshot);
      if (Buffer.byteLength(serialized, 'utf8') > maxBytes) {
        throw new PortError(
          'conflict',
          'The protected telemetry buffer reached its configured capacity.',
        );
      }
      await mkdir(deps.dir, { recursive: true, mode: 0o700 });
      const target = file(snapshot.sessionId);
      const temporary = `${target}.tmp`;
      const encrypted = deps.safeStorage.encryptString(serialized);
      try {
        const handle = await open(temporary, 'w', 0o600);
        try {
          await handle.writeFile(encrypted);
          await handle.sync();
        } finally {
          await handle.close();
        }
        await rename(temporary, target);
        try {
          const directory = await open(deps.dir, 'r');
          try {
            await directory.sync();
          } finally {
            await directory.close();
          }
        } catch {
          // Directory fsync is unsupported on some platforms; the atomically replaced file is durable.
        }
      } catch (error) {
        await rm(temporary, { force: true }).catch(() => undefined);
        throw error;
      }
    },

    async clear(sessionId) {
      const target = file(sessionId);
      await Promise.all([rm(target, { force: true }), rm(`${target}.tmp`, { force: true })]);
    },
  };
}

function isSnapshot(value: unknown): value is AgentSnapshot {
  return typeof value === 'object' && value !== null && 'version' in value && value.version === 1;
}

function isMissing(error: unknown): boolean {
  return error instanceof Error && 'code' in error && error.code === 'ENOENT';
}
