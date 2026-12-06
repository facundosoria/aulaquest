import { effect, untracked, type Signal } from '@angular/core';

/**
 * Empties a dialog form every time its `open` model changes, so the next opening always
 * starts blank whatever closed the previous one. The kit's `generic-modal` emits `closed`
 * only when it closes itself (X, Escape, backdrop); the "Cancel" button and a host that
 * closes the dialog after a success set `open` directly and never reach that output.
 *
 * Must run in an injection context (a field initializer). While `busy` is true a closing
 * dialog keeps its form so an in-flight request does not lose the text; the next opening
 * clears it anyway.
 */
export function resetFormOnOpenChange(
  open: Signal<boolean>,
  reset: () => void,
  busy: Signal<boolean>,
): void {
  effect(() => {
    const isOpen = open();
    untracked(() => {
      if (isOpen || !busy()) reset();
    });
  });
}
