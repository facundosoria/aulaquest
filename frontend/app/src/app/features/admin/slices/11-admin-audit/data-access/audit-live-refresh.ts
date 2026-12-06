import { DOCUMENT, DestroyRef, inject } from '@angular/core';

/**
 * How often the audit asks for its history again while it is on screen. No service pushes audit
 * events, so the screen refreshes itself: a change made elsewhere shows within this time.
 */
export const AUDIT_REFRESH_MS = 10_000;

/**
 * Calls `reload` every {@link AUDIT_REFRESH_MS} while the browser tab is visible, and at once when
 * it is shown again; a hidden tab asks nothing. It stops when the caller is destroyed. Call it from
 * an injection context (a constructor or a field initializer).
 *
 * The audit tabs stay mounted while hidden, so each one says whether it is the one on screen with
 * `isActive`: an inactive tab asks nothing. It does not reload when it becomes active again; its
 * next tick (at most {@link AUDIT_REFRESH_MS} later) brings the history up to date.
 *
 * @param reload asks for the history again, keeping what is on screen while it arrives
 * @param isActive whether the caller is on screen right now; read on every tick, so it may be a
 *   signal read. Defaults to always active.
 */
export function refreshWhileVisible(
  reload: () => void,
  isActive: () => boolean = (): boolean => true,
): void {
  const document = inject(DOCUMENT);
  const whenVisible = (): void => {
    if (!document.hidden && isActive()) {
      reload();
    }
  };
  const timer = setInterval(whenVisible, AUDIT_REFRESH_MS);
  document.addEventListener('visibilitychange', whenVisible);
  inject(DestroyRef).onDestroy(() => {
    clearInterval(timer);
    document.removeEventListener('visibilitychange', whenVisible);
  });
}
