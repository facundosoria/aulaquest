import { inject } from '@angular/core';
import { RedirectFunction, Router, Routes } from '@angular/router';
import { I18nPort } from '../../core/i18n';
import { organizationSlugFromUrl } from '../../core/organization/organization-slug.util';

/**
 * The old alerts screen is gone; its address and the console's root land on the alerts screen, inside
 * the organization the person was in. An absolute `/admin/alerts` would drop the `/o/<slug>` prefix.
 * A role that cannot open that screen is sent to its dashboard by the screen's own guard.
 */
const redirectToAlerts: RedirectFunction = route => {
  const router = inject(Router);
  const navigation = router.currentNavigation();
  const attempted = navigation?.finalUrl ?? navigation?.initialUrl;
  const slug = attempted ? organizationSlugFromUrl(router.serializeUrl(attempted)) : null;
  return router.createUrlTree(slug ? ['/o', slug, 'admin', 'alerts'] : ['/admin', 'alerts'], {
    queryParams: route.queryParams,
    fragment: route.fragment ?? undefined,
  });
};

/**
 * AI-governance console (el equipo del módulo HU2/6, T06).
 *
 * The paths are an external contract: notifications-service stamps
 * `/admin/ia-governance/calibration/{courseId}` into every alert it emits, so
 * renaming them silently breaks alerts already stored in the database.
 * Migrating one means pointing the new path at the same component first and
 * coordinating the removal with the backend team.
 */
export const IA_GOVERNANCE_ROUTES: Routes = [
  {
    path: '',
    title: () => inject(I18nPort).t('breadcrumb.iaCalibration'),
    children: [
      {
        path: 'calibration/:courseId',
        title: () => inject(I18nPort).t('breadcrumb.iaCalibration'),
        loadComponent: () =>
          import('./pages/course-calibration-page/course-calibration-page.component').then(
            m => m.CourseCalibrationPageComponent,
          ),
      },
      { path: 'alerts', redirectTo: redirectToAlerts, pathMatch: 'full' },
      { path: '', redirectTo: redirectToAlerts, pathMatch: 'full' },
    ],
  },
];
