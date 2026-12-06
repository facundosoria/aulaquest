import { mkdtemp, readFile, rm, stat } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  CONTAINER_VOLUME_BACKEND,
  createContainerVolumeStorage,
  createSecretStorage,
  selectSecretBackend,
} from './container-volume-storage';
import { createSafeSecureStorage, type SafeStorageLike } from './safe-secure-storage';
import { createSafeTelemetrySnapshotStore } from './safe-telemetry-snapshot-store';

let dir: string;
beforeEach(async () => {
  dir = await mkdtemp(join(tmpdir(), 'tpi-volume-'));
});
afterEach(async () => {
  await rm(dir, { recursive: true, force: true });
});

const osStore: SafeStorageLike = {
  isEncryptionAvailable: () => false,
  encryptString: () => Buffer.from(''),
  decryptString: () => '',
  getSelectedStorageBackend: () => 'basic_text',
};

describe('createContainerVolumeStorage', () => {
  it('labels itself, so nobody mistakes it for an encrypting backend', () => {
    const store = createContainerVolumeStorage();
    expect(store.getSelectedStorageBackend?.()).toBe(CONTAINER_VOLUME_BACKEND);
    expect(CONTAINER_VOLUME_BACKEND).not.toBe('basic_text');
    expect(store.isEncryptionAvailable()).toBe(true);
  });

  it('stores the bytes as they are (no encryption: the volume is the only protection)', () => {
    const store = createContainerVolumeStorage();
    const bytes = store.encryptString('secret-token');
    expect(bytes.toString('utf8')).toBe('secret-token');
    expect(store.decryptString(bytes)).toBe('secret-token');
  });

  it('lets the session storage pair where the OS store has no keyring', async () => {
    const refused = createSafeSecureStorage({ dir, safeStorage: osStore });
    await expect(refused.setSessionToken('t')).rejects.toThrow(
      'almacenamiento seguro del sistema operativo no está disponible',
    );

    const storage = createSafeSecureStorage({ dir, safeStorage: createContainerVolumeStorage() });
    await storage.setSessionToken('secret-token');
    expect(await storage.getSessionToken()).toBe('secret-token');
    expect(await readFile(join(dir, 'session-token.bin'), 'utf8')).toBe('secret-token');
  });

  it.skipIf(process.platform === 'win32')(
    'writes the secret files readable by the owner only',
    async () => {
      const storage = createSafeSecureStorage({ dir, safeStorage: createContainerVolumeStorage() });
      await storage.setSessionToken('secret-token');
      expect((await stat(join(dir, 'session-token.bin'))).mode & 0o777).toBe(0o600);
    },
  );

  it('is accepted by the telemetry snapshot store too', () => {
    expect(() =>
      createSafeTelemetrySnapshotStore({ dir, safeStorage: createContainerVolumeStorage() }),
    ).not.toThrow();
  });
});

describe('selectSecretBackend', () => {
  it('keeps the OS store unless the volume store was configured', () => {
    expect(selectSecretBackend(undefined, osStore)).toBe(osStore);
    const chosen = selectSecretBackend('volume', osStore);
    expect(chosen).not.toBe(osStore);
    expect(chosen.getSelectedStorageBackend?.()).toBe(CONTAINER_VOLUME_BACKEND);
  });

  it('gives the device key custody a usable storage where the OS store has no keyring', async () => {
    const key = { publicKey: 'public', privateKey: 'private' };
    const refused = createSafeSecureStorage({
      dir,
      safeStorage: selectSecretBackend(undefined, osStore),
    });
    await expect(refused.setDeviceKey(key)).rejects.toThrow(
      'almacenamiento seguro del sistema operativo no está disponible',
    );

    const storage = createSafeSecureStorage({
      dir,
      safeStorage: selectSecretBackend('volume', osStore),
    });
    await storage.setDeviceKey(key);
    expect(await storage.getDeviceKey()).toEqual(key);
  });
});

describe('createSecretStorage', () => {
  const osStoreThatRefuses: SafeStorageLike = {
    isEncryptionAvailable: () => false,
    encryptString: () => {
      throw new Error('must not be used');
    },
    decryptString: () => {
      throw new Error('must not be used');
    },
    getSelectedStorageBackend: () => 'basic_text',
  };

  it('stores secrets through the container volume backend when the volume store is configured', async () => {
    const storage = createSecretStorage({
      dir,
      secretStore: 'volume',
      safeStorage: osStoreThatRefuses,
    });
    await storage.setSessionToken('token-1');
    expect(await storage.getSessionToken()).toBe('token-1');
  });

  it('keeps the OS store when no secret store was configured', async () => {
    const storage = createSecretStorage({
      dir,
      secretStore: undefined,
      safeStorage: osStoreThatRefuses,
    });
    await expect(storage.setSessionToken('token-1')).rejects.toBeDefined();
  });
});
