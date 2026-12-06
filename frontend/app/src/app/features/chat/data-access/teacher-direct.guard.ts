import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { TokenStoreService } from '../../../core/services/token-store.service';

/**
 * Only a professor reaches the historical-students picker (HU3/4 BR-01).
 * Hiding the entry point is UX; the backend still enforces the academic link.
 */
export const teacherDirectGuard: CanActivateFn = () => {
  const tokenStore = inject(TokenStoreService);
  const router = inject(Router);
  return tokenStore.roles().includes('PROFESSOR') ? true : router.createUrlTree(['/chat']);
};
