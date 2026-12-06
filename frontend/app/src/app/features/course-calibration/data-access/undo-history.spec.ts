import { describe, expect, it } from 'vitest';

import { emptyHistory, recordChange, UNDO_LIMIT, undoChange } from './undo-history';

describe('undo history (memento)', () => {
  it('restores the state before each change, the last one first', () => {
    let history = emptyHistory<number>();
    history = recordChange(history, 1, 'agregar un criterio', null);
    history = recordChange(history, 2, 'quitar «A»', null);
    const first = undoChange(history);
    expect(first?.snapshot).toBe(2);
    const second = undoChange(first!.history);
    expect(second?.snapshot).toBe(1);
    expect(undoChange(second!.history)).toBeNull();
  });

  it('merges consecutive edits of the same field into one step', () => {
    let history = emptyHistory<string>();
    history = recordChange(history, 'a', 'cambiar el nombre', 'name-0');
    history = recordChange(history, 'ab', 'cambiar el nombre', 'name-0');
    history = recordChange(history, 'abc', 'cambiar el peso', 'weight-0');
    expect(history.entries.map(item => item.snapshot)).toEqual(['a', 'abc']);
    // After an undo the same field starts a new step.
    const back = undoChange(history)!.history;
    expect(recordChange(back, 'x', 'cambiar el peso', 'weight-0').entries).toHaveLength(2);
  });

  it('keeps the last fifty steps', () => {
    let history = emptyHistory<number>();
    for (let n = 0; n < UNDO_LIMIT + 5; n++) history = recordChange(history, n, 'x', null);
    expect(history.entries).toHaveLength(UNDO_LIMIT);
    expect(history.entries[0].snapshot).toBe(5);
  });
});
