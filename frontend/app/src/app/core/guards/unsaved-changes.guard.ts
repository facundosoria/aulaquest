import { inject } from '@angular/core';
import { CanDeactivateFn, NavigationExtras, Router, UrlTree } from '@angular/router';
import { Observable } from 'rxjs';

/** A page that can hold unsaved work and knows how to ask before losing it. */
export interface LeaveConfirmable {
  /**
   * Tells whether the page can be left right away, or returns a Promise/Observable that resolves
   * once the user confirms or cancels leaving.
   *
   * **Recommended (async path):** Return a `Promise<boolean>` or `Observable<boolean>`. The router
   * holds the in-flight navigation directly until resolved, eliminating history duplication when navigating
   * with the browser's Back/Forward buttons.
   *
   * **Synchronous path:** When returning `false` synchronously (e.g. to open a modal dialog), the page
   * becomes responsible for resuming navigation upon confirmation:
   * - If `byHistory` is `true` (`popstate`), resume via `location.back()` or `history.go(-1)`. Do NOT call
   *   `router.navigateByUrl`, because doing so performs a push navigation that duplicates history entries.
   * - If `byHistory` is `false` (in-app links or buttons), resume with `router.navigateByUrl(targetUrl, extras)`.
   *
   * @param targetUrl the URL the router was heading to.
   * @param byHistory whether the browser's Back or Forward button started the navigation (`popstate`).
   * @param extras the router navigation extras (state, replaceUrl, info, etc.).
   */
  canLeave(
    targetUrl: string,
    byHistory?: boolean,
    extras?: NavigationExtras,
  ): boolean | UrlTree | Promise<boolean | UrlTree> | Observable<boolean | UrlTree>;
}

/**
 * Holds back any navigation away from a page with unsaved work: the sidebar, the navbar and the
 * browser's Back button, not only the page's own actions. The page decides and confirms; this
 * guard asks it and supports synchronous decisions, Promises, and Observables.
 *
 * `nextState` is optional in the router's signature; without it there is no navigation to hold
 * back and resume, so the guard lets it through.
 */
export const unsavedChangesGuard: CanDeactivateFn<LeaveConfirmable> = (
  component,
  _currentRoute,
  _currentState,
  nextState,
) => {
  if (!nextState) {
    return true;
  }
  // A routed page that has nothing to confirm (no `canLeave`) never holds the navigation back:
  // calling a missing method would throw and cancel the navigation.
  if (typeof component?.canLeave !== 'function') {
    return true;
  }
  const currentNav = inject(Router).currentNavigation();
  const byHistory = currentNav?.trigger === 'popstate';
  const extras = currentNav?.extras;
  return component.canLeave(nextState.url, byHistory, extras);
};
