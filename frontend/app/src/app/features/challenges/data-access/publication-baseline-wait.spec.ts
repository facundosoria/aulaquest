import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { Observable, of, throwError } from 'rxjs';

import { PublicationFreezeRejectedError } from './publication-freeze-rejected.error';
import {
  PublicationBaselineReading,
  PublicationBaselineUnusableError,
  freezeWhenBaselineReady,
  waitsForBaseline,
} from './publication-baseline-wait';

const POLL_MS = 4000;
const TIMEOUT_MS = 20000;

const reading = (
  status: PublicationBaselineReading['status'],
  modality: PublicationBaselineReading['modality'] = 'BUG_FIXING',
): PublicationBaselineReading => ({ modality, status });

const notReady = (): PublicationFreezeRejectedError =>
  new PublicationFreezeRejectedError('REJECTED', ['BASELINE_NOT_READY']);

/** A freeze that answers each attempt with the next outcome: undefined succeeds, an error fails. */
function scriptedFreeze(outcomes: (Error | undefined)[]): {
  freeze: () => Observable<void>;
  calls: () => number;
} {
  let calls = 0;
  return {
    freeze: (): Observable<void> => {
      const outcome = outcomes[Math.min(calls, outcomes.length - 1)];
      calls += 1;
      return outcome ? throwError(() => outcome) : of(undefined);
    },
    calls: () => calls,
  };
}

/** Subscribes and records how the wait ended. */
function run(wait: Observable<void>): { done: () => boolean; error: () => unknown } {
  let done = false;
  let error: unknown = null;
  wait.subscribe({ complete: () => (done = true), error: (failure: unknown) => (error = failure) });
  return { done: () => done, error: () => error };
}

describe('waitsForBaseline', () => {
  it('waits only when every diagnostic is BASELINE_NOT_READY', () => {
    expect(waitsForBaseline(notReady())).toBe(true);
    expect(
      waitsForBaseline(
        new PublicationFreezeRejectedError('REJECTED', ['BASELINE_NOT_READY', 'STATEMENT_EMPTY']),
      ),
    ).toBe(false);
    expect(waitsForBaseline(new PublicationFreezeRejectedError('REJECTED', []))).toBe(false);
    expect(waitsForBaseline(new Error('network'))).toBe(false);
  });
});

