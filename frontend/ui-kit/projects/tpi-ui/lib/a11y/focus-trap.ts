import {
  booleanAttribute,
  Directive,
  DOCUMENT,
  effect,
  ElementRef,
  inject,
  input,
  untracked,
} from '@angular/core';

const TABBABLE_SELECTOR = [
  'a[href]',
  'area[href]',
  'button',
  'input:not([type="hidden"])',
  'select',
  'textarea',
  'summary',
  '[contenteditable=""]',
  '[contenteditable="true"]',
  '[tabindex]',
].join(',');

function isTabbable(element: HTMLElement): boolean {
  if (element.tabIndex < 0) return false;
  if ((element as HTMLElement & { disabled?: boolean }).disabled) return false;
  if (element.closest('[hidden],[inert]')) return false;
  if (element.closest('fieldset[disabled]') && !element.closest('fieldset[disabled] > legend')) {
    return false;
  }
  const view = element.ownerDocument.defaultView;
  if (!view) return true;
  for (let node: HTMLElement | null = element; node; node = node.parentElement) {
    if (view.getComputedStyle(node).display === 'none') return false;
  }
  return view.getComputedStyle(element).visibility !== 'hidden';
}

/**
 * Keeps keyboard focus inside its host, for dialogs and other overlays.
 *
 * While enabled, Tab on the last focusable element moves to the first and Shift+Tab on the first
 * moves to the last. When the trap turns on it moves focus inside (the first focusable element,
 * or the host itself when there is none) and, when it turns off or the host is destroyed, it
 * returns focus to the element that had it before.
 *
 * It does not block pointer interaction or hide the rest of the page: pair it with a backdrop and
 * `aria-modal`.
 *
 * @example
 * ```html
 * <div role="dialog" aria-modal="true" aria-label="Settings" [genericFocusTrap]="open()">
 *   <button type="button">Save</button>
 * </div>
 * ```
 */
@Directive({
  selector: '[genericFocusTrap]',
  host: {
    '(keydown)': 'onKeydown($event)',
  },
})
export class GenericFocusTrap {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly document = inject(DOCUMENT);

  /** Turns the trap on or off. The bare attribute (`genericFocusTrap`) means on. */
  readonly enabled = input(true, { alias: 'genericFocusTrap', transform: booleanAttribute });
  /** Moves focus into the host when the trap turns on. */
  readonly autoFocus = input(true, {
    alias: 'genericFocusTrapAutoFocus',
    transform: booleanAttribute,
  });
  /** Returns focus to the previously focused element when the trap turns off. */
  readonly restoreFocus = input(true, {
    alias: 'genericFocusTrapRestoreFocus',
    transform: booleanAttribute,
  });

  constructor() {
    effect(onCleanup => {
      if (!this.enabled()) return;
      const previous = this.document.activeElement as HTMLElement | null;
      untracked(() => {
        if (this.autoFocus()) this.focusInside();
      });
      onCleanup(() => {
        if (untracked(this.restoreFocus) && previous?.isConnected) previous.focus();
      });
    });
  }

  /** Focusable elements inside the host, in tab order. */
  tabbables(): HTMLElement[] {
    return Array.from(
      this.host.nativeElement.querySelectorAll<HTMLElement>(TABBABLE_SELECTOR),
    ).filter(isTabbable);
  }

  /** Moves focus to the first focusable element, or to the host when there is none. */
  focusInside(): void {
    const [first] = this.tabbables();
    if (first) {
      first.focus();
      return;
    }
    const host = this.host.nativeElement;
    if (!host.hasAttribute('tabindex')) host.setAttribute('tabindex', '-1');
    host.focus();
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (!this.enabled() || event.key !== 'Tab' || event.defaultPrevented) return;
    const host = this.host.nativeElement;
    const tabbables = this.tabbables();
    if (tabbables.length === 0) {
      event.preventDefault();
      this.focusInside();
      return;
    }
    const first = tabbables[0];
    const last = tabbables[tabbables.length - 1];
    const active = this.document.activeElement;
    if (event.shiftKey && (active === first || active === host)) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && active === last) {
      event.preventDefault();
      first.focus();
    }
  }
}
