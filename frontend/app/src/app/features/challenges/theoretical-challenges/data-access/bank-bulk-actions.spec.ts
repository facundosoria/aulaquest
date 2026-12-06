import { Observable, Subject, defer, of, throwError } from 'rxjs';
import { finalize, take } from 'rxjs/operators';
import { describe, expect, it } from 'vitest';

import {
  BULK_CONCURRENCY,
  BulkOutcome,
  categoriesAfter,
  groupFailures,
  runBulk,
} from './bank-bulk-actions';

describe('categoriesAfter', () => {
  it('adds the category to what the question already has', () => {
    expect(categoriesAfter([1, 2], 9, 'add')).toEqual([1, 2, 9]);
    expect(categoriesAfter([], 9, 'add')).toEqual([9]);
  });

  it('removes the category and keeps the rest', () => {
    expect(categoriesAfter([1, 9, 2], 9, 'remove')).toEqual([1, 2]);
    expect(categoriesAfter([9], 9, 'remove')).toEqual([]);
  });

  it('says there is nothing to do when the question is already in the target state', () => {
    expect(categoriesAfter([1, 9], 9, 'add')).toBeNull();
    expect(categoriesAfter([1, 2], 9, 'remove')).toBeNull();
    expect(categoriesAfter([], 9, 'remove')).toBeNull();
  });
});

describe('runBulk', () => {
  /** A task that stays running until the test opens its gate, counting how many run at once. */
  const gated = (): {
    task: (id: number) => Observable<number>;
    open: (id: number) => void;
    started: number[];
    peak: () => number;
  } => {
    const gates = new Map<number, Subject<number>>();
    const started: number[] = [];
    let active = 0;
    let peak = 0;
    return {
      started,
      peak: () => peak,
      open: id => gates.get(id)?.next(id),
      task: id =>
        defer(() => {
          started.push(id);
          active++;
          peak = Math.max(peak, active);
          const gate = new Subject<number>();
          gates.set(id, gate);
          return gate.pipe(
            take(1),
            finalize(() => active--),
          );
        }),
    };
  };

  it('never has more than four calls running at once', () => {
    const { task, open, started, peak } = gated();
    const ids = [1, 2, 3, 4, 5, 6];
    let outcomes: BulkOutcome[] | undefined;
    runBulk(ids, task).subscribe(value => (outcomes = value));

    expect(BULK_CONCURRENCY).toBe(4);
    expect(started).toEqual([1, 2, 3, 4]);

    open(1);
    expect(started).toEqual([1, 2, 3, 4, 5]);
    open(2);
    expect(started).toEqual([1, 2, 3, 4, 5, 6]);
    [3, 4, 5, 6].forEach(open);

    expect(peak()).toBe(4);
    expect(outcomes?.map(outcome => outcome.id).sort()).toEqual(ids);
    expect(outcomes?.every(outcome => outcome.ok)).toBe(true);
  });

  it('collects each failure as an outcome instead of failing the whole run', () => {
    const boom = new Error('409');
    let outcomes: BulkOutcome[] | undefined;
    let failed = false;
    runBulk([1, 2, 3], id => (id === 2 ? throwError(() => boom) : of(id))).subscribe({
      next: value => (outcomes = value),
      error: () => (failed = true),
    });

    expect(failed).toBe(false);
    expect(outcomes).toEqual([
      { id: 1, ok: true },
      { id: 2, ok: false, error: boom },
      { id: 3, ok: true },
    ]);
  });

  it('counts a call that completes without a value as done', () => {
    let outcomes: BulkOutcome[] | undefined;
    runBulk([7], () => new Observable<void>(subscriber => subscriber.complete())).subscribe(
      value => (outcomes = value),
    );

    expect(outcomes).toEqual([{ id: 7, ok: true }]);
  });

  it('reports how many are done after each call, failed ones included', () => {
    const progress: [number, number][] = [];
    runBulk(
      [1, 2, 3],
      id => (id === 2 ? throwError(() => new Error('x')) : of(id)),
      (done, total) => progress.push([done, total]),
    ).subscribe();

    expect(progress).toEqual([
      [1, 3],
      [2, 3],
      [3, 3],
    ]);
  });

  it('answers at once with nothing to do', () => {
    let outcomes: BulkOutcome[] | undefined;
    runBulk([], () => of(1)).subscribe(value => (outcomes = value));

    expect(outcomes).toEqual([]);
  });
});

describe('groupFailures', () => {
  it('groups the failed ids by the reason they give, in the order they appear', () => {
    const outcomes: BulkOutcome[] = [
      { id: 1, ok: true },
      { id: 2, ok: false, error: 409 },
      { id: 3, ok: false, error: 404 },
      { id: 4, ok: false, error: 409 },
    ];

    expect(groupFailures(outcomes, error => `reason-${String(error)}`)).toEqual([
      { reason: 'reason-409', ids: [2, 4] },
      { reason: 'reason-404', ids: [3] },
    ]);
  });

  it('has no groups when everything went well', () => {
    expect(groupFailures([{ id: 1, ok: true }], () => 'x')).toEqual([]);
  });
});
