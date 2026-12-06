import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { DebouncedSearch, SEARCH_DEBOUNCE_MS, SEARCH_MAX_LENGTH } from './debounced-search';

describe('DebouncedSearch', () => {
  let applied: string[];
  let search: DebouncedSearch;

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    applied = [];
    search = new DebouncedSearch(term => applied.push(term));
  });
  afterEach(() => vi.useRealTimers());

  it('applies a term of two or more characters once the typing stops', () => {
    search.change('sp');
    expect(search.pending()).toBe(true);
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
    expect(applied).toEqual([]);

    vi.advanceTimersByTime(1);

    expect(applied).toEqual(['sp']);
    expect(search.pending()).toBe(false);
  });

  it('cuts a pasted term to the length the backend accepts', () => {
    search.change('a'.repeat(SEARCH_MAX_LENGTH + 50));
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    expect(applied).toEqual(['a'.repeat(SEARCH_MAX_LENGTH)]);
  });

  it('applies only the last term when the typing goes on', () => {
    search.change('sp');
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
    search.change('spa');
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    expect(applied).toEqual(['spa']);
  });

  it('applies an empty search for a one-letter term typed on its own', () => {
    search.change('s');
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    expect(applied).toEqual(['']);
  });

  it('applies a one-letter term at once on Enter, and drops the pending one', () => {
    search.change('s');
    search.submit('s');
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    expect(applied).toEqual(['s']);
  });

  it('goes back to the automatic rule after a keystroke following Enter', () => {
    search.submit('s');
    search.change('s');
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    expect(applied).toEqual(['s', '']);
  });

  it('empties the field and the search on clear', () => {
    search.change('spam');
    search.clear();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    expect(search.input()).toBe('');
    expect(applied).toEqual(['']);
  });
});
