import type { CancellationToken } from '../cancellation';
import type { Schedule } from '../ports/scheduler';

/** How a bounded wait ended: the value, the deadline, or a cancellation. */
export type Bounded<T> =
  | { readonly kind: 'value'; readonly value: T }
  | { readonly kind: 'timeout' }
  | { readonly kind: 'aborted' };

export interface BoundOptions {
  readonly ms: number;
  /** The injected timer (the core has no `setTimeout`). */
  readonly schedule: Schedule;
  /** Stops the wait as soon as it aborts. */
  readonly signal?: CancellationToken;
}

/**
 * Waits for `promise` for at most `ms` and never for longer than the token lives. A promise that
 * rejects in time rejects here; whatever it does after the wait ended is ignored (never an unhandled
 * rejection). Used wherever a collaborator that is not ours (an event sink, a probe) must not be able
 * to hold the setup hostage.
 */
export function boundedBy<T>(promise: Promise<T>, options: BoundOptions): Promise<Bounded<T>> {
  return new Promise((resolve, reject) => {
    let over = false;
    const finish = (result: Bounded<T>): void => {
      if (over) return;
      over = true;
      stopTimer();
      resolve(result);
    };
    const stopTimer = options.schedule(() => {
      finish({ kind: 'timeout' });
    }, options.ms);
    options.signal?.onAbort(() => {
      finish({ kind: 'aborted' });
    });
    promise.then(
      (value) => {
        finish({ kind: 'value', value });
      },
      (error: unknown) => {
        if (over) return;
        over = true;
        stopTimer();
        reject(error instanceof Error ? error : new Error(String(error)));
      },
    );
  });
}
