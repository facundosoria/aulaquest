import { ChangeDetectionStrategy, Component, DOCUMENT, inject, input } from '@angular/core';

/**
 * "Skip to content" link for keyboard and screen reader users (WCAG 2.4.1). It stays off screen
 * until it receives focus, so place it first in the page, before the navigation.
 *
 * Activating it moves focus to the target element, giving it `tabindex="-1"` when it is not
 * focusable, instead of relying on the URL hash (which would clash with the router).
 *
 * @example
 * ```html
 * <generic-skip-link target="main-content" />
 * <nav>…</nav>
 * <main id="main-content">…</main>
 * ```
 */
@Component({
  selector: 'generic-skip-link',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<a class="skip-link" [attr.href]="'#' + target()" (click)="skip($event)">{{
    label()
  }}</a>`,
  styleUrl: './skip-link.css',
})
export class GenericSkipLink {
  private readonly document = inject(DOCUMENT);

  /** `id` of the element to move focus to (without `#`). */
  readonly target = input('main-content');
  /** Link text. */
  readonly label = input('Saltar al contenido');

  /** Focuses the target. Leaves the native link behaviour alone when the target is missing. */
  protected skip(event: Event): void {
    const element = this.document.getElementById(this.target());
    if (!element) return;
    event.preventDefault();
    if (!element.hasAttribute('tabindex') && element.tabIndex < 0) {
      element.setAttribute('tabindex', '-1');
    }
    element.focus();
    element.scrollIntoView?.({ block: 'start' });
  }
}
