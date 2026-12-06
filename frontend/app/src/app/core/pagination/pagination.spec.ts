import { signal } from '@angular/core';
import { beforeEach, describe, expect, it } from 'vitest';

import {
  DEFAULT_PAGE_SIZE,
  DEFAULT_PAGE_SIZE_OPTIONS,
  DEFAULT_PAGE_SIZE_STORAGE_KEY,
  MAX_PAGE_SIZE,
  PAGE_SIZE,
  PAGE_SIZE_OPTIONS,
  fromUrlPage,
  lastPageIndex,
  normalizePageSizePath,
  pageState,
  parsePageSize,
  persistDefaultPageSize,
  persistPageSize,
  persistedPageSize,
  persistedViewPageSize,
  readConfiguredDefaultPageSize,
  readDefaultPageSize,
  readPersistedPageSize,
  toSpringPage,
  toUrlPage,
  type PageSizeKind,
  type SpringPagedModel,
} from './pagination';

describe('DEFAULT_PAGE_SIZE_OPTIONS', () => {
  it('contains standard choices and stays within bounds', () => {
    expect(DEFAULT_PAGE_SIZE_OPTIONS).toEqual([10, 20, 30, 50, 100]);
    expect(Math.max(...DEFAULT_PAGE_SIZE_OPTIONS)).toBeLessThanOrEqual(MAX_PAGE_SIZE);
  });
});

describe('PAGE_SIZE_OPTIONS', () => {
  const kinds = Object.keys(PAGE_SIZE) as PageSizeKind[];

  it('has one option set per layout', () => {
    expect(Object.keys(PAGE_SIZE_OPTIONS).sort()).toEqual([...kinds].sort());
  });

  it.each(kinds)('starts the %s options with its default size', kind => {
    expect(PAGE_SIZE_OPTIONS[kind][0]).toBe(PAGE_SIZE[kind]);
  });

  it.each(kinds)('never lets %s go above MAX_PAGE_SIZE', kind => {
    expect(Math.max(...PAGE_SIZE_OPTIONS[kind])).toBeLessThanOrEqual(MAX_PAGE_SIZE);
  });

  it.each(kinds)('lists the %s options in ascending order', kind => {
    const options = PAGE_SIZE_OPTIONS[kind];
    expect([...options].sort((a, b) => a - b)).toEqual(options);
  });
});

describe('lastPageIndex', () => {
  it('is the zero-based index of the last page', () => {
    expect(lastPageIndex(25, 10)).toBe(2);
    expect(lastPageIndex(20, 10)).toBe(1);
    expect(lastPageIndex(1, 10)).toBe(0);
  });

  it('is 0 when there are no items or the size is not valid', () => {
    expect(lastPageIndex(0, 10)).toBe(0);
    expect(lastPageIndex(-3, 10)).toBe(0);
    expect(lastPageIndex(25, 0)).toBe(0);
    expect(lastPageIndex(Number.NaN, 10)).toBe(0);
  });
});

describe('URL page', () => {
  it('shows the zero-based page one-based', () => {
    expect(toUrlPage(0)).toBe(1);
    expect(toUrlPage(4)).toBe(5);
  });

  it('reads the one-based query parameter as a zero-based page', () => {
    expect(fromUrlPage('1')).toBe(0);
    expect(fromUrlPage('3')).toBe(2);
    expect(fromUrlPage(3)).toBe(2);
  });

  it('falls back to the first page for a missing or invalid value', () => {
    for (const raw of [
      null,
      undefined,
      '',
      '   ',
      'abc',
      '3abc',
      '2.5',
      '0',
      '-2',
      0,
      -1,
      1.5,
      2.5,
      Number.NaN,
    ]) {
      expect(fromUrlPage(raw)).toBe(0);
    }
  });

  it('round-trips', () => {
    expect(fromUrlPage(String(toUrlPage(7)))).toBe(7);
  });
});

