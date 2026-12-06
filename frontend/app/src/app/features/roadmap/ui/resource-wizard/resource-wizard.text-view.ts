import { type DestroyRef, type Signal, signal } from '@angular/core';

/** What the Texto / HTML editor shows: the source, the preview, or both side by side. */
export type TextView = 'code' | 'preview' | 'split';

/** Same breakpoint as the stylesheet (`width <= 900px` is the narrow layout). */
const WIDE_WINDOW_QUERY = '(min-width: 901px)';

/**
 * Whether the window is wide enough to show the source and the preview side by side. Follows the
 * window while the screen is open; without `matchMedia` the screen counts as narrow.
 */
export function watchWideWindow(destroyRef: DestroyRef): Signal<boolean> {
  if (typeof matchMedia !== 'function') return signal(false).asReadonly();
  const query = matchMedia(WIDE_WINDOW_QUERY);
  const wide = signal(query.matches);
  const onChange = (event: MediaQueryListEvent): void => wide.set(event.matches);
  query.addEventListener('change', onChange);
  destroyRef.onDestroy(() => query.removeEventListener('change', onChange));
  return wide.asReadonly();
}

/**
 * The view in effect. Side by side is the default on wide windows and not offered on narrow ones,
 * where the source is shown alone unless the preview was picked.
 */
export function effectiveTextView(choice: TextView | null, wide: boolean): TextView {
  if (!wide) return choice === 'preview' ? 'preview' : 'code';
  return choice ?? 'split';
}
