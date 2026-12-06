import { describe, expect, it } from 'vitest';

import { TestCard } from '../cards/test-card.model';
import { captureSnapshot, popUndo, pushUndo, UndoEntry } from './undo-manager';

function createCard(id: string): TestCard {
  return {
    uid: `uid-${id}`,
    typeId: 'methods',
    name: `Card ${id}`,
    id,
    idEdited: false,
    points: 20,
    scoring: 'proportional',
    visibility: 'tests',
    className: 'TestClass',
    methods: ['m1'],
    collapsed: false,
  };
}

describe('undo-manager', () => {
  it('captures an immutable deep snapshot of cards and retiredIds', () => {
    const cards = [createCard('1'), createCard('2')];
    const retired = ['old-id'];

    const snapshot = captureSnapshot(cards, retired);

    expect(snapshot.cards).toEqual(cards);
    expect(snapshot.retiredIds).toEqual(retired);
    expect(snapshot.cards).not.toBe(cards);
    expect(snapshot.cards[0].methods).not.toBe(cards[0].methods);
    expect(snapshot.retiredIds).not.toBe(retired);
  });

  it('pushes and pops undo entries in LIFO order', () => {
    const snap1 = captureSnapshot([createCard('1')], []);
    const snap2 = captureSnapshot([createCard('2')], []);

    let stack: readonly UndoEntry[] = [];
    stack = pushUndo(stack, 'Cambio 1', snap1);
    stack = pushUndo(stack, 'Cambio 2', snap2);

    expect(stack).toHaveLength(2);

    const firstPop = popUndo(stack);
    expect(firstPop.entry?.message).toBe('Cambio 2');
    expect(firstPop.remaining).toHaveLength(1);

    const secondPop = popUndo(firstPop.remaining);
    expect(secondPop.entry?.message).toBe('Cambio 1');
    expect(secondPop.remaining).toHaveLength(0);

    const emptyPop = popUndo(secondPop.remaining);
    expect(emptyPop.entry).toBeNull();
    expect(emptyPop.remaining).toHaveLength(0);
  });
});
