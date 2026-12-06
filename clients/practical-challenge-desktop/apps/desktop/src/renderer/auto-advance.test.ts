import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { SessionView } from '../shared/ipc';
import { createAutoAdvance, type AutoAdvanceInput } from './auto-advance';
import { AUTO_ADVANCE_DELAY_MS } from './flow';

const unpaired: SessionView = { kind: 'unpaired' };
const ok: AutoAdvanceInput = { checks: 'passed', allPassed: true, session: unpaired };

function setup() {
  const onAdvance = vi.fn();
  const onWaitStarted = vi.fn();
  const controller = createAutoAdvance({
    setTimer: (callback, delayMs) => setTimeout(callback, delayMs),
    clearTimer: (handle) => {
      clearTimeout(handle);
    },
    onAdvance,
    onWaitStarted,
  });
  return { controller, onAdvance, onWaitStarted };
}

describe('auto-advance controller', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  it('waits, announces once, and advances once when the delay passes', () => {
    const { controller, onAdvance, onWaitStarted } = setup();
    controller.update(ok);
    controller.update(ok); // a second render of the same state does not start another countdown
    expect(controller.waiting).toBe(true);
    expect(onWaitStarted).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(AUTO_ADVANCE_DELAY_MS - 1);
    expect(onAdvance).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(onAdvance).toHaveBeenCalledTimes(1);
    expect(controller.acknowledged).toBe(true);
    expect(controller.waiting).toBe(false);
    vi.advanceTimersByTime(10_000);
    controller.update(ok);
    expect(onAdvance).toHaveBeenCalledTimes(1);
  });

  it('never advances twice when the student continues while the timer runs', () => {
    const { controller, onAdvance } = setup();
    controller.update(ok);
    controller.acknowledge();
    vi.advanceTimersByTime(10_000);
    expect(onAdvance).not.toHaveBeenCalled();
    expect(controller.acknowledged).toBe(true);
  });

  it('cancel stops the countdown and it does not come back on its own', () => {
    const { controller, onAdvance } = setup();
    controller.update(ok);
    controller.cancel();
    expect(controller.waiting).toBe(false);
    controller.update(ok);
    vi.advanceTimersByTime(10_000);
    expect(onAdvance).not.toHaveBeenCalled();
    expect(controller.acknowledged).toBe(false);
  });

  it('after cancel, a pairing link that arrives still moves the student forward', () => {
    const { controller } = setup();
    controller.update(ok);
    controller.cancel();
    controller.update({ ...ok, session: { kind: 'pairing', phase: 'consent' } });
    expect(controller.acknowledged).toBe(true);
  });

  it('clears the countdown when the state stops allowing it (a check fails or runs again)', () => {
    const { controller, onAdvance } = setup();
    controller.update(ok);
    controller.update({ checks: 'failed', allPassed: false, session: unpaired });
    expect(controller.waiting).toBe(false);
    vi.advanceTimersByTime(10_000);
    expect(onAdvance).not.toHaveBeenCalled();
  });

  it('a new checks run resets everything: it can wait and advance again after a cancel', () => {
    const { controller, onAdvance, onWaitStarted } = setup();
    controller.update(ok);
    controller.cancel();
    controller.reset();
    expect(controller.acknowledged).toBe(false);
    controller.update(ok);
    expect(controller.waiting).toBe(true);
    expect(onWaitStarted).toHaveBeenCalledTimes(2);
    vi.advanceTimersByTime(AUTO_ADVANCE_DELAY_MS);
    expect(onAdvance).toHaveBeenCalledTimes(1);
  });

  it('reset also clears a running countdown', () => {
    const { controller, onAdvance } = setup();
    controller.update(ok);
    controller.reset();
    vi.advanceTimersByTime(10_000);
    expect(onAdvance).not.toHaveBeenCalled();
  });

  it('never advances with a failed or unfinished check', () => {
    const { controller, onAdvance } = setup();
    controller.update({ checks: 'running', allPassed: false, session: unpaired });
    controller.update({ checks: 'failed', allPassed: false, session: unpaired });
    vi.advanceTimersByTime(10_000);
    expect(onAdvance).not.toHaveBeenCalled();
  });
});
