import {
  booleanAttribute,
  DestroyRef,
  Directive,
  DOCUMENT,
  effect,
  ElementRef,
  inject,
  input,
  untracked,
} from '@angular/core';

/** Height of the action bar stuck to the bottom of the page, published on the document root. */
export const STICKY_ACTIONS_HEIGHT = '--page-sticky-actions-height';

/** Action bars on screen with their last measured height; usually one, two while routes swap. */
const heights = new Map<HTMLElement, number>();

function publish(root: HTMLElement): void {
  const tallest = Math.max(0, ...heights.values());
  if (tallest > 0) {
    root.style.setProperty(STICKY_ACTIONS_HEIGHT, `${tallest}px`);
  } else {
    root.style.removeProperty(STICKY_ACTIONS_HEIGHT);
  }
}

/**
 * Marks an action bar stuck to the bottom of the page (the Next / Save bar of a full-page
 * wizard) and publishes its height on the document root as `--page-sticky-actions-height`.
 * Whatever floats over the bottom of the window (the assistant bubble, the toasts) adds it to its
 * own offset, so it sits above the bar instead of covering its buttons:
 *
 * ```css
 * .floating {
 *   bottom: calc(var(--space-4) + var(--page-sticky-actions-height, 0px));
 * }
 * ```
 *
 * `[appStickyActions]="false"` leaves a bar out (the same editor shown in a side panel, where its
 * bar is not at the bottom of the window). The value is removed when the bar leaves the page.
 */
@Directive({ selector: '[appStickyActions]' })
export class StickyActionsDirective {
  /** Whether this bar is stuck to the bottom of the page; a bare attribute means it is. */
  readonly enabled = input(true, { alias: 'appStickyActions', transform: booleanAttribute });

  constructor() {
    const host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    const root = inject(DOCUMENT).documentElement;
    if (typeof ResizeObserver === 'undefined') {
      return;
    }
    const measure = (): void => {
      if (this.enabled()) {
        heights.set(host, host.offsetHeight);
      } else {
        heights.delete(host);
      }
      publish(root);
    };
    const observer = new ResizeObserver(() => untracked(measure));
    observer.observe(host);
    effect(() => {
      this.enabled();
      untracked(measure);
    });
    inject(DestroyRef).onDestroy(() => {
      observer.disconnect();
      heights.delete(host);
      publish(root);
    });
  }
}
