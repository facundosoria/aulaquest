import { DestroyRef, Directive, ElementRef, inject } from '@angular/core';

/**
 * Publishes the height of a sticky element as `--sticky-height`, so its stylesheet can stick a box
 * taller than the screen by its bottom edge instead of its top. Without it, that box keeps its end
 * (often its main button) below the screen for as long as its column scrolls:
 *
 * ```css
 * .card {
 *   position: sticky;
 *   top: min(var(--top), calc(100dvh - var(--sticky-height, 0px) - var(--space-4)));
 * }
 * ```
 *
 * A box that fits keeps `var(--top)`; a taller one scrolls with the page until its end shows,
 * and stays there.
 */
@Directive({ selector: '[appStickyFit]' })
export class StickyFitDirective {
  constructor() {
    const host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    if (typeof ResizeObserver === 'undefined') {
      return;
    }
    const observer = new ResizeObserver(() =>
      host.style.setProperty('--sticky-height', `${host.offsetHeight}px`),
    );
    observer.observe(host);
    inject(DestroyRef).onDestroy(() => observer.disconnect());
  }
}
