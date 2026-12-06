/* eslint-disable @typescript-eslint/require-await -- Async test doubles preserve the coordinator port. */
import { describe, expect, it, vi } from 'vitest';
import { createPeriodicPush, type PeriodicPushResult } from './periodic-push';

const INTERVAL = 45_000;

function fixture(
  push: () => Promise<PeriodicPushResult>,
  context: () =>
    { sessionId: string; attemptId: string; branch: string; active: boolean } | undefined = () => ({
    sessionId: 'session-1',
    attemptId: 'attempt-1',
    branch: 'main',
    active: true,
  }),
) {
  const timers: { callback: () => void; delayMs: number; cancelled: boolean }[] = [];
  const outcomes: string[] = [];
  const ended: string[] = [];
  const coordinator = createPeriodicPush({
    intervalMs: INTERVAL,
    schedule: (callback, delayMs) => {
      const timer = { callback, delayMs, cancelled: false };
      timers.push(timer);
      return () => {
        timer.cancelled = true;
      };
    },
    context,
    push,
    onOutcome: (outcome) => outcomes.push(outcome),
    onSessionEnded: (context) => ended.push(context.sessionId),
  });
  return { coordinator, timers, outcomes, ended };
}

describe('createPeriodicPush', () => {
  it('schedules one delayed first tick and deduplicates repeated active refreshes', () => {
    const t = fixture(async () => 'pushed');
    t.coordinator.refresh();
    t.coordinator.refresh();
    expect(t.timers).toHaveLength(1);
    expect(t.timers[0]?.delayMs).toBe(INTERVAL);
    expect(t.outcomes).toEqual([]);
  });

  it('pushes on the tick and schedules one successor after completion', async () => {
    let pushes = 0;
    const t = fixture(async () => (pushes++, 'pushed'));
    t.coordinator.refresh();
    t.timers[0]?.callback();
    await Promise.resolve();
    await Promise.resolve();
    expect(pushes).toBe(1);
    expect(t.outcomes).toEqual(['pushed']);
    expect(t.timers).toHaveLength(2);
  });

  it('does not claim receipt for up-to-date or unconfirmed pushes', async () => {
    const t = fixture(async () => 'up-to-date');
    t.coordinator.refresh();
    t.timers[0]?.callback();
    await Promise.resolve();
    await Promise.resolve();
    expect(t.outcomes).toEqual(['up-to-date']);
  });

  it('reports an unconfirmed failed tick and continues on the fixed interval while active', async () => {
    const t = fixture(async () => 'unconfirmed');
    t.coordinator.refresh();
    t.timers[0]?.callback();
    await Promise.resolve();
    await Promise.resolve();
    expect(t.outcomes).toEqual(['unconfirmed']);
    expect(t.timers).toHaveLength(2);
    expect(t.timers[1]?.delayMs).toBe(INTERVAL);
  });

  it('turns a thrown push into unconfirmed without leaking a rejection and continues while active', async () => {
    const t = fixture(async () => Promise.reject(new Error('offline')));
    const unhandledRejection = vi.fn();
    process.on('unhandledRejection', unhandledRejection);
    try {
      t.coordinator.refresh();
      t.timers[0]?.callback();
      await new Promise<void>((resolve) => setImmediate(resolve));

      expect(unhandledRejection).not.toHaveBeenCalled();
      expect(t.outcomes).toEqual(['unconfirmed']);
      expect(t.timers).toHaveLength(2);
      expect(t.timers[1]?.delayMs).toBe(INTERVAL);
    } finally {
      process.off('unhandledRejection', unhandledRejection);
    }
  });

  it('cancels on inactive state and revalidates queued ticks before pushing', async () => {
    let pushes = 0;
    let active = true;
    const t = fixture(
      async () => (pushes++, 'pushed'),
      () =>
        active
          ? { sessionId: 'session-1', attemptId: 'attempt-1', branch: 'main', active }
          : undefined,
    );
    t.coordinator.refresh();
    active = false;
    t.coordinator.refresh();
    t.timers[0]?.callback();
    await Promise.resolve();
    expect(pushes).toBe(0);
    expect(t.timers[0]?.cancelled).toBe(true);
  });

  it('does not overlap pushes and cancels a changed identity', async () => {
    let resolvePush: ((value: 'pushed') => void) | undefined;
    let calls = 0;
    const t = fixture(() => (calls++, new Promise<'pushed'>((resolve) => (resolvePush = resolve))));
    t.coordinator.refresh();
    t.timers[0]?.callback();
    t.timers[0]?.callback();
    expect(calls).toBe(1);
    resolvePush?.('pushed');
    await Promise.resolve();
    await Promise.resolve();
    expect(calls).toBe(1);
  });

  it('does not push from a queued tick after the attempt or branch changes', async () => {
    let context = { sessionId: 'session-1', attemptId: 'attempt-1', branch: 'main', active: true };
    let calls = 0;
    const t = fixture(
      async () => (calls++, 'pushed'),
      () => context,
    );
    t.coordinator.refresh();
    const queued = t.timers[0];
    context = { ...context, attemptId: 'attempt-2' };
    t.coordinator.refresh();
    queued?.callback();
    await Promise.resolve();
    expect(calls).toBe(0);
    expect(queued?.cancelled).toBe(true);
    expect(t.timers).toHaveLength(2);
  });

  it('stops for good when a push reports the session ended: no successor, one notification', async () => {
    let pushes = 0;
    const t = fixture(async () => (pushes++, 'session-ended'));
    t.coordinator.refresh();
    t.timers[0]?.callback();
    await Promise.resolve();
    await Promise.resolve();
    expect(pushes).toBe(1);
    expect(t.ended).toEqual(['session-1']);
    // Not an ordinary outcome: nothing is logged as a failed push, and nothing is scheduled again.
    expect(t.outcomes).toEqual([]);
    expect(t.timers).toHaveLength(1);
  });

  it.each([
    [
      'session',
      (context: { sessionId: string; attemptId: string; branch: string; active: boolean }) => ({
        ...context,
        sessionId: 'session-2',
      }),
    ],
    [
      'attempt',
      (context: { sessionId: string; attemptId: string; branch: string; active: boolean }) => ({
        ...context,
        attemptId: 'attempt-2',
      }),
    ],
    [
      'branch',
      (context: { sessionId: string; attemptId: string; branch: string; active: boolean }) => ({
        ...context,
        branch: 'delivery',
      }),
    ],
  ])(
    'does not publish or reschedule a result from an obsolete in-flight %s',
    async (_, changeContext) => {
      let context = {
        sessionId: 'session-1',
        attemptId: 'attempt-1',
        branch: 'main',
        active: true,
      };
      let resolvePush!: (value: 'pushed') => void;
      const t = fixture(
        () => new Promise<'pushed'>((resolve) => (resolvePush = resolve)),
        () => context,
      );

      t.coordinator.refresh();
      t.timers[0]?.callback();
      context = changeContext(context);
      t.coordinator.refresh();
      resolvePush('pushed');
      await Promise.resolve();
      await Promise.resolve();

      expect(t.outcomes).toEqual([]);
      expect(t.timers).toHaveLength(2);
      expect(t.timers[1]?.cancelled).toBe(false);
    },
  );

  it('does not publish or reschedule an in-flight result after its context becomes inactive', async () => {
    let context = { sessionId: 'session-1', attemptId: 'attempt-1', branch: 'main', active: true };
    let resolvePush!: (value: 'pushed') => void;
    const t = fixture(
      () => new Promise<'pushed'>((resolve) => (resolvePush = resolve)),
      () => context,
    );

    t.coordinator.refresh();
    t.timers[0]?.callback();
    context = { ...context, active: false };
    t.coordinator.refresh();
    resolvePush('pushed');
    await Promise.resolve();
    await Promise.resolve();

    expect(t.outcomes).toEqual([]);
    expect(t.timers).toHaveLength(1);
  });

  it('keeps retrying on the interval after a transient unconfirmed push (proof unavailable)', async () => {
    let pushes = 0;
    const t = fixture(async () => (pushes++, 'unconfirmed'));
    t.coordinator.refresh();
    for (let i = 0; i < 3; i++) {
      t.timers[i]?.callback();
      await Promise.resolve();
      await Promise.resolve();
    }
    expect(pushes).toBe(3);
    expect(t.ended).toEqual([]);
    expect(t.outcomes).toEqual(['unconfirmed', 'unconfirmed', 'unconfirmed']);
    expect(t.timers).toHaveLength(4);
  });

  it('can be re-armed by the owner when the session end was not confirmed', async () => {
    const answers: PeriodicPushResult[] = ['session-ended', 'pushed'];
    const t = fixture(async () => answers.shift() ?? 'pushed');
    t.coordinator.refresh();
    t.timers[0]?.callback();
    await Promise.resolve();
    await Promise.resolve();
    expect(t.ended).toHaveLength(1);
    t.coordinator.refresh();
    expect(t.timers).toHaveLength(2);
    t.timers[1]?.callback();
    await Promise.resolve();
    await Promise.resolve();
    expect(t.outcomes).toEqual(['pushed']);
  });

  it('does not publish or reschedule an in-flight result after stop', async () => {
    let resolvePush!: (value: 'pushed') => void;
    const t = fixture(() => new Promise<'pushed'>((resolve) => (resolvePush = resolve)));

    t.coordinator.refresh();
    t.timers[0]?.callback();
    t.coordinator.stop();
    resolvePush('pushed');
    await Promise.resolve();
    await Promise.resolve();

    expect(t.outcomes).toEqual([]);
    expect(t.timers).toHaveLength(1);
  });
});
