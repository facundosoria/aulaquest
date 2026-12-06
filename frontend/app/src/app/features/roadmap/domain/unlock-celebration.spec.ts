import { describe, expect, it, vi } from 'vitest';

import {
  UnlockCelebrationRunner,
  UnlockQueue,
  sameUnlockContext,
  takeUnlockSnapshot,
  unlockBaselineKey,
  type UnlockContext,
  type UnlockSnapshot,
  type UnlockTarget,
  unlockedSince,
} from './unlock-celebration';

const CONTEXT: UnlockContext = { roadmapId: 'rm-1', groupId: 'com-1', unitId: 'unit-1' };

function target(id: string): UnlockTarget {
  return { id, kind: 'node', name: `Nodo ${id}`, unitName: 'Unidad 1' };
}

/** A runner whose celebrations stay open until the test calls the returned `done`. */
function harness(stored: UnlockSnapshot | null = null): {
  runner: UnlockCelebrationRunner<UnlockTarget>;
  played: UnlockTarget[];
  pending: (() => void)[];
  cancel: ReturnType<typeof vi.fn>;
  finishCurrent: () => void;
  writeBaseline: ReturnType<typeof vi.fn>;
} {
  const played: UnlockTarget[] = [];
  const pending: (() => void)[] = [];
  const cancel = vi.fn();
  const writeBaseline = vi.fn();
  const runner = new UnlockCelebrationRunner<UnlockTarget>({
    play: (next, done): boolean => {
      played.push(next);
      pending.push(done);
      return true;
    },
    cancel,
    readBaseline: (): UnlockSnapshot | null => stored,
    writeBaseline,
  });
  const finishCurrent = (): void => {
    pending.shift()?.();
  };
  return { runner, played, pending, cancel, finishCurrent, writeBaseline };
}

describe('takeUnlockSnapshot / unlockedSince', () => {
  it('splits the entries into locked and available', () => {
    const snapshot = takeUnlockSnapshot(CONTEXT, [
      { id: 'a', locked: true },
      { id: 'b', locked: false },
      { id: 'c', locked: true },
    ]);
    expect([...snapshot.locked]).toEqual(['a', 'c']);
    expect([...snapshot.unlocked]).toEqual(['b']);
  });

  it('reports only what was locked and became available', () => {
    const before = takeUnlockSnapshot(CONTEXT, [
      { id: 'a', locked: true },
      { id: 'b', locked: true },
      { id: 'c', locked: false },
    ]);
    const after = takeUnlockSnapshot(CONTEXT, [
      { id: 'a', locked: false },
      { id: 'b', locked: true },
      { id: 'c', locked: false },
    ]);
    expect(unlockedSince(before, after)).toEqual(['a']);
  });

  it('does not report something that was not there before (never locked in front of the student)', () => {
    const before = takeUnlockSnapshot(CONTEXT, [{ id: 'a', locked: true }]);
    const after = takeUnlockSnapshot(CONTEXT, [
      { id: 'a', locked: true },
      { id: 'new', locked: false },
    ]);
    expect(unlockedSince(before, after)).toEqual([]);
  });

  it('compares roadmap, commission and open unit as one context', () => {
    expect(sameUnlockContext(CONTEXT, { ...CONTEXT })).toBe(true);
    expect(sameUnlockContext(CONTEXT, { ...CONTEXT, roadmapId: 'rm-2' })).toBe(false);
    expect(sameUnlockContext(CONTEXT, { ...CONTEXT, groupId: 'com-2' })).toBe(false);
    expect(sameUnlockContext(CONTEXT, { ...CONTEXT, unitId: 'unit-2' })).toBe(false);
  });

  it('keys the baseline by screen kind and context, so contexts never share one', () => {
    expect(unlockBaselineKey('node', CONTEXT)).not.toBe(unlockBaselineKey('unit', CONTEXT));
    expect(unlockBaselineKey('node', CONTEXT)).not.toBe(
      unlockBaselineKey('node', { ...CONTEXT, unitId: 'unit-2' }),
    );
    expect(unlockBaselineKey('unit', { ...CONTEXT, unitId: null })).toBe(
      unlockBaselineKey('unit', { ...CONTEXT, unitId: null }),
    );
  });
});

