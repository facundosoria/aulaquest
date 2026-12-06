/**
 * The Git proxy of the mock while the attempt repository is being created (CONTRACT C3): 503
 * `workspace-provisioning` + Retry-After N times and then success, and 409 `workspace-failed`. The
 * desktop's own host relay (the real one) sits between the caller and the mock in the last test.
 */
import { afterEach, describe, expect, it } from 'vitest';
import { createCancellationToken, type DeviceProofBridge } from '@tpi/core';
import {
  startGitProofHttpProxy,
  type GitBackendResponse,
} from '../../apps/desktop/src/main/adapters/git-proof-http-proxy';
import {
  BASE,
  http,
  mockState,
  pairRaw,
  slugOf,
  startMock,
  stopAllMocks,
  type RawSession,
} from './support';
import type { MockServer } from '../src/server';

afterEach(stopAllMocks);

const TYPE_PREFIX = 'https://tpi.utn.frc/errors/';

const gitPath = (sessionId: string, operation = 'info/refs?service=git-upload-pack'): string =>
  `${BASE}/assessment/git/${sessionId}/repo.git/${operation}`;

const setMode = (mock: MockServer, body: Record<string, unknown>) =>
  http(mock, 'POST', '/__mock/mode', { body });

const infoRefs = (mock: MockServer, session: RawSession) =>
  http(mock, 'GET', gitPath(session.sessionId), {
    headers: { Authorization: `Bearer ${session.token}` },
  });

describe('git proxy fixture: workspace provisioning', () => {
  it('answers 503 workspace-provisioning with Retry-After the configured number of times, then succeeds', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    expect(
      (await setMode(mock, { mode: 'workspace-provisioning', retryAfterSec: 4, times: 3 })).json,
    ).toEqual({ mode: 'workspace-provisioning' });

    for (let i = 0; i < 3; i += 1) {
      const refused = await infoRefs(mock, session);
      expect(refused.status).toBe(503);
      expect(refused.headers.get('retry-after')).toBe('4');
      expect(refused.headers.get('content-type')).toBe('application/problem+json');
      expect(refused.json).toMatchObject({
        status: 503,
        type: `${TYPE_PREFIX}workspace-provisioning`,
      });
    }

    const ready = await infoRefs(mock, session);
    expect(ready.status).toBe(200);
    expect(ready.headers.get('content-type')).toBe('application/x-git-upload-pack-advertisement');
    expect(ready.text.startsWith('001e# service=git-upload-pack\n0000')).toBe(true);
    expect((await mockState(mock)).mode).toBe('workspace-ready');
  });

  it('asks for 3 seconds by default, as the contract says', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await setMode(mock, { mode: 'workspace-provisioning', times: 1 });

    expect((await infoRefs(mock, session)).headers.get('retry-after')).toBe('3');
  });

  it('keeps answering 503 without a count, until the mode is reset', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await setMode(mock, { mode: 'workspace-provisioning' });

    for (let i = 0; i < 5; i += 1) expect((await infoRefs(mock, session)).status).toBe(503);
    await setMode(mock, { mode: 'normal' });
    expect(slugOf(await infoRefs(mock, session))).toBe('not-implemented');
  });

  it('answers 409 workspace-failed, which does not heal by itself', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await setMode(mock, { mode: 'workspace-failed' });

    for (let i = 0; i < 2; i += 1) {
      const refused = await infoRefs(mock, session);
      expect(refused.status).toBe(409);
      expect(refused.headers.get('retry-after')).toBeNull();
      expect(slugOf(refused)).toBe('workspace-failed');
    }
  });

  it('checks the Bearer first: no token is 401 whatever the repository state', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await setMode(mock, { mode: 'workspace-provisioning', times: 1 });

    const anonymous = await http(mock, 'GET', gitPath(session.sessionId));
    expect(anonymous.status).toBe(401);
    expect(slugOf(anonymous)).toBe('session-token-invalid');
    // The refused call did not spend the count.
    expect((await infoRefs(mock, session)).status).toBe(503);
  });

  it('is not implemented without one of the workspace modes, as before', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);

    expect((await infoRefs(mock, session)).status).toBe(501);
  });

  it('is seen by the desktop relay as the classifier needs it, then succeeds', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await setMode(mock, { mode: 'workspace-provisioning', retryAfterSec: 2, times: 2 });
    const proof: DeviceProofBridge = {
      signerReady: () => Promise.resolve(true),
      proofHeaders: () =>
        Promise.resolve({
          ok: true,
          headers: {
            'X-Assessment-Challenge-Id': 'challenge-1',
            'X-Assessment-Install-Id': 'install-1',
            'X-Assessment-Device-Proof': 'signature-1',
          },
        }),
    };
    const secret = 'b'.repeat(43);
    const seen: GitBackendResponse[] = [];
    const relay = await startGitProofHttpProxy({
      origin: mock.baseUrl(),
      sessionId: session.sessionId,
      bridgeSecret: secret,
      credentials: { token: () => Promise.resolve(session.token) },
      listenPort: 0,
      proof,
      signal: createCancellationToken(),
      onBackendResponse: (response) => seen.push(response),
    });
    try {
      for (let i = 0; i < 3; i += 1) {
        await fetch(`http://127.0.0.1:${String(relay.port)}${gitPath(session.sessionId)}`, {
          headers: { 'X-TPI-Git-Relay': secret },
        });
      }
    } finally {
      await relay.close();
    }

    expect(seen).toEqual([
      { status: 503, retryAfterSec: 2, problemType: `${TYPE_PREFIX}workspace-provisioning` },
      { status: 503, retryAfterSec: 2, problemType: `${TYPE_PREFIX}workspace-provisioning` },
      { status: 200 },
    ]);
  });
});
