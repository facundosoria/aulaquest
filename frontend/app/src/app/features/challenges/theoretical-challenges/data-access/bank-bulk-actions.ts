import { Observable, from, of } from 'rxjs';
import { catchError, map, mergeMap, tap, toArray } from 'rxjs/operators';

/** Calls running at once in a bulk action: enough to be quick, few enough not to flood the service. */
export const BULK_CONCURRENCY = 4;

/** The most questions «select all that match the filter» takes, which is also what export allows. */
export const BULK_SELECTION_CAP = 200;

/** The result of one call of a bulk action. */
export type BulkOutcome = { id: number; ok: true } | { id: number; ok: false; error: unknown };

/** What a bulk category action does to the set of categories of a question. */
export type BulkCategoryMode = 'add' | 'remove';

/**
 * The whole set of categories a question must end up in, or null when it already is in the target
 * state and no call is needed.
 * @param current the ids of the categories the question has now
 * @param categoryId the category to add or take out
 * @param mode whether to add it or remove it
 * @returns the final set, or null when there is nothing to change
 */
export const categoriesAfter = (
  current: readonly number[],
  categoryId: number,
  mode: BulkCategoryMode,
): number[] | null => {
  const has = current.includes(categoryId);
  if (mode === 'add') return has ? null : [...current, categoryId];
  return has ? current.filter(id => id !== categoryId) : null;
};

/**
 * Runs one call per id, a few at a time. It never fails: each error becomes an outcome, so one
 * refused question does not stop the others.
 * @param ids the questions to act on
 * @param task the call for one question
 * @param onProgress told how many calls are done after each one, failed or not
 * @returns the outcome of every id, once all of them finished
 */
export const runBulk = (
  ids: readonly number[],
  task: (id: number) => Observable<unknown>,
  onProgress?: (done: number, total: number) => void,
): Observable<BulkOutcome[]> => {
  let done = 0;
  return from(ids).pipe(
    mergeMap(
      (id): Observable<BulkOutcome> =>
        task(id).pipe(
          // A call that finishes without a value (a DELETE) is still a success.
          toArray(),
          map((): BulkOutcome => ({ id, ok: true })),
          catchError(error => of<BulkOutcome>({ id, ok: false, error })),
        ),
      BULK_CONCURRENCY,
    ),
    tap(() => onProgress?.(++done, ids.length)),
    toArray(),
  );
};

/**
 * Groups the failed outcomes by the reason they give.
 * @param outcomes the outcomes of a bulk action
 * @param reasonOf the sentence that explains one error
 * @returns one group per reason, in the order they first appear
 */
export const groupFailures = (
  outcomes: readonly BulkOutcome[],
  reasonOf: (error: unknown) => string,
): { reason: string; ids: number[] }[] => {
  const groups = new Map<string, number[]>();
  for (const outcome of outcomes) {
    if (outcome.ok) continue;
    const reason = reasonOf(outcome.error);
    groups.set(reason, [...(groups.get(reason) ?? []), outcome.id]);
  }
  return [...groups].map(([reason, ids]) => ({ reason, ids }));
};
