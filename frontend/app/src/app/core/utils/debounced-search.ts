import { Signal, WritableSignal, effect, signal, untracked } from '@angular/core';

/** Wait after the last keystroke before a server list reads the new search. */
export const SEARCH_DEBOUNCE_MS = 300;

export interface DebouncedSearch {
  /** What the search field shows; bind it two-way to `generic-search-field`. */
  readonly text: WritableSignal<string>;
  /** The trimmed text a server list reads: it follows `text` after the debounce. */
  readonly applied: Signal<string>;
  /** Applies the text at once, e.g. when the person presses Enter. */
  applyNow(): void;
  /** Empties both the field and the applied search. */
  clear(): void;
}

/**
 * Search box of a server list: typing waits {@link SEARCH_DEBOUNCE_MS} before it reaches `applied`,
 * emptying it applies at once, and Enter applies the text without waiting. Call it in an injection
 * context (a field initializer): it owns an effect that ends with the component.
 *
 * @param delayMs the wait after the last keystroke
 * @returns the text of the field and the search applied to the list
 */
export function debouncedSearch(delayMs: number = SEARCH_DEBOUNCE_MS): DebouncedSearch {
  const text = signal('');
  const applied = signal('');

  effect(onCleanup => {
    const next = text().trim();
    if (next === untracked(applied)) return;
    if (next === '') {
      applied.set('');
      return;
    }
    const timer = setTimeout(() => applied.set(next), delayMs);
    onCleanup(() => clearTimeout(timer));
  });

  return {
    text,
    applied: applied.asReadonly(),
    applyNow: (): void => applied.set(text().trim()),
    clear: (): void => {
      text.set('');
      applied.set('');
    },
  };
}
