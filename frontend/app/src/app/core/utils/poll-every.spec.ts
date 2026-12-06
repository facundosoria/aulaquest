import { Injector } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';

import { DEFAULT_POLL_MS, pollEvery } from './poll-every';

describe('pollEvery', () => {
  let visibility: DocumentVisibilityState;
  let reload: Mock<() => void>;

  /** Starts a poll in the test injector; resetting the testing module destroys it, as leaving a page does. */
  function start(options?: Parameters<typeof pollEvery>[1]): () => void {
    TestBed.runInInjectionContext(() => pollEvery(reload, options));
    return () => TestBed.resetTestingModule();
  }

  beforeEach(() => {
    visibility = 'visible';
    Object.defineProperty(document, 'visibilityState', {
      configurable: true,
      get: () => visibility,
    });
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    reload = vi.fn<() => void>();
  });

  afterEach(() => {
    vi.useRealTimers();
    delete (document as { visibilityState?: unknown }).visibilityState;
    TestBed.resetTestingModule();
  });

  it('polls_everyFiveSecondsByDefault', () => {
    start();

    vi.advanceTimersByTime(DEFAULT_POLL_MS - 1);
    expect(reload).not.toHaveBeenCalled();

    vi.advanceTimersByTime(1);
    expect(reload).toHaveBeenCalledTimes(1);

    vi.advanceTimersByTime(DEFAULT_POLL_MS * 2);
    expect(reload).toHaveBeenCalledTimes(3);
  });

  it('defaultInterval_isFiveSeconds', () => {
    expect(DEFAULT_POLL_MS).toBe(5000);
  });

  it('polls_customInterval_isHonoured', () => {
    start({ intervalMs: 1000 });

    vi.advanceTimersByTime(3000);

    expect(reload).toHaveBeenCalledTimes(3);
  });

  it('polls_tabHidden_skipsTheTick', () => {
    start();
    visibility = 'hidden';

    vi.advanceTimersByTime(DEFAULT_POLL_MS * 3);

    expect(reload).not.toHaveBeenCalled();
  });

  it('polls_tabBack_afterASkippedTick_readsAgainAtOnce', () => {
    start();
    visibility = 'hidden';
    vi.advanceTimersByTime(DEFAULT_POLL_MS);

    visibility = 'visible';
    document.dispatchEvent(new Event('visibilitychange'));

    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('polls_tabBack_whileAReadIsStillRunning_doesNotStartAnother', () => {
    let busy = false;
    start({ isBusy: () => busy });
    visibility = 'hidden';
    vi.advanceTimersByTime(DEFAULT_POLL_MS);
    busy = true;

    visibility = 'visible';
    document.dispatchEvent(new Event('visibilitychange'));

    expect(reload).not.toHaveBeenCalled();
  });

  it('polls_tabBack_withoutASkippedTick_doesNotReadAgain', () => {
    start();

    document.dispatchEvent(new Event('visibilitychange'));

    expect(reload).not.toHaveBeenCalled();
  });

  it('polls_aReadIsStillRunning_doesNotStartAnother', () => {
    let busy = true;
    start({ isBusy: () => busy });

    vi.advanceTimersByTime(DEFAULT_POLL_MS * 2);
    expect(reload).not.toHaveBeenCalled();

    busy = false;
    vi.advanceTimersByTime(DEFAULT_POLL_MS);
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('polls_contextDestroyed_stopsTheTimerAndTheTabListener', () => {
    const remove = vi.spyOn(document, 'removeEventListener');
    const stop = start();

    stop();
    vi.advanceTimersByTime(DEFAULT_POLL_MS * 2);

    expect(reload).not.toHaveBeenCalled();
    expect(remove.mock.calls.some(([type]) => type === 'visibilitychange')).toBe(true);
    remove.mockRestore();
  });
  it('polls_stopCalled_stopsTheTimerAndTheTabListenerBeforeTheContextEnds', () => {
    const remove = vi.spyOn(document, 'removeEventListener');
    let stop = (): void => undefined;
    TestBed.runInInjectionContext(() => (stop = pollEvery(reload)));

    stop();
    vi.advanceTimersByTime(DEFAULT_POLL_MS * 2);

    expect(reload).not.toHaveBeenCalled();
    expect(remove.mock.calls.some(([type]) => type === 'visibilitychange')).toBe(true);
    remove.mockRestore();
  });

  it('polls_stopCalledTwiceOrAfterTheContextEnds_doesNothing', () => {
    let stop = (): void => undefined;
    TestBed.runInInjectionContext(() => (stop = pollEvery(reload)));

    stop();
    TestBed.resetTestingModule();

    expect(() => stop()).not.toThrow();
  });

  it('polls_withAnInjector_startsOutsideAnInjectionContext', () => {
    const injector = TestBed.inject(Injector);

    pollEvery(reload, { injector });
    vi.advanceTimersByTime(DEFAULT_POLL_MS);

    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('polls_withoutAnInjectorOutsideAnInjectionContext_throws', () => {
    expect(() => pollEvery(reload)).toThrow();
  });
});
