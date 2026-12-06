import { inject } from '@angular/core';
import { ActivatedRouteSnapshot, CanActivateFn, Router, UrlTree } from '@angular/router';

import { COMMUNITY_COHORT_ID_PARAM } from './community-access.guard';
import { CommunityStore } from './community.store';

/**
 * Route guard that ensures the current user has permission to create community posts
 * and that the community is not read-only.
 *
 * Must run after `communityAccessGuard`, which initializes the community store.
 * If unauthorized or read-only, redirects the user back to the cohort community home.
 */
export const canCreatePostGuard: CanActivateFn = (
  route: ActivatedRouteSnapshot,
): boolean | UrlTree => {
  const store = inject(CommunityStore);
  const router = inject(Router);

  if (store.canCreatePosts()) {
    return true;
  }

  const cohortId =
    store.currentCohortId() ??
    route.paramMap.get(COMMUNITY_COHORT_ID_PARAM) ??
    route.parent?.paramMap.get(COMMUNITY_COHORT_ID_PARAM);

  return router.parseUrl(cohortId ? `/courses/${cohortId}/community` : '/courses');
};
