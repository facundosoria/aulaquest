import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, inject } from '@angular/core';

/** How long the destination of a prerequisite chip stays marked after the jump. */
const JUMP_HIGHLIGHT_MS = 2500;

/**
 * What a prerequisite chip does: take the viewer to the node it names. The list that shows the
 * chips (the teacher's editor, the student's section list) finds the node's row by its id, opens
 * the unit cards on the way when it is folded, scrolls to it, marks only that row for a moment and
 * moves the keyboard focus there.
 */
@Injectable({ providedIn: 'root' })
export class PrerequisiteJumpService {
  private readonly document = inject(DOCUMENT);
  private readonly timers = new Set<ReturnType<typeof setTimeout>>();
  private markTimer: ReturnType<typeof setTimeout> | undefined;
  private moving = false;

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.timers.forEach(timer => clearTimeout(timer));
      clearTimeout(this.markTimer);
    });
  }

  /** True while a jump moves the focus: that focus must not mark the destination's prerequisites. */
  get isMovingFocus(): boolean {
    return this.moving;
  }

  /**
   * Goes to the element `targetId`. When it is not in the page yet, opens the cards of `unitNames`
   * (outermost first, matched by the title they show) one at a time and looks again; a card that
   * cannot be resolved ends the trip on the last one found.
   */
  go(unitNames: readonly string[], targetId: string): void {
    const step = (depth: number): void => {
      const target = this.document.getElementById(targetId);
      if (target) {
        this.land(target);
        return;
      }
      const card = this.cardOf(unitNames[Math.min(depth, unitNames.length - 1)]);
      if (depth >= unitNames.length) {
        if (card) this.land(card);
        return;
      }
      const details = card?.querySelector<HTMLDetailsElement>(
        ':scope > details.section-disclosure',
      );
      if (details && !details.open) details.querySelector<HTMLElement>('summary')?.click();
      this.later(() => step(depth + 1));
    };
    step(0);
  }

  /** Scrolls to a row, marks it, and focuses its control (or the row when it has none). */
  land(target: HTMLElement): void {
    target.scrollIntoView({
      block: 'center',
      behavior: window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth',
    });
    this.mark(target);
    this.focusQuietly(target.querySelector<HTMLElement>('button, a') ?? target);
  }

  private mark(target: HTMLElement): void {
    clearTimeout(this.markTimer);
    this.document.querySelectorAll('[data-jump]').forEach(el => el.removeAttribute('data-jump'));
    target.setAttribute('data-jump', 'true');
    this.markTimer = setTimeout(() => target.removeAttribute('data-jump'), JUMP_HIGHLIGHT_MS);
  }

  private focusQuietly(element: HTMLElement): void {
    this.moving = true;
    element.focus({ preventScroll: true });
    this.moving = false;
  }

  private cardOf(title: string | undefined): HTMLElement | undefined {
    return Array.from(this.document.querySelectorAll<HTMLElement>('[data-section-title]')).find(
      element => element.dataset['sectionTitle'] === title,
    );
  }

  private later(action: () => void): void {
    const timer = setTimeout(() => {
      this.timers.delete(timer);
      action();
    }, 0);
    this.timers.add(timer);
  }
}
