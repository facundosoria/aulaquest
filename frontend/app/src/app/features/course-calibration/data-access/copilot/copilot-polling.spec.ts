import { HttpErrorResponse } from '@angular/common/http';
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import { Observable, of, throwError } from 'rxjs';

import { MAX_POLL_FAILURES } from '../job-polling';
import { TurnAnswer, TurnStatus } from './copilot.models';
import { copilotFailure, sessionView, turnView } from './copilot.testing';
import { POLL_CAP_MS, pollDelayMs, pollTurn, TurnPollState, TurnReader } from './copilot-polling';

type Step = TurnAnswer | HttpErrorResponse;

/**
 * A reader that answers the script in order; the last step repeats when the script runs out.
 * Records the time of every read so the pace can be checked.
 */
function scriptedApi(script: readonly Step[]): {
  api: TurnReader;
  turn: Mock<() => Observable<TurnAnswer>>;
  readAt: number[];
} {
  const readAt: number[] = [];
  let index = 0;
  const turn = vi.fn((): Observable<TurnAnswer> => {
    readAt.push(Date.now());
    const step = script[Math.min(index, script.length - 1)];
    index += 1;
    if (step instanceof HttpErrorResponse) return throwError(() => step);
    return of(step);
  });
  const api: TurnReader = { turn };
  return { api, turn, readAt };
}

const answer = (status: TurnStatus, extra = {}): TurnAnswer => ({
  turn: turnView({
    id: 'turn-1',
    status,
    phase: status === 'RUNNING' ? 'DRAFTING' : null,
    ...extra,
  }),
  session: status === 'SUCCEEDED' || status === 'FAILED' ? sessionView() : null,
});

/** Subscribes and collects what the poll emits, the error and the completion. */
function collect(api: TurnReader): {
  states: TurnPollState[];
  outcome: { error: unknown; completed: boolean };
} {
  const states: TurnPollState[] = [];
  const outcome = { error: null as unknown, completed: false };
  pollTurn(api, 'course-1', 'session-1', 'turn-1', { clock: Date.now }).subscribe({
    next: state => states.push(state),
    error: (failure: unknown) => (outcome.error = failure),
    complete: () => (outcome.completed = true),
  });
  return { states, outcome };
}

describe('copilot polling', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  describe('pollDelayMs', () => {
    it('reads every 1 s for the first 20 s, every 2 s until 60 s and every 5 s after', () => {
      expect(pollDelayMs(0)).toBe(1_000);
      expect(pollDelayMs(19_999)).toBe(1_000);
      expect(pollDelayMs(20_000)).toBe(2_000);
      expect(pollDelayMs(59_999)).toBe(2_000);
      expect(pollDelayMs(60_000)).toBe(5_000);
      expect(pollDelayMs(170_000)).toBe(5_000);
    });
  });

  it('keeps the pace of each stretch: 1 s, then 2 s, then 5 s', () => {
    const { api, readAt } = scriptedApi([answer('PENDING')]);
    collect(api);
    vi.advanceTimersByTime(POLL_CAP_MS + 10_000);

    const deltas = readAt.slice(1).map((time, i) => time - readAt[i]);
    expect(deltas.slice(0, 20)).toEqual(Array(20).fill(1_000));
    expect(deltas.slice(20, 40)).toEqual(Array(20).fill(2_000));
    expect(deltas.slice(40, 44)).toEqual(Array(4).fill(5_000));
  });

  it('emits each progress answer and ends with the finished one', () => {
    const { api, turn } = scriptedApi([answer('PENDING'), answer('RUNNING'), answer('SUCCEEDED')]);
    const { states, outcome } = collect(api);
    vi.advanceTimersByTime(10_000);

    expect(turn).toHaveBeenCalledTimes(3);
    expect(states.map(state => state.kind)).toEqual(['progress', 'progress', 'finished']);
    const last = states[2];
    expect(last.kind === 'finished' && last.session?.id).toBe('session-1');
    expect(outcome.completed).toBe(true);
    expect(outcome.error).toBeNull();
  });

  it('ends on FAILED too, with the turn error code', () => {
    const failed = turnView({
      id: 'turn-1',
      status: 'FAILED',
      error_code: 'COPILOT_PROVIDER_UNAVAILABLE',
    });
    const { api } = scriptedApi([{ turn: failed, session: sessionView() }]);
    const { states, outcome } = collect(api);
    vi.advanceTimersByTime(1_000);

    expect(states).toHaveLength(1);
    expect(states[0]).toMatchObject({
      kind: 'finished',
      turn: { error_code: 'COPILOT_PROVIDER_UNAVAILABLE' },
    });
    expect(outcome.completed).toBe(true);
  });

  it('keeps polling after a passing failure (503), as the job poll does', () => {
    const { api, turn } = scriptedApi([
      copilotFailure(503, 'COPILOT_PROVIDER_UNAVAILABLE'),
      answer('RUNNING'),
      answer('SUCCEEDED'),
    ]);
    const { states, outcome } = collect(api);
    vi.advanceTimersByTime(10_000);

    expect(turn).toHaveBeenCalledTimes(3);
    expect(states.map(state => state.kind)).toEqual(['progress', 'finished']);
    expect(outcome.error).toBeNull();
    expect(outcome.completed).toBe(true);
  });

  it('gives up after too many failures in a row', () => {
    const { api, turn } = scriptedApi([copilotFailure(503, 'COPILOT_PROVIDER_UNAVAILABLE')]);
    const { outcome } = collect(api);
    vi.advanceTimersByTime(120_000);

    // One read, then MAX_POLL_FAILURES retries: the answer after the last one is the error.
    expect(turn).toHaveBeenCalledTimes(MAX_POLL_FAILURES + 1);
    expect(outcome.error).toBeInstanceOf(HttpErrorResponse);
    expect(outcome.completed).toBe(false);
  });

  it('fails at once on a 4xx answer: the turn itself is wrong', () => {
    const { api, turn } = scriptedApi([copilotFailure(404, 'COPILOT_TURN_NOT_FOUND')]);
    const { outcome } = collect(api);
    vi.advanceTimersByTime(10_000);

    expect(turn).toHaveBeenCalledTimes(1);
    expect(outcome.error).toBeInstanceOf(HttpErrorResponse);
  });

  it('does not fail past the cap: it says the turn is still thinking and completes', () => {
    const { api } = scriptedApi([answer('RUNNING')]);
    const { states, outcome } = collect(api);
    vi.advanceTimersByTime(POLL_CAP_MS + 60_000);

    const last = states[states.length - 1];
    expect(last.kind).toBe('still_thinking');
    expect(last.turn.id).toBe('turn-1');
    expect(outcome.error).toBeNull();
    expect(outcome.completed).toBe(true);
  });

  it('stops asking once the cap is reached', () => {
    const { api, readAt, turn } = scriptedApi([answer('PENDING')]);
    collect(api);
    vi.advanceTimersByTime(POLL_CAP_MS + 10_000);
    const readsAtCap = turn.mock.calls.length;

    const lastRead = readAt[readAt.length - 1];
    expect(lastRead - readAt[0]).toBeLessThanOrEqual(POLL_CAP_MS + 5_000);
    vi.advanceTimersByTime(60_000);
    expect(turn.mock.calls.length).toBe(readsAtCap);
  });
});
