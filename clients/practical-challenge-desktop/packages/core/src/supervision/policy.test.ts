import { describe, expect, it } from 'vitest';
import { createSupervisionPolicy, DEFAULT_SUPERVISION, type SupervisionPolicy } from './policy';

const SECOND = 1000;
const MINUTE = 60 * SECOND;

function harness(random = 0.5) {
  const clock = { now: 1_000_000 };
  const state = { random };
  const policy: SupervisionPolicy = createSupervisionPolicy({
    now: () => clock.now,
    random: () => state.random,
  });
  return {
    policy,
    clock,
    state,
    advance: (ms: number): void => {
      clock.now += ms;
    },
  };
}

describe('supervision policy: once per outage (DSK-015)', () => {
  it('emits a single ENV_DEGRADED for a five minute Docker outage probed every 10 seconds', () => {
    const h = harness();
    expect(h.policy.report('engine', true).action).toBe('none');
    let degraded = 0;
    for (let elapsed = 0; elapsed < 5 * MINUTE; elapsed += 10 * SECOND) {
      const decision = h.policy.report('engine', false);
      if (decision.emitDegraded) degraded += 1;
      // The engine is waited for, never restarted by the app.
      expect(decision.action).toBe('none');
      h.advance(10 * SECOND);
    }
    expect(degraded).toBe(1);
    const back = h.policy.report('engine', true);
    expect(back.recovered).toMatchObject({ component: 'engine', degradedEmitted: true });
    expect(h.policy.phase('engine')).toBe('healthy');
  });

  it('needs two failed pings before it calls the engine lost', () => {
    const h = harness();
    const first = h.policy.report('engine', false);
    expect(first).toMatchObject({ emitDegraded: false, phase: 'healthy' });
    const second = h.policy.report('engine', false);
    expect(second).toMatchObject({ emitDegraded: true, phase: 'degraded' });
  });

  it('forgets a single failed ping once the next one answers', () => {
    const h = harness();
    h.policy.report('engine', false);
    expect(h.policy.report('engine', true).recovered).toBeUndefined();
    expect(h.policy.report('engine', false).emitDegraded).toBe(false);
  });

  it('emits again for a second, separate outage', () => {
    const h = harness();
    expect(h.policy.report('ide', false).emitDegraded).toBe(true);
    h.policy.report('ide', true);
    h.advance(MINUTE);
    expect(h.policy.report('ide', false).emitDegraded).toBe(true);
  });

  it('keeps the outages of different components apart', () => {
    const h = harness();
    expect(h.policy.report('ide', false).emitDegraded).toBe(true);
    expect(h.policy.report('toolchain-proxy', false).emitDegraded).toBe(true);
    expect(h.policy.report('ide', false).emitDegraded).toBe(false);
  });
});