describe('UnlockQueue', () => {
  it('plays one at a time in the order they were queued', () => {
    const queue = new UnlockQueue<UnlockTarget>();
    queue.enqueue([target('a'), target('b')]);
    expect(queue.pending).toBe(2);
    expect(queue.start()?.id).toBe('a');
    expect(queue.start()?.id).toBe('a');
    queue.finish();
    expect(queue.start()?.id).toBe('b');
    queue.finish();
    expect(queue.isIdle).toBe(true);
  });

  it('cancel drops the playing one and the waiting ones', () => {
    const queue = new UnlockQueue<UnlockTarget>();
    queue.enqueue([target('a'), target('b')]);
    queue.start();
    queue.cancel();
    expect(queue.isIdle).toBe(true);
    expect(queue.pending).toBe(0);
    expect(queue.current).toBeNull();
  });
});

describe('UnlockCelebrationRunner', () => {
  it('never animates what is already open when the screen opens', () => {
    const { runner, played } = harness();
    runner.update(CONTEXT, [{ id: 'a', locked: false }], target);
    expect(played).toEqual([]);
    expect(runner.isBusy).toBe(false);
  });

  it('celebrates what opened while the screen was closed, on the way back', () => {
    // Baseline the last visit of this same screen kept: the unit was still locked then.
    const stored = takeUnlockSnapshot(CONTEXT, [{ id: 'u1', locked: true }]);
    const { runner, played } = harness(stored);
    runner.update(CONTEXT, [{ id: 'u1', locked: false }], target);
    expect(played.map(item => item.id)).toEqual(['u1']);
  });

  it('keeps the state it saw, so the next visit has a baseline', () => {
    const { runner, writeBaseline } = harness();
    runner.update(CONTEXT, [{ id: 'a', locked: true }], target);
    expect(writeBaseline).toHaveBeenCalledOnce();
    const written = writeBaseline.mock.calls[0][0] as UnlockSnapshot;
    expect([...written.locked]).toEqual(['a']);
  });

  it('plays a lock that became available in the same context', () => {
    const { runner, played } = harness();
    runner.update(CONTEXT, [{ id: 'a', locked: true }], target);
    runner.update(CONTEXT, [{ id: 'a', locked: false }], target);
    expect(played.map(item => item.id)).toEqual(['a']);
    expect(runner.isCelebrating).toBe(true);
  });

  it('ignores another roadmap, another commission and another unit', () => {
    const cases: UnlockContext[] = [
      { ...CONTEXT, roadmapId: 'rm-2' },
      { ...CONTEXT, groupId: 'com-2' },
      { ...CONTEXT, unitId: 'unit-2' },
    ];
    for (const other of cases) {
      const { runner, played, cancel } = harness();
      runner.update(CONTEXT, [{ id: 'a', locked: true }], target);
      runner.update(other, [{ id: 'a', locked: false }], target);
      expect(played).toEqual([]);
      expect(runner.isBusy).toBe(false);
      expect(cancel).not.toHaveBeenCalled();
    }
  });

  it('holds the queue while the tab is hidden and plays it when the student comes back', () => {
    const { runner, played } = harness();
    runner.update(CONTEXT, [{ id: 'a', locked: true }], target);
    runner.suspend();
    runner.update(CONTEXT, [{ id: 'a', locked: false }], target);
    expect(played).toEqual([]);
    runner.resume();
    expect(played.map(item => item.id)).toEqual(['a']);
  });

  it('plays queued nodes one after another, in order', () => {
    const { runner, played, finishCurrent } = harness();
    runner.update(
      CONTEXT,
      [
        { id: 'a', locked: true },
        { id: 'b', locked: true },
      ],
      target,
    );
    runner.update(
      CONTEXT,
      [
        { id: 'a', locked: false },
        { id: 'b', locked: false },
      ],
      target,
    );
    expect(played.map(item => item.id)).toEqual(['a']);
    finishCurrent();
    expect(played.map(item => item.id)).toEqual(['a', 'b']);
    finishCurrent();
    expect(runner.isBusy).toBe(false);
  });

  it('Escape cancels the playing celebration and drops the rest', () => {
    const { runner, played, finishCurrent, cancel } = harness();
    runner.update(
      CONTEXT,
      [
        { id: 'a', locked: true },
        { id: 'b', locked: true },
      ],
      target,
    );
    runner.update(
      CONTEXT,
      [
        { id: 'a', locked: false },
        { id: 'b', locked: false },
      ],
      target,
    );
    runner.cancel();
    expect(cancel).toHaveBeenCalledOnce();
    expect(runner.isBusy).toBe(false);
    // The engine calls back when it stops, after the cancel: it must not start the next one.
    finishCurrent();
    expect(played.map(item => item.id)).toEqual(['a']);
    expect(runner.isBusy).toBe(false);
  });

  it('another unit resets the baseline and cancels what was playing', () => {
    const { runner, played, cancel } = harness();
    runner.update(CONTEXT, [{ id: 'a', locked: true }], target);
    runner.update(CONTEXT, [{ id: 'a', locked: false }], target);
    expect(played.map(item => item.id)).toEqual(['a']);
    runner.update({ ...CONTEXT, unitId: 'unit-2' }, [{ id: 'a', locked: false }], target);
    expect(cancel).toHaveBeenCalledOnce();
    expect(runner.isBusy).toBe(false);
  });

  it('enqueueDirect shares the queue, so update() cannot start a second celebration over it', () => {
    // Regression: guideChangedObjective (hex-world-page) used to call `play` straight away,
    // bypassing the queue. The ordinary diff still believed the runner was idle and could start a
    // second celebration for another node, whose camera trip cancelled the first one mid-flight.
    const { runner, played, finishCurrent } = harness();
    const started = runner.enqueueDirect(target('guided'));
    expect(started).toBe(true);
    expect(played.map(item => item.id)).toEqual(['guided']);
    expect(runner.isBusy).toBe(true);

    // A concurrent diff finds a different node unlocked: it must queue behind, not play over it.
    runner.update(CONTEXT, [{ id: 'a', locked: true }], target);
    runner.update(CONTEXT, [{ id: 'a', locked: false }], target);
    expect(played.map(item => item.id)).toEqual(['guided']);

    finishCurrent();
    expect(played.map(item => item.id)).toEqual(['guided', 'a']);
  });

  it('enqueueDirect queues behind a celebration already playing instead of racing it', () => {
    const { runner, played, finishCurrent } = harness();
    runner.update(CONTEXT, [{ id: 'a', locked: true }], target);
    runner.update(CONTEXT, [{ id: 'a', locked: false }], target);
    expect(played.map(item => item.id)).toEqual(['a']);

    const started = runner.enqueueDirect(target('guided'));
    expect(started).toBe(false);
    expect(played.map(item => item.id)).toEqual(['a']);

    finishCurrent();
    expect(played.map(item => item.id)).toEqual(['a', 'guided']);
  });

  it('moves on when a target cannot be played', () => {
    const played: string[] = [];
    const runner = new UnlockCelebrationRunner<UnlockTarget>({
      play: (next): boolean => {
        played.push(next.id);
        return false;
      },
      cancel: (): void => undefined,
      readBaseline: (): UnlockSnapshot | null => null,
      writeBaseline: (): void => undefined,
    });
    runner.update(CONTEXT, [{ id: 'a', locked: true }], target);
    runner.update(CONTEXT, [{ id: 'a', locked: false }], target);
    expect(played).toEqual(['a']);
    expect(runner.isBusy).toBe(false);
  });
});
