import type { SecureStoragePort } from '@tpi/core';
import { createSafeSecureStorage, type SafeStorageLike } from './safe-secure-storage';

/** What `getSelectedStorageBackend()` answers, so logs and checks can tell this store apart. */
export const CONTAINER_VOLUME_BACKEND = 'tpi_container_volume_unencrypted';

/**
 * CONTAINER MODE ONLY (`TPI_SECRET_STORE=volume`). Inside a container Electron's `safeStorage` has
 * no keyring and falls back to `basic_text` (a hard-coded password), which the app refuses. This
 * store makes that trade-off explicit instead: the secrets are written AS THEY ARE, in files with
 * mode 0600 under the user data directory, which in container mode is a named Docker volume. Their
 * only protection is the volume (readable by root of the Docker host, which the student is anyway).
 * It never pretends to encrypt: the backend name says so.
 */
export function createContainerVolumeStorage(): SafeStorageLike {
  return {
    isEncryptionAvailable: () => true,
    encryptString: (plainText) => Buffer.from(plainText, 'utf8'),
    decryptString: (stored) => stored.toString('utf8'),
    getSelectedStorageBackend: () => CONTAINER_VOLUME_BACKEND,
  };
}

/** The OS `safeStorage`, unless the configuration chose the container volume store. */
export function selectSecretBackend(
  secretStore: 'volume' | undefined,
  osStore: SafeStorageLike,
): SafeStorageLike {
  return secretStore === 'volume' ? createContainerVolumeStorage() : osStore;
}

/**
 * The secure storage of the session and the device key. Every place that builds one must go through
 * here: the OS `safeStorage` has no keyring in a container, so a store built without the selection
 * refuses every write (`repository/access-denied` on the device key).
 */
export function createSecretStorage(deps: {
  readonly dir: string;
  readonly secretStore: 'volume' | undefined;
  readonly safeStorage: SafeStorageLike;
}): SecureStoragePort {
  return createSafeSecureStorage({
    dir: deps.dir,
    safeStorage: selectSecretBackend(deps.secretStore, deps.safeStorage),
  });
}
