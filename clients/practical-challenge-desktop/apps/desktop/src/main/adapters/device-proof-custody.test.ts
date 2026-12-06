import { describe, expect, it } from 'vitest';
import type { DeviceKeyPair, SecureStoragePort, StoredSession } from '@tpi/core';
import { createDeviceKeyCustody } from './device-proof-custody';
import { createNodeDeviceCrypto, keyIdOf } from './node-device-crypto';

const crypto = createNodeDeviceCrypto();
const key: DeviceKeyPair = crypto.generateKeyPair();
const INSTALL_ID = '1e83e3ac-54d8-4511-9634-7434dbb958db';

function sessionOf(over: Partial<StoredSession> = {}): StoredSession {
  return {
    sessionId: 'session-1',
    keyId: keyIdOf(key.publicKey),
    expiresAt: '2026-10-06T13:00:00Z',
    heartbeatIntervalSec: 30,
    repo: { url: 'http://gw/repo.git', branch: 'main' },
    stack: {},
    aiPolicy: 'ALLOW',
    limits: {
      maxBatchBytes: 1,
      maxEventsPerBatch: 1,
      maxPayloadBytes: 1,
      flushGraceSec: 1,
    },
    ...over,
  };
}

function storage(over: {
  session?: StoredSession | undefined;
  key?: DeviceKeyPair | undefined;
  installId?: string | undefined;
}): Pick<SecureStoragePort, 'getSession' | 'getDeviceKey' | 'getInstallId'> {
  return {
    getSession: () => Promise.resolve('session' in over ? over.session : sessionOf()),
    getDeviceKey: () => Promise.resolve('key' in over ? over.key : key),
    getInstallId: () => Promise.resolve('installId' in over ? over.installId : INSTALL_ID),
  };
}

describe('createDeviceKeyCustody (Corte D1)', () => {
  it('exposes custody that signs only the challenge, with the install id and key id', async () => {
    const custody = await createDeviceKeyCustody({ storage: storage({}), crypto }).forSession(
      'session-1',
    );
    expect(custody?.installId).toBe(INSTALL_ID);
    expect(custody?.keyId).toBe(keyIdOf(key.publicKey));
    expect(custody?.signChallenge('challenge-text')).toBe(
      crypto.sign(key.privateKey, 'challenge-text'),
    );
  });

  it.each([
    ['no session', { session: undefined }],
    ['no device key', { key: undefined }],
    ['no install id', { installId: undefined }],
  ])('fails closed with %s', async (_name, over) => {
    const custody = await createDeviceKeyCustody({ storage: storage(over), crypto }).forSession(
      'session-1',
    );
    expect(custody).toBeUndefined();
  });

  it('fails closed when the session id does not match', async () => {
    const custody = await createDeviceKeyCustody({ storage: storage({}), crypto }).forSession(
      'another-session',
    );
    expect(custody).toBeUndefined();
  });

  it('fails closed when the stored key does not match the session key id', async () => {
    const other = crypto.generateKeyPair();
    const custody = await createDeviceKeyCustody({
      storage: storage({ key: other }),
      crypto,
    }).forSession('session-1');
    expect(custody).toBeUndefined();
  });
});
