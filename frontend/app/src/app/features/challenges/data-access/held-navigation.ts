import { Signal, inject, signal } from '@angular/core';
import { I18nPort } from '../../../core/i18n';
import { ToastService } from '../../../core/services/toast.service';
import { NavigationBehaviorOptions, Router } from '@angular/router';

/** A navigation the leave guard held back, kept with what it needs to run again as it was. */
export interface HeldNavigation {
  /** The URL the router was heading to. */
  url: string;
  /** The router extras of the held navigation (for example the `state` of a back link). */
  extras: NavigationBehaviorOptions;
  /** Whether it came from the browser's Back or Forward button. */
  fromHistory: boolean;
}

/** What a page uses to hold back and replay the navigation that leaves it. */
export interface HeldNavigationRef {
  /** The held navigation while the confirmation is open, or null. */
  readonly pending: Signal<HeldNavigation | null>;
  /** Whether a navigation the page allowed is running. */
  isBypassed(): boolean;
  /**
   * Keeps the navigation the router is running now. The first one wins while a confirmation is
   * already open.
   * @param targetUrl the URL the router was heading to
   * @returns whether this call held a new navigation
   */
  hold(targetUrl: string): boolean;
  /**
   * Runs the held navigation again, with its state. One that came from Back or Forward replaces
   * the history entry the router restored, so leaving does not add a new entry.
   */
  confirm(): void;
  /** Drops the held navigation and stays on the page. */
  cancel(): void;
  /**
   * Runs a navigation without the leave guard asking (a confirmed leave, a redirect, the return
   * after a save). A rejected navigation, such as a chunk that fails to load, resolves to false.
   */
  runUnguarded(navigate: () => Promise<boolean>): Promise<boolean>;
}

/**
 * Holds back the navigation that leaves a page with unsaved work while the page asks, and runs it
 * again once the user confirms. Call it in the page's injection context; the page keeps deciding
 * when there is work at stake and shows its own confirmation while `pending()` is set.
 */
export function injectHeldNavigation(): HeldNavigationRef {
  const router = inject(Router);
  const toast = inject(ToastService, { optional: true });
  const i18n = inject(I18nPort, { optional: true });
  const pending = signal<HeldNavigation | null>(null);
  // Set while a navigation the page already allowed is running, so the guard lets it through.
  let bypass = false;

  const runUnguarded = (navigate: () => Promise<boolean>): Promise<boolean> => {
    bypass = true;
    return navigate()
      .catch(() => {
        const message =
          i18n?.t('errors.navigationFailed') ??
          'No pudimos redirigirte a la página solicitada. Probá de nuevo.';
        toast?.error(message);
        return false;
      })
      .finally(() => {
        bypass = false;
      });
  };

  return {
    pending: pending.asReadonly(),

    isBypassed: (): boolean => bypass,

    hold(targetUrl: string): boolean {
      if (pending()) return false;
      const navigation = router.currentNavigation();
      const { state, info, browserUrl } = navigation?.extras ?? {};
      pending.set({
        url: targetUrl,
        extras: { state, info, browserUrl },
        fromHistory: navigation?.trigger === 'popstate',
      });
      return true;
    },

    confirm(): void {
      const held = pending();
      pending.set(null);
      if (!held) return;
      void runUnguarded(() =>
        router.navigateByUrl(held.url, {
          ...held.extras,
          ...(held.fromHistory ? { replaceUrl: true } : {}),
        }),
      );
    },

    cancel(): void {
      pending.set(null);
    },

    runUnguarded,
  };
}
