import { mkdir, readFile, rename, rm, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import type { DeviceKeyPair, SecureStoragePort, StoredSession } from '@tpi/core';
import { PortError } from '@tpi/core';
import { m } from '@tpi/core';

/** The part of Electron's `safeStorage` this adapter needs, so tests can fake the OS. */
export interface SafeStorageLike {
  isEncryptionAvailable(): boolean;
  encryptString(plainText: string): Buffer;
  decryptString(encrypted: Buffer): string;
  /** Linux only: `basic_text` means a hard-coded password, which is not real protection. */
  getSelectedStorageBackend?(): string;
}

export interface SafeSecureStorageDeps {
  /** `app.getPath('userData')`. */
  readonly dir: string;
  readonly safeStorage: SafeStorageLike;
}

/** The files this adapter keeps in the user data folder (the data-removal inventory lists them). */
export const SECURE_STORAGE_FILES = {
  deviceKey: 'device-key.bin',
  token: 'session-token.bin',
  session: 'session.bin',
  installId: 'install-id.json',
} as const;

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * `SecureStoragePort` over Electron `safeStorage` (DPAPI on Windows, Keychain on macOS, libsecret
 * or kwallet on Linux). The device private key, the session token and the session record are
 * encrypted into files under the app data directory.
 *
 * There is NO plaintext fallback: when the OS cannot encrypt, every write fails with a clear error
 * (on Linux `safeStorage` may fall back to a hard-coded password; an unavailable keyring reports
 * `isEncryptionAvailable() === false` and the app refuses to pair rather than store a token badly).
 *
 * The `installId` is not a secret and lives in a plain file that nothing in this adapter deletes:
 * it survives logout, re-pairing and updates, and goes away only with the app data (DSK-003).
 */
export function createSafeSecureStorage(deps: SafeSecureStorageDeps): SecureStoragePort {
  const path = (name: string): string => join(deps.dir, name);

  const encryptionAvailable = (): boolean =>
    deps.safeStorage.isEncryptionAvailable() &&
    deps.safeStorage.getSelectedStorageBackend?.() !== 'basic_text';

  const unavailable = (): PortError =>
    new PortError(
      'unavailable',
      m('adaptersSafeSecureStorage.el-almacenamiento-seguro-del-sistema') +
        m('adaptersSafeSecureStorage.en-linux-instala-y-desbloquea'),
      { retryable: false },
    );

  async function writeAtomic(name: string, data: Buffer | string): Promise<void> {
    await mkdir(deps.dir, { recursive: true });
    const target = path(name);
    const temporary = `${target}.tmp`;
    await writeFile(temporary, data, { mode: 0o600 });
    await rename(temporary, target);
  }

  async function writeEncrypted(name: string, value: string): Promise<void> {
    if (!encryptionAvailable()) {
      throw unavailable();
    }
    await writeAtomic(name, deps.safeStorage.encryptString(value));
  }

  async function readEncrypted(name: string): Promise<string | undefined> {
    let bytes: Buffer;
    try {
      bytes = await readFile(path(name));
    } catch (error) {
      if (isMissing(error)) {
        return undefined;
      }
      throw error;
    }
    if (!encryptionAvailable()) {
      throw unavailable();
    }
    try {
      return deps.safeStorage.decryptString(bytes);
    } catch (error) {
      throw new PortError('integrity', 'A stored secret could not be decrypted.', { cause: error });
    }
  }

  const remove = (name: string): Promise<void> => rm(path(name), { force: true });

  return {
    async getDeviceKey() {
      const raw = await readEncrypted(SECURE_STORAGE_FILES.deviceKey);
      return raw === undefined ? undefined : parseDeviceKey(raw);
    },
    setDeviceKey: (key) => writeEncrypted(SECURE_STORAGE_FILES.deviceKey, JSON.stringify(key)),
    clearDeviceKey: () => remove(SECURE_STORAGE_FILES.deviceKey),

    getSessionToken: () => readEncrypted(SECURE_STORAGE_FILES.token),
    setSessionToken: (token) => writeEncrypted(SECURE_STORAGE_FILES.token, token),
    clearSessionToken: () => remove(SECURE_STORAGE_FILES.token),

    async getSession() {
      const raw = await readEncrypted(SECURE_STORAGE_FILES.session);
      return raw === undefined ? undefined : (JSON.parse(raw) as StoredSession);
    },
    setSession: (session) => writeEncrypted(SECURE_STORAGE_FILES.session, JSON.stringify(session)),
    clearSession: () => remove(SECURE_STORAGE_FILES.session),

    async getInstallId() {
      try {
        const parsed = JSON.parse(await readFile(path(SECURE_STORAGE_FILES.installId), 'utf8')) as {
          installId?: unknown;
        };
        return typeof parsed.installId === 'string' && UUID.test(parsed.installId)
          ? parsed.installId
          : undefined;
      } catch (error) {
        if (isMissing(error) || error instanceof SyntaxError) {
          return undefined;
        }
        throw error;
      }
    },
    setInstallId: (installId) =>
      writeAtomic(SECURE_STORAGE_FILES.installId, JSON.stringify({ installId })),
  };
}

function parseDeviceKey(raw: string): DeviceKeyPair {
  const parsed = JSON.parse(raw) as Partial<DeviceKeyPair>;
  if (typeof parsed.publicKey !== 'string' || typeof parsed.privateKey !== 'string') {
    throw new PortError('integrity', 'The stored device key is malformed.');
  }
  return { publicKey: parsed.publicKey, privateKey: parsed.privateKey };
}

function isMissing(error: unknown): boolean {
  return error instanceof Error && 'code' in error && error.code === 'ENOENT';
}
