/**
 * Memento pattern for the criteria editor. The editor (originator) hands a snapshot of its state
 * before each change; this history (caretaker) keeps them and gives back the last one on undo,
 * without knowing what is inside.
 *
 * Consecutive edits of the same field share one memento, so undo goes back field by field and not
 * keystroke by keystroke. A history starts empty at the starting point (blank or a template), so
 * undo never goes past it.
 */
export interface Memento<S> {
  /** What the change did, for the button's name ("Deshacer: quitar «Claridad»"). */
  readonly label: string;
  readonly snapshot: S;
}

export interface UndoHistory<S> {
  readonly entries: readonly Memento<S>[];
  /** The field of the last change; null after a change that is not a field edit. */
  readonly lastField: string | null;
}

/** At most this many steps back. */
export const UNDO_LIMIT = 50;

export const emptyHistory = <S>(): UndoHistory<S> => ({ entries: [], lastField: null });

/**
 * @param history the current history
 * @param before the state before the change
 * @param label what the change does
 * @param field the field it edits, to merge consecutive edits of it; null for one-off changes
 * @returns the history with the change recorded
 */
export function recordChange<S>(
  history: UndoHistory<S>,
  before: S,
  label: string,
  field: string | null,
): UndoHistory<S> {
  if (field !== null && history.lastField === field && history.entries.length > 0) {
    return history;
  }
  const entries = [...history.entries, { label, snapshot: before }].slice(-UNDO_LIMIT);
  return { entries, lastField: field };
}

/**
 * @returns the snapshot to restore and the history without it, or null when there is nothing left
 */
export function undoChange<S>(
  history: UndoHistory<S>,
): { snapshot: S; history: UndoHistory<S> } | null {
  const last = history.entries.at(-1);
  if (!last) return null;
  return {
    snapshot: last.snapshot,
    history: { entries: history.entries.slice(0, -1), lastField: null },
  };
}
