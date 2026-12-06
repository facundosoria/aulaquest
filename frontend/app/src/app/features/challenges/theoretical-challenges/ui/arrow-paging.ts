import { DestroyRef, DOCUMENT, inject } from '@angular/core';

/** Where the arrows keep their own meaning: moving the text cursor, a menu, a list or a slider. */
const OWN_ARROWS =
  'input, textarea, select, [contenteditable="true"], [role="menu"], [role="listbox"], ' +
  '[role="slider"], [role="tablist"], [role="radiogroup"], [role="grid"]';

/** How a list pages with the keyboard. */
export interface ArrowPagingOptions {
  /** Moves one page back (-1) or forward (1); the list keeps it within its pages. */
  step: (delta: -1 | 1) => void;
  /**
   * The element the keys must come from, e.g. the drawer the list lives in. Without it the keys
   * count from anywhere in the page while no modal (a drawer, a confirmation) is open.
   */
  within?: () => Element | null;
}

/**
 * Pages a list with ← and → (no modifier keys), as the arrows of its pager do. The keys are left
 * alone while the professor types in a field, works a menu or a control that uses the arrows, or
 * has a confirmation open. The listener lives as long as the component that calls this.
 */
export function arrowPaging({ step, within }: ArrowPagingOptions): void {
  const document = inject(DOCUMENT);

  const onKeydown = (event: KeyboardEvent): void => {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
    if (
      event.defaultPrevented ||
      event.altKey ||
      event.ctrlKey ||
      event.metaKey ||
      event.shiftKey
    ) {
      return;
    }
    const target = event.target instanceof Element ? event.target : null;
    if (target?.closest(OWN_ARROWS) || document.querySelector('[role="alertdialog"]')) return;

    const area = within?.();
    if (within) {
      if (!area || !target || !area.contains(target)) return;
    } else if (document.querySelector('[aria-modal="true"]')) {
      return;
    }
    event.preventDefault();
    step(event.key === 'ArrowLeft' ? -1 : 1);
  };

  document.addEventListener('keydown', onKeydown);
  inject(DestroyRef).onDestroy(() => document.removeEventListener('keydown', onKeydown));
}
