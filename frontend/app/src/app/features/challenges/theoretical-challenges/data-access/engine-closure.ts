import { EMPTY, Observable, catchError, exhaustMap, take, takeWhile, timer } from 'rxjs';

import { AttemptResult } from './student-attempt.models';

/** HU102: how often the page asks for the result while the engine closes the attempt. */
export const ENGINE_CLOSE_POLL_MS = 5000;

/**
 * HU102: how many times it asks before giving up (3 minutes). The engine closes the attempt
 * about 30 seconds after the deadline; the student can always reload afterwards.
 */
export const ENGINE_CLOSE_POLL_LIMIT = 36;

/**
 * HU102: whether the engine already closed the attempt at time up: submitted with what was saved
 * (SUBMIT) or closed without a submission (CLOSE).
 * @param result the attempt's result
 * @returns true once it is no longer open
 */
export const isClosedByEngine = (result: AttemptResult): boolean =>
  result.submitted || result.status === 'CLOSED_BY_ENGINE';

/**
 * HU102: asks for the result every few seconds until the engine closes the attempt, and emits
 * every answer, the closing one last. A failed request is skipped and the next one tries again.
 * A request slower than the interval is not cancelled: the ticks wait for it (`exhaustMap`), so
 * a busy backend at the deadline still answers. It completes when the engine closed the attempt
 * or after {@link ENGINE_CLOSE_POLL_LIMIT} tries, still open.
 *
 * A polling with a limit that stops on a state is not a resource the page reads, so it is not an
 * `httpResource`: the page subscribes once and cancels it when the attempt changes.
 * @param fetchResult reads the attempt's result once
 * @returns the results until the closure
 */
export function pollEngineClosure(
  fetchResult: () => Observable<AttemptResult>,
): Observable<AttemptResult> {
  return timer(0, ENGINE_CLOSE_POLL_MS).pipe(
    take(ENGINE_CLOSE_POLL_LIMIT),
    exhaustMap(() => fetchResult().pipe(catchError(() => EMPTY))),
    takeWhile(result => !isClosedByEngine(result), true),
  );
}
