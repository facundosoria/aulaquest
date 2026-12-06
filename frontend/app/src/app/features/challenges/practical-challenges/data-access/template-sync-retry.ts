import { Observable, defer, retry, throwError, timer } from 'rxjs';

import { WriteHttpError } from './write-http-error';

/** Code the backend answers while a save with the same operation id is still running. */
export const TEMPLATE_OPERATION_IN_FLIGHT_CODE = 'PRACTICAL_TEMPLATE_OPERATION_IN_FLIGHT';

/** Problem type of that same answer, for responses that carry no `code`. */
const IN_FLIGHT_PROBLEM = 'template-operation-in-flight';

/** Longest total time a save keeps repeating itself before it shows the failure it got. */
export const TEMPLATE_SYNC_RETRY_BUDGET_MS = 60_000;

/** Wait between repeats when the backend gave no `Retry-After`; the last value repeats. */
const BACKOFF_MS: readonly number[] = [1_000, 2_000, 4_000, 8_000, 15_000];

/** Waiting time the backend may ask for is kept within these bounds. */
const MIN_WAIT_MS = 500;
const MAX_WAIT_MS = 30_000;

/** The save is still running under the same operation id: repeat the same request. */
function isInFlight(error: WriteHttpError): boolean {
  return (
    error.status === 409 &&
    (error.code === TEMPLATE_OPERATION_IN_FLIGHT_CODE || !!error.type?.endsWith(IN_FLIGHT_PROBLEM))
  );
}

/**
 * Whether the answer says nothing about whether the save landed, so the same request is safe to
 * repeat: a gateway that gave up (503, 504), a lost connection (status 0) or a save in flight.
 * Payload mismatches and every other 4xx are final.
 */
export function isRepeatableSaveFailure(error: unknown): error is WriteHttpError {
  return (
    error instanceof WriteHttpError &&
    (error.status === 0 || error.status === 503 || error.status === 504 || isInFlight(error))
  );
}

function waitBeforeRepeat(error: WriteHttpError, attempt: number): number {
  const seconds = Number(error.retryAfter);
  if (error.retryAfter && Number.isFinite(seconds) && seconds > 0) {
    return Math.min(Math.max(seconds * 1000, MIN_WAIT_MS), MAX_WAIT_MS);
  }
  if (isInFlight(error)) return 3_000;
  return BACKOFF_MS[Math.min(attempt - 1, BACKOFF_MS.length - 1)];
}

/**
 * Sends a save and, while the answer is one that does not tell whether it landed, sends the very
 * same request again after a bounded wait. The request must carry the same operation id on every
 * attempt: the backend then answers the stored result instead of committing twice. When the
 * waiting budget is spent the last failure is surfaced.
 * @param send builds one attempt; called again for every repeat
 * @param budgetMs longest total time spent waiting between attempts
 * @param onRepeat called each time a wait for another attempt starts
 * @returns the first successful answer, or the failure that ended the attempts
 */
export function repeatSameSave<T>(
  send: () => Observable<T>,
  budgetMs: number = TEMPLATE_SYNC_RETRY_BUDGET_MS,
  onRepeat?: () => void,
): Observable<T> {
  return defer(() => {
    let waited = 0;
    return defer(send).pipe(
      retry({
        delay: (error: unknown, attempt: number) => {
          if (!isRepeatableSaveFailure(error)) return throwError(() => error);
          const wait = waitBeforeRepeat(error, attempt);
          if (waited + wait > budgetMs) return throwError(() => error);
          waited += wait;
          onRepeat?.();
          return timer(wait);
        },
      }),
    );
  });
}
