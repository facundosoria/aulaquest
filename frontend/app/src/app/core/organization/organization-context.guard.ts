import { HttpErrorResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { CanActivateFn, ResolveFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';

import { ApiError } from '../models/problem-details.model';
import { TokenStoreService } from '../services/token-store.service';
import { OrganizationContextService } from './organization-context.service';
import { PublicOrganization } from './organization.models';
import { organizationPathPrefix, stripOrganizationRoutePrefix } from './organization-route.util';

/** Supplies organization branding to the auth stage as resolved route data. */
export const organizationBrandResolver: ResolveFn<PublicOrganization | null> = () =>
  inject(OrganizationContextService).organization();

/** Removes any previous organization brand before opening platform screens. */
export const platformContextGuard: CanActivateFn = () => {
  inject(OrganizationContextService).clear();
  return true;
};

/**
 * Keeps platform sessions out of the legacy root shell, whose routes are organization-scoped, and
 * moves organization sessions that land there (absolute links such as `/courses`) back under
 * their own `/o/:slug` namespace, so no screen renders without the organization context.
 */
export const organizationSessionGuard: CanActivateFn = (_route, state) => {
  const tokenStore = inject(TokenStoreService);
  if (!tokenStore.isAuthenticated()) return true;

  const router = inject(Router);
  const parsed = router.parseUrl(state.url);
  if (tokenStore.organizationId() === null) {
    return router.createUrlTree(['/platform'], {
      queryParams: parsed.queryParams,
      fragment: parsed.fragment ?? undefined,
    });
  }

  const sessionSlug = tokenStore.organizationSlug();
  if (!sessionSlug || organizationPathPrefix(state.url)) return true;

  const segments = parsed.root.children['primary']?.segments.map(segment => segment.path) ?? [];
  return router.createUrlTree(['/o', sessionSlug, ...segments], {
    queryParams: parsed.queryParams,
    fragment: parsed.fragment ?? undefined,
  });
};

function tailPath(url: string): string {
  const path = url.split(/[?#]/, 1)[0] ?? '';
  return path.split('/').filter(Boolean).at(-1) ?? '';
}

/** Loads public branding before any organization route can instantiate a screen. */
export const organizationContextGuard: CanActivateFn = (route, state) => {
  const context = inject(OrganizationContextService);
  const tokenStore = inject(TokenStoreService);
  const router = inject(Router);
  const slug =
    route.paramMap.get('slug') ??
    route.pathFromRoot
      .map(ancestor => ancestor.paramMap.get('slug'))
      .find((value): value is string => value !== null);
  if (!slug) return router.createUrlTree(['/organization-not-found']);

  if (tailPath(state.url) === 'organization-not-found') {
    context.clear();
    return true;
  }
  if (tailPath(state.url) === 'organization-unavailable') return true;

  // A signed-in member of another organization goes back to their own organization before the
  // requested one is looked up, and without a notice: the answer must not reveal whether that
  // slug exists.
  const activeSlug = tokenStore.isAuthenticated() ? tokenStore.organizationSlug() : null;
  if (activeSlug && tokenStore.organizationId() !== null && activeSlug !== slug) {
    const requested = router.parseUrl(state.url);
    const targetSegments = stripOrganizationRoutePrefix(state.url).split('/').filter(Boolean);
    return router.createUrlTree(['/o', activeSlug, ...targetSegments], {
      queryParams: requested.queryParams,
      fragment: requested.fragment ?? undefined,
    });
  }

  return context.load(slug).pipe(
    map(organization => {
      if (organization.slug !== slug || !tokenStore.isAuthenticated()) return true;

      const queryAndFragment = router.parseUrl(state.url);
      if (tokenStore.organizationId() === null) {
        context.clear();
        return router.createUrlTree(['/platform'], {
          queryParams: queryAndFragment.queryParams,
          fragment: queryAndFragment.fragment ?? undefined,
        });
      }

      const sessionSlug = tokenStore.organizationSlug();
      if (sessionSlug && sessionSlug !== slug) {
        const scopedPath = stripOrganizationRoutePrefix(state.url);
        const targetSegments = scopedPath.split('/').filter(Boolean);
        return router.createUrlTree(['/o', sessionSlug, ...targetSegments], {
          queryParams: queryAndFragment.queryParams,
          fragment: queryAndFragment.fragment ?? undefined,
        });
      }

      return true;
    }),
    catchError((error: unknown) => {
      const queryAndFragment = router.parseUrl(state.url);
      const page =
        (error instanceof HttpErrorResponse && error.status === 404) ||
        (error instanceof ApiError && error.problem.status === 404)
          ? 'organization-not-found'
          : 'organization-unavailable';
      return of(
        router.createUrlTree(['/o', slug, page], {
          queryParams: {
            ...queryAndFragment.queryParams,
            ...(page === 'organization-unavailable'
              ? {
                  // Keep the QR secret out of the server-visible recovery query.
                  returnUrl: /\/attendance\/scan(?:[?#]|$)/.test(state.url)
                    ? state.url.split('#')[0]
                    : state.url,
                }
              : {}),
          },
          fragment: queryAndFragment.fragment ?? undefined,
        }),
      );
    }),
  );
};
