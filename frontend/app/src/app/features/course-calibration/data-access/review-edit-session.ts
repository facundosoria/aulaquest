import { computed, signal, WritableSignal } from '@angular/core';

import { emptyHistory, recordChange, undoChange, UndoHistory } from './undo-history';
import { FieldErrors, sameDrafts, SaveStatus } from './review-edit';

/**
 * The state of one editable section of the review: what is saved, what the teacher is typing, the
 * steps to undo and where the save stands. It is a plain object (the editors own one each) so the
 * rules live in one place: nothing to save is "clean"; any difference is "dirty"; a save moves it to
 * "saving" and then to "saved" (the draft becomes the new saved version) or "error" (the draft is
 * kept so nothing typed is lost).
 */
export class EditSession<T> {
  /** What the server has. */
  readonly saved: WritableSignal<T>;
  /** What the teacher sees and edits. */
  readonly draft: WritableSignal<T>;
  readonly status = signal<SaveStatus>('clean');
  readonly inflight = signal(false);
  /** Errors the server gave for the last save, by field; they go away when the field changes. */
  readonly serverErrors = signal<FieldErrors>({});
  private readonly history = signal<UndoHistory<T>>(emptyHistory<T>());

  readonly dirty = computed(() => !sameDrafts([this.draft()], [this.saved()]));
  readonly canUndo = computed(
    () => this.history().entries.length > 0 && this.status() !== 'saving',
  );
  /** Whether the teacher has changes that are not saved (also while one is being saved). */
  readonly pending = computed(() => this.dirty() || this.status() === 'saving');

  constructor(initial: T) {
    this.saved = signal(initial);
    this.draft = signal(initial);
  }

  /**
   * Replaces the draft with an edited copy and remembers the previous one to undo.
   *
   * @param next the draft after the change
   * @param label what the change did
   * @param field the field edited, so typing in it records one step and not one per key; null for a
   *   change of structure (a turn added, a weight adjusted)
   */
  edit(next: T, label: string, field: string | null): void {
    this.history.update(history => recordChange(history, this.draft(), label, field));
    this.draft.set(next);
    this.serverErrors.set({});
    this.status.set(this.dirty() ? 'dirty' : 'clean');
  }

  /** Goes back one step. */
  undo(): void {
    const undone = undoChange(this.history());
    if (!undone || this.status() === 'saving') return;
    this.history.set(undone.history);
    this.draft.set(undone.snapshot);
    this.status.set(this.dirty() ? 'dirty' : 'clean');
  }

  /** Throws the edits away and goes back to what is saved. */
  discard(): void {
    if (this.status() === 'saving') return;
    this.draft.set(this.saved());
    this.history.set(emptyHistory<T>());
    this.serverErrors.set({});
    this.status.set('clean');
  }

  /** Takes what the server has now. Edits in progress are kept: a reload never eats them. */
  sync(saved: T): void {
    const edited = this.dirty();
    this.saved.set(saved);
    if (!edited && this.status() !== 'saving') {
      this.draft.set(saved);
      this.history.set(emptyHistory<T>());
    }
    this.status.update(status => (this.dirty() && status === 'clean' ? 'dirty' : status));
  }

  /** The save started. */
  saving(): void {
    this.inflight.set(true);
    this.status.set('saving');
    this.serverErrors.set({});
  }

  /** The save went through: what was sent is now what the server has. */
  succeeded(sent: T): void {
    this.inflight.set(false);
    this.saved.set(sent);
    this.history.set(emptyHistory<T>());
    this.status.set(this.dirty() ? 'dirty' : 'saved');
  }

  /** The save failed: the draft stays, with the errors of the fields the server pointed at. */
  failed(errors: FieldErrors = {}): void {
    this.inflight.set(false);
    this.serverErrors.set(errors);
    this.status.set('error');
  }
}
