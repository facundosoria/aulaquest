import { CanMatchFn, Routes, UrlSegment } from '@angular/router';

import { authGuard } from '../../core/auth/auth.guard';
import { gatesGuard } from '../../core/guards/gates.guard';
import { permissionGuard } from '../../core/guards/permission.guard';
import {
  AUTHENTICATED_SHELL_ROUTE,
  ONBOARDING_SCREEN_ROUTE,
} from '../../core/routing/authenticated-shell.routes';
import { organizationContextGuard } from '../../core/organization/organization-context.guard';
import { OrganizationContextErrorPageComponent } from '../../core/organization/organization-context-error-page.component';

/** Chooses the directory permission for `/admin/users` and any Backoffice entry permission otherwise. */
export function organizationAdminCapability(
  segments: readonly UrlSegment[],
): 'readUsers' | 'openBackoffice' {
  const paths = segments.map(segment => segment.path);
  const isUsersArea = (paths[0] === 'admin' && paths[1] === 'users') || paths[0] === 'users';
  return isUsersArea ? 'readUsers' : 'openBackoffice';
}

/** Lets a capability open its permitted organization Backoffice screen without an admin role. */
export const organizationAdminAccessGuard: CanMatchFn = (route, segments, currentSnapshot) =>
  permissionGuard(organizationAdminCapability(segments))(route, segments, currentSnapshot);

/** Routes mounted beneath `/o/:slug`; the slug selects the existing organization session. */
export const ORGANIZATION_ROUTES: Routes = [
  {
    path: '',
    canActivate: [organizationContextGuard],
    canActivateChild: [organizationContextGuard],
    runGuardsAndResolvers: 'pathParamsChange',
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'login' },
      {
        path: 'attendance',
        loadChildren: () =>
          import('../courses/attendance-scan.routes').then(m => m.ATTENDANCE_SCAN_ROUTES),
      },
      {
        path: '',
        loadChildren: () => import('../auth/auth.routes').then(m => m.AUTH_ROUTES),
      },
      {
        path: 'organization-not-found',
        component: OrganizationContextErrorPageComponent,
        data: {
          titleKey: 'organization.notFound.heading',
          descriptionKey: 'organization.notFound.description',
        },
      },
      {
        path: 'organization-unavailable',
        component: OrganizationContextErrorPageComponent,
        data: {
          titleKey: 'organization.unavailable.heading',
          descriptionKey: 'organization.unavailable.description',
        },
      },
      {
        path: 'harbor',
        canActivate: [authGuard, gatesGuard],
        loadChildren: () => import('../harbor/harbor.routes').then(m => m.HARBOR_ROUTES),
      },
      ONBOARDING_SCREEN_ROUTE,
      AUTHENTICATED_SHELL_ROUTE,
      { path: '**', redirectTo: 'login' },
    ],
  },
];
