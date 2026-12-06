import type { DeviceCryptoPort, DeviceKeyCustody, SecureStoragePort } from '@tpi/core';
import { keyIdOf } from './node-device-crypto';

export interface DeviceProofCustodyDeps {
  readonly storage: Pick<SecureStoragePort, 'getSession' | 'getDeviceKey' | 'getInstallId'>;
  readonly crypto: DeviceCryptoPort;
}

/**
 * Custody of the Git device proof (Corte D1). The private key never leaves secure storage: the handle
 * it returns can sign ONLY a backend-issued challenge, through the same `DeviceCryptoPort` the rest
 * of the app uses. It fails closed (`undefined`) when there is no session, no key or no install id,
 * when the session id does not match, or when the stored key does not match the session's `keyId`.
 */
export function createDeviceKeyCustody(deps: DeviceProofCustodyDeps): DeviceKeyCustody {
  return {
    async forSession(sessionId) {
      const [session, key, installId] = await Promise.all([
        deps.storage.getSession(),
        deps.storage.getDeviceKey(),
        deps.storage.getInstallId(),
      ]);
      if (session === undefined || key === undefined || installId === undefined) return undefined;
      if (session.sessionId !== sessionId) return undefined;
      if (keyIdOf(key.publicKey) !== session.keyId) return undefined;
      return {
        keyId: session.keyId,
        installId,
        signChallenge: (challenge) => deps.crypto.sign(key.privateKey, challenge),
      };
    },
  };
}
