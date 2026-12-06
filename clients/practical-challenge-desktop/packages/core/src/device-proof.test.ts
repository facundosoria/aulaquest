import { describe, expect, it, vi } from 'vitest';
import { createDeviceProofBridge } from './device-proof';
import { SessionEndedError } from './errors';
import type { DeviceProofCustody, DeviceProofFailure } from './ports/device-proof';
import type { SessionApiError, SessionApiResult } from './ports/session-api';
import type { GitChallenge } from '@tpi/contracts';

const NOW = Date.parse('2026-10-06T12:00:00Z');
const CHALLENGE: GitChallenge = {
  challengeId: 'challenge-1',
  challenge: 'tpi-device-proof\nsession-1\nnonce',
  expiresAt: '2026-10-06T12:01:00Z',
};

const signMock = () => vi.fn((challenge: string) => `sig:${challenge}`);

function custodyOf(over: Partial<DeviceProofCustody> = {}): DeviceProofCustody {
  return {
    keyId: 'a'.repeat(64),
    installId: '1e83e3ac-54d8-4511-9634-7434dbb958db',
    signChallenge: signMock(),
    ...over,
  };
}

function rig(
  over: {
    custody?: DeviceProofCustody | undefined;
    custodyThrows?: boolean;
    answer?: SessionApiResult<GitChallenge>;
    token?: () => Promise<string>;
  } = {},
) {
  const challenge = vi.fn((): Promise<SessionApiResult<GitChallenge>> =>
    Promise.resolve(over.answer ?? { ok: true, value: CHALLENGE }),
  );
  const forSession = vi.fn(() => {
    if (over.custodyThrows === true) return Promise.reject(new Error('agent down'));
    return Promise.resolve('custody' in over ? over.custody : custodyOf());
  });
  const token = over.token ?? (() => Promise.resolve('session-token'));
  const bridge = createDeviceProofBridge({
    challenges: { challenge },
    credentials: { token },
    custody: { forSession },
    now: () => NOW,
  });
  return { bridge, challenge, forSession, token };
}

