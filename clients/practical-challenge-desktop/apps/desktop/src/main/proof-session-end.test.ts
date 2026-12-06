import type { DeviceProofBridge, DeviceProofResult } from '@tpi/core';
import { describe, expect, it } from 'vitest';
import {
  createProofSessionEndObserver,
  createSessionEndConfirmer,
  SESSION_END_CONFIRM_MIN_INTERVAL_MS,
} from './proof-session-end';

const HEADERS = {
  'X-Assessment-Challenge-Id': 'c',
  'X-Assessment-Install-Id': 'i',
  'X-Assessment-Device-Proof': 'p',
} as const;

const ENDED: DeviceProofResult = { ok: false, failure: { kind: 'session-ended' } };

function bridgeAnswering(result: DeviceProofResult): DeviceProofBridge {
  return {
    proofHeaders: () => Promise.resolve(result),
    signerReady: () => Promise.resolve(true),
  };
}

describe('createProofSessionEndObserver', () => {
  it('reports a session-ended proof to the attempt that was running and passes the answer through', async () => {
    const observer = createProofSessionEndObserver();
    const bridge = observer.observe(bridgeAnswering(ENDED));
    const finish = observer.beginAttempt('s1');

    await expect(bridge.proofHeaders('s1')).resolves.toBe(ENDED);

    expect(finish()).toBe(true);
    expect(observer.beginAttempt('s2')()).toBe(false);
  });

  it('does not let a report from before an attempt explain that attempt failing later (a stale flag)', async () => {
    const observer = createProofSessionEndObserver();
    const bridge = observer.observe(bridgeAnswering(ENDED));
    // A SUBMIT push (or a clone) hits the ended session...
    await bridge.proofHeaders('s1');
    // ...and a later periodic attempt only has a network blip.
    const finish = observer.beginAttempt('s1');
    expect(finish()).toBe(false);
  });

  it('shows one report to every attempt that was running, and leaves nothing for the next one', async () => {
    const observer = createProofSessionEndObserver();
    const bridge = observer.observe(bridgeAnswering(ENDED));
    const periodic = observer.beginAttempt('s1');
    const submit = observer.beginAttempt('s1');
    await bridge.proofHeaders('s1');

    // The end is a shared fact of the session: a concurrent SUBMIT cannot steal it from the loop.
    expect(periodic()).toBe(true);
    expect(submit()).toBe(true);
    expect(observer.beginAttempt('s1')()).toBe(false);
  });

  it.each<[string, DeviceProofResult]>([
    ['unavailable (a transient 503)', { ok: false, failure: { kind: 'unavailable' } }],
    ['challenge-invalid', { ok: false, failure: { kind: 'challenge-invalid' } }],
    ['signer-absent', { ok: false, failure: { kind: 'signer-absent' } }],
    ['a successful proof', { ok: true, headers: HEADERS }],
  ])('does not note %s', async (_name, answer) => {
    const observer = createProofSessionEndObserver();
    const finish = observer.beginAttempt('s1');
    await observer.observe(bridgeAnswering(answer)).proofHeaders('s1');
    expect(finish()).toBe(false);
  });

  it('keeps the custody check as it was', async () => {
    const observer = createProofSessionEndObserver();
    const bridge = observer.observe(bridgeAnswering({ ok: true, headers: HEADERS }));
    await expect(bridge.signerReady('s1')).resolves.toBe(true);
  });
});

describe('createSessionEndConfirmer', () => {
  function setupConfirmer(verify: () => Promise<'active' | 'ended'>) {
    const lines: string[] = [];
    let resumed = 0;
    let verified = 0;
    let clock = 1_000_000;
    const confirm = createSessionEndConfirmer({
      verifySession: () => {
        verified += 1;
        return verify();
      },
      resume: () => {
        resumed += 1;
      },
      log: { warn: (line: string) => lines.push(line) },
      now: () => clock,
    });
    return {
      confirm,
      lines,
      resumed: () => resumed,
      verified: () => verified,
      advance: (ms: number) => {
        clock += ms;
      },
    };
  }

  it('logs one clear line and leaves the loop stopped when the renewal confirms the end', async () => {
    const t = setupConfirmer(() => Promise.resolve('ended'));
    await t.confirm();
    expect(t.lines).toEqual(['session ended: stopping periodic push']);
    expect(t.resumed()).toBe(0);
  });

  it.each<[string, () => Promise<'active' | 'ended'>]>([
    ['still stands', () => Promise.resolve('active')],
    ['cannot be checked', () => Promise.reject(new Error('offline'))],
  ])('resumes the loop when the session %s', async (_name, verify) => {
    const t = setupConfirmer(verify);
    await t.confirm();
    expect(t.resumed()).toBe(1);
    expect(t.lines).toEqual([
      'session ended: stopping periodic push',
      'session end was not confirmed; resuming periodic push',
    ]);
  });

  it('forces a renewal at most once per interval, however often the periodic push reports an end', async () => {
    const t = setupConfirmer(() => Promise.resolve('active'));

    await t.confirm();
    t.advance(60_000);
    await t.confirm();
    t.advance(60_000);
    await t.confirm();

    expect(t.verified()).toBe(1);
    expect(t.resumed()).toBe(3);

    t.advance(SESSION_END_CONFIRM_MIN_INTERVAL_MS);
    await t.confirm();
    expect(t.verified()).toBe(2);
  });
});
