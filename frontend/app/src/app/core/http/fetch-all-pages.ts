import { EMPTY, Observable, defer, expand, last, map } from 'rxjs';

/** Largest `size` the users-service directory accepts (`GET /api/users`, 1..100). */
export const MAX_DIRECTORY_PAGE_SIZE = 100;

/** The slice of a page envelope needed to walk it; the case converter has made keys camelCase. */
export interface PageSlice<T> {
  readonly items: readonly T[];
  readonly totalPages: number;
}

/**
 * Reads a whole paged collection by requesting pages 0..totalPages-1 one after another.
 * Use it only where the screen really needs every row (client-side sort or filter); a screen
 * that can show one page should ask the server for that page instead.
 *
 * @param fetchPage requests one 0-based page
 * @returns every row, in page order
 */
export function fetchAllPages<T>(
  fetchPage: (page: number) => Observable<PageSlice<T>>,
): Observable<T[]> {
  return defer(() => {
    // One array is filled page after page, so the work stays linear in the number of rows.
    const rows: T[] = [];
    let loaded = 0;
    return fetchPage(0).pipe(
      expand(slice => {
        rows.push(...slice.items);
        loaded += 1;
        return loaded >= slice.totalPages ? EMPTY : fetchPage(loaded);
      }),
      last(),
      map(() => rows),
    );
  });
}