// #2951: saving a bug-fixing or refactoring challenge starts its baseline, so the publication waits for it.
describe('freezeWhenBaselineReady', () => {
  let clock = 0;
  const options = { pollMs: POLL_MS, timeoutMs: TIMEOUT_MS, now: (): number => clock };

  beforeEach(() => {
    clock = 0;
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  const advance = async (ms: number): Promise<void> => {
    clock += ms;
    await vi.advanceTimersByTimeAsync(ms);
  };

  it('publishes at once when the freeze succeeds, without reading the baseline or waiting', () => {
    const { freeze, calls } = scriptedFreeze([undefined]);
    const readBaseline = vi.fn(() => of<PublicationBaselineReading | null>(reading('READY')));
    const onWaiting = vi.fn();

    const outcome = run(freezeWhenBaselineReady(freeze, readBaseline, options, onWaiting));

    expect(outcome.done()).toBe(true);
    expect(calls()).toBe(1);
    expect(readBaseline).not.toHaveBeenCalled();
    expect(onWaiting).not.toHaveBeenCalled();
  });

  it('asks again with a new freeze while the baseline runs, and publishes once it is ready', async () => {
    const { freeze, calls } = scriptedFreeze([notReady(), notReady(), undefined]);
    const onWaiting = vi.fn();

    const outcome = run(
      freezeWhenBaselineReady(freeze, () => of(reading('PENDING')), options, onWaiting),
    );
    expect(onWaiting).toHaveBeenLastCalledWith(true);
    expect(outcome.done()).toBe(false);

    await advance(POLL_MS);
    expect(calls()).toBe(2);
    await advance(POLL_MS);

    expect(calls()).toBe(3);
    expect(outcome.done()).toBe(true);
    expect(onWaiting.mock.calls).toEqual([[true], [false]]);
  });

  it.each<'INVALID' | 'FAILED'>(['INVALID', 'FAILED'])(
    'stops at once when the baseline ended %s, without publishing',
    status => {
      const { freeze, calls } = scriptedFreeze([notReady()]);
      const onWaiting = vi.fn();

      const outcome = run(
        freezeWhenBaselineReady(freeze, () => of(reading(status)), options, onWaiting),
      );

      expect(outcome.error()).toBeInstanceOf(PublicationBaselineUnusableError);
      expect((outcome.error() as PublicationBaselineUnusableError).baselineStatus).toBe(status);
      expect((outcome.error() as PublicationBaselineUnusableError).modality).toBe('BUG_FIXING');
      expect(calls()).toBe(1);
      expect(onWaiting.mock.calls).toEqual([[true], [false]]);
    },
  );

  it('tells a refusal that also names something to fix at once', () => {
    const mixed = new PublicationFreezeRejectedError('REJECTED', [
      'BASELINE_NOT_READY',
      'STATEMENT_EMPTY',
    ]);
    const readBaseline = vi.fn(() => of<PublicationBaselineReading | null>(reading('PENDING')));

    const outcome = run(
      freezeWhenBaselineReady(scriptedFreeze([mixed]).freeze, readBaseline, options),
    );

    expect(outcome.error()).toBe(mixed);
    expect(readBaseline).not.toHaveBeenCalled();
  });

  it('keeps waiting when the baseline cannot be read', async () => {
    const { freeze } = scriptedFreeze([notReady(), undefined]);

    const outcome = run(
      freezeWhenBaselineReady(freeze, () => throwError(() => new Error('403')), options),
    );
    await advance(POLL_MS);

    expect(outcome.done()).toBe(true);
  });

  it('tells the last refusal once the time is up', async () => {
    const last = notReady();
    const { freeze, calls } = scriptedFreeze([
      notReady(),
      notReady(),
      notReady(),
      notReady(),
      last,
    ]);
    const onWaiting = vi.fn();

    const outcome = run(
      freezeWhenBaselineReady(freeze, () => of(reading('PENDING')), options, onWaiting),
    );
    for (let elapsed = 0; elapsed < TIMEOUT_MS; elapsed += POLL_MS) {
      await advance(POLL_MS);
    }

    expect(outcome.error()).toBe(last);
    expect(calls()).toBe(TIMEOUT_MS / POLL_MS + 1);
    expect(onWaiting.mock.calls).toEqual([[true], [false]]);
  });

  it('keeps the modality of a refactoring baseline in the unusable error', () => {
    const outcome = run(
      freezeWhenBaselineReady(
        scriptedFreeze([notReady()]).freeze,
        () => of(reading('INVALID', 'REFACTORING')),
        options,
      ),
    );

    expect((outcome.error() as PublicationBaselineUnusableError).modality).toBe('REFACTORING');
  });

  // Review of PR 2952: the limit is a guarantee, so a hung request cannot keep the publication waiting.
  it('cuts a hung freeze when the time is up and tells the last refusal', async () => {
    let calls = 0;
    const first = notReady();
    const freeze = (): Observable<void> => {
      calls += 1;
      return calls === 1 ? throwError(() => first) : new Observable<void>(() => undefined);
    };

    const outcome = run(freezeWhenBaselineReady(freeze, () => of(reading('PENDING')), options));
    await advance(POLL_MS);
    expect(outcome.error()).toBeNull();
    await advance(TIMEOUT_MS);

    expect(outcome.error()).toBe(first);
  });

  it('cuts a hung freeze before any refusal with a timeout error', async () => {
    const outcome = run(
      freezeWhenBaselineReady(
        () => new Observable<void>(() => undefined),
        () => of(null),
        options,
      ),
    );
    await advance(TIMEOUT_MS);

    expect(outcome.error()).toBeInstanceOf(Error);
    expect(outcome.done()).toBe(false);
  });

  it('reads a hung baseline as unknown and keeps waiting within the limit', async () => {
    const { freeze, calls } = scriptedFreeze([notReady(), undefined]);

    const outcome = run(
      freezeWhenBaselineReady(freeze, () => new Observable<null>(() => undefined), options),
    );
    await advance(TIMEOUT_MS);

    expect(calls()).toBe(2);
    expect(outcome.done()).toBe(true);
  });
});
