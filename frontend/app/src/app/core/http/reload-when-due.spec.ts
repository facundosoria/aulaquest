import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, Mock, vi } from 'vitest';

import { AFTER_DUE_MS, RETRY_AFTER_DUE_MS, reloadWhenDue } from './reload-when-due';

describe('reloadWhenDue', () => {
  const NOW = Date.parse('2026-11-21T12:00:00Z');
  let instants: ReturnType<typeof signal<readonly (string | null | undefined)[]>>;
  let reload: Mock<() => void>;

  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    instants = signal<readonly (string | null | undefined)[]>([]);
    reload = vi.fn<() => void>();
    TestBed.runInInjectionContext(() => reloadWhenDue(instants, reload));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  const at = (minutes: number): string => new Date(NOW + minutes * 60_000).toISOString();

  function setVisibility(state: DocumentVisibilityState): void {
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => state });
    document.dispatchEvent(new Event('visibilitychange'));
  }

  it('readsAgainOnceTheNearestScheduledChangeComesIntoForce', () => {
    instants.set([null, at(30), at(5), undefined]);
    TestBed.tick();

    vi.advanceTimersByTime(5 * 60_000);
    expect(reload).not.toHaveBeenCalled();
    vi.advanceTimersByTime(AFTER_DUE_MS);
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('waitsForTheNextOneWhenTheReadBringsIt', () => {
    instants.set([at(5), at(30)]);
    TestBed.tick();
    vi.advanceTimersByTime(5 * 60_000 + AFTER_DUE_MS);
    instants.set([at(30)]);
    TestBed.tick();

    vi.advanceTimersByTime(25 * 60_000);
    expect(reload).toHaveBeenCalledTimes(2);
  });

  it('readsAFewMoreTimesWhileTheServerStillReportsAPastChange_thenStops', () => {
    // The server applies it with a job: the first read after the date still brings it.
    instants.set([at(5)]);
    TestBed.tick();
    vi.advanceTimersByTime(5 * 60_000 + AFTER_DUE_MS);
    expect(reload).toHaveBeenCalledTimes(1);

    for (const [index, delay] of RETRY_AFTER_DUE_MS.entries()) {
      instants.set([at(5)]);
      TestBed.tick();
      vi.advanceTimersByTime(delay - 1);
      expect(reload).toHaveBeenCalledTimes(index + 1);
      vi.advanceTimersByTime(1);
      expect(reload).toHaveBeenCalledTimes(index + 2);
    }

    instants.set([at(5)]);
    TestBed.tick();
    vi.advanceTimersByTime(24 * 60 * 60_000);
    expect(reload).toHaveBeenCalledTimes(RETRY_AFTER_DUE_MS.length + 1);
  });

  it('stopsOnceTheReadNoLongerBringsThePastChange', () => {
    instants.set([at(-1)]);
    TestBed.tick();
    vi.advanceTimersByTime(RETRY_AFTER_DUE_MS[0]);
    expect(reload).toHaveBeenCalledTimes(1);

    instants.set([]);
    TestBed.tick();
    vi.advanceTimersByTime(24 * 60 * 60_000);
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('readsAgainWhenTheTabComesBackAfterAChangePassedWhileHidden', () => {
    instants.set([at(5)]);
    TestBed.tick();
    setVisibility('hidden');
    // The hidden tab held the timer back: the clock moved, the timer did not fire.
    vi.setSystemTime(NOW + 10 * 60_000);

    setVisibility('visible');
    expect(reload).toHaveBeenCalledTimes(1);

    setVisibility('hidden');
    setVisibility('visible');
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('showingTheTabWithNothingDueReadsNothing', () => {
    instants.set([at(5)]);
    TestBed.tick();

    setVisibility('visible');
    expect(reload).not.toHaveBeenCalled();
  });
});
