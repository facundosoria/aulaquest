import { inject } from '@angular/core';
import { Routes } from '@angular/router';

import { permissionGuard } from '../../core/guards/permission.guard';
import { I18nPort } from '../../core/i18n';
import { toLastCourseSection } from '../courses/data-access/course-access.guard';

/**
 * Mounted by the root router at `/attempts`: its list redirects to the course section and only the
 * practical review lives here.
 *
 * Deliberately outside `CHALLENGES_ROUTES`: that hub is the authoring catalog
 * and only PROFESSOR opens it, so keeping the student screen under
 * `/challenges/attempts` would break it the day a guard lands on the hub.
 * The old path stays as a redirect in `challenges.routes.ts`.
 */
export const ATTEMPTS_ROUTES: Routes = [
  // The review hangs from "Mis intentos": the group names it in the top bar and sends its crumb to the
  // list, which is titled the same, so it is not repeated on the list.
  {
    path: '',
    title: () => inject(I18nPort).t('myAttempts.title'),
    data: { breadcrumbPath: '/attempts' },
    children: [
      {
        // The global list was retired: everyone lands on "Mis intentos" of their course (or on
        // their courses when they have none). Only the practical review lives under /attempts.
        path: '',
        pathMatch: 'full',
        canActivate: [toLastCourseSection('progress', 'attempts')],
        children: [],
      },
      {
        // Review of a corrected practical attempt. The challenge id travels as a query param
        // because Motor reads an attempt through its challenge and the route only has the attempt.
        path: ':attemptId/review',
        canMatch: [permissionGuard('viewOwnAttempts')],
        title: () => inject(I18nPort).t('practicalReview.title'),
        loadComponent: () =>
          import('./practical-review/pages/practical-review-page/practical-review-page.component').then(
            m => m.PracticalReviewPageComponent,
          ),
      },
    ],
  },
];
