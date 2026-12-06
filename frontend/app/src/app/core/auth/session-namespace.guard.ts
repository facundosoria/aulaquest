import { inject } from '@angular/core';
import { CanMatchFn, Router } from '@angular/router';
import { map } from 'rxjs';

import { TokenStoreService } from '../services/token-store.service';
import { AuthService } from './auth.service';
import { attemptedNavigationUrl } from './auth-navigation.util';

/** Rejects organization sessions before platform children can fetch capabilities or apply gates. */
export const platformSessionNamespaceGuard: CanMatchFn = (_route, segments) => {
  // Recovery and invitation links intentionally remain reachable with an open session.
  if (['forgot-password', 'reset', 'staff-invitation'].includes(segments[1]?.path ?? ''))
    return true;
  const session = inject(TokenStoreService);
  const slug = session.organizationSlug();
  if (!session.isAuthenticated() || !slug) return true;
  const router = inject(Router);
  const target = attemptedNavigationUrl(router) ?? router.parseUrl(router.url);
  return router.createUrlTree(['/o', slug, 'dashboard'], {
    queryParams: target.queryParams,
    fragment: target.fragment ?? undefined,
  });
};

/** Restores cookie-backed organization claims before recognition decides about protected pages. */
export const organizationSessionRestoreGuard: CanMatchFn = (_route, segments) => {
  const session = inject(TokenStoreService);
  if (session.isAuthenticated() || session.sessionHint('organization') === 'signed-out')
    return true;
  const slug = segments[1]?.path;
  if (!slug) return true;
  return inject(AuthService)
    .restoreSession({ namespace: 'organization', organizationSlug: slug, reportLoss: true })
    .pipe(map(() => true));
};
