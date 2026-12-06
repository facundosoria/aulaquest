import { mkdtemp, readFile, readdir, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { storedSession } from '../../../../../packages/core/src/testing/fakes';
import { createSafeSecureStorage, type SafeStorageLike } from './safe-secure-storage';

/** A reversible "encryption" that is visibly not plaintext. */
function fakeSafeStorage(options: { available?: boolean; backend?: string } = {}): SafeStorageLike {
  return {
    isEncryptionAvailable: () => options.available ?? true,
    encryptString: (plain) => Buffer.from(`enc:${Buffer.from(plain, 'utf8').toString('hex')}`),
    decryptString: (bytes) => {
      const text = bytes.toString('utf8');
      if (!text.startsWith('enc:')) {
        throw new Error('not encrypted');
      }
      return Buffer.from(text.slice(4), 'hex').toString('utf8');
    },
    ...(options.backend === undefined
      ? {}
      : { getSelectedStorageBackend: () => options.backend ?? '' }),
  };
}

let dir: string;
beforeEach(async () => {
  dir = await mkdtemp(join(tmpdir(), 'tpi-storage-'));
});
afterEach(async () => {
  await rm(dir, { recursive: true, force: true });
});

const KEY = { publicKey: 'public-key-b64', privateKey: 'private-key-der-b64' };
const INSTALL_ID = '6f1c4b0e-6d0f-4a5e-9a8b-0a2c3d4e5f60';

describe('createSafeSecureStorage', () => {
  it('round-trips the device key, the token and the session record', async () => {
    const storage = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });
    await storage.setDeviceKey(KEY);
    await storage.setSessionToken('secret-token');
    await storage.setSession(storedSession());

    expect(await storage.getDeviceKey()).toEqual(KEY);
    expect(await storage.getSessionToken()).toBe('secret-token');
    expect(await storage.getSession()).toEqual(storedSession());
  });

  it('never writes a secret in plaintext to disk', async () => {
    const storage = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });
    await storage.setDeviceKey(KEY);
    await storage.setSessionToken('secret-token');
    for (const file of await readdir(dir)) {
      const content = (await readFile(join(dir, file))).toString('utf8');
      expect(content, file).not.toContain('secret-token');
      expect(content, file).not.toContain('private-key-der-b64');
    }
  });

  it('answers undefined for what was never stored', async () => {
    const storage = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });
    expect(await storage.getDeviceKey()).toBeUndefined();
    expect(await storage.getSessionToken()).toBeUndefined();
    expect(await storage.getSession()).toBeUndefined();
    expect(await storage.getInstallId()).toBeUndefined();
  });

  it('has no fallback: with OS encryption unavailable, every write fails with a clear error', async () => {
    const storage = createSafeSecureStorage({
      dir,
      safeStorage: fakeSafeStorage({ available: false }),
    });
    await expect(storage.setSessionToken('t')).rejects.toThrow(
      /almacenamiento seguro del sistema operativo no está disponible/,
    );
    await expect(storage.setDeviceKey(KEY)).rejects.toThrow(
      /almacenamiento seguro del sistema operativo no está disponible/,
    );
    await expect(storage.setSession(storedSession())).rejects.toThrow(/no está disponible/);
    expect(await readdir(dir)).toEqual([]);
  });

  it('refuses the Linux basic_text backend, which is not real protection', async () => {
    const storage = createSafeSecureStorage({
      dir,
      safeStorage: fakeSafeStorage({ backend: 'basic_text' }),
    });
    await expect(storage.setSessionToken('t')).rejects.toThrow(/no está disponible/);
  });

  it('accepts a real Linux keyring backend', async () => {
    const storage = createSafeSecureStorage({
      dir,
      safeStorage: fakeSafeStorage({ backend: 'gnome_libsecret' }),
    });
    await expect(storage.setSessionToken('t')).resolves.toBeUndefined();
  });

  it('fails loudly when a stored secret cannot be decrypted', async () => {
    const writer = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });
    await writer.setSessionToken('t');
    const other: SafeStorageLike = {
      ...fakeSafeStorage(),
      decryptString: () => {
        throw new Error('wrong user');
      },
    };
    const reader = createSafeSecureStorage({ dir, safeStorage: other });
    await expect(reader.getSessionToken()).rejects.toThrow(/could not be decrypted/);
  });

  it('wipes the token, the key and the session', async () => {
    const storage = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });
    await storage.setDeviceKey(KEY);
    await storage.setSessionToken('t');
    await storage.setSession(storedSession());
    await storage.clearSessionToken();
    await storage.clearSession();
    await storage.clearDeviceKey();
    expect(await storage.getSessionToken()).toBeUndefined();
    expect(await storage.getDeviceKey()).toBeUndefined();
    expect(await storage.getSession()).toBeUndefined();
    // Wiping what is not there is not an error.
    await expect(storage.clearSessionToken()).resolves.toBeUndefined();
  });

  it('keeps the install id when everything else is wiped (DSK-003, DSK-009)', async () => {
    const storage = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });
    await storage.setInstallId(INSTALL_ID);
    await storage.setDeviceKey(KEY);
    await storage.setSessionToken('t');
    await storage.clearSessionToken();
    await storage.clearSession();
    await storage.clearDeviceKey();
    expect(await storage.getInstallId()).toBe(INSTALL_ID);

    // A new storage object over the same directory (an app restart or an update) still sees it.
    const restarted = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });
    expect(await restarted.getInstallId()).toBe(INSTALL_ID);
  });

  it('can store the install id even when OS encryption is unavailable: it is not a secret', async () => {
    const storage = createSafeSecureStorage({
      dir,
      safeStorage: fakeSafeStorage({ available: false }),
    });
    await storage.setInstallId(INSTALL_ID);
    expect(await storage.getInstallId()).toBe(INSTALL_ID);
  });

  it('ignores a corrupted install id file instead of sending garbage', async () => {
    const storage = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });
    await storage.setInstallId('not-a-uuid');
    expect(await storage.getInstallId()).toBeUndefined();
  });

  it('rejects a malformed stored device key', async () => {
    const safe = fakeSafeStorage();
    const storage = createSafeSecureStorage({ dir, safeStorage: safe });
    await storage.setSessionToken('x');
    const { writeFile } = await import('node:fs/promises');
    await writeFile(join(dir, 'device-key.bin'), safe.encryptString('{"publicKey":1}'));
    await expect(storage.getDeviceKey()).rejects.toThrow(/malformed/);
  });

  it('rethrows a secret file that cannot be read, instead of answering undefined', async () => {
    const { mkdir } = await import('node:fs/promises');
    await mkdir(join(dir, 'session-token.bin'));
    const storage = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });

    await expect(storage.getSessionToken()).rejects.toMatchObject({ code: 'EISDIR' });
  });

  it('refuses to read a stored secret when the OS encryption is gone', async () => {
    const writer = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });
    await writer.setSessionToken('t');
    const reader = createSafeSecureStorage({
      dir,
      safeStorage: fakeSafeStorage({ available: false }),
    });

    await expect(reader.getSessionToken()).rejects.toThrow(/no está disponible/);
  });

  it('rethrows an install id file that cannot be read', async () => {
    const { mkdir } = await import('node:fs/promises');
    await mkdir(join(dir, 'install-id.json'));
    const storage = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });

    await expect(storage.getInstallId()).rejects.toMatchObject({ code: 'EISDIR' });
  });

  it('ignores an install id file with broken JSON', async () => {
    const { writeFile } = await import('node:fs/promises');
    await writeFile(join(dir, 'install-id.json'), '{ not json');
    const storage = createSafeSecureStorage({ dir, safeStorage: fakeSafeStorage() });

    await expect(storage.getInstallId()).resolves.toBeUndefined();
  });
});
