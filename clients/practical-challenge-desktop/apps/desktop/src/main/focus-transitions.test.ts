import { createFocusTracker } from './focus-transitions';

import { describe, expect, it } from 'vitest';

function movableClock(startMs: number): { now: () => Date; advance: (ms: number) => void } {
  let current = startMs;
  return {
    now: () => new Date(current),
    advance: (ms: number) => {
      current += ms;
    },
  };
}

const T0 = Date.parse('2026-10-05T12:00:00.000Z');

describe('app focus tracker', () => {
  it('does not report anything while the app stays focused', () => {
    const tracker = createFocusTracker({ now: () => new Date(T0) });
    expect(tracker.transition(true)).toBeUndefined();
    expect(tracker.transition(true)).toBeUndefined();
  });

  it('reports the loss and closes it with the reference and the exact duration', () => {
    const clock = movableClock(T0);
    const tracker = createFocusTracker({ now: clock.now });

    expect(tracker.transition(false)).toEqual({
      type: 'APP_FOCUS_LOST',
      source: 'APP',
      payload: { observedAt: '2026-10-05T12:00:00.000Z' },
    });
    clock.advance(250);
    expect(tracker.transition(true)).toEqual({
      type: 'APP_FOCUS_GAINED',
      source: 'APP',
      payload: {
        observedAt: '2026-10-05T12:00:00.250Z',
        lostAt: '2026-10-05T12:00:00.000Z',
        durationMs: 250,
      },
    });
  });

  it('keeps a loss open, with no invented recovery, until the app is focused again', () => {
    const clock = movableClock(T0);
    const tracker = createFocusTracker({ now: clock.now });

    tracker.transition(false);
    clock.advance(60_000);
    expect(tracker.transition(false)).toBeUndefined();
    expect(tracker.transition(true)?.payload).toEqual({
      observedAt: '2026-10-05T12:01:00.000Z',
      lostAt: '2026-10-05T12:00:00.000Z',
      durationMs: 60_000,
    });
  });

  it('does not report a recovery without a previous loss', () => {
    const tracker = createFocusTracker({ now: () => new Date(T0) });
    expect(tracker.transition(true)).toBeUndefined();
  });

  it('reports every loss and recovery, including sub-second intervals', () => {
    const clock = movableClock(T0);
    const tracker = createFocusTracker({ now: clock.now });

    tracker.transition(false);
    clock.advance(40);
    tracker.transition(true);
    clock.advance(10);
    tracker.transition(false);
    clock.advance(90);
    const second = tracker.transition(true);

    expect(second?.payload['durationMs']).toBe(90);
  });
});
