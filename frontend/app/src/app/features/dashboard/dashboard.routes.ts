import { inject } from '@angular/core';
import { CanActivateFn, Router, Routes } from '@angular/router';

import { primaryRole } from '../../core/layout/navigation/navigation';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../core/organization/organization-route.util';
import { PermissionsService } from '../../core/services/permissions.service';
import { TokenStoreService } from '../../core/services/token-store.service';
import { RANKING_PROVIDERS } from '../ranking/ranking.providers';
import { BadgesDataPort } from '../roadmap/data-access/badges/badges-data.port';
import { HttpBadgesAdapter } from '../roadmap/data-access/badges-http/http-badges.adapter';
import { RoadmapDataPort } from '../roadmap/data-access/roadmap/roadmap-data.port';
import { HttpRoadmapAdapter } from '../roadmap/data-access/roadmap-http/http-roadmap.adapter';
import { DashboardPageComponent } from './pages/dashboard-page/dashboard-page.component';

/**
 * `/dashboard` is where every login lands. ADMIN and GESTOR have their home in the Backoffice
 * Resumen (`/admin`), so they go there; the other roles stay on the generic home. The capability
 * is the one `/admin` itself requires, so the redirect never points at a route that refuses them.
 */
export const backofficeHomeGuard: CanActivateFn = (_route, state) => {
  const role = primaryRole(inject(TokenStoreService).roles());
  const backoffice = role === 'ADMIN' || role === 'GESTOR';
  if (!backoffice || !inject(PermissionsService).can('manageUsers')) return true;

  const router = inject(Router);
  const parsedUrl = router.parseUrl(state.url);
  const targetPath = scopeOrganizationPath(organizationPathPrefix(state.url), '/admin');
  return router.createUrlTree([targetPath], {
    queryParams: parsedUrl.queryParams,
    fragment: parsedUrl.fragment ?? undefined,
  });
};

export const DASHBOARD_ROUTES: Routes = [
  {
    path: '',
    component: DashboardPageComponent,
    canActivate: [backofficeHomeGuard],
    providers: [
      { provide: BadgesDataPort, useClass: HttpBadgesAdapter },
      // The student's calendar widget reads the closing dates of the roadmap nodes.
      { provide: RoadmapDataPort, useClass: HttpRoadmapAdapter },
      ...RANKING_PROVIDERS,
    ],
  },
];
