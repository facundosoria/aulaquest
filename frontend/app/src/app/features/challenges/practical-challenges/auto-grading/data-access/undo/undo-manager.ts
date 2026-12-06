import { TestCard } from '../cards/test-card.model';

export interface UndoSnapshot {
  readonly cards: readonly TestCard[];
  readonly retiredIds: readonly string[];
}

export interface UndoEntry {
  readonly id: string;
  readonly message: string;
  readonly snapshot: UndoSnapshot;
}

let nextUndoId = 0;

/**
 * Creates an immutable snapshot of cards and retiredIds.
 *
 * @param cards collection of cards to preserve
 * @param retiredIds reserved retired ids
 * @returns deep copied snapshot
 */
export function captureSnapshot(
  cards: readonly TestCard[],
  retiredIds: readonly string[],
): UndoSnapshot {
  return {
    cards: cards.map(c => ({
      ...c,
      methods: [...c.methods],
    })),
    retiredIds: [...retiredIds],
  };
}

/**
 * A comparable text of what an undo step brings back: every field of the cards and the retired
 * ids. A collapsed card is left out because opening or closing a card is not an edit.
 *
 * @param cards cards of the form
 * @param retiredIds reserved retired ids
 * @param revision loads and saves so far: after one of them an undo step is not valid anymore, even
 * when the cards look the same (another challenge with no tests, a save that retired an id)
 * @returns text that changes when the cards or the retired ids are edited, or a load or a save happens
 */
export function undoSignature(
  cards: readonly TestCard[],
  retiredIds: readonly string[],
  revision: number,
): string {
  return JSON.stringify([
    cards.map(({ collapsed: _collapsed, ...card }) => card),
    retiredIds,
    revision,
  ]);
}

/**
 * Pushes a new undo entry onto the stack.
 *
 * @param stack current stack
 * @param message description of the action
 * @param snapshot saved state to restore
 * @returns updated stack with new entry on top
 */
export function pushUndo(
  stack: readonly UndoEntry[],
  message: string,
  snapshot: UndoSnapshot,
): readonly UndoEntry[] {
  const entry: UndoEntry = {
    id: `undo-${++nextUndoId}`,
    message,
    snapshot,
  };
  return [...stack, entry];
}

/**
 * Pops the most recent undo entry from the stack.
 *
 * @param stack current stack
 * @returns object with popped entry (or null if empty) and remaining stack
 */
export function popUndo(stack: readonly UndoEntry[]): {
  readonly entry: UndoEntry | null;
  readonly remaining: readonly UndoEntry[];
} {
  if (stack.length === 0) {
    return { entry: null, remaining: [] };
  }
  const entry = stack[stack.length - 1];
  const remaining = stack.slice(0, stack.length - 1);
  return { entry, remaining };
}
