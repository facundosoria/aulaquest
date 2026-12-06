import {
  EmptyError,
  TimeoutError,
  catchError,
  exhaustMap,
  last,
  of,
  retry,
  take,
  takeUntil,
  takeWhile,
  throwError,
  timeout,
  timer,
  type Observable,
} from 'rxjs';

/** Defaults of the asynchronous job polling. */
const DEFAULT_INTERVAL_MS = 1000;
const DEFAULT_MAX_POLLS = 120;
const DEFAULT_QUERY_TIMEOUT_MS = 30_000;
const DEFAULT_RETRY_COUNT = 2;
const DEFAULT_RETRY_DELAY_MS = 1000;

/** Options of {@link pollUntil}. */
export interface PollOptions<T> {
  /** Time between polls. */
  readonly intervalMs?: number;
  /** Maximum number of poll answers before completing with the last one (which may still be pending). */
  readonly maxPolls?: number;
  /** Real-time deadline of the whole poll. Defaults to `intervalMs * maxPolls`. */
  readonly timeoutMs?: number;
  /** One query stuck for longer than this is abandoned: the poll ends with `timeoutValue`. */
  readonly queryTimeoutMs?: number;
  /** Pending value emitted when the deadline wins before any answer, so the caller can report it. */
  readonly timeoutValue: () => T;
  /** Retries of one failed poll (a 503 or a network cut, for instance). */
  readonly retryCount?: number;
  /** Delay between retries of a failed poll. */
  readonly retryDelayMs?: number;
}

/**
 * Polls a resource until it leaves the pending state.
 *
 * - `exhaustMap` ignores a tick while the previous request is still in flight, so a slow backend is
 *   not cancelled by the next tick.
 * - Each request retries transient failures a couple of times (5xx and network cuts), never 4xx.
 * - `timeoutMs` is a real-time deadline, independent of how many answers arrived: a job that stays
 *   pending ends there with `timeoutValue()`. `queryTimeoutMs` abandons a single query that never
 *   answers, so a hung request cannot outlive the deadline.
 * - It completes with the first non-pending value, with the last pending one when `maxPolls` is
 *   reached, or with `timeoutValue()` when the deadline or a query timeout wins.
 *
 * @param fetch one poll
 * @param isPending whether the value is still pending
 * @param options polling options
 * @returns the terminal value, or a pending one on timeout
 */
export function pollUntil<T>(
  fetch: () => Observable<T>,
  isPending: (value: T) => boolean,
  options: PollOptions<T>,
): Observable<T> {
  const intervalMs = options.intervalMs ?? DEFAULT_INTERVAL_MS;
  const maxPolls = options.maxPolls ?? DEFAULT_MAX_POLLS;
  const timeoutMs = options.timeoutMs ?? intervalMs * maxPolls;
  const queryTimeoutMs = options.queryTimeoutMs ?? DEFAULT_QUERY_TIMEOUT_MS;
  return timer(0, intervalMs).pipe(
    exhaustMap(() =>
      fetch().pipe(
        timeout({ each: queryTimeoutMs }),
        retry({
          count: options.retryCount ?? DEFAULT_RETRY_COUNT,
          delay: (error: unknown) =>
            isTransient(error)
              ? timer(options.retryDelayMs ?? DEFAULT_RETRY_DELAY_MS)
              : throwError(() => error),
        }),
      ),
    ),
    takeWhile(isPending, true),
    take(maxPolls),
    takeUntil(timer(timeoutMs)),
    last(),
    catchError((error: unknown) =>
      error instanceof EmptyError || error instanceof TimeoutError
        ? of(options.timeoutValue())
        : throwError(() => error),
    ),
  );
}

/** A 5xx or a network cut is worth retrying; a 4xx is the answer, not a glitch. */
function isTransient(error: unknown): boolean {
  const status = statusOf(error);
  return status === 0 || (status !== null && status >= 500);
}

/** HTTP status of an `HttpErrorResponse`-shaped error, if it carries one. */
function statusOf(error: unknown): number | null {
  if (typeof error !== 'object' || error === null || !('status' in error)) return null;
  const status = (error as { status?: unknown }).status;
  return typeof status === 'number' ? status : null;
}