describe('supervision policy: restarts, backoff and the storm cap (DSK-024)', () => {
  it('restarts a dead IDE at once and then waits a bounded, jittered time', () => {
    const h = harness(0.5);
    const first = h.policy.report('ide', false);
    expect(first).toMatchObject({ action: 'restart', attempt: 1, phase: 'recovering' });
    // Dies again right away: still inside the backoff of the first attempt (random 0.5 of 2 s).
    h.advance(100);
    const early = h.policy.report('ide', false);
    expect(early.action).toBe('none');
    expect(early.emitDegraded).toBe(false);
    expect(early.retryInMs).toBeGreaterThan(0);
    h.advance(2 * SECOND);
    expect(h.policy.report('ide', false)).toMatchObject({ action: 'restart', attempt: 2 });
  });

  it('keeps every backoff between zero and the doubling cap, never above the maximum', () => {
    for (const random of [0, 0.25, 0.999]) {
      const h = harness(random);
      let previousCap = 0;
      for (let attempt = 1; attempt <= 6; attempt += 1) {
        // A budget big enough to look at many attempts.
        const policy = createSupervisionPolicy({
          now: () => h.clock.now,
          random: () => random,
          budgets: { ide: { maxRestarts: 50, windowMs: 10 * MINUTE } },
        });
        for (let i = 0; i < attempt; i += 1) {
          const decision = policy.report('ide', false);
          expect(decision.action).toBe('restart');
          const cap = Math.min(
            DEFAULT_SUPERVISION.backoffMaxMs,
            DEFAULT_SUPERVISION.backoffBaseMs * 2 ** (i + 1),
          );
          const wait = policy.report('ide', false).retryInMs ?? 0;
          expect(wait).toBeGreaterThanOrEqual(0);
          expect(wait).toBeLessThanOrEqual(cap);
          previousCap = cap;
          h.advance(cap + 1);
        }
      }
      expect(previousCap).toBeLessThanOrEqual(DEFAULT_SUPERVISION.backoffMaxMs);
    }
  });

  it('caps the delay at one minute however long the outage lasts', () => {
    const h = harness(0.999);
    const policy = createSupervisionPolicy({
      now: () => h.clock.now,
      random: () => 0.999,
      budgets: { ide: { maxRestarts: 100, windowMs: 60 * MINUTE } },
    });
    let longest = 0;
    for (let i = 0; i < 20; i += 1) {
      policy.report('ide', false);
      longest = Math.max(longest, policy.report('ide', false).retryInMs ?? 0);
      h.advance(2 * MINUTE);
    }
    expect(longest).toBeLessThanOrEqual(60 * SECOND);
    expect(longest).toBeGreaterThan(30 * SECOND);
  });

  it('stops restarting an IDE that keeps dying and asks for a manual restart', () => {
    const h = harness(0);
    const actions: string[] = [];
    let failedNow = 0;
    for (let i = 0; i < 6; i += 1) {
      const decision = h.policy.report('ide', false);
      actions.push(decision.action);
      if (decision.justFailed) failedNow += 1;
      h.advance(MINUTE);
    }
    // Three restarts in ten minutes are allowed, the fourth attempt is refused.
    expect(actions).toEqual(['restart', 'restart', 'restart', 'none', 'none', 'none']);
    expect(failedNow).toBe(1);
    expect(h.policy.phase('ide')).toBe('failed');
  });

  it('counts restarts across short recoveries: dying right after every restart is a storm', () => {
    const h = harness(0);
    const outcomes: string[] = [];
    for (let i = 0; i < 5; i += 1) {
      outcomes.push(h.policy.report('ide', false).action);
      h.advance(SECOND);
      // It answered once between two deaths (not after the last one).
      if (i < 4) h.policy.report('ide', true);
      h.advance(10 * SECOND);
    }
    expect(outcomes.slice(0, 3)).toEqual(['restart', 'restart', 'restart']);
    expect(outcomes.slice(3)).toEqual(['none', 'none']);
    expect(h.policy.phase('ide')).toBe('failed');
  });

  it('forgets old restarts once the window has passed', () => {
    const h = harness(0);
    for (let i = 0; i < 3; i += 1) {
      expect(h.policy.report('ide', false).action).toBe('restart');
      h.policy.report('ide', true);
      h.advance(2 * SECOND);
    }
    h.advance(11 * MINUTE);
    expect(h.policy.report('ide', false).action).toBe('restart');
  });

  it('does not report a failed component again and ignores later probes until a reset', () => {
    const h = harness(0);
    for (let i = 0; i < 4; i += 1) {
      h.policy.report('ide', false);
      h.advance(MINUTE);
    }
    expect(h.policy.phase('ide')).toBe('failed');
    const again = h.policy.report('ide', false);
    expect(again).toMatchObject({ action: 'none', emitDegraded: false, justFailed: false });
    h.policy.reset('ide');
    expect(h.policy.phase('ide')).toBe('healthy');
    expect(h.policy.report('ide', false)).toMatchObject({ action: 'restart', emitDegraded: true });
  });

  it('shares one restart budget between the parts that are recovered by recreating the IDE', () => {
    const h = harness(0);
    expect(h.policy.report('ide', false).action).toBe('restart');
    h.policy.report('ide', true);
    h.advance(MINUTE);
    expect(h.policy.report('editor-gateway', false).action).toBe('restart');
    h.policy.report('editor-gateway', true);
    h.advance(MINUTE);
    expect(h.policy.report('ide-proxy', false).action).toBe('restart');
    h.policy.report('ide-proxy', true);
    h.advance(MINUTE);
    expect(h.policy.report('ide', false)).toMatchObject({ action: 'none', justFailed: true });
  });

  it('waits for the editor to stay silent before it is recreated', () => {
    const h = harness();
    expect(h.policy.report('editor', false)).toMatchObject({ action: 'none', phase: 'healthy' });
    expect(h.policy.report('editor', false).action).toBe('none');
    expect(h.policy.report('editor', false)).toMatchObject({
      action: 'restart',
      emitDegraded: true,
    });
  });

  it('has a toolchain proxy budget of its own', () => {
    const h = harness(0);
    for (let i = 0; i < 5; i += 1) {
      expect(h.policy.report('toolchain-proxy', false).action).toBe('restart');
      h.policy.report('toolchain-proxy', true);
      h.advance(SECOND);
    }
    expect(h.policy.report('toolchain-proxy', false).justFailed).toBe(true);
    // The IDE is not affected.
    expect(h.policy.report('ide', false).action).toBe('restart');
  });
});

