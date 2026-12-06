import { inject } from '@angular/core';
import { CanActivateChildFn, CanActivateFn, Router, UrlTree } from '@angular/router';
import { catchError, map, of } from 'rxjs';

import { TokenStoreService } from '../../../core/services/token-store.service';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
  stripOrganizationRoutePrefix,
} from '../../../core/organization/organization-route.util';
import { firstOverdueSurvey } from './survey-deadline';
import { PendingSurvey } from './survey.models';
import { SurveysService } from './surveys.service';

/**
 * Route guard that stops students who left an academic evaluation survey unanswered past its
 * grace period (see survey-deadline.ts) after the archive of the cohort.
 *
 * Redirects the student to `/courses/:cohortId/survey` of the overdue survey, inside the active
 * organization (`/o/:slug/...`), until it is submitted. Within the grace period the survey is only
 * a reminder, and the student navigates freely. Non-student roles bypass this guard.
 *
 * Only the first check of a session holds the navigation back. Once the student is known to have
 * no overdue survey, later navigations go through at once and the check runs in the background:
 * if it finds an overdue survey while the student is still inside a course, the student is
 * redirected then. A student whose survey falls overdue while they browse may therefore see a
 * course screen for a moment before the redirect.
 */
/** Survey page of a cohort, `/courses/:cohortId/survey`, with or without the organization prefix. */
const SURVEY_PAGE = /^\/courses\/[^/]+\/survey(\/|$)/;

/**
 * Whether a URL is the survey page itself. Only the path counts: a query parameter or a fragment
 * that happens to contain `/survey` does not skip the guard.
 * @param url URL of the navigation
 */
function isSurveyPage(url: string): boolean {
  return SURVEY_PAGE.test(stripOrganizationRoutePrefix(url));
}

export const pendingSurveyGuard: CanActivateFn & CanActivateChildFn = (_route, state) => {
  const tokenStore = inject(TokenStoreService);
  const surveysService = inject(SurveysService);
  const router = inject(Router);

  // Only student accounts are subject to mandatory cohort evaluations
  const isStudent = tokenStore.roles().includes('STUDENT');
  if (!isStudent) {
    return true;
  }

  // Allow navigation to the survey response pages themselves
  if (isSurveyPage(state.url)) {
    return true;
  }

  const navigationId = router.currentNavigation()?.id;
  const surveyOf = (survey: PendingSurvey, url: string): UrlTree =>
    router.parseUrl(
      scopeOrganizationPath(organizationPathPrefix(url), `/courses/${survey.cohortId}/survey`),
    );

  if (
    surveysService.pendingSurveysKnown() &&
    !firstOverdueSurvey(surveysService.pendingSurveys(), new Date())
  ) {
    surveysService.watchForNewPendingSurveys(navigationId).subscribe(pending => {
      const overdue = firstOverdueSurvey(pending, new Date());
      // Only a student still inside a course is sent to the survey; elsewhere it can wait.
      const path = stripOrganizationRoutePrefix(router.url);
      if (overdue && path.startsWith('/courses/') && !isSurveyPage(router.url)) {
        void router.navigateByUrl(surveyOf(overdue, router.url));
      }
    });
    return true;
  }

  return surveysService.refreshPendingSurveys(navigationId).pipe(
    map(pending => {
      const overdue = firstOverdueSurvey(pending, new Date());
      return overdue ? surveyOf(overdue, state.url) : true;
    }),
    // Failing to check the pending surveys is not a missing permission: let the student through
    // and check again on the next navigation.
    catchError(() => of(true)),
  );
};
