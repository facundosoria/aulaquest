import { inject } from '@angular/core';
import { Params, Router, Routes, UrlTree, convertToParamMap } from '@angular/router';

import { permissionGuard } from '../../core/guards/permission.guard';
import { I18nPort } from '../../core/i18n';
import { provideRoadmapEditor } from '../roadmap/embeds';
import { readChallengeAuthoringContext } from './utils/challenge-authoring-context.util';
import { theoreticalTrackingGuard } from './theoretical-challenges/data-access/theoretical-tracking.guard';

/**
 * Where a retired authoring address sends the visitor: the safe `returnUrl` it carries, else the
 * course in `courseCohortId`, else the course list.
 */
function leaveToCourse({ queryParams }: { queryParams: Params }): UrlTree {
  const router = inject(Router);
  const { returnUrl, courseCohortId } = readChallengeAuthoringContext(
    convertToParamMap(queryParams),
  );
  if (returnUrl) return router.parseUrl(returnUrl);
  return router.createUrlTree(
    courseCohortId ? ['/courses', courseCohortId, 'general'] : ['/courses'],
  );
}

/**
 * Routes for the challenges feature.
 */
export const CHALLENGES_ROUTES: Routes = [
  // The student attempt history moved to `/attempts` (see attempts.routes.ts).
  // Kept so links opened before the move do not fall into `:challengeId`.
  { path: 'attempts', pathMatch: 'full', redirectTo: '/attempts' },
  // Challenges live inside their course: the bare catalog address sends to the courses.
  { path: '', pathMatch: 'full', redirectTo: '/courses' },
  // Everything else hangs from the catalog: the group names "Desafíos" in the top bar and sends its crumb
  // to the catalog, so these screens need no back link of their own.
  {
    path: '',
    title: () => inject(I18nPort).t('navbar.items.challenges'),
    // Challenges are reached from their course, not from a catalog: "Desafíos" is not a crumb.
    data: { breadcrumbHidden: true },
    children: [
      // Challenges are created and edited from their course node (the roadmap wizard), so these two
      // addresses only send old links back to where they came from.
      { path: 'new', pathMatch: 'full', redirectTo: leaveToCourse },
      // The library and the marketplace no longer exist. Kept so links opened before the
      // removal do not fall into `:challengeId`.
      { path: 'library', pathMatch: 'full', redirectTo: '/courses' },
      { path: 'marketplace', pathMatch: 'full', redirectTo: '/courses' },
      {
        // Read-only staff preview (#302): no attempt, no lives, no items.
        path: ':challengeId/preview',
        canMatch: [permissionGuard('previewChallenges')],
        title: () => inject(I18nPort).t('challengePreview.title'),
        loadComponent: () =>
          import('./pages/challenge-preview-page/challenge-preview-page.component').then(
            m => m.ChallengePreviewPageComponent,
          ),
      },
      { path: ':challengeId/edit', pathMatch: 'full', redirectTo: leaveToCourse },
      {
        path: ':challengeId/view',
        canMatch: [permissionGuard('authorChallenges')],
        title: () => inject(I18nPort).t('challengeForm.viewTitle'),
        data: { readOnly: true },
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('./pages/challenge-create-page/challenge-create-page.component').then(
            m => m.ChallengeCreatePageComponent,
          ),
      },
      {
        path: 'practical',
        loadChildren: () =>
          import('./practical-challenges/practical-challenges.routes').then(
            m => m.PRACTICAL_CHALLENGES_ROUTES,
          ),
      },
      {
        path: 'theoretical',
        title: () => inject(I18nPort).t('teacherCatalog.theoreticalBank'),
        // Theoretical challenges belong to their course, not to a retired global catalog.
        data: { breadcrumbHidden: true },
        loadChildren: () =>
          import('./theoretical-challenges/theoretical-challenges.routes').then(
            m => m.THEORETICAL_CHALLENGES_ROUTES,
          ),
      },
      {
        path: ':challengeId/tracking',
        canMatch: [permissionGuard('authorChallenges'), theoreticalTrackingGuard],
        title: () => inject(I18nPort).t('submissionTracking.title'),
        loadComponent: () =>
          import('./theoretical-challenges/pages/submission-tracking-page/submission-tracking-page.component').then(
            m => m.TheoreticalSubmissionTrackingPageComponent,
          ),
      },
      {
        path: ':challengeId/tracking',
        canMatch: [permissionGuard('authorChallenges')],
        title: () => inject(I18nPort).t('submissionTracking.title'),
        loadComponent: () =>
          import('./pages/submission-tracking-page/submission-tracking-page.component').then(
            m => m.SubmissionTrackingPageComponent,
          ),
      },
      // The challenge page is gone: the challenge is edited from its course node.
      { path: ':challengeId', pathMatch: 'full', redirectTo: leaveToCourse },
    ],
  },
];
