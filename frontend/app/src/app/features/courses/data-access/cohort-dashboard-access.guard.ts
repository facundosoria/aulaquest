import { inject } from '@angular/core';
import { ActivatedRouteSnapshot, CanActivateFn, Router, UrlTree } from '@angular/router';
import { Observable, catchError, map, of } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { canViewCohortDashboard } from './cohort-dashboard-access';
import { CohortContextFacade } from './cohort-context.facade';
import {
  ACCESS_DENIED_PATH,
  COHORT_ID_PARAM,
  isMembershipAccessDenied,
  membershipFailureRedirect,
} from './cohort-membership.guard';
import { CohortMembershipService } from './cohort-membership.service';

/**
 * Lets into the summary tab of a cohort only whoever the backends will answer (see
 * `canViewCohortDashboard`). It is a separate guard on purpose: `cohortProfessorGuard` also lets in
 * the read-only professor, and widening or narrowing it would change every other tab. Run it after
 * `cohortProfessorGuard`; the membership is shared, so it adds no request. Like the other guards it
 * only controls navigation: the backend refuses anyone it should and the tab shows that refusal.
 */
export const cohortDashboardGuard: CanActivateFn = (
  route: ActivatedRouteSnapshot,
): Observable<boolean | UrlTree> | UrlTree | boolean => {
  const router = inject(Router);
  const membershipService = inject(CohortMembershipService);
  const cohortFacade = inject(CohortContextFacade);
  const authRole = inject(AuthService).currentUser()?.role;

  const cohortId =
    route.paramMap.get(COHORT_ID_PARAM) ?? route.parent?.paramMap.get(COHORT_ID_PARAM);
  if (!cohortId) {
    return router.parseUrl(ACCESS_DENIED_PATH);
  }

  const withoutAccess = (): UrlTree => router.parseUrl(`/courses/${cohortId}/general`);

  if (cohortFacade.hasMembershipErrorFor(cohortId)) {
    return withoutAccess();
  }

  const cachedMembership = cohortFacade.membership();
  if (cachedMembership?.courseCohortId === cohortId) {
    return canViewCohortDashboard(cachedMembership, authRole) ? true : withoutAccess();
  }

  return membershipService.getMembership(cohortId).pipe(
    map(membership => (canViewCohortDashboard(membership, authRole) ? true : withoutAccess())),
    catchError((error: unknown) => {
      if (!isMembershipAccessDenied(error)) {
        cohortFacade.setMembershipFailure(cohortId);
      }
      return of(membershipFailureRedirect(router, cohortId, error));
    }),
  );
};
