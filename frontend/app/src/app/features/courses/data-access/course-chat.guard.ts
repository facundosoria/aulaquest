import { inject } from '@angular/core';
import { CanActivateFn } from '@angular/router';

import { TokenStoreService } from '../../../core/services/token-store.service';
import { cohortMembershipGuard } from './cohort-membership.guard';

/**
 * Opens the course chat for a member of the cohort.
 * An admin may open it for any course and talk to anyone, even without a membership.
 */
export const courseChatGuard: CanActivateFn = (route, state) => {
  if (inject(TokenStoreService).isAdmin()) {
    return true;
  }
  return cohortMembershipGuard(route, state);
};
