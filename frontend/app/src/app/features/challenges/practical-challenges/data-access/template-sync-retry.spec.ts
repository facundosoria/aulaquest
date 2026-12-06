import { HttpErrorResponse } from '@angular/common/http';
import { Observable, firstValueFrom, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  TEMPLATE_SYNC_RETRY_BUDGET_MS,
  isRepeatableSaveFailure,
  repeatSameSave,
} from './template-sync-retry';
import { WriteHttpError } from './write-http-error';

const failure = (
  status: number,
  extra: { code?: string; retryAfter?: string } = {},
): WriteHttpError =>
  new WriteHttpError(status, 'failed', {
    code: extra.code,
    type: undefined,
    title: undefined,
    detail: undefined,
    retryAfter: extra.retryAfter,
  });

const inFlight = (retryAfter?: string): WriteHttpError =>
  failure(409, { code: 'PRACTICAL_TEMPLATE_OPERATION_IN_FLIGHT', retryAfter });

/** Runs the save against scripted answers and returns the call count and the settled result. */
function run(
  answers: readonly (Observable<string> | WriteHttpError)[],
  budgetMs?: number,
): { calls: () => number; result: Promise<string> } {
  let calls = 0;
  const send = (): Observable<string> => {
    const answer = answers[Math.min(calls, answers.length - 1)];
    calls += 1;
    return answer instanceof WriteHttpError ? throwError(() => answer) : answer;
  };
  return { calls: () => calls, result: firstValueFrom(repeatSameSave(send, budgetMs)) };
}

describe('repeatSameSave', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('repeats after a 504 and returns the first success', async () => {
    const { calls, result } = run([failure(504), of('saved')]);
    await vi.advanceTimersByTimeAsync(1_000);
    await expect(result).resolves.toBe('saved');
    expect(calls()).toBe(2);
  });

  it('never repeats a final answer such as a payload mismatch or a 400', async () => {
    for (const error of [
      failure(409, { code: 'PRACTICAL_TEMPLATE_OPERATION_PAYLOAD_MISMATCH' }),
      failure(400),
    ]) {
      const { calls, result } = run([error]);
      const settled = expect(result).rejects.toBe(error);
      await vi.advanceTimersByTimeAsync(120_000);
      await settled;
      expect(calls()).toBe(1);
    }
  });

  it('stops once the waits would pass the budget and surfaces the last failure', async () => {
    const last = failure(503);
    const { calls, result } = run([last], 5_000);
    const settled = expect(result).rejects.toBe(last);
    await vi.advanceTimersByTimeAsync(60_000);
    await settled;
    // Waits of 1 s and 2 s fit in 5 s; the next 4 s one does not.
    expect(calls()).toBe(3);
  });

  it('spends at most the default budget of 60 s waiting', async () => {
    expect(TEMPLATE_SYNC_RETRY_BUDGET_MS).toBe(60_000);
    const { result } = run([failure(503)]);
    const settled = expect(result).rejects.toMatchObject({ status: 503 });
    await vi.advanceTimersByTimeAsync(TEMPLATE_SYNC_RETRY_BUDGET_MS);
    await settled;
  });

  describe('Retry-After', () => {
    it('waits the seconds the backend asked for', async () => {
      const { calls, result } = run([inFlight('5'), of('saved')]);
      await vi.advanceTimersByTimeAsync(4_900);
      expect(calls()).toBe(1);
      await vi.advanceTimersByTimeAsync(200);
      await expect(result).resolves.toBe('saved');
    });

    it('raises a value below 0.5 s to 0.5 s', async () => {
      const { calls, result } = run([inFlight('0.1'), of('saved')]);
      await vi.advanceTimersByTimeAsync(400);
      expect(calls()).toBe(1);
      await vi.advanceTimersByTimeAsync(200);
      await expect(result).resolves.toBe('saved');
    });

    it('caps a value above 30 s at 30 s', async () => {
      const { calls, result } = run([inFlight('120'), of('saved')]);
      await vi.advanceTimersByTimeAsync(29_900);
      expect(calls()).toBe(1);
      await vi.advanceTimersByTimeAsync(200);
      await expect(result).resolves.toBe('saved');
    });

    it('ignores a non numeric value and uses the in-flight wait of 3 s', async () => {
      const { calls, result } = run([inFlight('Wed, 21 Oct 2026 07:28:00 GMT'), of('saved')]);
      await vi.advanceTimersByTimeAsync(2_900);
      expect(calls()).toBe(1);
      await vi.advanceTimersByTimeAsync(200);
      await expect(result).resolves.toBe('saved');
    });

    it('ignores a non numeric value on a gateway failure and uses the 1 s backoff', async () => {
      const { calls, result } = run([failure(503, { retryAfter: 'soon' }), of('saved')]);
      await vi.advanceTimersByTimeAsync(900);
      expect(calls()).toBe(1);
      await vi.advanceTimersByTimeAsync(200);
      await expect(result).resolves.toBe('saved');
    });
  });

  it('repeats a failed continuation attempt inside the 202 flow when called for it', async () => {
    // The service calls repeatSameSave twice: the continuation is its own bounded series.
    const first = run([of('pending')]);
    await expect(first.result).resolves.toBe('pending');
    const continuation = run([failure(504), failure(0), of('saved')]);
    await vi.advanceTimersByTimeAsync(10_000);
    await expect(continuation.result).resolves.toBe('saved');
    expect(continuation.calls()).toBe(3);
  });

  it('tells the caller each time it starts waiting', async () => {
    const onRepeat = vi.fn();
    let calls = 0;
    const result = firstValueFrom(
      repeatSameSave(
        () => (calls++ < 2 ? throwError(() => failure(503)) : of('saved')),
        TEMPLATE_SYNC_RETRY_BUDGET_MS,
        onRepeat,
      ),
    );
    await vi.advanceTimersByTimeAsync(10_000);
    await result;
    expect(onRepeat).toHaveBeenCalledTimes(2);
  });
});

describe('isRepeatableSaveFailure', () => {
  it.each([0, 503, 504])('repeats status %i', status => {
    expect(isRepeatableSaveFailure(failure(status))).toBe(true);
  });

  it('repeats an in-flight answer, also when only its problem type says so', () => {
    expect(isRepeatableSaveFailure(inFlight())).toBe(true);
    expect(
      isRepeatableSaveFailure(
        new WriteHttpError(409, 'x', {
          type: 'https://tpi.utn.frc/errors/template-operation-in-flight',
          title: undefined,
          detail: undefined,
          retryAfter: undefined,
        }),
      ),
    ).toBe(true);
  });

  it('does not repeat other conflicts, client errors or foreign errors', () => {
    expect(isRepeatableSaveFailure(failure(409))).toBe(false);
    expect(isRepeatableSaveFailure(failure(500))).toBe(false);
    expect(isRepeatableSaveFailure(new HttpErrorResponse({ status: 503 }))).toBe(false);
  });
});
