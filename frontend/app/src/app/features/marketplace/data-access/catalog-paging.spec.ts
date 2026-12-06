import { Resource, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { Observable, Subject, defer, finalize, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SpringPagedModel } from '../../../core/pagination/pagination';
import {
  SEARCH_DEBOUNCE_MS,
  clampToLastPage,
  debouncedTerm,
  lastLoaded,
  loadAllCatalogPages,
  withQuery,
} from './catalog-paging';

describe('withQuery', () => {
  it('leaves the url alone when nothing is set', () => {
    expect(withQuery('/x', { q: undefined, sort: '' })).toBe('/x');
  });

  it('keeps zero, encodes the rest and drops undefined and empty values', () => {
    expect(withQuery('/x', { page: 0, q: 'a b&ñ', sort: undefined, item_type: '' })).toBe(
      '/x?page=0&q=a+b%26%C3%B1',
    );
  });
});

describe('loadAllCatalogPages', () => {
  /** A catalog of `total` numbered items served in pages of `size`, counting the requests. */
  function catalogOf(
    total: number,
    size: number,
  ): {
    fetchPage: (page: number) => Observable<SpringPagedModel<number>>;
    requested: number[];
  } {
    const requested: number[] = [];
    return {
      requested,
      fetchPage: page =>
        defer(() => {
          requested.push(page);
          const start = page * size;
          return of({
            content: Array.from(
              { length: Math.max(0, Math.min(size, total - start)) },
              (_, i) => start + i,
            ),
            page: { number: page, size, totalElements: total, totalPages: Math.ceil(total / size) },
          });
        }),
    };
  }

  async function collect(source: Observable<number[]>): Promise<number[]> {
    return new Promise((resolve, reject) => source.subscribe({ next: resolve, error: reject }));
  }

  it('emits an empty list for a course without offers, after one request', async () => {
    const { fetchPage, requested } = catalogOf(0, 100);

    expect(await collect(loadAllCatalogPages(fetchPage))).toEqual([]);
    expect(requested).toEqual([0]);
  });

  it('reads a single page with one request', async () => {
    const { fetchPage, requested } = catalogOf(3, 100);

    expect(await collect(loadAllCatalogPages(fetchPage))).toEqual([0, 1, 2]);
    expect(requested).toEqual([0]);
  });

  it('reads two pages in order', async () => {
    const { fetchPage, requested } = catalogOf(5, 3);

    expect(await collect(loadAllCatalogPages(fetchPage))).toEqual([0, 1, 2, 3, 4]);
    expect(requested).toEqual([0, 1]);
  });

  it('reads N pages in order and stops at the last one', async () => {
    const { fetchPage, requested } = catalogOf(10, 2);

    expect(await collect(loadAllCatalogPages(fetchPage))).toEqual([0, 1, 2, 3, 4, 5, 6, 7, 8, 9]);
    expect(requested).toEqual([0, 1, 2, 3, 4]);
  });

  it('stops at the page that fails and passes its error on', async () => {
    const requested: number[] = [];
    const failing = loadAllCatalogPages<number>(page => {
      requested.push(page);
      return page === 0
        ? of({ content: [1], page: { number: 0, size: 1, totalElements: 3, totalPages: 3 } })
        : throwError(() => new Error('boom'));
    });

    await expect(collect(failing)).rejects.toThrow('boom');
    expect(requested).toEqual([0, 1]);
  });

  it('cancels the active page and requests no more once the subscriber leaves', () => {
    const requested: number[] = [];
    const cancelled: number[] = [];
    const pages = new Map<number, Subject<SpringPagedModel<number>>>();
    const walk = loadAllCatalogPages<number>(page =>
      defer(() => {
        requested.push(page);
        const response = new Subject<SpringPagedModel<number>>();
        pages.set(page, response);
        return response.pipe(finalize(() => cancelled.push(page)));
      }),
    );

    const subscription = walk.subscribe();
    pages.get(0)!.next({
      content: [0],
      page: { number: 0, size: 1, totalElements: 3, totalPages: 3 },
    });
    expect(requested).toEqual([0, 1]);

    subscription.unsubscribe();
    pages.get(1)!.next({
      content: [1],
      page: { number: 1, size: 1, totalElements: 3, totalPages: 3 },
    });

    expect(cancelled).toContain(1);
    expect(requested).toEqual([0, 1]);
  });
});

describe('lastLoaded', () => {
  function fakeResource(): {
    resource: Resource<string | undefined>;
    value: ReturnType<typeof signal<string | undefined>>;
    error: ReturnType<typeof signal<unknown>>;
  } {
    const value = signal<string | undefined>(undefined);
    const error = signal<unknown>(undefined);
    const resource = {
      value,
      error,
      hasValue: () => value() !== undefined && !error(),
    } as unknown as Resource<string | undefined>;
    return { resource, value, error };
  }

  it('keeps the last value while the next one loads', () => {
    const { resource, value } = fakeResource();
    const kept = TestBed.runInInjectionContext(() => lastLoaded(resource, () => 'c-1'));

    value.set('page 1');
    expect(kept()).toBe('page 1');

    value.set(undefined);
    expect(kept()).toBe('page 1');

    value.set('page 2');
    expect(kept()).toBe('page 2');
  });

  it('starts over when the scope changes', () => {
    const { resource, value } = fakeResource();
    const scope = signal('c-1');
    const kept = TestBed.runInInjectionContext(() => lastLoaded(resource, scope));
    value.set('course 1');
    expect(kept()).toBe('course 1');

    scope.set('c-2');
    value.set(undefined);

    expect(kept()).toBeUndefined();
  });

  it('drops the value when the request fails', () => {
    const { resource, value, error } = fakeResource();
    const kept = TestBed.runInInjectionContext(() => lastLoaded(resource, () => 'c-1'));
    value.set('page 1');
    expect(kept()).toBe('page 1');

    value.set(undefined);
    error.set(new Error('boom'));

    expect(kept()).toBeUndefined();
  });
});

describe('debouncedTerm', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('applies the trimmed term once the typing stops', () => {
    const typed = signal('');
    const applied = TestBed.runInInjectionContext(() => debouncedTerm(typed));
    TestBed.tick();

    typed.set('es');
    TestBed.tick();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
    typed.set(' esc ');
    TestBed.tick();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
    expect(applied()).toBe('');

    vi.advanceTimersByTime(1);
    expect(applied()).toBe('esc');
  });

  it('applies a cleared term at once', () => {
    const typed = signal('esc');
    const applied = TestBed.runInInjectionContext(() => debouncedTerm(typed));
    TestBed.tick();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    expect(applied()).toBe('esc');

    typed.set('');
    TestBed.tick();

    expect(applied()).toBe('');
  });
});

describe('clampToLastPage', () => {
  it('pulls the page back to the last one that exists', () => {
    const page = signal(3);
    const total = signal<number | undefined>(undefined);
    TestBed.runInInjectionContext(() => clampToLastPage(page, total, () => 10));
    TestBed.tick();
    expect(page()).toBe(3);

    total.set(21);
    TestBed.tick();

    expect(page()).toBe(2);
  });

  it('leaves a page that exists, and an empty list goes to the first page', () => {
    const page = signal(1);
    const total = signal<number | undefined>(15);
    TestBed.runInInjectionContext(() => clampToLastPage(page, total, () => 10));
    TestBed.tick();
    expect(page()).toBe(1);

    total.set(0);
    TestBed.tick();

    expect(page()).toBe(0);
  });
});
