import { inject } from '@angular/core';
import { Routes } from '@angular/router';

import { platformGuard } from '../../core/auth/auth.guard';
import { permissionGuard } from '../../core/guards/permission.guard';
import { platformAccessDeniedGuard } from '../../core/guards/platform-access-denied.guard';
import { platformGatesGuard } from '../../core/guards/platform-gates.guard';
import { MainLayoutComponent } from '../../core/layout/main-layout/main-layout.component';
import { I18nPort } from '../../core/i18n';
import { platformContextGuard } from '../../core/organization/organization-context.guard';
import { TokenStoreService } from '../../core/services/token-store.service';

/** Platform console mounted beneath `/platform`, separate from organization routes. */
export const PLATFORM_ROUTES: Routes = [
  {
    path: '',
    canActivate: [platformContextGuard],
    children: [
      {
        path: 'access-denied',
        canActivate: [platformGuard, platformAccessDeniedGuard],
        loadComponent: () =>
          import('./pages/platform-access-denied-page/platform-access-denied-page.component').then(
            m => m.PlatformAccessDeniedPageComponent,
          ),
      },
      {
        path: '',
        canMatch: [platformGatesGuard],
        canActivate: [platformGuard],
        component: MainLayoutComponent,
        children: [
          {
            // The account menu links here for a platform account too: same profile feature as `/profile`.
            path: 'profile',
            loadChildren: () => import('../profile/profile.routes').then(m => m.PROFILE_ROUTES),
          },
          {
            path: 'organizations/new',
            title: () => inject(I18nPort).t('organization.platform.createTitle'),
            canMatch: [permissionGuard('createPlatformOrganization', '/platform/access-denied')],
            loadComponent: () =>
              import('./pages/platform-organization-create-page/platform-organization-create-page.component').then(
                m => m.PlatformOrganizationCreatePageComponent,
              ),
          },
          {
            path: 'organizations/:organizationId',
            title: () => inject(I18nPort).t('organization.platform.detailTitle'),
            canMatch: [permissionGuard('readPlatformOrganizations', '/platform/access-denied')],
            loadComponent: () =>
              import('./pages/platform-organization-detail-page/platform-organization-detail-page.component').then(
                m => m.PlatformOrganizationDetailPageComponent,
              ),
          },
          {
            path: 'accounts/:accountId/access',
            title: () => inject(I18nPort).t('organization.platformAccounts.accessTitle'),
            canMatch: [permissionGuard('readPlatformAccess', '/platform/access-denied')],
            loadComponent: () =>
              import('./pages/account-access-page/account-access-page.component').then(
                m => m.AccountAccessPageComponent,
              ),
            data: { scope: 'platform' },
          },
          {
            path: 'accounts',
            title: () => inject(I18nPort).t('organization.platformAccounts.title'),
            canMatch: [permissionGuard('readPlatformAccounts', '/platform/access-denied')],
            loadComponent: () =>
              import('./pages/platform-accounts-page/platform-accounts-page.component').then(
                m => m.PlatformAccountsPageComponent,
              ),
          },
          {
            path: 'permissions',
            title: () => inject(I18nPort).t('organization.permissions.title'),
            canMatch: [permissionGuard('readPlatformAccess', '/platform/access-denied')],
            loadComponent: () =>
              import('./pages/permissions-admin-page/permissions-admin-page.component').then(
                m => m.PermissionsAdminPageComponent,
              ),
            data: { scope: 'platform' },
          },
          {
            path: 'base-packs',
            title: () => inject(I18nPort).t('organization.basePacks.title'),
            canMatch: [permissionGuard('readPlatformAccess', '/platform/access-denied')],
            loadComponent: () =>
              import('./pages/platform-base-packs-page/platform-base-packs-page.component').then(
                m => m.PlatformBasePacksPageComponent,
              ),
          },
          {
            // The terms are platform-wide: the screen lives only here, not in the organization Backoffice.
            path: 'legal/terms',
            title: () => inject(I18nPort).t('organization.platform.navigation.legalTerms'),
            canMatch: [permissionGuard('manageTerms', '/platform/access-denied')],
            loadComponent: () =>
              import('../admin/slices/18-legal-terms/pages/legal-terms-page/legal-terms-page.component').then(
                m => m.LegalTermsPageComponent,
              ),
          },
          {
            path: 'help-manuals',
            title: () => inject(I18nPort).t('organization.platform.navigation.helpManuals'),
            canMatch: [permissionGuard('manageHelpManuals', '/platform/access-denied')],
            // El título de la pantalla ya es el encabezado: la miga de pan lo repetiría.
            data: { breadcrumbHidden: true },
            loadComponent: () =>
              import('./pages/help-manuals-page/help-manuals-page.component').then(
                m => m.HelpManualsPageComponent,
              ),
          },
          {
            path: '',
            pathMatch: 'full',
            title: () => inject(I18nPort).t('organization.platform.title'),
            canMatch: [permissionGuard('readPlatformOrganizations', '/platform/access-denied')],
            loadComponent: () =>
              import('./pages/platform-home-page/platform-home-page.component').then(
                m => m.PlatformHomePageComponent,
              ),
          },
        ],
      },
      {
        path: '',
        loadChildren: () => import('../auth/auth.routes').then(m => m.PLATFORM_AUTH_ROUTES),
      },
      {
        // An unknown path with a session (also a route hidden from this account) gets the 404 with
        // the topbar and the sidebar. It sits after the sign-in routes so they keep matching first;
        // without a session it does not match, and the fallback below sends the visitor to login.
        path: '',
        canMatch: [(): boolean => inject(TokenStoreService).isAuthenticated()],
        canActivate: [platformGuard],
        component: MainLayoutComponent,
        children: [
          {
            path: '**',
            loadComponent: () =>
              import('../../core/ui/not-found-page/not-found-page.component').then(
                m => m.NotFoundPageComponent,
              ),
          },
        ],
      },
      { path: '**', redirectTo: 'login' },
    ],
  },
];
