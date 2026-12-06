import { describe, expect, it } from 'vitest';

import { activeFilters, feedContextParams, isDiscoveryState, statusOfQuery } from './feed-filters';
import { FeedQuery } from './feed-view';

const DEFAULTS: FeedQuery = { tab: 'recent', q: '', tags: [], page: 0, size: 10 };

describe('statusOfQuery', () => {
  it('reads both sorts as «all» and every other tab as its own status', () => {
    expect(statusOfQuery({ ...DEFAULTS, tab: 'recent' })).toBe('all');
    expect(statusOfQuery({ ...DEFAULTS, tab: 'popular' })).toBe('all');
    expect(statusOfQuery({ ...DEFAULTS, tab: 'unanswered' })).toBe('unanswered');
    expect(statusOfQuery({ ...DEFAULTS, tab: 'resolutions' })).toBe('resolutions');
  });
});

describe('activeFilters', () => {
  it('is empty for the default state', () => {
    expect(activeFilters(DEFAULTS)).toEqual([]);
  });

  it('lists the search, the tag and the status in that order', () => {
    expect(activeFilters({ ...DEFAULTS, q: 'jpa', tags: ['auth'], tab: 'featured' })).toEqual([
      { kind: 'q', value: 'jpa' },
      { kind: 'tag', value: 'auth' },
      { kind: 'status', value: 'featured' },
    ]);
  });

  it('lists one chip per tag, in order', () => {
    expect(activeFilters({ ...DEFAULTS, tags: ['java', 'parcial'] })).toEqual([
      { kind: 'tag', value: 'java' },
      { kind: 'tag', value: 'parcial' },
    ]);
  });

  it('does not count the sort as a filter', () => {
    expect(activeFilters({ ...DEFAULTS, tab: 'popular' })).toEqual([]);
  });
});

describe('feedContextParams', () => {
  const reader = (
    values: Record<string, string[]>,
  ): { get(name: string): string | null; getAll(name: string): string[] } => ({
    get: (name: string): string | null => values[name]?.[0] ?? null,
    getAll: (name: string): string[] => values[name] ?? [],
  });

  it('carries every tag of the feed the thread was opened from', () => {
    expect(feedContextParams(reader({ foro: ['f1'], tag: ['java', 'parcial'] }))).toEqual({
      foro: 'f1',
      tag: ['java', 'parcial'],
    });
  });

  it('leaves out the empty params', () => {
    expect(feedContextParams(reader({ tab: [''] }))).toEqual({});
  });
});

describe('isDiscoveryState', () => {
  it('shows the discovery sections with no filter, whichever sort', () => {
    expect(isDiscoveryState(DEFAULTS, false)).toBe(true);
    expect(isDiscoveryState({ ...DEFAULTS, tab: 'popular' }, false)).toBe(true);
  });

  it.each([
    ['a search', { ...DEFAULTS, q: 'jpa' }],
    ['a tag', { ...DEFAULTS, tags: ['auth'] }],
    ['a status', { ...DEFAULTS, tab: 'unanswered' as const }],
  ])('gives way to the results with %s', (_name, query) => {
    expect(isDiscoveryState(query, false)).toBe(false);
  });

  it('gives way to the results when the person asked for the full list', () => {
    expect(isDiscoveryState(DEFAULTS, true)).toBe(false);
  });
});
