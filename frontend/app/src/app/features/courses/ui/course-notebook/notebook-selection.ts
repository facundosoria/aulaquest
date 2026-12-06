/**
 * The sources each conversation of the notebook asks from, kept in this browser: every
 * conversation has its own checklist, and changing one never changes another. The backend does
 * not store it yet, so it does not travel to another device.
 */
const SELECTION_KEY = 'notebook-sources-unselected';

/** Storage key of one conversation; the default conversation, whose id is empty, is `default`. */
export function notebookSelectionKey(cohortId: string, conversationId: string): string {
  return `${SELECTION_KEY}:${cohortId}:${conversationId || 'default'}`;
}

/**
 * The sources the student unticked in a conversation, or `null` when it never had a checklist of
 * its own (a new conversation, or one started on another device).
 */
export function loadNotebookSelection(
  cohortId: string,
  conversationId: string,
  storage?: Pick<Storage, 'getItem'>,
): string[] | null {
  try {
    const raw = (storage ?? localStorage).getItem(notebookSelectionKey(cohortId, conversationId));
    if (raw === null) return null;
    const ids: unknown = JSON.parse(raw);
    return Array.isArray(ids) ? ids.filter((id): id is string => typeof id === 'string') : null;
  } catch {
    // Blocked storage (private window) or a damaged value: as if it had none.
    return null;
  }
}

/** Keeps the checklist of a conversation, even an empty one: "every source" is a choice too. */
export function saveNotebookSelection(
  cohortId: string,
  conversationId: string,
  unselected: Iterable<string>,
  storage?: Pick<Storage, 'setItem'>,
): void {
  try {
    (storage ?? localStorage).setItem(
      notebookSelectionKey(cohortId, conversationId),
      JSON.stringify([...unselected]),
    );
  } catch {
    // Storage can be blocked (private window): the choice then lasts until reload.
  }
}

/** Forgets the checklist of a conversation that was deleted. */
export function forgetNotebookSelection(
  cohortId: string,
  conversationId: string,
  storage?: Pick<Storage, 'removeItem'>,
): void {
  try {
    (storage ?? localStorage).removeItem(notebookSelectionKey(cohortId, conversationId));
  } catch {
    // Nothing to clean when storage is blocked.
  }
}
