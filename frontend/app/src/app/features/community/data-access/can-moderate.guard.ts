import { inject } from '@angular/core';
import { ActivatedRouteSnapshot, CanActivateFn, Router, UrlTree } from '@angular/router';

import { COMMUNITY_COHORT_ID_PARAM } from './community-access.guard';
import { CommunityStore } from './community.store';

/**
 * Route guard for the moderation screen: it opens for whoever can manage reports or read the
 * audit. Anyone else (a plain student) is sent to the access-denied view instead of seeing an
 * empty screen.
 *
 * Must run after `communityAccessGuard`, which initializes the community store.
 */
export const canModerateGuard: CanActivateFn = (
  route: ActivatedRouteSnapshot,
): boolean | UrlTree => {
  const store = inject(CommunityStore);
  const router = inject(Router);
  const permissions = store.me()?.permissions;

  if (permissions?.canManageReports || permissions?.canViewAudit) {
    return true;
  }

  const cohortId =
    store.currentCohortId() ??
    route.paramMap.get(COMMUNITY_COHORT_ID_PARAM) ??
    route.parent?.paramMap.get(COMMUNITY_COHORT_ID_PARAM);

  return router.parseUrl(cohortId ? `/courses/${cohortId}/community/access-denied` : '/courses');
};
