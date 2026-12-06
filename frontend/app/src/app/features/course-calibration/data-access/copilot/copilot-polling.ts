import { InjectionToken } from '@angular/core';
import { concat, defer, Observable, of, retry, switchMap, throwError, timer } from 'rxjs';

import { isTransientFailure, MAX_POLL_FAILURES } from '../job-polling';
import { CopilotApi } from './copilot-api';
import { SessionView, TurnAnswer, TurnView } from './copilot.models';

/** Pace of the first 20 s: every second. */
export const POLL_FAST_WINDOW_MS = 20_000;
/** Pace from 20 s to 60 s: every two seconds. */
export const POLL_MEDIUM_WINDOW_MS = 60_000;
/** Cap of the wait: past it the poll stops and says the turn is still thinking. */
export const POLL_CAP_MS = 180_000;

/**
 * @param elapsedMs the time since the poll started
 * @returns the delay before the next read: 1 s, then 2 s, then 5 s
 */
export function pollDelayMs(elapsedMs: number): number {
  if (elapsedMs < POLL_FAST_WINDOW_MS) return 1_000;
  if (elapsedMs < POLL_MEDIUM_WINDOW_MS) return 2_000;
  return 5_000;
}

/** The clock of the poll in milliseconds. Provided so specs can drive time by hand. */
export const COPILOT_POLL_CLOCK = new InjectionToken<() => number>('COPILOT_POLL_CLOCK', {
  providedIn: 'root',
  factory: (): (() => number) => Date.now,
});

/** What the poll emits: every answer until the turn ends, or the cap is reached. */
export type TurnPollState =
  /** The turn is still PENDING or RUNNING; `turn.phase` says what it is doing. */
  | { kind: 'progress'; turn: TurnView }
  /** SUCCEEDED or FAILED: `session` is the state after the turn (null only if the server omits it). */
  | { kind: 'finished'; turn: TurnView; session: SessionView | null }
  /** The cap passed and the turn has not finished. Not an error: the teacher can wait or retry. */
  | { kind: 'still_thinking'; turn: TurnView };

export interface TurnPollOptions {
  /** The current time in milliseconds (replaceable in specs). */
  clock?: () => number;
}

/** The part of the API the poll uses (the store passes the whole client). */
export type TurnReader = Pick<CopilotApi, 'turn'>;

/**
 * Follows a copilot turn until it ends. Reads right away, then every 1 s for the first 20 s, every
 * 2 s until 60 s and every 5 s until the 3-minute cap. A passing failure (no answer, 5xx, 408, 429)
 * is read again at the same pace, up to `MAX_POLL_FAILURES` in a row, and then the poll fails. A
 * 4xx answer fails at once. Past the cap the poll does not fail: it emits `still_thinking` and
 * completes, so the screen can offer to wait or retry.
 *
 * Does not touch `pollJob`: that poll belongs to rubric jobs, which take minutes at another pace.
 *
 * @param api the client that reads the turn
 * @param courseId the course of the session
 * @param sessionId the session of the turn
 * @param turnId the turn to follow
 * @param options the clock (replaceable in specs)
 */
export function pollTurn(
  api: TurnReader,
  courseId: string,
  sessionId: string,
  turnId: string,
  options: TurnPollOptions = {},
): Observable<TurnPollState> {
  const clock = options.clock ?? Date.now;
  const started = clock();
  const elapsed = (): number => clock() - started;

  const readPatiently = (): Observable<TurnAnswer> =>
    defer(() => api.turn(courseId, sessionId, turnId)).pipe(
      retry({
        count: MAX_POLL_FAILURES,
        delay: (failure: unknown) =>
          isTransientFailure(failure) ? timer(pollDelayMs(elapsed())) : throwError(() => failure),
      }),
    );

  const poll = (): Observable<TurnPollState> =>
    readPatiently().pipe(
      switchMap(({ turn, session }): Observable<TurnPollState> => {
        if (turn.status === 'SUCCEEDED' || turn.status === 'FAILED') {
          return of<TurnPollState>({ kind: 'finished', turn, session });
        }
        if (elapsed() >= POLL_CAP_MS) {
          return of<TurnPollState>({ kind: 'still_thinking', turn });
        }
        return concat(
          of<TurnPollState>({ kind: 'progress', turn }),
          timer(pollDelayMs(elapsed())).pipe(switchMap(poll)),
        );
      }),
    );

  return defer(poll);
}