describe('toSpringPage', () => {
  it('flattens a nested PagedModel', () => {
    const model: SpringPagedModel<string> = {
      content: ['a', 'b'],
      page: { number: 1, size: 2, totalElements: 5, totalPages: 3 },
    };

    expect(toSpringPage(model)).toEqual({
      content: ['a', 'b'],
      page: 1,
      size: 2,
      totalElements: 5,
      totalPages: 3,
    });
  });
});

describe('pageState', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('starts on the first page with the list size', () => {
    const state = pageState();

    expect(state.page()).toBe(0);
    expect(state.size()).toBe(PAGE_SIZE.list);
  });

  it('takes the initial size, e.g. the cards one', () => {
    expect(pageState(PAGE_SIZE.cards).size()).toBe(12);
  });

  it('goes back to the first page on reset and when the size changes', () => {
    const state = pageState();
    state.page.set(3);
    state.reset();
    expect(state.page()).toBe(0);

    state.page.set(3);
    state.setSize(20);
    expect(state.size()).toBe(20);
    expect(state.page()).toBe(0);
  });

  it('pulls the page back to the last existing one', () => {
    const state = pageState(10);
    state.page.set(4);

    state.clampTo(25);

    expect(state.page()).toBe(2);
  });

  it('keeps a page that still exists and handles an empty list', () => {
    const state = pageState(10);
    state.page.set(1);
    state.clampTo(25);
    expect(state.page()).toBe(1);

    state.clampTo(0);
    expect(state.page()).toBe(0);
  });
});

describe('parsePageSize', () => {
  it.each([[35], ['35'], [1], [MAX_PAGE_SIZE], [' 7 ']])('accepts %s', raw => {
    expect(parsePageSize(raw, 10)).toBe(Number(raw));
  });

  it.each([[0], [MAX_PAGE_SIZE + 1], [-5], [2.5], ['abc'], [''], [null], [undefined], [NaN]])(
    'falls back for %s',
    raw => {
      expect(parsePageSize(raw, 10)).toBe(10);
    },
  );
});

describe('configured default page size', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('returns null when unconfigured', () => {
    expect(readConfiguredDefaultPageSize()).toBeNull();
    expect(readDefaultPageSize()).toBe(DEFAULT_PAGE_SIZE);
  });

  it('persists and reads valid page size within bounds', () => {
    persistDefaultPageSize(25);
    expect(readConfiguredDefaultPageSize()).toBe(25);
    expect(readDefaultPageSize()).toBe(25);
  });

  it('rejects values out of bounds (<= 0 or > MAX_PAGE_SIZE)', () => {
    persistDefaultPageSize(0);
    expect(readConfiguredDefaultPageSize()).toBeNull();

    persistDefaultPageSize(101);
    expect(readConfiguredDefaultPageSize()).toBeNull();
  });

  it('handles corrupt storage gracefully', () => {
    localStorage.setItem(DEFAULT_PAGE_SIZE_STORAGE_KEY, 'corrupt-string');
    expect(readConfiguredDefaultPageSize()).toBeNull();
    expect(readDefaultPageSize()).toBe(DEFAULT_PAGE_SIZE);

    localStorage.setItem(DEFAULT_PAGE_SIZE_STORAGE_KEY, '9999');
    expect(readConfiguredDefaultPageSize()).toBeNull();
  });
});

