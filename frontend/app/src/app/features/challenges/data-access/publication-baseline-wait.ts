import {
  Observable,
  catchError,
  defer,
  finalize,
  of,
  switchMap,
  throwError,
  timeout,
  timer,
} from 'rxjs';

import { PublicationFreezeRejectedError } from './publication-freeze-rejected.error';

/** Diagnostic of a freeze refused only because the baseline of the content is still running. */
export const BASELINE_NOT_READY = 'BASELINE_NOT_READY';

/** State of the last baseline run of a bug-fixing or refactoring challenge, as the practical service reports it. */
export type PublicationBaselineStatus = 'PENDING' | 'READY' | 'INVALID' | 'FAILED';

/** Which baseline a challenge has: the run against the original code differs in meaning between both. */
export type PublicationBaselineModality = 'BUG_FIXING' | 'REFACTORING';

/** One read of the baseline: its modality and the state of its last run. */
export interface PublicationBaselineReading {
  readonly modality: PublicationBaselineModality;
  readonly status: PublicationBaselineStatus;
}

/**
 * The baseline ended in a state that waiting cannot fix: the content must change before it can be published. The
 * modality is kept because an `INVALID` run means opposite things: in bug fixing no private test detects the bug,
 * in refactoring the starter does not pass its regression tests.
 */
export class PublicationBaselineUnusableError extends Error {
  constructor(
    readonly baselineStatus: 'INVALID' | 'FAILED',
    readonly modality: PublicationBaselineModality,
  ) {
    super(`The ${modality} baseline of the content ended ${baselineStatus}`);
    this.name = 'PublicationBaselineUnusableError';
  }
}

/** How long and how often the publication waits for the baseline. */
export interface BaselineWaitOptions {
  /** Pause between two freeze attempts, in milliseconds. */
  readonly pollMs: number;
  /** Time after which the last refusal is told, in milliseconds; it also bounds every request of the wait. */
  readonly timeoutMs: number;
  /** Clock, replaceable in tests. */
  readonly now?: () => number;
}

/**
 * Whether a freeze refusal only asks to wait: every diagnostic is `BASELINE_NOT_READY`. A refusal that also
 * names something the teacher must fix is told at once, since waiting would not change it.
 * @param error what the freeze request failed with
 * @returns true when waiting for the baseline can make the freeze succeed
 */
export function waitsForBaseline(error: unknown): boolean {
  return (
    error instanceof PublicationFreezeRejectedError &&
    error.diagnostics.length > 0 &&
    error.diagnostics.every(code => code === BASELINE_NOT_READY)
  );
}

/**
 * Freezes a publication, waiting for the baseline of a bug-fixing or refactoring challenge when the practical
 * service refuses because that run is still going (#2951). Saving the content starts the run and it takes a few
 * seconds, so a publication asked right after the save would otherwise always fail once.
 *
 * Each attempt is a new freeze request (the engine replays the stored answer of a repeated operation id). While
 * the refusal only asks to wait, the baseline is read: a run that ended `INVALID` or `FAILED` stops the wait with
 * {@link PublicationBaselineUnusableError}; otherwise the freeze is asked again after `pollMs`, until `timeoutMs`,
 * when the last refusal is told. A baseline that cannot be read never stops the wait on its own.
 *
 * The limit is a guarantee: every request made during the wait is cut when the time is up, so a hung request
 * cannot keep the publication waiting. A cut freeze tells the last refusal, or the timeout when there was none.
 * @param freeze one freeze request
 * @param readBaseline the last baseline run, or null when it cannot be told
 * @param options pause, limit and clock
 * @param onWaiting told true when the wait starts and false when it ends, however it ends
 * @returns completes when the publication is frozen; fails with the reason otherwise
 */
export function freezeWhenBaselineReady(
  freeze: () => Observable<void>,
  readBaseline: () => Observable<PublicationBaselineReading | null>,
  options: BaselineWaitOptions,
  onWaiting: (waiting: boolean) => void = () => undefined,
): Observable<void> {
  const now = options.now ?? Date.now;
  return defer(() => {
    const deadline = now() + options.timeoutMs;
    const remaining = (): number => Math.max(deadline - now(), 1);
    let waiting = false;
    let lastRefusal: unknown = null;
    const attempt = (): Observable<void> =>
      defer(freeze).pipe(
        timeout({
          first: remaining(),
          with: () =>
            throwError(() => lastRefusal ?? new Error('The publication freeze timed out')),
        }),
        catchError((error: unknown) => {
          if (!waitsForBaseline(error) || now() >= deadline) return throwError(() => error);
          lastRefusal = error;
          if (!waiting) {
            waiting = true;
            onWaiting(true);
          }
          return readBaseline().pipe(
            // A read never takes longer than one poll, so a hung one does not hold the next freeze back.
            timeout({ first: Math.min(remaining(), options.pollMs), with: () => of(null) }),
            catchError(() => of(null)),
            switchMap(reading => {
              const status = reading?.status;
              return reading && (status === 'INVALID' || status === 'FAILED')
                ? throwError(() => new PublicationBaselineUnusableError(status, reading.modality))
                : timer(options.pollMs).pipe(switchMap(attempt));
            }),
          );
        }),
      );
    return attempt().pipe(
      finalize(() => {
        if (waiting) onWaiting(false);
      }),
    );
  });
}