describe('supervision policy: sleep and wake (DSK-015, DSK-024)', () => {
  it('counts nothing while the machine is suspended', () => {
    const h = harness();
    h.policy.suspend();
    for (let i = 0; i < 10; i += 1) {
      expect(h.policy.report('engine', false)).toMatchObject({
        action: 'none',
        emitDegraded: false,
      });
      expect(h.policy.report('ide', false)).toMatchObject({ action: 'none', emitDegraded: false });
    }
    expect(h.policy.phase('engine')).toBe('healthy');
    expect(h.policy.phase('ide')).toBe('healthy');
  });

  it('gives thirty seconds of grace after the resume before declaring anything dead', () => {
    const h = harness();
    h.policy.suspend();
    h.advance(10 * MINUTE);
    h.policy.resume();
    for (let elapsed = 0; elapsed < 25 * SECOND; elapsed += 5 * SECOND) {
      expect(h.policy.report('engine', false).emitDegraded).toBe(false);
      expect(h.policy.report('ide', false).emitDegraded).toBe(false);
      h.advance(5 * SECOND);
    }
    expect(h.policy.inGrace()).toBe(true);
    // The engine and the IDE answer within the grace period: nothing was ever emitted.
    expect(h.policy.report('engine', true).recovered).toBeUndefined();
    expect(h.policy.report('ide', true).recovered).toBeUndefined();
    h.advance(10 * SECOND);
    expect(h.policy.inGrace()).toBe(false);
  });

  it('treats a component that is still dead after the grace as a real outage', () => {
    const h = harness();
    h.policy.suspend();
    h.policy.resume();
    h.advance(31 * SECOND);
    expect(h.policy.report('ide', false)).toMatchObject({ action: 'restart', emitDegraded: true });
  });

  it('drops the failures counted before the suspend', () => {
    const h = harness();
    h.policy.report('engine', false);
    h.policy.suspend();
    h.policy.resume();
    h.advance(31 * SECOND);
    // One failure after the wake is the first one again, not the second.
    expect(h.policy.report('engine', false).emitDegraded).toBe(false);
    expect(h.policy.report('engine', false).emitDegraded).toBe(true);
  });

  it('keeps an outage that began before the sleep and ends it when the component answers', () => {
    const h = harness();
    h.policy.report('ide', false);
    h.policy.suspend();
    h.advance(MINUTE);
    h.policy.resume();
    expect(h.policy.report('ide', true).recovered).toMatchObject({ component: 'ide' });
  });

  it('exposes a snapshot for diagnostics', () => {
    const h = harness();
    h.policy.report('ide', false);
    const snapshot = h.policy.snapshot();
    expect(snapshot.ide).toMatchObject({ phase: 'recovering', restartsInWindow: 1 });
    expect(snapshot.engine).toMatchObject({ phase: 'healthy', restartsInWindow: 0 });
  });
});
