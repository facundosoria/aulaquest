import { afterRenderEffect, DOCUMENT, ElementRef, inject, signal, Signal } from '@angular/core';

const FOCUSABLE = [
  'a[href]',
  'area[href]',
  'button:not([disabled])',
  'input:not([disabled]):not([type="hidden"])',
  'select:not([disabled])',
  'textarea:not([disabled])',
  'iframe',
  '[contenteditable]:not([contenteditable="false"])',
  '[tabindex]',
].join(',');

/**
 * Modal dialog focus (WCAG 2.4.3, ARIA APG dialog pattern) for the kit's modal, drawer and course
 * modal. While `panel` is rendered: focus moves into it (to an `[autofocus]` control or the first
 * control inside an `[autofocus]` kit component, else to the panel itself so the dialog name is
 * announced first), Tab and Shift+Tab wrap inside it, and when
 * it goes away focus returns to the element that had it before opening. The page behind it does
 * not scroll meanwhile.
 *
 * The containing `.overlay` declares `popover="manual"` in its template and is shown here, so it
 * enters the browser top layer in the same render, before the first paint. That escapes
 * `container-type`, `transform`, and sticky ancestors. In the top layer `--z-modal` no longer
 * applies: an open dialog sits above any z-index (toasts included), and two open dialogs stack in
 * the order they were shown. Browsers without the Popover API keep the fixed, z-indexed overlay.
 *
 * With `modal` false (a non-modal side panel) the page stays usable: focus still moves into the
 * panel on open and returns to the opener on close, but Tab is not trapped and the page keeps
 * scrolling.
 *
 * Call it from the component's injection context with the panel `viewChild`.
 */
export function useDialogFocus(
  panel: Signal<ElementRef<HTMLElement> | undefined>,
  modal: Signal<boolean> = signal(true),
): void {
  const document = inject(DOCUMENT);

  afterRenderEffect(onCleanup => {
    const element = panel()?.nativeElement;
    if (!element) return;
    const isModal = modal();
    const opener = document.activeElement as HTMLElement | null;
    const unlockScroll = isModal ? lockScroll(document) : () => undefined;

    const overlay = element.closest<HTMLElement>('.overlay');
    if (overlay && typeof overlay.showPopover === 'function') {
      try {
        if (!overlay.matches(':popover-open')) overlay.showPopover();
      } catch (error) {
        // Only the "already open / not connected" case is expected; anything else is a real bug.
        if (!(error instanceof DOMException && error.name === 'InvalidStateError')) throw error;
      }
    }

    // `autofocus` on a kit component lands on its non-focusable host: focus the control inside.
    const marked = Array.from(element.querySelectorAll<HTMLElement>('[autofocus]'));
    const initial = marked
      .map(el => (el.matches(FOCUSABLE) ? el : tabbables(el)[0]))
      .find((el): el is HTMLElement => !!el);
    (initial ?? element).focus();

    const onKeydown = (event: KeyboardEvent) => {
      // A dialog nested inside this one handles its own Tab.
      if (
        event.key !== 'Tab' ||
        (event.target as Element).closest('[aria-modal="true"]') !== element
      )
        return;
      const items = tabbables(element);
      if (!items.length) {
        event.preventDefault();
        return;
      }
      const first = items[0];
      const last = items[items.length - 1];
      const active = document.activeElement;
      if (event.shiftKey && (active === first || active === element)) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && active === last) {
        event.preventDefault();
        first.focus();
      }
    };
    if (isModal) element.addEventListener('keydown', onKeydown);

    onCleanup(() => {
      if (overlay && typeof overlay.hidePopover === 'function') {
        try {
          if (overlay.matches(':popover-open')) overlay.hidePopover();
        } catch (error) {
          if (!(error instanceof DOMException && error.name === 'InvalidStateError')) throw error;
        }
      }
      element.removeEventListener('keydown', onKeydown);
      unlockScroll();
      // Only take focus back if it was left inside the dialog (or dropped to the body): a consumer
      // that already moved it somewhere else on close keeps that choice.
      const active = document.activeElement;
      const lost = !active || active === document.body || element.contains(active);
      if (lost && opener?.isConnected) opener.focus();
    });
  });
}

/** Open dialogs sharing the scroll lock, so closing a nested one keeps the page locked. */
let scrollLocks = 0;
let restoreScroll: (() => void) | null = null;

/**
 * Stops the page behind a dialog from scrolling. The scrollbar width becomes padding so the
 * content does not shift sideways. Returns the release; the page scrolls again after the last one.
 */
function lockScroll(document: Document): () => void {
  if (scrollLocks++ === 0) {
    const body = document.body;
    const { overflow, paddingRight } = body.style;
    const scrollbar =
      (document.defaultView?.innerWidth ?? 0) - document.documentElement.clientWidth;
    if (scrollbar > 0) {
      const current = document.defaultView?.getComputedStyle(body).paddingRight ?? '0px';
      body.style.paddingRight = `calc(${current} + ${scrollbar}px)`;
    }
    body.style.overflow = 'hidden';
    restoreScroll = () => {
      body.style.overflow = overflow;
      body.style.paddingRight = paddingRight;
    };
  }
  let released = false;
  return () => {
    if (released) return;
    released = true;
    if (--scrollLocks === 0) {
      restoreScroll?.();
      restoreScroll = null;
    }
  };
}

function tabbables(root: HTMLElement): HTMLElement[] {
  return Array.from(root.querySelectorAll<HTMLElement>(FOCUSABLE)).filter(
    el =>
      el.tabIndex >= 0 &&
      !el.closest('[hidden], [inert]') &&
      getComputedStyle(el).visibility !== 'hidden' &&
      getComputedStyle(el).display !== 'none',
  );
}
