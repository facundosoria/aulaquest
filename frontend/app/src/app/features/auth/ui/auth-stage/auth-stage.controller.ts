import { DestroyRef, Injectable, inject, signal } from '@angular/core';

/** One-off reaction of the mascot driven by the active auth step. */
export type AuthStageReaction = 'none' | 'happy' | 'oops';

/** Duration of the card spin; must match `rig-spin` in auth-stage.css. */
export const AUTH_STAGE_SPIN_MS = 1150;
/** Moment of the spin when the card is edge-on and its content can be swapped. */
const SWAP_AT_MS = AUTH_STAGE_SPIN_MS * 0.27;

/**
 * Coordinates the auth stage shared by the login steps: the mascot reactions and the
 * card spin between steps. Provided by `AuthStage`; pages inject it as optional so they
 * keep working (and stay testable) outside the stage.
 */
@Injectable()
export class AuthStageController {
  readonly reaction = signal<AuthStageReaction>('none');
  readonly spinning = signal(false);

  private readonly reducedMotion =
    typeof matchMedia === 'function' ? matchMedia('(prefers-reduced-motion: reduce)') : null;
  private readonly timers: ReturnType<typeof setTimeout>[] = [];
  private reactionTimer?: ReturnType<typeof setTimeout>;

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.timers.forEach(clearTimeout);
      clearTimeout(this.reactionTimer);
    });
  }

  /** Shows a mascot reaction, optionally only for `ms` milliseconds. */
  react(reaction: AuthStageReaction, ms = 0): void {
    clearTimeout(this.reactionTimer);
    this.reaction.set(reaction);
    if (ms) this.reactionTimer = setTimeout(() => this.reaction.set('none'), ms);
  }

  /**
   * Spins the card a full turn and runs `swap` (usually a navigation to the next step)
   * while the card is edge-on. Without motion, `swap` runs right away.
   */
  turn(swap: () => void): void {
    if (this.spinning()) return;
    this.reaction.set('none');
    if (this.reducedMotion?.matches) {
      swap();
      return;
    }
    (document.activeElement as HTMLElement | null)?.blur();
    this.spinning.set(true);
    this.timers.push(setTimeout(swap, SWAP_AT_MS));
    this.timers.push(setTimeout(() => this.spinning.set(false), AUTH_STAGE_SPIN_MS + 40));
  }

  /** For a link: a plain click spins to its target; modified clicks (new tab) stay native. */
  turnLink(event: MouseEvent, swap: () => void): void {
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return;
    }
    event.preventDefault();
    this.turn(swap);
  }
}
