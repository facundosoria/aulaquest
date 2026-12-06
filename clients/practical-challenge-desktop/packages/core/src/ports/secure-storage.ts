import type { ExchangeResponse } from '@tpi/contracts';

export interface DeviceKeyPair {
  /** Raw 32-byte Ed25519 public key, base64 (CON-205). The private key never leaves secure storage. */
  readonly publicKey: string;
  /** Opaque serialization of the private key; only the crypto adapter understands it. */
  readonly privateKey: string;
}

/**
 * What is kept of an exchange besides the token: everything the later work units need to reattach
 * to the session after a restart. Not secret on its own, but stored with the token.
 */
export type StoredSession = Omit<ExchangeResponse, 'sessionToken' | 'stackWire'> & {
  /**
   * The `stack` exactly as delivered (DSK-016, the input of `stackHash`). Absent in a session stored
   * by a build that did not keep it: that session needs a new pairing to report a correct hash.
   */
  readonly stackWire?: ExchangeResponse['stackWire'];
  /**
   * The version of the consent text the student accepted when this session was paired. Absent in a
   * session stored by a build that did not keep it: what a later consent version discloses (the
   * preview window events) is then not captured for that session.
   */
  readonly consentVersion?: string;
};

/**
 * OS-backed secret storage (Electron `safeStorage` or keychain adapter). There is no plaintext
 * fallback: when the OS cannot encrypt, writes fail with an error.
 * Values MUST NOT be logged (DSK-011).
 *
 * Serves: DSK-003 (device key, install id), DSK-009 (logout wipes the token), DSK-011.
 */
export interface SecureStoragePort {
  getDeviceKey(): Promise<DeviceKeyPair | undefined>;
  setDeviceKey(key: DeviceKeyPair): Promise<void>;
  /** Logout and session loss wipe the key; the `installId` is never wiped (DSK-003, DSK-009). */
  clearDeviceKey(): Promise<void>;

  getSessionToken(): Promise<string | undefined>;
  setSessionToken(token: string): Promise<void>;
  clearSessionToken(): Promise<void>;

  getSession(): Promise<StoredSession | undefined>;
  setSession(session: StoredSession): Promise<void>;
  clearSession(): Promise<void>;

  /** The `installId` survives logout, re-pairing and updates; it is wiped only on uninstall. */
  getInstallId(): Promise<string | undefined>;
  setInstallId(installId: string): Promise<void>;
}