describe('persistedPageSize', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('starts with the fallback when nothing is stored and persists changes across reloads', () => {
    const firstVisit = persistedPageSize(PAGE_SIZE.cards, 'marketplace.catalog.cards');
    expect(firstVisit()).toBe(12);

    firstVisit.set(24);
    expect(firstVisit()).toBe(24);
    expect(readPersistedPageSize(PAGE_SIZE.cards, 'marketplace.catalog.cards')).toBe(24);

    // Simulate F5 reload: a new signal instance reads the stored 24
    const afterReload = persistedPageSize(PAGE_SIZE.cards, 'marketplace.catalog.cards');
    expect(afterReload()).toBe(24);
  });

  it('falls back to globally configured page size for lists when no screen key is set', () => {
    persistDefaultPageSize(50);
    expect(readPersistedPageSize(PAGE_SIZE.list, 'some.unvisited.screen')).toBe(50);
  });

  it('preserves cards layout fallback even if global default is configured', () => {
    persistDefaultPageSize(50);
    expect(readPersistedPageSize(PAGE_SIZE.cards, 'some.cards.screen')).toBe(12);
  });

  it('keeps the dense fallback: 30 is not one of its pager options (20/50/100)', () => {
    persistDefaultPageSize(30);
    expect(readPersistedPageSize(PAGE_SIZE.dense, 'some.dense.table')).toBe(PAGE_SIZE.dense);
    expect(persistedPageSize(PAGE_SIZE.dense, 'some.dense.table')()).toBe(PAGE_SIZE.dense);
  });

  it('applies the global default to a list signal and to the list view of a cards/list screen', () => {
    persistDefaultPageSize(30);
    expect(persistedPageSize(PAGE_SIZE.list, 'some.list')()).toBe(30);
    expect(persistedViewPageSize(() => 'list', 'some.switchable')()).toBe(30);
    expect(persistedViewPageSize(() => 'cards', 'some.switchable')()).toBe(PAGE_SIZE.cards);
  });

  it('prefers screen-specific choice over global default', () => {
    persistDefaultPageSize(50);
    persistPageSize(20, PAGE_SIZE.list, 'specific.screen');
    expect(readPersistedPageSize(PAGE_SIZE.list, 'specific.screen')).toBe(20);
  });

  it('supports custom typed amounts up to MAX_PAGE_SIZE and ignores invalid values', () => {
    persistPageSize(37, PAGE_SIZE.list, 'custom.table');
    expect(readPersistedPageSize(PAGE_SIZE.list, 'custom.table')).toBe(37);

    localStorage.setItem('tpi.pageSize.custom.table', '999');
    expect(readPersistedPageSize(PAGE_SIZE.list, 'custom.table')).toBe(10);
  });

  it('normalizes dynamic route segments and skips root path when no key is provided', () => {
    expect(normalizePageSizePath('/o/tup/courses/cohort-1/attempts')).toBe('/courses/:id/attempts');
    expect(
      normalizePageSizePath('/o/utn/challenges/550e8400-e29b-41d4-a716-446655440000/submissions'),
    ).toBe('/challenges/:id/submissions');
    expect(normalizePageSizePath('/o/tup')).toBe('/');
    expect(normalizePageSizePath('/')).toBe('/');

    window.history.replaceState({}, '', '/');
    const rootSize = persistedPageSize(PAGE_SIZE.list);
    rootSize.set(25);
    expect(localStorage.length).toBe(0);

    window.history.replaceState({}, '', '/o/tup/courses/cohort-1/attempts');
    const firstCohort = persistedPageSize(PAGE_SIZE.dense);
    firstCohort.set(50);

    window.history.replaceState({}, '', '/o/tup/courses/cohort-2/attempts');
    const secondCohort = persistedPageSize(PAGE_SIZE.dense);
    expect(secondCohort()).toBe(50);
    window.history.replaceState({}, '', '/');
  });
});

describe('persistedViewPageSize', () => {
  beforeEach(() => {
    localStorage.clear();
    window.history.replaceState({}, '', '/');
  });

  it('isolates cards and list sizes when an explicit key is provided', () => {
    const view = signal<'cards' | 'list'>('cards');
    const size = persistedViewPageSize(view, 'courses.list');

    expect(size()).toBe(PAGE_SIZE.cards);
    size.set(24);
    expect(size()).toBe(24);

    view.set('list');
    expect(size()).toBe(PAGE_SIZE.list);
    size.set(50);
    expect(size()).toBe(50);

    view.set('cards');
    expect(size()).toBe(24);
  });

  it('isolates cards and list sizes on the same route when no explicit key is provided', () => {
    window.history.replaceState({}, '', '/o/tup/marketplace');
    const view = signal<'cards' | 'list'>('cards');
    const size = persistedViewPageSize(view);

    size.set(48);
    expect(size()).toBe(48);

    view.set('list');
    expect(size()).toBe(PAGE_SIZE.list);
    size.set(20);

    view.set('cards');
    expect(size()).toBe(48);
    window.history.replaceState({}, '', '/');
  });
});
