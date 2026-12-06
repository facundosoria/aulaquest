import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  CHANGE_FLASH_MS,
  CHANGE_FLASH_REDUCED_MS,
  FlashValue,
  MarketChangeFlash,
  MarketChangeFlashOptions,
  changedKeys,
  createMarketChangeFlash,
} from './market-change-flash';

describe('changedKeys', () => {
  const map = (entries: [string, FlashValue][]): Map<string, FlashValue> => new Map(entries);

  it('lists the keys whose value differs, not the equal ones', () => {
    expect(
      changedKeys(
        map([
          ['a', 1],
          ['b', 'x'],
        ]),
        map([
          ['a', 2],
          ['b', 'x'],
        ]),
      ),
    ).toEqual(['a']);
  });

  it('leaves a new key out unless asked to include it', () => {
    const previous = map([['a', 1]]);
    const next = map([
      ['a', 1],
      ['b', 1],
    ]);

    expect(changedKeys(previous, next)).toEqual([]);
    expect(changedKeys(previous, next, true)).toEqual(['b']);
  });
});

describe('createMarketChangeFlash', () => {
  const snapshot = signal<Map<string, FlashValue> | null>(null);
  const scope = signal('auction-1');
  let background = true;
  let reduced = false;

  const create = (
    extra: Partial<MarketChangeFlashOptions<string>> = {},
  ): MarketChangeFlash<string> =>
    TestBed.runInInjectionContext(() =>
      createMarketChangeFlash<string>({
        snapshot: () => snapshot(),
        scope: () => scope(),
        fromBackground: () => background,
        ...extra,
      }),
    );
  /** Sets the snapshot and lets the effect compare it, as a change detection pass would. */
  const show = (entries: [string, FlashValue][] | null): void => {
    snapshot.set(entries && new Map(entries));
    TestBed.tick();
  };

  beforeEach(() => {
    vi.useFakeTimers();
    snapshot.set(null);
    scope.set('auction-1');
    background = true;
    reduced = false;
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: reduced && query.includes('reduce'),
    }));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('never flashes the first snapshot', () => {
    const flash = create();

    show([['bid', 50]]);

    expect(flash.active().size).toBe(0);
  });

  it('flashes what a background read changed and only that, for the fade', () => {
    const flash = create();
    show([
      ['bid', 50],
      ['status', 'OPEN'],
    ]);

    show([
      ['bid', 65],
      ['status', 'OPEN'],
    ]);

    expect([...flash.active()]).toEqual(['bid']);
    vi.advanceTimersByTime(CHANGE_FLASH_MS);
    expect(flash.active().size).toBe(0);
  });

  it('does not flash a change the person caused', () => {
    const flash = create();
    show([['bid', 50]]);

    background = false;
    show([['bid', 65]]);

    expect(flash.active().size).toBe(0);
  });

  it('does not flash a value that came back equal', () => {
    const flash = create();
    show([['bid', 50]]);

    show([['bid', 50]]);

    expect(flash.active().size).toBe(0);
  });

  it('treats another scope (another auction) as a first load', () => {
    const flash = create();
    show([['bid', 50]]);

    scope.set('auction-2');
    show([['bid', 90]]);

    expect(flash.active().size).toBe(0);
  });

  it('clears active keys and their timers when a new auction starts loading', () => {
    const flash = create();
    show([['bid', 50]]);
    show([['bid', 65]]);
    vi.advanceTimersByTime(500);
    scope.set('auction-2');
    show(null);
    expect(flash.active().size).toBe(0);
    expect(vi.getTimerCount()).toBe(0);
    show([['bid', 100]]);
    expect(flash.active().size).toBe(0);
    show([['bid', 120]]);
    vi.advanceTimersByTime(CHANGE_FLASH_MS - 500);
    expect(flash.active().has('bid')).toBe(true);
    vi.advanceTimersByTime(500);
    expect(flash.active().size).toBe(0);
  });

  it('keeps comparing with the last data while there is none to show', () => {
    const flash = create();
    show([['bid', 50]]);

    show(null);
    show([['bid', 65]]);

    expect(flash.active().has('bid')).toBe(true);
  });

  it('holds the mark longer, still, with reduced motion', () => {
    reduced = true;
    const flash = create();
    show([['bid', 50]]);

    show([['bid', 65]]);

    vi.advanceTimersByTime(CHANGE_FLASH_MS);
    expect(flash.active().has('bid')).toBe(true);
    vi.advanceTimersByTime(CHANGE_FLASH_REDUCED_MS - CHANGE_FLASH_MS);
    expect(flash.active().has('bid')).toBe(false);
  });

  it('marks new keys for the time given when asked to', () => {
    const flash = create({ includeAdded: true, holdMs: 4_000 });
    show([['bid-1', true]]);

    show([
      ['bid-2', true],
      ['bid-1', true],
    ]);

    expect([...flash.active()]).toEqual(['bid-2']);
    vi.advanceTimersByTime(3_999);
    expect(flash.active().has('bid-2')).toBe(true);
    vi.advanceTimersByTime(1);
    expect(flash.active().size).toBe(0);
  });

  it('hands both snapshots to the screen once per change', () => {
    const changed = vi.fn();
    create({ changed });
    show([['place', 1]]);

    show([['place', 2]]);
    show([['place', 2]]);

    expect(changed).toHaveBeenCalledTimes(1);
    expect(changed).toHaveBeenCalledWith(
      ['place'],
      new Map([['place', 1]]),
      new Map([['place', 2]]),
    );
  });

  it('drops its timers when the screen goes away', () => {
    const flash = create();
    show([['bid', 50]]);
    show([['bid', 65]]);

    TestBed.resetTestingModule();
    vi.advanceTimersByTime(CHANGE_FLASH_MS);

    // The timer that would have ended the flash never ran: nothing touches the screen once gone.
    expect(flash.active().has('bid')).toBe(true);
  });
});
