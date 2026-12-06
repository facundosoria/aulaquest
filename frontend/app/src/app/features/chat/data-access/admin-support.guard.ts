import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { TokenStoreService } from '../../../core/services/token-store.service';

/**
 * Only an ADMIN reaches the support console (HU3/5 CA5). Hiding the entry point
 * is UX; the backend still enforces the role on every request.
 */
export const adminSupportGuard: CanActivateFn = () => {
  const tokenStore = inject(TokenStoreService);
  const router = inject(Router);
  return tokenStore.isAdmin() ? true : router.createUrlTree(['/chat']);
};
