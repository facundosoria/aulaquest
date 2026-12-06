import { mkdir, mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

import { describe, expect, it } from 'vitest';

import { createSafeTelemetrySnapshotStore } from './safe-telemetry-snapshot-store';
import type { SafeStorageLike } from './safe-secure-storage';

const SESSION_ID = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';
const OTHER_SESSION_ID = '0f8fad5b-d9cb-469f-a165-70867728950e';

function makeSnapshot(sessionId = SESSION_ID) {
  return {
    version: 1 as const,
    sessionId,
    nextSeq: 1,
    lastClientHash: '0'.repeat(64),
    prevReceiptHash: '0'.repeat(64),
    pendingEvents: [],
  };
}

function testEncryption(): SafeStorageLike {
  return {
    isEncryptionAvailable: () => true,
    encryptString: (text) => Buffer.from(`test-encrypted:${Buffer.from(text).toString('base64')}`),
    decryptString: (bytes) => {
      const value = bytes.toString('utf8');
      if (!value.startsWith('test-encrypted:')) throw new Error('invalid ciphertext');
      return Buffer.from(value.slice('test-encrypted:'.length), 'base64').toString('utf8');
    },
    getSelectedStorageBackend: () => 'test-keychain',
  };
}

describe('safe telemetry snapshot store', () => {
  it('persists snapshots encrypted and reloads them by session id', async () => {
    const directory = await mkdtemp(join(tmpdir(), 'tpi-telemetry-store-'));
    try {
      const store = createSafeTelemetrySnapshotStore({
        dir: directory,
        safeStorage: testEncryption(),
      });
      const snapshot = {
        version: 1 as const,
        sessionId: SESSION_ID,
        nextSeq: 1,
        lastClientHash: '0'.repeat(64),
        prevReceiptHash: '0'.repeat(64),
        pendingEvents: [],
      };

      await store.save(snapshot);

      const filePath = join(directory, `assessment-telemetry-${SESSION_ID}.bin`);
      await writeFile(`${filePath}.tmp`, 'orphaned encrypted temp');
      const onDisk = await readFile(filePath, 'utf8');
      expect(onDisk).not.toContain(SESSION_ID);
      await expect(store.load(SESSION_ID)).resolves.toEqual(snapshot);
      await store.clear(SESSION_ID);
      await expect(store.load(SESSION_ID)).resolves.toBeUndefined();
      await expect(readFile(`${filePath}.tmp`)).rejects.toMatchObject({ code: 'ENOENT' });
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });

  it('refuses to persist a snapshot larger than the configured capacity', async () => {
    const directory = await mkdtemp(join(tmpdir(), 'tpi-telemetry-store-'));
    try {
      const store = createSafeTelemetrySnapshotStore({
        dir: directory,
        safeStorage: testEncryption(),
        maxBytes: 32,
      });
      await expect(
        store.save({
          version: 1,
          sessionId: SESSION_ID,
          nextSeq: 1,
          lastClientHash: '0'.repeat(64),
          prevReceiptHash: '0'.repeat(64),
          pendingEvents: [],
        }),
      ).rejects.toMatchObject({ code: 'conflict' });
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });

  it('denies a session id that is not a UUID, so it never reaches the filesystem', async () => {
    const directory = await mkdtemp(join(tmpdir(), 'tpi-telemetry-store-'));
    try {
      const store = createSafeTelemetrySnapshotStore({
        dir: directory,
        safeStorage: testEncryption(),
      });

      await expect(store.save(makeSnapshot('../../escape'))).rejects.toMatchObject({
        code: 'denied',
      });
      await expect(store.clear('not-a-uuid')).rejects.toMatchObject({ code: 'denied' });
      await expect(store.clear('../../escape')).rejects.toMatchObject({ code: 'denied' });
      await expect(store.load('../../etc/passwd')).rejects.toMatchObject({
        code: 'unavailable',
        cause: { code: 'denied' },
      });
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });

  it('reports a read failure that is not a missing file as unavailable', async () => {
    const directory = await mkdtemp(join(tmpdir(), 'tpi-telemetry-store-'));
    try {
      const store = createSafeTelemetrySnapshotStore({
        dir: directory,
        safeStorage: testEncryption(),
      });
      // A directory where the file should be: reading it fails with EISDIR, not ENOENT.
      await mkdir(join(directory, `assessment-telemetry-${SESSION_ID}.bin`));

      await expect(store.load(SESSION_ID)).rejects.toMatchObject({ code: 'unavailable' });
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });

  it('fails closed when OS encryption is unavailable or only basic_text', async () => {
    const directory = await mkdtemp(join(tmpdir(), 'tpi-telemetry-store-'));
    try {
      const unavailable = createSafeTelemetrySnapshotStore({
        dir: directory,
        safeStorage: { ...testEncryption(), isEncryptionAvailable: () => false },
      });
      const basicText = createSafeTelemetrySnapshotStore({
        dir: directory,
        safeStorage: { ...testEncryption(), getSelectedStorageBackend: () => 'basic_text' },
      });

      await expect(unavailable.save(makeSnapshot())).rejects.toMatchObject({
        code: 'unavailable',
      });
      await expect(basicText.save(makeSnapshot())).rejects.toMatchObject({ code: 'unavailable' });
      await writeFile(join(directory, `assessment-telemetry-${SESSION_ID}.bin`), 'encrypted');
      await expect(unavailable.load(SESSION_ID)).rejects.toMatchObject({ code: 'unavailable' });
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });

  it.each([
    ['a buffer that is not a snapshot', '{"version":2}'],
    ['a buffer of another session', '{"version":1,"sessionId":"other"}'],
    ['a truncated buffer', '{"version":1,'],
  ])('reports %s as an integrity failure', async (_name, plaintext) => {
    const directory = await mkdtemp(join(tmpdir(), 'tpi-telemetry-store-'));
    try {
      const store = createSafeTelemetrySnapshotStore({
        dir: directory,
        safeStorage: testEncryption(),
      });
      await writeFile(
        join(directory, `assessment-telemetry-${SESSION_ID}.bin`),
        Buffer.from(`test-encrypted:${Buffer.from(plaintext).toString('base64')}`),
      );

      await expect(store.load(SESSION_ID)).rejects.toMatchObject({ code: 'integrity' });
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });

  it('reports a buffer that cannot be decrypted as an integrity failure', async () => {
    const directory = await mkdtemp(join(tmpdir(), 'tpi-telemetry-store-'));
    try {
      const store = createSafeTelemetrySnapshotStore({
        dir: directory,
        safeStorage: testEncryption(),
      });
      await writeFile(join(directory, `assessment-telemetry-${SESSION_ID}.bin`), 'not encrypted');

      await expect(store.load(SESSION_ID)).rejects.toMatchObject({ code: 'integrity' });
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });

  it('rejects a valid snapshot that belongs to another session', async () => {
    const directory = await mkdtemp(join(tmpdir(), 'tpi-telemetry-store-'));
    try {
      const store = createSafeTelemetrySnapshotStore({
        dir: directory,
        safeStorage: testEncryption(),
      });
      const file = join(directory, `assessment-telemetry-${OTHER_SESSION_ID}.bin`);
      const serialized = JSON.stringify(makeSnapshot(SESSION_ID));
      await writeFile(file, testEncryption().encryptString(serialized));

      await expect(store.load(OTHER_SESSION_ID)).rejects.toMatchObject({ code: 'integrity' });
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });

  it('removes the temporary file when the atomic write fails', async () => {
    const directory = await mkdtemp(join(tmpdir(), 'tpi-telemetry-store-'));
    try {
      const store = createSafeTelemetrySnapshotStore({
        dir: directory,
        safeStorage: testEncryption(),
      });
      // A directory in the way of the target: the rename cannot replace it.
      const target = join(directory, `assessment-telemetry-${SESSION_ID}.bin`);
      await mkdir(target);

      await expect(store.save(makeSnapshot())).rejects.toBeTruthy();
      await expect(readFile(`${target}.tmp`)).rejects.toMatchObject({ code: 'ENOENT' });
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });
});
