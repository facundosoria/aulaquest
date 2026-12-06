import { Injectable, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  NavigationCancel,
  NavigationEnd,
  NavigationError,
  NavigationSkipped,
  NavigationStart,
  Router,
} from '@angular/router';

import { I18nPort } from '../../i18n';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
  stripOrganizationRoutePrefix,
} from '../../organization/organization-route.util';
import { safeReturnUrl } from '../../utils/safe-return-url';

export interface NavigationOrigin {
  readonly url: string;
  readonly label: string;
  readonly trail?: readonly { readonly label: string; readonly path?: string }[];
}

function pathOf(url: string): string {
  return url.split(/[?#]/, 1)[0] ?? '/';
}

/** Completed in-app screens, captured before the outgoing page loses its breadcrumbs. */
@Injectable({ providedIn: 'root' })
export class NavigationHistoryService {
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort, { optional: true });
  private readonly currentUrl = signal(this.router.url);
  readonly entries = signal<readonly NavigationOrigin[]>([]);
  private currentLabel = '';
  private currentTrail: NavigationOrigin['trail'];
  private pending: NavigationOrigin | null = null;
  private pendingReplaceUrl = false;

  /** Challenge headers and breadcrumbs share the actual entry screen, including its query and fragment. */
  readonly isChallengeScreen = computed(() => {
    const path = stripOrganizationRoutePrefix(this.currentUrl());
    return (
      /^\/(?:challenges|attempts)(?:\/|$)/.test(path) ||
      /^\/courses\/[^/]+\/general\/(?:sections\/[^/]+\/)?challenge\//.test(path) ||
      /^\/courses\/[^/]+\/(?:question-bank\/.+|grades\/corrections(?:\/|$))/.test(path)
    );
  });

  /** Validated same-organization `returnUrl` query parameter of the active screen, if any. */
  readonly explicitReturnUrl = computed<string | null>(() => {
    const url = this.currentUrl();
    const rawQuery = url.split('?')[1]?.split('#', 1)[0] ?? '';
    if (!rawQuery) return null;
    const raw = new URLSearchParams(rawQuery).get('returnUrl')?.trim() ?? null;
    const safe = safeReturnUrl(raw);
    if (!safe) return null;
    const currentPrefix = organizationPathPrefix(url);
    const returnPrefix = organizationPathPrefix(safe);
    if (returnPrefix && currentPrefix && returnPrefix !== currentPrefix) return null;
    if (/\/(?:login|logout)(?:[/?#]|$)/.test(safe)) return null;
    const scoped = scopeOrganizationPath(currentPrefix, safe);
    if (stripOrganizationRoutePrefix(scoped) === stripOrganizationRoutePrefix(url)) return null;
    return scoped;
  });

  readonly challengeOrigin = computed(() => {
    if (!this.isChallengeScreen()) return null;
    const entries = this.entries();
    const returnUrl = this.explicitReturnUrl();
    if (returnUrl) {
      const returnClean = stripOrganizationRoutePrefix(returnUrl);
      const match = this.findLastMatchingEntry(entries, returnClean);
      return match ? { ...match, url: returnUrl, tree: this.router.parseUrl(returnUrl) } : null;
    }
    const origin = entries.at(-1);
    return origin ? { ...origin, tree: this.router.parseUrl(origin.url) } : null;
  });

  constructor() {
    if (this.i18n) {
      let lastLang = this.i18n.lang();
      effect(() => {
        const lang = this.i18n!.lang();
        if (lang !== lastLang) {
          lastLang = lang;
          this.entries.set([]);
          this.currentLabel = '';
          this.currentTrail = undefined;
        }
      });
    }
    this.router.events.pipe(takeUntilDestroyed()).subscribe(event => {
      if (event instanceof NavigationStart) {
        this.pending = {
          url: this.currentUrl(),
          label: this.currentLabel,
          trail: this.currentTrail,
        };
        this.pendingReplaceUrl = this.router.currentNavigation?.()?.extras.replaceUrl === true;
      } else if (
        event instanceof NavigationCancel ||
        event instanceof NavigationError ||
        event instanceof NavigationSkipped
      ) {
        this.pending = null;
        this.pendingReplaceUrl = false;
      } else if (event instanceof NavigationEnd) {
        const from = this.pending;
        const replaceUrl = this.pendingReplaceUrl;
        const next = event.urlAfterRedirects;
        if (from && pathOf(from.url) !== pathOf(next)) {
          const nextClean = stripOrganizationRoutePrefix(next);
          if (
            organizationPathPrefix(from.url) !== organizationPathPrefix(next) ||
            /\/(?:login|logout)(?:[/?#]|$)/.test(next)
          ) {
            this.entries.set([]);
          } else {
            const existingIndex = this.findLastMatchingEntryIndex(this.entries(), nextClean);
            if (existingIndex >= 0) {
              this.entries.update(entries => entries.slice(0, existingIndex));
            } else if (
              !replaceUrl &&
              from.label &&
              !/\/(?:login|logout)(?:[/?#]|$)/.test(from.url) &&
              !this.isNavigatingUpToAncestor(from, nextClean)
            ) {
              this.entries.update(entries => [...entries.slice(-19), from]);
            }
          }
        }
        this.currentUrl.set(next);
        this.currentLabel = '';
        this.currentTrail = undefined;
        this.pending = null;
        this.pendingReplaceUrl = false;
      }
    });
  }

  /** Async page titles may update only the completed screen, never a navigation already in progress. */
  rememberLabel(url: string, label: string, trail?: NavigationOrigin['trail']): void {
    if (!this.pending && url === this.currentUrl() && label) {
      this.currentLabel = label;
      this.currentTrail = trail?.map(crumb => ({ ...crumb }));
    }
  }

  /**
   * Moving from a cold-loaded child up to its parent (either by path prefix or by an ancestor in
   * the outgoing breadcrumb trail) must not push the child onto `entries[]`, or Back on the parent
   * would loop back down into the child.
   */
  private isNavigatingUpToAncestor(from: NavigationOrigin, nextClean: string): boolean {
    const fromClean = stripOrganizationRoutePrefix(from.url);
    if (nextClean !== '/' && fromClean.startsWith(`${nextClean}/`)) {
      return true;
    }
    const ancestors = from.trail?.slice(0, -1) ?? [];
    return ancestors.some(
      crumb => !!crumb.path && stripOrganizationRoutePrefix(crumb.path) === nextClean,
    );
  }

  private findLastMatchingEntryIndex(
    entries: readonly NavigationOrigin[],
    cleanPath: string,
  ): number {
    for (let i = entries.length - 1; i >= 0; i--) {
      if (stripOrganizationRoutePrefix(entries[i].url) === cleanPath) return i;
    }
    return -1;
  }

  private findLastMatchingEntry(
    entries: readonly NavigationOrigin[],
    cleanPath: string,
  ): NavigationOrigin | null {
    const index = this.findLastMatchingEntryIndex(entries, cleanPath);
    return index >= 0 ? entries[index] : null;
  }
}
