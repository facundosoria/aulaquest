import {
  Observable,
  catchError,
  exhaustMap,
  of,
  reduce,
  take,
  takeWhile,
  timeout,
  timer,
} from 'rxjs';

/** How often the settlement asks Motor and Accounting again while it waits for them. */
export const SETTLEMENT_RETRY_MS = 1000;

/** How long one read (a Motor call, or the coins and lives calls together) may take before it fails. */
export const SETTLEMENT_READ_TIMEOUT_MS = 4000;

/** How long each wait lasts at most: first for the correction, then for its movements. */
export const SETTLEMENT_WINDOW_MS = 15_000;

/** Asks made in one wait: one at once and then one per retry, all inside the window. */
export const SETTLEMENT_ASKS = SETTLEMENT_WINDOW_MS / SETTLEMENT_RETRY_MS + 1;

/**
 * Asks `read` every {@link SETTLEMENT_RETRY_MS} until `isDone` accepts an answer, at most
 * {@link SETTLEMENT_ASKS} times. Emits nothing but the last answer: the accepted one, or the
 * last one read when the window ends (`undefined` when no ask answered). A request that does not answer
 * within {@link SETTLEMENT_READ_TIMEOUT_MS} is cancelled and counts as a failed ask: `exhaustMap` would
 * otherwise wait for it and the window announced to the student would stretch for as long as Motor or
 * Accounting hang.
 * @param read   one request; `undefined` when it failed
 * @param isDone whether an answer is the final one
 * @returns the final answer, or the last one read
 */
export function pollUntil<T>(
  read: Observable<T | undefined>,
  isDone: (value: T) => boolean,
): Observable<T | undefined> {
  return timer(0, SETTLEMENT_RETRY_MS).pipe(
    take(SETTLEMENT_ASKS),
    exhaustMap(() =>
      read.pipe(
        timeout(SETTLEMENT_READ_TIMEOUT_MS),
        catchError(() => of(undefined)),
      ),
    ),
    takeWhile(value => value === undefined || !isDone(value), true),
    reduce<T | undefined, T | undefined>((_last, value) => value, undefined),
  );
}
