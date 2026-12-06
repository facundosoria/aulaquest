import { Injectable } from '@angular/core';

/** A tooltip the coordinator can close when another one opens. */
export interface CoordinatedTooltip {
  /** Hides the tooltip at once and cancels its pending timers. */
  closeNow(): void;
  /** Reopens a tooltip suspended while still holding keyboard focus; returns whether it reopened. */
  restore?(): boolean;
}

/**
 * Keeps a single tooltip visible at a time: opening one closes the previous one immediately,
 * with no overlapping delays between adjacent triggers. When a hover-only tooltip hides after
 * taking over from a keyboard-focused tooltip, that focused tooltip reopens automatically.
 */
@Injectable({ providedIn: 'root' })
export class TooltipCoordinator {
  private active: CoordinatedTooltip | null = null;
  private suspended: CoordinatedTooltip[] = [];

  /** Marks `tooltip` as the open one and closes the previous one. */
  activate(tooltip: CoordinatedTooltip): void {
    this.suspended = this.suspended.filter(item => item !== tooltip);
    if (this.active && this.active !== tooltip) {
      const previous = this.active;
      this.suspended.push(previous);
      previous.closeNow();
    }
    this.active = tooltip;
  }

  /** Releases `tooltip` and restores the latest suspended tooltip that still wants to show. */
  release(tooltip: CoordinatedTooltip): void {
    this.suspended = this.suspended.filter(item => item !== tooltip);
    if (this.active !== tooltip) return;
    this.active = null;
    while (this.suspended.length) {
      const candidate = this.suspended.pop()!;
      if (candidate.restore?.()) {
        this.active = candidate;
        break;
      }
    }
  }
}
