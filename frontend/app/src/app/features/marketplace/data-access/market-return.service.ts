import { Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router } from '@angular/router';
import { filter } from 'rxjs';

import {
  organizationPathPrefix,
  scopeOrganizationPath,
  withoutOrganizationPrefix,
} from '../../../core/organization/organization-route.util';
import { safeReturnUrl } from '../../../core/utils/safe-return-url';

/** Query parameter the 3D world adds when it opens a course market (#1369). */
export const MARKET_RETURN_PARAM = 'returnTo';

/** A 3D world unit: `/roadmap/play/:courseId` or `/roadmap/play/:courseId/:sectionId`, with its query. */
const WORLD_URL = /^\/roadmap\/play\/[^/?#]+(\/[^/?#]+)?(\?[^#]*)?$/;

interface MarketReturn {
  readonly courseId: string;
  readonly url: string;
}

/**
 * The 3D world unit a course market was opened from, if any. `returnTo` travels in the query
 * string, so only a local world URL is accepted (no open redirect). The world may come with the
 * organization of its route (`/o/:slug/roadmap/play/...`): the way back always stays in the
 * organization of the market, never the one the query names.
 * @param raw value of the `returnTo` query parameter
 * @param prefix organization prefix of the market route (`/o/:slug`), empty when unscoped
 * @returns the world URL, or null when it is missing or not a world unit
 */
export function worldReturnUrl(raw: string | null | undefined, prefix = ''): string | null {
  // A fragment of the world URL (an anchor) is not part of the way back.
  const safe = safeReturnUrl(raw ?? null);
  const url = safe ? withoutOrganizationPrefix(safe).replace(/#.*$/, '') : null;
  return url && WORLD_URL.test(url) ? scopeOrganizationPath(prefix, url) : null;
}

/**
 * Remembers the world unit a student came from while they browse the tabs of that course's
 * market, which drop the query string. Leaving the course market, or switching to another
 * course, forgets it, so a market entered any other way offers no way back to the world.
 */
@Injectable({ providedIn: 'root' })
export class MarketReturnService {
  private readonly router = inject(Router);
  private readonly remembered = signal<MarketReturn | null>(this.follow(this.router.url, null));

  constructor() {
    // Every navigation is followed as it happens, also outside the market where nobody reads the
    // way back: a signal derived on read would skip those and keep it after the student left.
    this.router.events
      .pipe(
        filter((event): event is NavigationEnd => event instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe(event =>
        this.remembered.update(previous => this.follow(event.urlAfterRedirects, previous)),
      );
  }

  /**
   * The world URL to go back to from this course's market.
   * @param courseId course of the market page
   * @returns the world URL, or null when the market was not opened from the world
   */
  returnUrlFor(courseId: string): string | null {
    const remembered = this.remembered();
    return remembered?.courseId === courseId ? remembered.url : null;
  }

  private follow(rawUrl: string, previous: MarketReturn | null): MarketReturn | null {
    const tree = this.router.parseUrl(rawUrl);
    const prefix = organizationPathPrefix(rawUrl);
    const segments = (tree.root.children['primary']?.segments ?? []).map(segment => segment.path);
    // A route scoped to an organization starts with `o/:slug`: the market comes after it.
    const [feature, courseId, scope] = prefix ? segments.slice(2) : segments;
    // The course market lives in the course shell (`/courses/:courseId/market/**`).
    if (feature !== 'courses' || scope !== 'market' || !courseId) return null;
    const url = worldReturnUrl(tree.queryParamMap.get(MARKET_RETURN_PARAM), prefix);
    if (url) return { courseId, url };
    return previous?.courseId === courseId ? previous : null;
  }
}
