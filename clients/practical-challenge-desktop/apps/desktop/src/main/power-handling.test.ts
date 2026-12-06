import { describe, expect, it } from 'vitest';
import { createFakeTime, flushPromises } from '../../../../packages/core/src/testing/fakes';
import { createPowerHandling, guardPowerSource, type PowerSource } from './power-handling';

type Listener = () => void;

function fakePowerSource() {
  const listeners = new Map<string, Listener[]>();
  const source: PowerSource = {
    on(event, listener) {
      listeners.set(event, [...(listeners.get(event) ?? []), listener]);
    },
  };
  return {
    source,
    emit: (event: 'suspend' | 'resume'): void => {
      for (const listener of listeners.get(event) ?? []) listener();
    },
    listenerCount: (event: string): number => listeners.get(event)?.length ?? 0,
  };
}

function setup(options: { resyncFails?: boolean } = {}) {
  const time = createFakeTime();
  const power = fakePowerSource();
  const calls: string[] = [];
  const logs: string[] = [];
  const handling = createPowerHandling({
    source: power.source,
    controller: {
      powerSuspended: () => calls.push('controller suspended'),
      powerResumed: () => calls.push('controller resumed'),
    },
    daemonWatcher: {
      stop: () => calls.push('watcher stop'),
      kick: () => calls.push('watcher kick'),
    },
    resyncSession: () => {
      calls.push('resync session');
      return options.resyncFails === true
        ? Promise.reject(new Error('offline'))
        : Promise.resolve();
    },
    schedule: time.schedule,
    log: (message) => logs.push(message),
  });
  return { time, power, calls, logs, handling };
}

describe('power handling (sleep and wake, DSK-015, DSK-024)', () => {
  it('listens to suspend and resume once', () => {
    const t = setup();
    expect(t.power.listenerCount('suspend')).toBe(1);
    expect(t.power.listenerCount('resume')).toBe(1);
  });

  it('pauses the supervisor and the daemon watcher on suspend', () => {
    const t = setup();
    t.power.emit('suspend');
    expect(t.calls).toEqual(['controller suspended', 'watcher stop']);
  });

  it('resumes the supervisor at once and re-checks the session and the daemon after the grace period', async () => {
    const t = setup();
    t.power.emit('suspend');
    t.calls.length = 0;
    t.time.advance(10 * 60_000);
    t.power.emit('resume');
    expect(t.calls).toEqual(['controller resumed']);

    t.time.advance(29_000);
    await flushPromises();
    expect(t.calls).toEqual(['controller resumed']);

    t.time.advance(1_000);
    await flushPromises();
    expect(t.calls).toEqual(['controller resumed', 'watcher kick', 'resync session']);
  });

  it('runs the post-wake checks once for a suspend/resume that repeats', async () => {
    const t = setup();
    t.power.emit('suspend');
    t.power.emit('resume');
    t.time.advance(10_000);
    t.power.emit('suspend');
    t.power.emit('resume');
    t.calls.length = 0;
    t.time.advance(60_000);
    await flushPromises();
    expect(t.calls).toEqual(['watcher kick', 'resync session']);
  });

  it('drops the pending post-wake checks if the machine sleeps again before the grace ends', async () => {
    const t = setup();
    t.power.emit('suspend');
    t.power.emit('resume');
    t.time.advance(10_000);
    t.power.emit('suspend');
    t.calls.length = 0;
    t.time.advance(60_000);
    await flushPromises();
    expect(t.calls).toEqual([]);
  });

  it('survives a session re-check that fails and logs it in fixed words', async () => {
    const t = setup({ resyncFails: true });
    t.power.emit('resume');
    t.time.advance(30_000);
    await flushPromises();
    expect(t.logs.some((line) => /session/i.test(line))).toBe(true);
    expect(t.logs.join(' ')).not.toMatch(/offline/);
  });

  it('can be disposed: later events do nothing', async () => {
    const t = setup();
    t.power.emit('resume');
    t.handling.dispose();
    t.calls.length = 0;
    t.time.advance(60_000);
    await flushPromises();
    t.power.emit('suspend');
    expect(t.calls).toEqual([]);
  });
});

describe('guardPowerSource (container mode: no logind or D-Bus)', () => {
  it('passes suspend and resume through when the monitor works', () => {
    const power = fakePowerSource();
    const source = guardPowerSource(() => power.source);
    const seen: string[] = [];
    source.on('suspend', () => seen.push('suspend'));
    source.on('resume', () => seen.push('resume'));
    power.emit('suspend');
    power.emit('resume');
    expect(seen).toEqual(['suspend', 'resume']);
  });

  it('never throws when the monitor cannot be loaded, and says so once', () => {
    const logs: string[] = [];
    const source = guardPowerSource(
      () => {
        throw new Error('powerMonitor is unavailable');
      },
      (message) => logs.push(message),
    );
    expect(() => {
      source.on('suspend', () => undefined);
      source.on('resume', () => undefined);
    }).not.toThrow();
    expect(logs).toHaveLength(1);
    expect(logs[0]).toMatch(/sleep and wake/i);
    expect(logs[0]).not.toMatch(/powerMonitor is unavailable/);
  });

  it('treats a missing monitor like an unavailable one', () => {
    const logs: string[] = [];
    const source = guardPowerSource(
      () => undefined,
      (message) => logs.push(message),
    );
    expect(() => {
      source.on('resume', () => undefined);
    }).not.toThrow();
    expect(logs).toHaveLength(1);
  });

  it('keeps going when subscribing to one event throws', () => {
    const logs: string[] = [];
    const power = fakePowerSource();
    const flaky: PowerSource = {
      on(event, listener) {
        if (event === 'suspend') throw new Error('no logind');
        power.source.on(event, listener);
      },
    };
    const source = guardPowerSource(
      () => flaky,
      (message) => logs.push(message),
    );
    const seen: string[] = [];
    expect(() => {
      source.on('suspend', () => seen.push('suspend'));
    }).not.toThrow();
    source.on('resume', () => seen.push('resume'));
    power.emit('resume');
    expect(seen).toEqual(['resume']);
    expect(logs).toEqual([
      'Sleep and wake events are not available (suspend): supervision runs without them.',
    ]);
  });

  it('drives the power handling end to end without a monitor', () => {
    const time = createFakeTime();
    expect(() =>
      createPowerHandling({
        source: guardPowerSource(() => undefined),
        controller: { powerSuspended: () => undefined, powerResumed: () => undefined },
        daemonWatcher: { stop: () => undefined, kick: () => undefined },
        resyncSession: () => Promise.resolve(),
        schedule: time.schedule,
      }),
    ).not.toThrow();
  });
});
