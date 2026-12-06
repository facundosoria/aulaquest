import { Location } from '@angular/common';
import { DestroyRef, InjectionToken, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationCancel, NavigationEnd, Router } from '@angular/router';
import { filter, take } from 'rxjs';

/** The part of the browser's Navigation API that tells where the current history entry is. */
interface NavigationApiWindow {
  navigation?: { currentEntry?: { index: number } | null };
}

/**
 * Index of the browser's current history entry, or undefined when the browser cannot tell
 * (no Navigation API). FormLeave uses it to know how far the user moved with Back or Forward.
 */
export const HISTORY_POSITION = new InjectionToken<() => number | undefined>('HISTORY_POSITION', {
  providedIn: 'root',
  factory: () => (): number | undefined => {
    if (typeof window === 'undefined') return undefined;
    const index = (window as unknown as NavigationApiWindow).navigation?.currentEntry?.index;
    return index !== undefined && index >= 0 ? index : undefined;
  },
});

/**
 * Leave protection shared by the pages that hold a form (goals, offers, auctions). Create it as a field of the page
 * (it needs an injection context). The page supplies whether the form is dirty, shows the
 * confirmation while `pendingUrl()` is set, and calls `leaveAfterSave` once a save succeeds.
 *
 * Known limitation: the history is kept exact for one leave at a time (a link, Cancel, the sidebar,
 * one Back or Forward, or several extra Back/Forward presses after a held Back or Forward). Mixing a
 * link-triggered confirmation with browser Back/Forward while it is open, or pressing Back and then
 * Forward before answering, can leave one history entry pointing at the wrong page. The URL always
 * matches the screen. Fixing it fully would need `canceledNavigationResolution: 'computed'` in the
 * app router, which is a shared setting outside the marketplace.
 */
export class FormLeave {
  private readonly router = inject(Router);
  private readonly location = inject(Location);
  private readonly historyPosition = inject(HISTORY_POSITION);
  /** The page is gone: a save that answers late must not move the person anywhere. */
  private destroyed = false;
  /** History index of the entry this page lives in, kept up to date after every navigation. */
  private ownPosition = this.historyPosition();
  /** URL held back while the confirmation is open; confirming resumes it. */
  readonly pendingUrl = signal<string | null>(null);
  /** Lets one navigation through the guard, whatever its outcome. */
  private allowed = false;
  /** How to put the history back if the user stays after a Back/Forward. */
  private pendingRestore: { state: unknown; steps: number } | null = null;
  /** History index the browser landed on for the held navigation. */
  private pendingLanded: number | undefined;

  constructor(private readonly isDirty: () => boolean) {
    const destroyRef = inject(DestroyRef);
    destroyRef.onDestroy(() => (this.destroyed = true));
    this.router.events
      .pipe(
        filter(event => event instanceof NavigationEnd),
        takeUntilDestroyed(destroyRef),
      )
      .subscribe(() => (this.ownPosition = this.historyPosition()));

    // Reload and tab close: the browser shows its own prompt. In-app navigation uses the guard.
    effect(onCleanup => {
      if (!this.isDirty() || typeof window === 'undefined') return;
      const handler = (event: BeforeUnloadEvent): void => {
        event.preventDefault();
        event.returnValue = '';
      };
      window.addEventListener('beforeunload', handler);
      onCleanup(() => window.removeEventListener('beforeunload', handler));
    });
  }

  /** Route guard hook: true when the page can be left, otherwise opens the confirmation. */
  canLeave(targetUrl: string): boolean {
    if (this.allowed || !this.isDirty()) return true;
    const fromHistory = this.router.currentNavigation()?.trigger === 'popstate';
    if (this.pendingUrl() === null) {
      this.pendingUrl.set(targetUrl);
      this.pendingLanded = fromHistory ? this.historyPosition() : undefined;
      this.pendingRestore = fromHistory ? this.restoreFromLanding() : null;
    } else if (fromHistory) {
      this.restoreExtraTraversal(targetUrl);
    }
    return false;
  }

