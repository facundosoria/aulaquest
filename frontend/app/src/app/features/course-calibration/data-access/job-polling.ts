import {
  defer,
  EMPTY,
  expand,
  Observable,
  retry,
  switchMap,
  takeWhile,
  throwError,
  timer,
} from 'rxjs';

import { failureAnswer, nextPollDelay } from './calibration.models';
import { AssistJobStatus, RubricAssistJob } from './rubric-authoring.models';

/** Failures in a row a job survives before the poll gives up on the connection. */
export const MAX_POLL_FAILURES = 5;

/** @returns whether a job will not change any more */
export const isFinishedJob = (status: AssistJobStatus): boolean =>
  status === 'COMPLETED' || status === 'FAILED';

/**
 * @param failure a failed request
 * @returns whether it says nothing about the job: no connection, a timeout, too many requests or a
 *   server error. The job may well be running; only a 4xx answer speaks about the job itself.
 */
export function isTransientFailure(failure: unknown): boolean {
  const status = failureAnswer(failure)?.status;
  return (
    status !== undefined && (status === 0 || status === 408 || status === 429 || status >= 500)
  );
}

/**
 * Follows a job until it finishes: asks right away, then every 3 s during the first minute and
 * every 10 s after that. Emits every answer, the finished one last, and completes. A job takes
 * minutes, so a passing failure is asked again at the same pace instead of ending the wait.
 *
 * @param read asks the server for the job once
 * @param clock the current time in milliseconds (replaceable in specs)
 */
export function pollJob<R>(
  read: () => Observable<RubricAssistJob<R>>,
  clock: () => number = Date.now,
): Observable<RubricAssistJob<R>> {
  const started = clock();
  const readPatiently = (): Observable<RubricAssistJob<R>> =>
    defer(read).pipe(
      retry({
        count: MAX_POLL_FAILURES,
        delay: (failure: unknown) =>
          isTransientFailure(failure)
            ? timer(nextPollDelay(clock() - started))
            : throwError(() => failure),
      }),
    );
  return readPatiently().pipe(
    expand(job =>
      isFinishedJob(job.status)
        ? EMPTY
        : timer(nextPollDelay(clock() - started)).pipe(switchMap(readPatiently)),
    ),
    takeWhile(job => !isFinishedJob(job.status), true),
  );
}
