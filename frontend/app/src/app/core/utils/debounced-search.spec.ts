import { Injector, runInInjectionContext } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SEARCH_DEBOUNCE_MS, debouncedSearch } from './debounced-search';

describe('debouncedSearch', () => {
  const create = (): ReturnType<typeof debouncedSearch> =>
    runInInjectionContext(TestBed.inject(Injector), () => debouncedSearch());

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('applies the typed text only after the debounce', () => {
    const search = create();

    search.text.set('ana');
    TestBed.tick();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
    expect(search.applied()).toBe('');

    vi.advanceTimersByTime(1);
    expect(search.applied()).toBe('ana');
  });

  it('restarts the wait with every keystroke', () => {
    const search = create();

    search.text.set('an');
    TestBed.tick();
    vi.advanceTimersByTime(200);
    search.text.set('ana');
    TestBed.tick();
    vi.advanceTimersByTime(200);
    expect(search.applied()).toBe('');

    vi.advanceTimersByTime(100);
    expect(search.applied()).toBe('ana');
  });

  it('applies an emptied field at once', () => {
    const search = create();
    search.text.set('ana');
    TestBed.tick();
    search.applyNow();

    search.text.set('');
    TestBed.tick();

    expect(search.applied()).toBe('');
  });

  it('applies the text at once on demand and clears both signals', () => {
    const search = create();
    search.text.set('  beto ');

    search.applyNow();
    expect(search.applied()).toBe('beto');

    search.clear();
    expect(search.text()).toBe('');
    expect(search.applied()).toBe('');
  });
});
