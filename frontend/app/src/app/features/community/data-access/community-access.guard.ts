import { inject } from '@angular/core';
import { ActivatedRouteSnapshot, CanActivateFn, Router, UrlTree } from '@angular/router';

import { Observable, map, of } from 'rxjs';

import { LoggerService } from '../../../core/logger/logger.service';
import { CommunityCohortLoader } from './community-cohort-loader';

export const COMMUNITY_COHORT_ID_PARAM = 'cohortId';

/**
 * Validates contextual access to the cohort community by resolving the user's role and permissions
 * via GET /api/community/cohorts/{cohortId}/me.
 *
 * Redirects to the access-denied view on HTTP 403.
 */
export const communityAccessGuard: CanActivateFn = (route: ActivatedRouteSnapshot) =>
  resolveCommunityAccess(route, false);

/**
 * Shared body of the community guards. With `refresh`, the cached cohort is ignored so the
 * caller checks the current permissions (the editor must not open on a revoked permission).
 * Must run in an injection context.
 */
export function resolveCommunityAccess(
  route: ActivatedRouteSnapshot,
  refresh: boolean,
): Observable<boolean | UrlTree> {
  const loader = inject(CommunityCohortLoader);
  const router = inject(Router);
  const logger = inject(LoggerService);

  let current: ActivatedRouteSnapshot | null = route;
  let cohortId: string | null = null;
  while (current && !cohortId) {
    cohortId = current.paramMap.get(COMMUNITY_COHORT_ID_PARAM);
    current = current.parent;
  }

  if (!cohortId) {
    logger.warn('Community access guard activated without a cohortId param');
    return of(router.parseUrl('/courses'));
  }

  const preferredForumId = route.queryParamMap.get('foro');
  const load = refresh
    ? loader.reload(cohortId, preferredForumId)
    : loader.ensure(cohortId, preferredForumId);
  return load.pipe(
    map(outcome =>
      outcome === 'forbidden'
        ? router.parseUrl(`/courses/${cohortId}/community/access-denied`)
        : true,
    ),
  );
}
