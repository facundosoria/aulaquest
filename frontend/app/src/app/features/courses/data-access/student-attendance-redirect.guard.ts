import { inject } from '@angular/core';
import { ActivatedRouteSnapshot, CanActivateFn, Router, UrlTree } from '@angular/router';

import { CohortContextFacade } from './cohort-context.facade';
import { COHORT_ID_PARAM } from './cohort-membership.guard';
import { MembershipRole } from './course-cohort.models';

/**
 * Sends a student who opens the attendance of the teaching staff (`/courses/:id/attendance/...`)
 * to their own attendance under "Mi progreso", instead of to the general page: the ranking to
 * the student ranking, any other screen to the student attendance. Anyone else goes on to
 * cohortProfessorGuard. Runs after cohortMembershipGuard and reads the membership it loaded.
 */
export const studentAttendanceRedirectGuard: CanActivateFn = (
  route: ActivatedRouteSnapshot,
): boolean | UrlTree => {
  const router = inject(Router);
  const cohortFacade = inject(CohortContextFacade);

  const cohortId =
    route.paramMap.get(COHORT_ID_PARAM) ?? route.parent?.paramMap.get(COHORT_ID_PARAM);
  const membership = cohortFacade.membership();
  if (
    !cohortId ||
    membership?.courseCohortId !== cohortId ||
    membership.role !== MembershipRole.Student
  ) {
    return true;
  }

  const ranking = route.firstChild?.routeConfig?.path === 'ranking' ? '/ranking' : '';
  return router.parseUrl(`/courses/${cohortId}/progress/attendance${ranking}`);
};
