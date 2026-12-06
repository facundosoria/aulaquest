import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';

import { platformNavigation } from '../layout/navigation/navigation';
import { safeReturnUrl } from '../utils/safe-return-url';
import { Capability, PermissionsService } from '../services/permissions.service';
import { UserCapabilitiesService } from '../services/user-capabilities.service';

/** The capability guarded by each platform destination. */
function destinationCapability(path: string): Capability | null {
  if (path === '/platform/organizations/new') return 'createPlatformOrganization';
  if (path === '/platform' || /^\/platform\/organizations\/[^/]+$/.test(path)) {
    return 'readPlatformOrganizations';
  }
  if (/^\/platform\/accounts\/[^/]+\/access$/.test(path) || path === '/platform/permissions') {
    return 'readPlatformAccess';
  }
  if (path === '/platform/accounts') return 'readPlatformAccounts';
  if (path === '/platform/legal/terms') return 'manageTerms';
  if (path === '/platform/help-manuals') return 'manageHelpManuals';
  return null;
}

/** Rechecks server capabilities when the denied URL is opened or reloaded. */
export const platformAccessDeniedGuard: CanActivateFn = (_route, state) => {
  const router = inject(Router);
  const permissions = inject(PermissionsService);
  const capabilities = inject(UserCapabilitiesService);
  const rawReturnUrl: unknown = router.parseUrl(state.url).queryParams['returnUrl'];
  const candidate = safeReturnUrl(typeof rawReturnUrl === 'string' ? rawReturnUrl : null);
  const destination = candidate?.split(/[?#]/, 1)[0] ?? '';
  const capability = destinationCapability(destination);

  return capabilities.refresh(true).pipe(
    map(loadState => {
      if (loadState !== 'ready') return true;
      if (candidate && capability && permissions.can(capability)) {
        return router.parseUrl(candidate);
      }
      if (permissions.can('readPlatformOrganizations')) return router.createUrlTree(['/platform']);
      // Sent here from the platform home it cannot open (an account that only manages the terms,
      // say): open the first destination the account has instead of a dead end. Only from the home:
      // opening this page directly, or being denied a page asked for by name, keeps the explanation.
      // No loop: that destination passes the same capability check, and a later denial of it comes
      // back with its own returnUrl, which is not the home.
      const first = platformNavigation(c => permissions.can(c)).primary[0];
      return destination === '/platform' && first ? router.createUrlTree([first.path]) : true;
    }),
    catchError(() => of(true)),
  );
};