describe('createDeviceProofBridge (Corte D1)', () => {
  it('signs exactly the backend challenge and returns the three proof headers', async () => {
    const sign = signMock();
    const c = custodyOf({ signChallenge: sign });
    const { bridge, challenge } = rig({ custody: c });
    const result = await bridge.proofHeaders('session-1');
    expect(result).toEqual({
      ok: true,
      headers: {
        'X-Assessment-Challenge-Id': 'challenge-1',
        'X-Assessment-Install-Id': c.installId,
        'X-Assessment-Device-Proof': `sig:${CHALLENGE.challenge}`,
      },
    });
    // The only message handed to the signer is the challenge the backend issued.
    expect(sign).toHaveBeenCalledTimes(1);
    expect(sign).toHaveBeenCalledWith(CHALLENGE.challenge);
    expect(challenge).toHaveBeenCalledWith({ sessionId: 'session-1', token: 'session-token' });
  });

  it('checks signer readiness without requesting a challenge or signing', async () => {
    const sign = signMock();
    const { bridge, challenge, forSession } = rig({ custody: custodyOf({ signChallenge: sign }) });
    expect(await bridge.signerReady('session-1')).toBe(true);
    expect(forSession).toHaveBeenCalledWith('session-1');
    expect(challenge).not.toHaveBeenCalled();
    expect(sign).not.toHaveBeenCalled();
  });

  it('never reuses a challenge id (single use)', async () => {
    const sign = signMock();
    const { bridge } = rig({ custody: custodyOf({ signChallenge: sign }) });
    expect((await bridge.proofHeaders('session-1')).ok).toBe(true);
    const replay = await bridge.proofHeaders('session-1');
    expect(replay).toEqual({ ok: false, failure: { kind: 'challenge-invalid' } });
    expect(sign).toHaveBeenCalledTimes(1);
  });

  it.each([
    ['already expired', '2026-10-06T11:59:00Z'],
    ['expiring within the margin', '2026-10-06T12:00:02Z'],
    ['not an instant', 'tomorrow'],
  ])('refuses a challenge that is %s without signing', async (_name, expiresAt) => {
    const sign = signMock();
    const { bridge } = rig({
      custody: custodyOf({ signChallenge: sign }),
      answer: { ok: true, value: { ...CHALLENGE, expiresAt } },
    });
    expect(await bridge.proofHeaders('session-1')).toEqual({
      ok: false,
      failure: { kind: 'challenge-invalid' },
    });
    expect(sign).not.toHaveBeenCalled();
  });

  it('fails closed, without calling the backend, when the custody is absent', async () => {
    const { bridge, challenge } = rig({ custody: undefined });
    expect(await bridge.proofHeaders('session-1')).toEqual({
      ok: false,
      failure: { kind: 'signer-absent' },
    });
    expect(challenge).not.toHaveBeenCalled();
  });

  it('fails closed when the signing agent throws', async () => {
    const sign = vi.fn(() => {
      throw new Error('no key');
    });
    const { bridge } = rig({ custody: custodyOf({ signChallenge: sign }) });
    expect(await bridge.proofHeaders('session-1')).toEqual({
      ok: false,
      failure: { kind: 'signer-absent' },
    });
  });

  it('fails closed when the agent is down (custody lookup throws)', async () => {
    const { bridge, challenge } = rig({ custodyThrows: true });
    expect(await bridge.proofHeaders('session-1')).toEqual({
      ok: false,
      failure: { kind: 'signer-absent' },
    });
    expect(challenge).not.toHaveBeenCalled();
  });

  it('maps an ended session to session-ended without requesting a challenge', async () => {
    const { bridge, challenge } = rig({
      token: () => Promise.reject(new SessionEndedError()),
    });
    expect(await bridge.proofHeaders('session-1')).toEqual({
      ok: false,
      failure: { kind: 'session-ended' },
    });
    expect(challenge).not.toHaveBeenCalled();
  });

  it('maps a token that is not ready to unavailable', async () => {
    const { bridge, challenge } = rig({ token: () => Promise.reject(new Error('later')) });
    expect(await bridge.proofHeaders('session-1')).toEqual({
      ok: false,
      failure: { kind: 'unavailable' },
    });
    expect(challenge).not.toHaveBeenCalled();
  });

  const apiErrors: ReadonlyArray<[string, SessionApiError, DeviceProofFailure]> = [
    ['a rejected token', { kind: 'problem', status: 401 }, { kind: 'session-ended' }],
    ['a forbidden session', { kind: 'problem', status: 403 }, { kind: 'session-ended' }],
    [
      'a throttled backend',
      { kind: 'problem', status: 503, retryAfterSec: 30 },
      { kind: 'unavailable', retryAfterSec: 30 },
    ],
    ['a network failure', { kind: 'network', timedOut: false }, { kind: 'unavailable' }],
    ['an unparseable answer', { kind: 'invalid-response' }, { kind: 'challenge-invalid' }],
  ];

  it.each(apiErrors)('maps %s', async (_name, error, failure) => {
    const { bridge } = rig({ answer: { ok: false, error } });
    expect(await bridge.proofHeaders('session-1')).toEqual({ ok: false, failure });
  });

  it('does not mark a challenge used when signing fails, so a retry can still use it', async () => {
    let attempt = 0;
    const sign = vi.fn((challenge: string) => {
      attempt += 1;
      if (attempt === 1) throw new Error('transient');
      return `sig:${challenge}`;
    });
    const { bridge } = rig({ custody: custodyOf({ signChallenge: sign }) });
    expect((await bridge.proofHeaders('session-1')).ok).toBe(false);
    expect((await bridge.proofHeaders('session-1')).ok).toBe(true);
    expect(sign).toHaveBeenCalledTimes(2);
  });

  it('fails closed when the signer returns an empty proof', async () => {
    const sign = vi.fn(() => '   ');
    const { bridge, challenge } = rig({ custody: custodyOf({ signChallenge: sign }) });

    expect(await bridge.proofHeaders('session-1')).toEqual({
      ok: false,
      failure: { kind: 'signer-absent' },
    });
    expect(challenge).toHaveBeenCalledTimes(1);
  });

  it('forgets the oldest challenge id once the replay window is full', async () => {
    const ids = ['challenge-1', 'challenge-2', 'challenge-3', 'challenge-1'];
    let index = 0;
    const challenge = vi.fn((): Promise<SessionApiResult<GitChallenge>> =>
      Promise.resolve({
        ok: true,
        value: { ...CHALLENGE, challengeId: ids[index++] ?? 'challenge-last' },
      }),
    );
    const bridge = createDeviceProofBridge({
      challenges: { challenge },
      credentials: { token: () => Promise.resolve('session-token') },
      custody: { forSession: () => Promise.resolve(custodyOf()) },
      now: () => NOW,
      replayWindow: 2,
    });

    expect((await bridge.proofHeaders('session-1')).ok).toBe(true);
    expect((await bridge.proofHeaders('session-1')).ok).toBe(true);
    expect((await bridge.proofHeaders('session-1')).ok).toBe(true);
    // The window is full: the oldest id was forgotten, so the backend may hand it out again.
    expect((await bridge.proofHeaders('session-1')).ok).toBe(true);
  });

  it('reports the signer as not ready when the custody lookup throws', async () => {
    const { bridge } = rig({ custodyThrows: true });

    await expect(bridge.signerReady('session-1')).resolves.toBe(false);
  });

  it('maps a refusal without Retry-After to unavailable, without a retry hint', async () => {
    const { bridge } = rig({ answer: { ok: false, error: { kind: 'problem', status: 500 } } });

    expect(await bridge.proofHeaders('session-1')).toEqual({
      ok: false,
      failure: { kind: 'unavailable' },
    });
  });
});
