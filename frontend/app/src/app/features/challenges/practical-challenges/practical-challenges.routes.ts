import { inject } from '@angular/core';
import { Router, Routes, UrlTree } from '@angular/router';

import { permissionGuard } from '../../../core/guards/permission.guard';
import { unsavedChangesGuard } from '../../../core/guards/unsaved-changes.guard';
import { I18nPort } from '../../../core/i18n';

import { PracticalAttemptPageComponent } from './pages/practical-attempt-page/practical-attempt-page.component';
import { AttemptPreparingPageComponent } from './pages/attempt-preparing-page/attempt-preparing-page.component';

/**
 * Routes for the practical challenges (el equipo del módulo) slice, mounted by the challenges
 * hub under `/challenges/practical`.
 *
 * An attempt opens the practical attempt page. An inline attempt (bug hunting
 * or code completion) is solved there, in the browser; any other attempt is
 * coded in the desktop assessment app, and the launch page the entry renders
 * pairs it with the attempt (el equipo del módulo-HU-57). The attempt id is a
 * path parameter; the challenge and student ids that the roadmap still sends
 * as query parameters are not needed and are ignored. The Monaco web workspace
 * (`AttemptWorkspacePageComponent`) is deprecated and no longer routed. The
 * Sokoban "code gates" minigame (`sokoban/:challengeId`) is played by the student
 * on its own lazy loaded screen. The professor authoring routes are lazy loaded,
 * so the authoring pages never add weight to opening an attempt. VPCR challenges
 * author their review content on `setup/:challengeId`, where the workbench is
 * embedded. The retest of the submitted attempts after a
 * challenge edit (`retest/:challengeId`) is a professor page of its own, also lazy loaded.
 *
 * New attempts first open `attempts/pending` and replace that URL when the identity arrives.
 * `launch/:desafioId` remains available for existing links.
 */
export const PRACTICAL_CHALLENGES_ROUTES: Routes = [
  {
    path: 'launch/:desafioId',
    title: () => inject(I18nPort).t('practicalReview.title'),
    component: AttemptPreparingPageComponent,
  },
  {
    path: 'attempts/:attemptId',
    // The screen where the attempt is solved. A VPCR attempt opens the review screen here
    // (isVirtualPeerReview branch on PracticalAttemptPageComponent); no separate review route
    // is needed.
    title: () => inject(I18nPort).t('practicalAttempt.routeTitle'),
    component: PracticalAttemptPageComponent,
  },
  {
    path: 'attempts/:intentoId/evidence',
    title: () => inject(I18nPort).t('evidencePanel.summary.title'),
    canMatch: [permissionGuard('viewAttemptEvidence')],
    loadComponent: () =>
      import('./evidence/pages/evidence-panel-page/evidence-panel-page.component').then(
        m => m.EvidencePanelPageComponent,
      ),
  },
  {
    // The teacher opens the same review as the student, with telemetry as a tab. The mode comes
    // from this route's data, so a user with both roles still gets the review of the route.
    path: 'attempts/:attemptId/review',
    title: () => inject(I18nPort).t('practicalReview.title'),
    canMatch: [permissionGuard('viewAttemptEvidence')],
    data: { reviewMode: 'teacher' },
    loadComponent: () =>
      import('../practical-review/pages/practical-review-page/practical-review-page.component').then(
        m => m.PracticalReviewPageComponent,
      ),
  },
  {
    path: 'sokoban/:challengeId',
    title: () => inject(I18nPort).t('sokoban.routeTitle'),
    loadComponent: () =>
      import('./pages/sokoban-play-page/sokoban-play-page.component').then(
        m => m.SokobanPlayPageComponent,
      ),
  },
  {
    path: 'authoring/:challengeId',
    pathMatch: 'full',
    redirectTo: 'edit/:challengeId',
  },
  {
    path: 'edit/:challengeId',
    title: () => inject(I18nPort).t('challengeForm.practical.editorTitle'),
    canMatch: [permissionGuard('authorChallenges')],
    canDeactivate: [unsavedChangesGuard],
    // The page is reused between challenges (base to variant): the guard must run on a param change so the
    // revision of the challenge being left is frozen first.
    runGuardsAndResolvers: 'paramsChange',
    loadComponent: () =>
      import('./pages/template-authoring-v2-page/template-authoring-v2-page.component').then(
        m => m.TemplateAuthoringV2PageComponent,
      ),
  },
  {
    path: 'retest/:challengeId',
    title: () => inject(I18nPort).t('challengeRetest.routeTitle'),
    canMatch: [permissionGuard('retestAttempts')],
    loadComponent: () =>
      import('./retest/pages/challenge-retest-page/challenge-retest-page.component').then(
        m => m.ChallengeRetestPageComponent,
      ),
  },
  {
    // The rubric is edited in the "rubric" tab of the challenge editor. Kept so old links still land there.
    path: 'rubric/:challengeId',
    redirectTo: ({ params, queryParams }): UrlTree =>
      inject(Router).createUrlTree(['/challenges/practical/edit', params['challengeId']], {
        queryParams: { ...queryParams, tab: 'rubric' },
      }),
  },
  {
    // Recalculates the grades of a row (the base or a variant) after its grading plan changed. Lazy, like the editor.
    path: 'recalculation/:challengeId',
    title: () => inject(I18nPort).t('challengeVariants.recalculation.routeTitle'),
    canMatch: [permissionGuard('recalculateGrades')],
    loadComponent: () =>
      import('./pages/grading-recalculation-page/grading-recalculation-page.component').then(
        m => m.GradingRecalculationPageComponent,
      ),
  },
  {
    path: 'setup/:challengeId',
    title: () => inject(I18nPort).t('challengeForm.practical.title'),
    canMatch: [permissionGuard('authorChallenges')],
    // The files survive in the local draft, but an edited statement only lives in the page.
    canDeactivate: [unsavedChangesGuard],
    loadComponent: () =>
      import('./pages/challenge-content-page/challenge-content-page.component').then(
        m => m.ChallengeContentPageComponent,
      ),
  },
];
