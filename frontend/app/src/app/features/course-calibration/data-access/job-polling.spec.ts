import { HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom, Observable, of, throwError, toArray } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { isTransientFailure, MAX_POLL_FAILURES, pollJob } from './job-polling';
import { RubricAssistJob } from './rubric-authoring.models';

describe('job polling', () => {
  afterEach(() => vi.useRealTimers());

  const job = (status: RubricAssistJob['status']): RubricAssistJob => ({
    id: 'j1',
    status,
    attempts: 0,
  });

  it('asks until the job finishes, 3 s apart during the first minute', async () => {
    vi.useFakeTimers();
    const answers = [job('QUEUED'), job('RUNNING'), job('COMPLETED'), job('COMPLETED')];
    const read = vi.fn(() => of(answers.shift()!));
    const seen = firstValueFrom(pollJob(read).pipe(toArray()));
    await vi.advanceTimersByTimeAsync(2_999);
    expect(read).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(read).toHaveBeenCalledTimes(2);
    await vi.advanceTimersByTimeAsync(3_000);
    expect((await seen).map(item => item.status)).toEqual(['QUEUED', 'RUNNING', 'COMPLETED']);
    expect(read).toHaveBeenCalledTimes(3);
  });

  it('waits 10 s once the first minute has passed', async () => {
    vi.useFakeTimers();
    let now = 0;
    const read = vi.fn((): Observable<RubricAssistJob> =>
      of(job(now > 60_000 ? 'FAILED' : 'RUNNING')),
    );
    const done = firstValueFrom(pollJob(read, () => now).pipe(toArray()));
    now = 61_000;
    await vi.advanceTimersByTimeAsync(3_000);
    expect(read).toHaveBeenCalledTimes(2);
    expect((await done).at(-1)?.status).toBe('FAILED');
  });

  const failing = (status: number): Observable<never> =>
    throwError(() => new HttpErrorResponse({ status }));

  it('keeps asking through a passing failure', async () => {
    vi.useFakeTimers();
    const read = vi
      .fn((): Observable<RubricAssistJob> => of(job('COMPLETED')))
      .mockReturnValueOnce(of(job('RUNNING')))
      .mockReturnValueOnce(failing(503))
      .mockReturnValueOnce(failing(0));
    const seen = firstValueFrom(pollJob(read).pipe(toArray()));
    await vi.runAllTimersAsync();
    expect((await seen).map(item => item.status)).toEqual(['RUNNING', 'COMPLETED']);
    expect(read).toHaveBeenCalledTimes(4);
  });

  it('gives up after too many failures in a row, and at once on a 4xx', async () => {
    vi.useFakeTimers();
    const down = vi.fn((): Observable<RubricAssistJob> => failing(502));
    const outcome = firstValueFrom(pollJob(down)).catch((failure: unknown) => failure);
    await vi.runAllTimersAsync();
    expect(isTransientFailure(await outcome)).toBe(true);
    expect(down).toHaveBeenCalledTimes(MAX_POLL_FAILURES + 1);

    const gone = vi.fn((): Observable<RubricAssistJob> => failing(404));
    const answer = firstValueFrom(pollJob(gone)).catch((failure: unknown) => failure);
    await vi.runAllTimersAsync();
    expect(isTransientFailure(await answer)).toBe(false);
    expect(gone).toHaveBeenCalledTimes(1);
  });
});
