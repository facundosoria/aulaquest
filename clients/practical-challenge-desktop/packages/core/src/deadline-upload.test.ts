import { describe, expect, it } from 'vitest';
import { deadlineUploadSigningText } from '@tpi/contracts';
import { createDeadlineUploadSigner } from './deadline-upload';
import { createServerClock } from './server-clock';
import type { SecureStoragePort } from './ports/secure-storage';

const KEY = { publicKey: 'pub', privateKey: 'priv' };
const SEALED = {
  attemptId: '1001',
  sessionId: '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d',
  commitSha: '3f2a9c1d5e7b8a0c4d6e1f2a3b4c5d6e7f8a9b0c',
};

/** A server clock that knows the server's time is `serverNow`, on a computer 10 minutes behind. */
function serverClockAt(serverNow: string) {
  const serverMs = Date.parse(serverNow);
  const clock = createServerClock({ nowMs: () => serverMs - 10 * 60_000, monotonicMs: () => 0 });
  // The `Date` header has one second resolution and the clock centres it: observe 500 ms earlier.
  clock.observe(serverMs - 500);
  return clock;
}

function signerOf(
  stored: { sessionId: string } | undefined,
  key: typeof KEY | undefined,
  signed: { key: string; text: string }[] = [],
) {
  return createDeadlineUploadSigner({
    storage: {
      getSession: () =>
        Promise.resolve(stored as Awaited<ReturnType<SecureStoragePort['getSession']>>),
      getDeviceKey: () => Promise.resolve(key),
    },
    crypto: {
      generateKeyPair: () => KEY,
      sign: (privateKey, text) => {
        signed.push({ key: privateKey, text });
        return 'sig-b64';
      },
    },
    serverClock: serverClockAt('2026-11-02T13:31:05.000Z'),
  });
}

describe('createDeadlineUploadSigner', () => {
  it('signs the exact deadline-upload text with the device key and the server time', async () => {
    const signed: { key: string; text: string }[] = [];
    const sign = signerOf(SEALED, KEY, signed);

    const proof = await sign(SEALED);

    expect(proof).toEqual({
      sessionId: SEALED.sessionId,
      commitSha: SEALED.commitSha,
      signedAt: '2026-11-02T13:31:05.000Z',
      signature: 'sig-b64',
    });
    // The signed time comes from the SERVER clock, not from the computer 10 minutes behind.
    expect(signed).toEqual([
      {
        key: KEY.privateKey,
        text: deadlineUploadSigningText(
          SEALED.attemptId,
          SEALED.sessionId,
          SEALED.commitSha,
          '2026-11-02T13:31:05.000Z',
        ),
      },
    ]);
    expect(signed[0]?.text.split('\n')).toEqual([
      'tpi-assessment-deadline-upload',
      SEALED.attemptId,
      SEALED.sessionId,
      SEALED.commitSha,
      '2026-11-02T13:31:05.000Z',
    ]);
  });

  it('refuses to sign for a session a newer pairing replaced, and signs nothing', async () => {
    const signed: { key: string; text: string }[] = [];
    const sign = signerOf({ sessionId: 'session-old' }, KEY, signed);

    expect(await sign(SEALED)).toBeUndefined();
    expect(signed).toEqual([]);
  });

  it('refuses to sign once the device key is gone', async () => {
    const signed: { key: string; text: string }[] = [];
    const sign = signerOf(SEALED, undefined, signed);

    expect(await sign(SEALED)).toBeUndefined();
    expect(signed).toEqual([]);
  });
});