  /**
   * Leaves through the held navigation.
   *
   * History, with entries [P, A, E] and the browser on E (the editor):
   * pressing Back moves the browser to A, but the guard cancels. With the router's default
   * `canceledNavigationResolution: 'replace'` the cancel rewrites that entry to E, leaving
   * [P, E*, E] with the browser on E*. Resuming with a plain push would give [P, E*, A], so
   * the next Back would reopen the discarded editor. Replacing E* with A gives [P, A, E]
   * on A, and the next Back reaches P. Links, Cancel and menu navigations are pushes
   * that the router never rewrote, so they keep pushing.
   */
  confirm(): void {
    const url = this.pendingUrl();
    // Replacing the rewritten entry is only right when the history could be tracked; otherwise
    // this is a normal navigation.
    const replaceUrl = this.pendingRestore !== null;
    this.clearPending();
    if (url === null) return;
    void this.navigateAllowed(() => this.router.navigateByUrl(url, { replaceUrl }));
  }

  /**
   * Stays on the page with the form untouched.
   *
   * After a Back the router's cancel left the history as [P, E*, E] with the browser on E*
   * (see `confirm`). The next Back would skip A. So A is put back on that entry and the browser
   * moves forward to E again; after a Forward the same happens in the other direction.
   * Neither step starts a navigation to a different URL: the move lands on the URL already
   * shown, which the router ignores, so the guard does not ask again.
   *
   * Known limitation: the history is only restored exactly where the browser reports history
   * positions (Navigation API: Chromium, Safari, recent Firefox), which also covers jumps of
   * several entries and extra Back/Forward presses while the confirmation is open. Without
   * them nothing is touched and the router's default result stays: the address bar shows the
   * editor, matching the screen, but the entry the browser landed on stays rewritten. If the
   * browser has moved away from that entry meanwhile, the restoration is skipped for the same
   * reason: it must never leave the URL and the screen out of sync.
   */
  stay(): void {
    const url = this.pendingUrl();
    const restore = this.pendingRestore;
    const landed = this.pendingLanded;
    this.clearPending();
    if (url === null || restore === null) return;
    const now = this.historyPosition();
    if (landed !== undefined && now !== undefined && now !== landed) return;
    this.location.replaceState(url, '', restore.state);
    this.location.historyGo(restore.steps);
  }

  /**
   * Navigates away after a successful save, without asking. Does nothing once the page is
   * destroyed: the person left on their own (a course switch, say) and must not be taken back.
   */
  leaveAfterSave(commands: unknown[]): void {
    if (this.destroyed) return;
    void this.navigateAllowed(() => this.router.navigate(commands));
  }

  /**
   * How to undo a held Back/Forward: the state of the entry the browser landed on and the steps
   * from it to this page's entry (positive after a Back, negative after a Forward). Null when
   * the browser cannot report history positions.
   */
  private restoreFromLanding(): { state: unknown; steps: number } | null {
    const landed = this.historyPosition();
    const own = this.ownPosition;
    if (landed === undefined || own === undefined || landed === own) return null;
    return { state: this.location.getState(), steps: own - landed };
  }

  /**
   * Another Back/Forward while the confirmation is open: the router cancels it too and rewrites
   * the entry it landed on. Once that cancel is done, the entry gets its URL back and the browser
   * returns to the entry of the held navigation, which `stay` or `confirm` then deal with.
   */
  private restoreExtraTraversal(url: string): void {
    const landed = this.historyPosition();
    const anchor = this.pendingLanded;
    if (landed === undefined || anchor === undefined || landed === anchor) return;
    const state = this.location.getState();
    this.router.events
      .pipe(
        filter(event => event instanceof NavigationCancel),
        take(1),
      )
      .subscribe(() => {
        this.location.replaceState(url, '', state);
        this.location.historyGo(anchor - landed);
      });
  }

  private clearPending(): void {
    this.pendingUrl.set(null);
    this.pendingRestore = null;
    this.pendingLanded = undefined;
  }

  private navigateAllowed(navigate: () => Promise<boolean>): Promise<boolean> {
    this.allowed = true;
    return navigate().finally(() => {
      this.allowed = false;
    });
  }
}
