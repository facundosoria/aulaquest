import type { Router, UrlTree } from '@angular/router';

import { gateReturnUrl } from '../auth/auth-navigation.util';
import { organizationSegmentFromPath, organizationSlugFromUrl } from './organization-slug.util';

/** Returns the active organization URL prefix without its query or fragment. */
export function organizationPathPrefix(url: string): string {
  const path = url.split(/[?#]/, 1)[0] ?? '/';
  const segment = organizationSegmentFromPath(path);
  return segment ? `/o/${segment}` : '';
}

/** Whether the current URL belongs to the platform namespace. */
export function isPlatformRoute(url: string): boolean {
  const path = url.split(/[?#]/, 1)[0] ?? '/';
  return path === '/platform' || path.startsWith('/platform/');
}

/** Adds the organization prefix to a feature path when the active route is scoped. */
export function scopeOrganizationPath(prefix: string, path: string): string {
  if (!prefix || path === prefix || path.startsWith(`${prefix}/`)) return path;
  return `${prefix}${path}`;
}

/**
 * Removes the organization segment (`/o/:slug`) of a URL and keeps the rest of it, query and
 * fragment included; an unscoped URL comes back as it is.
 */
export function withoutOrganizationPrefix(url: string): string {
  return url.replace(/^\/o\/[^/?#]+(?=[/?#]|$)/, '');
}

/** Removes the active organization segment before comparing a scoped route with feature paths. */
export function stripOrganizationRoutePrefix(url: string): string {
  const path = url.split(/[?#]/, 1)[0] ?? '/';
  return withoutOrganizationPrefix(path) || '/';
}

/** Builds a same-organization login redirect while retaining the full original URL. */
export function organizationLoginTree(
  router: Router,
  currentUrl: string,
  slug: string | null,
  reason?: string,
): UrlTree {
  const resolvedUrl = initialUrl(currentUrl);
  const parsed = router.parseUrl(resolvedUrl);
  const organizationSlug = slug ?? organizationSlugFromUrl(resolvedUrl);
  const target =
    organizationSlug && !isPlatformRoute(resolvedUrl)
      ? ['/o', organizationSlug, 'login']
      : ['/platform', 'login'];
  const returnUrl = gateReturnUrl(resolvedUrl);
  const queryParams = {
    ...parsed.queryParams,
    ...(reason ? { reason } : {}),
    ...(returnUrl ? { returnUrl } : {}),
  };

  return router.createUrlTree(target, {
    queryParams,
    fragment: parsed.fragment ?? undefined,
  });
}

function initialUrl(url: string): string {
  if (url && url !== '/') return url;
  if (typeof location === 'undefined') return url || '/';
  return `${location.pathname}${location.search}${location.hash}`;
}
