import type { DeviceProofBridge, DeviceProofResult } from '@tpi/core';
import { describe, expect, it } from 'vitest';
import { createPeriodicPushWiring } from './periodic-push-wiring';
import { createProofSessionEndObserver } from './proof-session-end';

const ENDED: DeviceProofResult = { ok: false, failure: { kind: 'session-ended' } };
const CONTEXT = { sessionId: 's1', branch: 'attempt/1' } as const;

type PushOutcome = 'pushed' | 'up-to-date' | 'unconfirmed';

function setup(options: { verdict?: 'active' | 'ended'; push?: () => Promise<PushOutcome> } = {}) {
  const observer = createProofSessionEndObserver();
  const bridge: DeviceProofBridge = observer.observe({
    proofHeaders: () => Promise.resolve(ENDED),
    signerReady: () => Promise.resolve(true),
  });
  const calls = { verify: 0, resume: 0, stop: 0 };
  let clock = 1_000_000;
  // Plays the relay: a push whose proof was refused as session-ended fails as `unconfirmed`.
  const refusedByProof = async (): Promise<PushOutcome> => {
    await bridge.proofHeaders('s1');
    return 'unconfirmed';
  };
  const wiring = createPeriodicPushWiring({
    pushAttempt: options.push ?? refusedByProof,
    proofSessionEnd: observer,
    verifySession: () => {
      calls.verify += 1;
      return Promise.resolve(options.verdict ?? 'active');
    },
    resume: () => {
      calls.resume += 1;
    },
    stop: () => {
      calls.stop += 1;
    },
    log: { warn: () => undefined },
    now: () => clock,
  });
  return {
    wiring,
    bridge,
    calls,
    advance: (ms: number) => {
      clock += ms;
    },
  };
}

const flush = () => new Promise<void>((resolve) => setImmediate(resolve));

describe('periodic push wiring: session-ended -> confirm -> resume or lost', () => {
  it('reports session-ended when the proof of this very attempt was refused as ended', async () => {
    const t = setup();
    await expect(t.wiring.push(CONTEXT)).resolves.toBe('session-ended');
  });

  it('keeps an unrelated failure unconfirmed (a network blip with no proof report)', async () => {
    const t = setup({ push: () => Promise.resolve('unconfirmed') });
    await expect(t.wiring.push(CONTEXT)).resolves.toBe('unconfirmed');
  });

  it('does not blame a later network blip on a report left by an earlier SUBMIT push', async () => {
    const t = setup({ push: () => Promise.resolve('unconfirmed') });
    await t.bridge.proofHeaders('s1');
    await expect(t.wiring.push(CONTEXT)).resolves.toBe('unconfirmed');
  });

  it('leaves the loop stopped and does not resume when the renewal confirms the end', async () => {
    const t = setup({ verdict: 'ended' });
    t.wiring.onSessionEnded(CONTEXT);
    await flush();
    expect(t.calls).toEqual({ verify: 1, resume: 0, stop: 0 });
  });

  it('resumes the loop when the end is not confirmed', async () => {
    const t = setup({ verdict: 'active' });
    t.wiring.onSessionEnded(CONTEXT);
    await flush();
    expect(t.calls).toEqual({ verify: 1, resume: 1, stop: 0 });
  });

  it('does not force a token rotation every minute while the proof keeps reporting an end', async () => {
    const t = setup({ verdict: 'active' });
    for (let i = 0; i < 5; i += 1) {
      t.wiring.onSessionEnded(CONTEXT);
      await flush();
      t.advance(60_000);
    }
    expect(t.calls.verify).toBe(1);
    expect(t.calls.resume).toBe(5);
  });
});

describe('periodic push wiring: a SUBMIT makes the end of the session expected', () => {
  it('stops the loop when a submit starts and ignores a late session-ended meanwhile', async () => {
    const t = setup({ verdict: 'ended' });
    t.wiring.submitStarted('s1');
    t.wiring.onSessionEnded(CONTEXT);
    await flush();

    expect(t.calls).toEqual({ verify: 0, resume: 0, stop: 1 });
  });

  it('ignores a late session-ended after the submit succeeded, and never resumes the loop', async () => {
    const t = setup({ verdict: 'ended' });
    t.wiring.submitStarted('s1');
    t.wiring.submitFinished('s1', true);
    t.wiring.onSessionEnded(CONTEXT);
    await flush();

    expect(t.calls).toEqual({ verify: 0, resume: 0, stop: 1 });
  });

  it('re-arms the loop when the submit did not go through, and checks the end normally again', async () => {
    const t = setup({ verdict: 'ended' });
    t.wiring.submitStarted('s1');
    t.wiring.submitFinished('s1', false);
    expect(t.calls.resume).toBe(1);

    t.wiring.onSessionEnded(CONTEXT);
    await flush();
    expect(t.calls.verify).toBe(1);
  });

  it('only silences the session that submitted', async () => {
    const t = setup({ verdict: 'ended' });
    t.wiring.submitStarted('s0');
    t.wiring.submitFinished('s0', true);
    t.wiring.onSessionEnded(CONTEXT);
    await flush();
    expect(t.calls.verify).toBe(1);
  });

  it('runs the submit even when looking up the session fails', async () => {
    const { wiring, calls } = setup();
    const outcome = await wiring.runSubmit(
      () => Promise.reject(new Error('storage unavailable')),
      () => Promise.resolve('done'),
      () => true,
    );
    expect(outcome).toBe('done');
    expect(calls.stop).toBe(0);
    expect(calls.resume).toBe(0);
  });

  it('brackets the submit with the stop and the re-arm, and propagates its failure', async () => {
    const { wiring, calls } = setup();
    await expect(
      wiring.runSubmit(
        () => Promise.resolve('s1'),
        () => Promise.reject(new Error('submit failed')),
        () => true,
      ),
    ).rejects.toThrow('submit failed');
    expect(calls.stop).toBe(1);
    expect(calls.resume).toBe(1);
  });

  it('keeps the loop stopped after a submit that went through', async () => {
    const { wiring, calls } = setup();
    await wiring.runSubmit(
      () => Promise.resolve('s1'),
      () => Promise.resolve({ kind: 'submitted' }),
      (o) => o.kind === 'submitted',
    );
    expect(calls.stop).toBe(1);
    expect(calls.resume).toBe(0);
  });
});
