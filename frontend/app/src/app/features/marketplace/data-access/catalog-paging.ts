import {
  Resource,
  Signal,
  WritableSignal,
  effect,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';

import { EMPTY, Observable, expand, reduce } from 'rxjs';

import { SpringPagedModel, lastPageIndex } from '../../../core/pagination/pagination';

/** Largest page tpi-market serves for the catalog listings; a bigger request is clamped to it. */
export const CATALOG_MAX_PAGE_SIZE = 100;

/** How long the search term must stay still before it is sent to the server. */
export const SEARCH_DEBOUNCE_MS = 300;

/**
 * Appends the query string of `query` to `url`. Undefined and empty values are left out, so an
 * unset filter never reaches the wire. Keys are sent as given: the case converter only touches
 * bodies, so the caller writes them in snake_case.
 */
export function withQuery(url: string, query: Record<string, string | number | undefined>): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== '') {
      params.set(key, String(value));
    }
  }
  const text = params.toString();
  return text ? `${url}?${text}` : url;
}

/**
 * Walks a paged catalog listing until its last page and emits every item once. For the screens
 * that need the whole catalog (find an offer by id, selectors, sales, reach), not one page.
 * An error on any page ends the walk and is the error of the result; a course without offers
 * emits an empty list.
 * Unsubscribing cancels the active request and prevents further pages; rxResource does this
 * when its params change or its owner is destroyed. There is no total timeout or page cap:
 * complete-list consumers must not receive a silently truncated catalog. Large catalogs
 * therefore require proportionally more requests and memory until the walk finishes.
 * @param fetchPage requests the zero-based `page`, with {@link CATALOG_MAX_PAGE_SIZE} items
 */
export function loadAllCatalogPages<T>(
  fetchPage: (page: number) => Observable<SpringPagedModel<T>>,
): Observable<T[]> {
  return fetchPage(0).pipe(
    expand((response, index) =>
      index + 1 < response.page.totalPages ? fetchPage(index + 1) : EMPTY,
    ),
    reduce((all, response) => all.concat(response.content), [] as T[]),
  );
}

/**
 * The last value `source` resolved, kept while the next one loads: a resource empties its value
 * when its params change, and a screen that swaps its list for skeletons on every keystroke
 * flickers and loses the focus of its search field. It starts over when `scope` changes (another
 * course) and when the request fails.
 */
export function lastLoaded<T>(
  source: Resource<T | undefined>,
  scope: () => unknown,
): Signal<T | undefined> {
  return linkedSignal<{ scope: unknown; value: T | undefined; failed: boolean }, T | undefined>({
    source: () => ({
      scope: scope(),
      value: source.hasValue() ? source.value() : undefined,
      failed: !!source.error(),
    }),
    computation: (next, previous) => {
      if (next.failed) return undefined;
      if (next.value !== undefined) return next.value;
      return previous && previous.source.scope === next.scope ? previous.value : undefined;
    },
  });
}

/**
 * The trimmed search term, a moment after the person stopped typing. Clearing the term applies at
 * once. Needs an injection context. `initial` stands in for the first term when `term` cannot be
 * read yet (it depends on a required input).
 */
export function debouncedTerm(
  term: () => string,
  delayMs = SEARCH_DEBOUNCE_MS,
  initial?: string,
): Signal<string> {
  const applied = signal(initial ?? untracked(term).trim());
  effect(onCleanup => {
    const next = term().trim();
    if (next === untracked(applied)) return;
    if (next === '') {
      applied.set('');
      return;
    }
    const timer = setTimeout(() => applied.set(next), delayMs);
    onCleanup(() => clearTimeout(timer));
  });
  return applied.asReadonly();
}

/**
 * Pulls `page` back to the last page that exists once the server says the list got shorter
 * (an offer left the filter, the page size grew). `total` is `undefined` until a response of the
 * current request is in. Needs an injection context.
 */
export function clampToLastPage(
  page: WritableSignal<number>,
  total: () => number | undefined,
  size: () => number,
): void {
  effect(() => {
    const count = total();
    if (count === undefined) return;
    const last = lastPageIndex(count, size());
    if (untracked(page) > last) {
      page.set(last);
    }
  });
}
