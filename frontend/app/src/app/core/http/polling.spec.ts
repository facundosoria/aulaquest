import { HttpErrorResponse } from '@angular/common/http';
import { NEVER, defer, map, of, throwError, timer, type Observable } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { pollUntil, type PollOptions } from './polling';

interface Job {
  readonly status: 'QUEUED' | 'RUNNING' | 'DONE';
}

const PENDING: Job = { status: 'QUEUED' };
const DONE: Job = { status: 'DONE' };

const options = (extra: Partial<PollOptions<Job>> = {}): PollOptions<Job> => ({
  timeoutValue: () => PENDING,
  ...extra,
});

/** Subscribes and records the value or the error, without waiting for a terminal state. */
function collecting<T>(source: Observable<T>): {
  readonly values: T[];
  readonly error: unknown;
  readonly completed: boolean;
} {
  const result = { values: [] as T[], error: null as unknown, completed: false };
  source.subscribe({
    next: (value: T) => {
      result.values.push(value);
    },
    error: (caught: unknown) => {
      result.error = caught;
    },
    complete: () => {
      result.completed = true;
    },
  });
  return result;
}

describe('pollUntil', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('completes with the first non-pending value', async () => {
    const result = collecting(
      pollUntil(
        () => of(DONE),
        job => job.status !== 'DONE',
        options(),
      ),
    );

    await vi.advanceTimersByTimeAsync(1);

    expect(result.values).toEqual([DONE]);
    expect(result.completed).toBe(true);
  });

  it('does not cancel a slow poll with the next tick', async () => {
    let calls = 0;
    const fetch = defer(() => {
      calls += 1;
      return timer(1500).pipe(map(() => DONE));
    });

    const result = collecting(
      pollUntil(
        () => fetch,
        job => job.status !== 'DONE',
        options({ intervalMs: 1000 }),
      ),
    );
    await vi.advanceTimersByTimeAsync(2600);

    expect(calls).toBe(1);
    expect(result.values).toEqual([DONE]);
  });

  it('retries a 503 and then completes', async () => {
    let calls = 0;
    const fetch = defer(() => {
      calls += 1;
      return calls === 1 ? throwError(() => new HttpErrorResponse({ status: 503 })) : of(DONE);
    });

    const result = collecting(
      pollUntil(
        () => fetch,
        job => job.status !== 'DONE',
        options(),
      ),
    );
    await vi.advanceTimersByTimeAsync(2600);

    expect(calls).toBe(2);
    expect(result.values).toEqual([DONE]);
    expect(result.completed).toBe(true);
  });

  it('does not retry a 404: it is the answer, not a glitch', async () => {
    let calls = 0;
    const fetch = defer(() => {
      calls += 1;
      return throwError(() => new HttpErrorResponse({ status: 404 }));
    });

    const result = collecting(
      pollUntil(
        () => fetch,
        job => job.status !== 'DONE',
        options(),
      ),
    );
    await vi.advanceTimersByTimeAsync(3000);

    expect(calls).toBe(1);
    expect((result.error as HttpErrorResponse).status).toBe(404);
    expect(result.completed).toBe(false);
  });

  it('ends at the real-time deadline with the last pending value', async () => {
    const result = collecting(
      pollUntil(
        () => of(PENDING),
        job => job.status !== 'DONE',
        options({ timeoutMs: 3000 }),
      ),
    );

    await vi.advanceTimersByTimeAsync(4000);

    expect(result.completed).toBe(true);
    expect(result.values.at(-1)).toEqual(PENDING);
  });

  it('ends with the pending value when the first query never answers', async () => {
    let calls = 0;
    const fetch = defer(() => {
      calls += 1;
      return NEVER;
    });

    const result = collecting(
      pollUntil(
        () => fetch,
        job => job.status !== 'DONE',
        options({ queryTimeoutMs: 1000 }),
      ),
    );
    await vi.advanceTimersByTimeAsync(1500);

    expect(calls).toBe(1);
    expect(result.values).toEqual([PENDING]);
    expect(result.completed).toBe(true);
  });
});
