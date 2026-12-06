import { inject } from '@angular/core';
import { ActivatedRouteSnapshot, CanActivateFn, Router, UrlTree } from '@angular/router';

import { CohortContextFacade } from './cohort-context.facade';
import { ACCESS_DENIED_PATH, COHORT_ID_PARAM } from './cohort-membership.guard';
import { MembershipRole } from './course-cohort.models';

/**
 * Lets into a student-only page only members whose cohort role is student. Runs after
 * cohortMembershipGuard and reads the membership it already loaded. Like that guard, it only
 * controls navigation: the backend enforces authorization on every request.
 */
export const cohortStudentGuard: CanActivateFn = (
  route: ActivatedRouteSnapshot,
): boolean | UrlTree => {
  const router = inject(Router);
  const cohortFacade = inject(CohortContextFacade);

  const cohortId =
    route.paramMap.get(COHORT_ID_PARAM) ?? route.parent?.paramMap.get(COHORT_ID_PARAM);
  if (!cohortId) {
    return router.parseUrl(ACCESS_DENIED_PATH);
  }

  const membership = cohortFacade.membership();
  if (membership?.courseCohortId === cohortId && membership.role === MembershipRole.Student) {
    return true;
  }
  return router.parseUrl(`/courses/${cohortId}/general`);
};
