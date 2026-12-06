import { inject } from '@angular/core';
import { CanMatchFn, Router } from '@angular/router';
import { defaultIfEmpty, map } from 'rxjs';

import { attemptedNavigationUrl, isPreSessionPage } from '../auth/auth-navigation.util';
import { UserCapabilitiesService } from '../services/user-capabilities.service';
import { Capability, PermissionsService } from '../services/permissions.service';
import { TokenStoreService } from '../services/token-store.service';
import { AccessDeniedNotifierService } from '../services/access-denied-notifier.service';

/**
 * Where a denial goes when the person has no screen to stay on (a typed address, a reload, the
 * login they just left) and the route names no destination, and where a hidden route goes if the
 * snapshot failed.
 */
const DEFAULT_REDIRECT = '/dashboard';

/**
 * Route-level half of the same policy the templates read. Declared as
 * CanMatchFn on purpose: the router then rejects the route before resolving
 * its loadComponent, so a lazy chunk the person may not open is never
 * downloaded. Returning a UrlTree still redirects — CanMatchFn and
 * CanActivateFn share GuardResult — so a route that names a destination redirects there and
 * never falls through to the wildcard 404.
 *
 * Without a destination the person stays on the screen they are on, and the denied notice says
 * why. With no screen to stay on (a typed address, a reload, the login they just left) they go
 * to the dashboard. Use `hiddenPermissionGuard` to hide the route instead.
 */
export function permissionGuard(capability: Capability, redirectTo?: string): CanMatchFn {
  return guardWith(capability, redirectTo);
}

/**
 * Same policy as `permissionGuard`, but a denial hides the route: the guard answers `false`, the
 * router tries the next sibling and lands on the shell's wildcard 404, so the person does not
 * learn that the screen exists (QA F0, NAV-*.10/11).
 *
 * The exception is a snapshot that failed to load: that is not "no permission" but "unknown", and
 * a 404 would read as a broken app. Then the person is sent to the dashboard, where they can retry.
 */
export function hiddenPermissionGuard(capability: Capability): CanMatchFn {
  return guardWith(capability, null);
}

function guardWith(capability: Capability, redirectTo: string | null | undefined): CanMatchFn {
  return () => {
    const permissions = inject(PermissionsService);
    const tokenStore = inject(TokenStoreService);
    const router = inject(Router);
    const capabilities = inject(UserCapabilitiesService);
    const deniedNotifier = inject(AccessDeniedNotifierService);

    /**
     * An anonymous visitor is not missing a CAPABILITY, they are missing a
     * SESSION, and the two need different answers. Rejecting here during
     * recognition abandons the requested navigation, so the shell's authGuard
     * — a canActivate, evaluated later — never sees the original URL and the
     * login redirect loses the deep link. Matching hands it the decision.
     *
     * The lazy chunk is still not downloaded: loadComponent is resolved after
     * the activation guards, so the parent's canActivate rejects first.
     */
    if (!tokenStore.isAuthenticated()) return true;

    const result = (): boolean | ReturnType<Router['createUrlTree']> => {
      // The session can end WHILE the snapshot is being fetched: a 401 on GET /me/capabilities
      // makes the interceptor clear it. That is not a missing capability, and denying it here
      // would race the interceptor's login redirect with a /dashboard one. The parent authGuard
      // is the one that answers a lost session, with the requested URL as its returnUrl.
      if (!tokenStore.isAuthenticated()) return true;
      if (permissions.can(capability)) return true;
      // Hide the route, unless the snapshot failed: "unknown" must not read as "does not exist".
      if (redirectTo === null && capabilities.state() !== 'error') return false;
      const destination = redirectTo ?? DEFAULT_REDIRECT;
      // A real denial that lands on the start page: say why, instead of a silent redirect.
      // A snapshot that failed is not a denial, and the access-denied page explains itself.
      if (capabilities.state() !== 'error' && destination === DEFAULT_REDIRECT) {
        deniedNotifier.notify();
      }
      // No destination named: stay on the screen the person is on. Navigating to the address they
      // already hold is skipped by the router, so nothing moves and the notice is all they see.
      if (
        redirectTo === undefined &&
        capabilities.state() !== 'error' &&
        router.navigated &&
        !isPreSessionPage(router.url)
      ) {
        return router.parseUrl(router.url);
      }
      const attempted = attemptedNavigationUrl(router);
      const attemptedUrl = attempted ? router.serializeUrl(attempted) : '';
      const attemptedSegments =
        router.parseUrl(attemptedUrl).root.children['primary']?.segments ?? [];
      const organizationSlug =
        attemptedSegments[0]?.path === 'o' ? attemptedSegments[1]?.path : undefined;
      const target =
        destination === DEFAULT_REDIRECT && organizationSlug
          ? ['/o', organizationSlug, 'dashboard']
          : [destination];
      return router.createUrlTree(target, {
        queryParams:
          destination === '/platform/access-denied' && attempted ? { returnUrl: attemptedUrl } : {},
      });
    };
    if (capabilities.state() !== 'loading') return result();
    // A load that ends without a value must still answer: an empty guard makes the router throw
    // EmptyError and leaves a blank page, so it counts as an unknown snapshot and takes the denial path.
    return capabilities.ensureLoaded().pipe(defaultIfEmpty('error' as const), map(result));
  };
}
