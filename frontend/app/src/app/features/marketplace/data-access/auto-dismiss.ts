import { WritableSignal, effect, signal, untracked } from '@angular/core';

/**
 * How long a save failure stays above the offer form before it closes by itself. Twice the usual
 * 5 s of a toast: the notice carries a sentence and a retry button that have to be read first, and
 * the wait stops while the pointer or the keyboard focus is on it.
 */
export const SAVE_ERROR_AUTO_DISMISS_MS = 10_000;

/**
 * Clears a notice by itself after a delay. Create it as a field of the page (it needs an injection
 * context). Every new notice restarts the wait, and the pending timer dies with the page. The wait
 * runs only while neither the pointer nor the keyboard focus is on the notice: each has its own
 * state, so the pointer leaving never cancels the pause of a focus that stays on "Retry".
 */
export class AutoDismiss {
  private readonly hovered = signal(false);
  private readonly focused = signal(false);

  constructor(
    private readonly notice: WritableSignal<string | undefined>,
    delayMs = SAVE_ERROR_AUTO_DISMISS_MS,
  ) {
    effect(onCleanup => {
      if (this.notice() === undefined) {
        // The notice left with the pointer or the focus still on it: the next one must not start paused.
        untracked(() => {
          this.hovered.set(false);
          this.focused.set(false);
        });
        return;
      }
      if (this.hovered() || this.focused()) return;
      const timer = setTimeout(() => this.notice.set(undefined), delayMs);
      onCleanup(() => clearTimeout(timer));
    });
  }

  /** The pointer entered the notice: it stays while the pointer is on it. */
  pointerEnter(): void {
    this.hovered.set(true);
  }

  /** The pointer left the notice: the wait starts over unless the focus is still on it. */
  pointerLeave(): void {
    this.hovered.set(false);
  }

  /** The keyboard focus entered the notice: it stays while the focus is on it. */
  focusIn(): void {
    this.focused.set(true);
  }

  /**
   * The keyboard focus left a control of the notice. A move to another control inside the same
   * notice (`relatedTarget` within the host that listens) is not leaving it.
   * @param event the `focusout` event, bound on the notice host
   */
  focusOut(event: FocusEvent): void {
    const host = event.currentTarget;
    const next = event.relatedTarget;
    if (host instanceof Node && next instanceof Node && host.contains(next)) return;
    this.focused.set(false);
  }

  /** Closes the notice now. */
  dismiss(): void {
    this.notice.set(undefined);
  }
}
