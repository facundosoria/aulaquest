import { afterNextRender, Injector } from '@angular/core';

export interface FocusFirstInvalidOptions {
  /**
   * Explicit injector for `afterNextRender` when called outside an injection context (e.g. inside
   * an event handler or `submit()` callback).
   */
  injector?: Injector;
}

function isInjector(value: unknown): value is Injector {
  return (
    value !== null &&
    typeof value === 'object' &&
    typeof (value as { get?: unknown }).get === 'function'
  );
}

/**
 * Moves the focus to the first field marked `aria-invalid="true"` inside `host`. Meant for the
 * `onInvalid` callback of Signal Forms' `submit()`, so a keyboard or screen reader user lands on
 * the first error instead of searching for it.
 *
 * The focus moves in `afterNextRender` because in zoneless Angular the view re-renders after the
 * submit marks the fields as touched and the kit updates `aria-invalid`.
 *
 * @param host element that contains the form, e.g. the component host.
 * @param injectorOrOptions optional `Injector` or options object when called outside injection context.
 */
export function focusFirstInvalid(
  host: ParentNode,
  injectorOrOptions?: Injector | FocusFirstInvalidOptions,
): void {
  const options: FocusFirstInvalidOptions | undefined = isInjector(injectorOrOptions)
    ? { injector: injectorOrOptions }
    : injectorOrOptions;
  const focus = (): void => {
    host.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();
  };

  try {
    afterNextRender(focus, options);
  } catch {
    // Fallback when called outside an injection context without an explicit injector (e.g. plain DOM or unit tests).
    const schedule =
      typeof requestAnimationFrame === 'function' ? requestAnimationFrame : queueMicrotask;
    schedule(() => focus());
  }
}
