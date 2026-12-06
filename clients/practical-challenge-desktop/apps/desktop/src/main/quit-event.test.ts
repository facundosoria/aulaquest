import type { AppEvent, AppEventSink } from '@tpi/core';
import { describe, expect, it } from 'vitest';
import { QUIT_EVENT_TIMEOUT_MS, announceQuit, quitDuring } from './quit-event';

function harness(sink: AppEventSink | undefined) {
  const timers: { delayMs: number; callback: () => void; cancelled: boolean }[] = [];
  const errors: unknown[] = [];
  const run = (during: 'attempt' | 'setup' | undefined) =>
    announceQuit(during, {
      sink,
      now: () => Date.UTC(2026, 9, 7, 12, 0, 0, 0),
      schedule: (callback, delayMs) => {
        const timer = { delayMs, callback, cancelled: false };
        timers.push(timer);
        return () => {
          timer.cancelled = true;
        };
      },
      onError: (error) => errors.push(error),
    });
  return { run, timers, errors };
}

describe('announceQuit', () => {
  it('appends an APP_QUIT event with the instant and what was interrupted', async () => {
    const seen: AppEvent[] = [];
    const { run, timers } = harness({
      append: (event) => {
        seen.push(event);
        return Promise.resolve('queued');
      },
    });
    await run('attempt');
    expect(seen).toEqual([
      {
        type: 'APP_QUIT',
        typeVersion: 1,
        source: 'APP',
        payload: { quitAt: '2026-10-07T12:00:00.000Z', during: 'attempt' },
      },
    ]);
    expect(timers.every((timer) => timer.cancelled)).toBe(true);
  });

  it('does nothing when nothing was interrupted or there is no sink', async () => {
    const seen: AppEvent[] = [];
    await harness({
      append: (event) => {
        seen.push(event);
        return Promise.resolve('queued');
      },
    }).run(undefined);
    await harness(undefined).run('attempt');
    expect(seen).toEqual([]);
  });

  it('never rejects: a sink that fails is reported and the quit goes on', async () => {
    const { run, errors } = harness({ append: () => Promise.reject(new Error('full')) });
    await expect(run('setup')).resolves.toBeUndefined();
    expect(errors).toHaveLength(1);
  });

  it('never waits longer than the timeout for a sink that hangs', async () => {
    const { run, timers } = harness({ append: () => new Promise(() => undefined) });
    const done = run('attempt');
    expect(timers[0]?.delayMs).toBe(QUIT_EVENT_TIMEOUT_MS);
    timers[0]?.callback();
    await expect(done).resolves.toBeUndefined();
  });
});

describe('quitDuring', () => {
  it('prefers the attempt, then the setup, else nothing', () => {
    expect(quitDuring({ sessionActive: true, setupRunning: true })).toBe('attempt');
    expect(quitDuring({ sessionActive: false, setupRunning: true })).toBe('setup');
    expect(quitDuring({ sessionActive: false, setupRunning: false })).toBeUndefined();
  });
});
