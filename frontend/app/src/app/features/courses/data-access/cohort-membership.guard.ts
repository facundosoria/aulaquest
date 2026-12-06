import { inject } from '@angular/core';
import { CanActivateFn, Router, UrlTree } from '@angular/router';
import { Observable, catchError, map, of } from 'rxjs';

import { TokenStoreService } from '../../../core/services/token-store.service';
import { LoggerService } from '../../../core/logger/logger.service';
import { PermissionsService } from '../../../core/services/permissions.service';
import { CohortContextFacade } from './cohort-context.facade';
import { CohortMembershipService } from './cohort-membership.service';
import { errorStatus } from './http-error.utils';

/** Route param carrying the Course Cohort identifier. */
export const COHORT_ID_PARAM = 'cohortId';

/** Path of the page shown when the user does not belong to a Course Cohort. */
export const ACCESS_DENIED_PATH = '/courses/access-denied';

/** A membership refusal or a missing cohort is a confirmed access outcome, not a transient error. */
export function isMembershipAccessDenied(error: unknown): boolean {
  const status = errorStatus(error);
  return status === 403 || status === 404;
}

/**
 * Where a guard of a restricted cohort tab sends the user when the membership read fails. A 403
 * or 404 is a real refusal: the access-denied page. A server or network failure is not a missing
 * permission, so it goes to the cohort's general tab, whose layout explains it and offers a retry.
 */
export function membershipFailureRedirect(
  router: Router,
  cohortId: string,
  error: unknown,
): UrlTree {
  return router.parseUrl(
    isMembershipAccessDenied(error) ? ACCESS_DENIED_PATH : `/courses/${cohortId}/general`,
  );
}

/**
 * Resolves the authenticated user's membership for the cohort route param
 * before activating a cohort-scoped route. This guard only controls
 * navigation; the backend enforces the actual authorization independently
 * on every request, so it must never be treated as the security boundary.
 */
export const cohortMembershipGuard: CanActivateFn = route => {
  const membershipService = inject(CohortMembershipService);
  const cohortFacade = inject(CohortContextFacade);
  const router = inject(Router);
  const logger = inject(LoggerService);
  const permissions = inject(PermissionsService);
  const tokenStore = inject(TokenStoreService);

  const cohortId = route.paramMap.get(COHORT_ID_PARAM);
  if (!cohortId) {
    logger.warn('Cohort membership guard activated without a cohort id route param');
    return router.parseUrl(ACCESS_DENIED_PATH);
  }

  const isSurveyRoute = route.routeConfig?.path === `:${COHORT_ID_PARAM}/survey`;

  // A transient failure already shown by the cohort layout needs an explicit retry, not another
  // guard request each time a protected tab is entered. The survey sits outside that layout, so
  // send it to the general tab where the failure can be shown.
  if (cohortFacade.hasMembershipErrorFor(cohortId)) {
    return isSurveyRoute ? router.parseUrl(`/courses/${cohortId}/general`) : true;
  }

  const childPath = route.firstChild?.routeConfig?.path ?? '';
  // A GESTOR is not global for content: the authoring pages need the teaching assignment, so their
  // membership is resolved even though they hold `roadmap.graph.write` (F-09). A PROFESSOR or an
  // ADMIN keeps the fast path: the membership read answers 403 to an ADMIN outside the roster.
  const authoringPath =
    /^general\/(?:sections\/:sectionId\/)?(?:(?:content|challenge|subsection)\/new|(?:content|challenge)\/:nodeId\/edit)$/.test(
      childPath,
    );
  const gestor = authoringPath && tokenStore.roles().includes('GESTOR');
  if (authoringPath) {
    if (!gestor && permissions.can('editRoadmap')) {
      cohortFacade.loadCohort(cohortId);
      return true;
    }
  }

  return membershipService.getMembership(cohortId).pipe(
    map(membership => {
      cohortFacade.setMembership(membership);
      cohortFacade.loadCohort(cohortId);
      return true;
    }),
    catchError((error: unknown): Observable<boolean | ReturnType<Router['parseUrl']>> => {
      if (isMembershipAccessDenied(error)) {
        if (gestor && errorStatus(error) === 403) {
          // A GESTOR without a teaching assignment gets the page's actionable message, not the
          // generic access-denied one: a read-only membership makes the page explain it.
          cohortFacade.setMembership({
            courseCohortId: cohortId,
            role: 'GESTOR',
            canRead: true,
            canWrite: false,
          });
          cohortFacade.loadCohort(cohortId);
          return of(true);
        }
        return of(router.parseUrl(ACCESS_DENIED_PATH));
      }
      // A server or network failure is not a missing permission: open the cohort so its layout
      // can explain the failure and offer a manual retry instead of claiming access is denied.
      logger.error('Failed to resolve cohort membership', error);
      cohortFacade.setMembershipFailure(cohortId);
      if (isSurveyRoute) {
        return of(router.parseUrl(`/courses/${cohortId}/general`));
      }
      return of(true);
    }),
  );
};
