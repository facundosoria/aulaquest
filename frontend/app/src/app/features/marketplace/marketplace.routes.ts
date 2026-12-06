import { inject } from '@angular/core';
import { CanMatchFn, Router, Routes, UrlMatcher, UrlSegment, UrlTree } from '@angular/router';
import { attemptedNavigationUrl } from '../../core/auth/auth-navigation.util';
import { I18nPort } from '../../core/i18n';
import { organizationPathPrefix } from '../../core/organization/organization-route.util';

import { permissionGuard } from '../../core/guards/permission.guard';
import { PermissionsService } from '../../core/services/permissions.service';

import {
  DEFAULT_HEADING,
  DEFAULT_SUBTITLE,
  STUDENT_HEADING,
  STUDENT_SUBTITLE,
} from './pages/catalog-manage-list-page/catalog-manage-list-headings';
import { unsavedChangesGuard } from '../../core/guards/unsaved-changes.guard';

/**
 * Lets `/marketplace` fall through to the next route instead of redirecting:
 * unlike `permissionGuard`, a user without the capability is not sent away,
 * they get the course picker in enter mode (the next `''` route). Reads the
 * shared permission policy, so the roles are not re-checked here.
 */
const canPickCatalogCohort: CanMatchFn = () =>
  inject(PermissionsService).can('manageCourseCatalog');

/**
 * The routes of one course's market management, embedded in the course shell
 * (`/courses/:cohortId/market`), which supplies `courseId` as route data.
 */
export const MANAGE_COURSE_ROUTES: Routes = [
  {
    // The catalog stays on screen: publishing and editing an offer open over it, in a side panel
    // that the catalog hosts in its router outlet (`data.editorTitleKey` names the panel).
    path: '',
    loadComponent: () =>
      import('./pages/catalog-manage-page/catalog-manage-page.component').then(
        m => m.CatalogManagePageComponent,
      ),
    children: [
      {
        path: 'publish',
        canDeactivate: [unsavedChangesGuard],
        title: () => inject(I18nPort).t('marketplace.manage.publishTitle'),
        data: {
          editorTitleKey: 'marketplace.manage.publishStoreTitle',
          editorKind: 'item',
          returnTo: '',
        },
        loadComponent: () =>
          import('./pages/publish-offer-page/publish-offer-page.component').then(
            m => m.PublishOfferPageComponent,
          ),
      },
      // The other things a professor can publish open in the same panel: the panel's type chips
      // move between them, and each page draws itself without its own page header.
      {
        path: 'publish/chest',
        canDeactivate: [unsavedChangesGuard],
        title: () => inject(I18nPort).t('marketplace.manage.publishTitle'),
        data: {
          editorTitleKey: 'marketplace.manage.publishStoreTitle',
          editorKind: 'chest',
          embedded: true,
          returnTo: '',
        },
        loadComponent: () =>
          import('./pages/chest-publish-manage-page/chest-publish-manage-page.component').then(
            m => m.ChestPublishManagePageComponent,
          ),
      },
      {
        path: 'publish/auction',
        canDeactivate: [unsavedChangesGuard],
        title: () => inject(I18nPort).t('marketplace.manage.publishTitle'),
        data: {
          editorTitleKey: 'marketplace.manage.publishStoreTitle',
          editorKind: 'auction',
          embedded: true,
          returnTo: '',
        },
        loadComponent: () =>
          import('./pages/auction-form-page/auction-form-page.component').then(
            m => m.AuctionFormPageComponent,
          ),
      },
      {
        path: 'publish/goal',
        canDeactivate: [unsavedChangesGuard],
        title: () => inject(I18nPort).t('marketplace.manage.publishTitle'),
        data: {
          editorTitleKey: 'marketplace.manage.publishStoreTitle',
          editorKind: 'goal',
          embedded: true,
          returnTo: '',
        },
        loadComponent: () =>
          import('./pages/publish-goal-page/publish-goal-page.component').then(
            m => m.PublishGoalPageComponent,
          ),
      },
      {
        path: 'edit/:offerId',
        canDeactivate: [unsavedChangesGuard],
        title: () => inject(I18nPort).t('marketplace.manage.editTitle'),
        data: { editorTitleKey: 'marketplace.manage.editTitle', returnTo: '' },
        loadComponent: () =>
          import('./pages/edit-offer-page/edit-offer-page.component').then(
            m => m.EditOfferPageComponent,
          ),
      },
    ],
  },
  // The section was called Análisis: its old links land on the screen that replaced it.
  { path: 'sales', redirectTo: 'movements', pathMatch: 'full' },
  {
    path: 'movements',
    title: () => inject(I18nPort).t('marketplace.professor.nav.movements'),
    // A tab of the market header, like the other sections: its shell draws the market tabs.
    loadComponent: () =>
      import('../accounting/pages/staff-movements-shell/staff-movements-shell.component').then(
        m => m.StaffMovementsShellComponent,
      ),
    children: [
      {
        path: '',
        pathMatch: 'full',
        loadComponent: () =>
          import('../accounting/pages/staff-economy-page/staff-economy-page.component').then(
            m => m.StaffEconomyPageComponent,
          ),
      },
      // The ranking left this section (it has its own in the menu): its old links land here.
      { path: '**', redirectTo: '' },
    ],
  },
  {
    path: 'auctions',
    title: () => inject(I18nPort).t('marketplace.professor.nav.auctions'),
    children: [
      {
        path: '',
        loadComponent: () =>
          import('./pages/auctions-manage-page/auctions-manage-page.component').then(
            m => m.AuctionsManagePageComponent,
          ),
        children: [
          {
            path: 'new',
            title: () => inject(I18nPort).t('marketplace.professor.auctions.form.createTitle'),
            canDeactivate: [unsavedChangesGuard],
            data: {
              editorTitleKey: 'marketplace.professor.auctions.form.createTitle',
              editorKind: 'auction',
              embedded: true,
              returnTo: 'auctions',
            },
            loadComponent: () =>
              import('./pages/auction-form-page/auction-form-page.component').then(
                m => m.AuctionFormPageComponent,
              ),
          },
          // Editing opens in the same panel as creating, over the list; the URL is the one the
          // detail page and the list's menu link to.
          {
            path: ':auctionId/edit',
            title: () => inject(I18nPort).t('marketplace.professor.auctions.form.editTitle'),
            canDeactivate: [unsavedChangesGuard],
            data: {
              editorTitleKey: 'marketplace.professor.auctions.form.editTitle',
              embedded: true,
              returnTo: 'auctions',
            },
            loadComponent: () =>
              import('./pages/auction-form-page/auction-form-page.component').then(
                m => m.AuctionFormPageComponent,
              ),
          },
          // A card or row that cannot be edited opens its detail in the same panel. Last, so
          // `new` and `:auctionId/edit` match first.
          {
            path: ':auctionId',
            pathMatch: 'full',
            title: () => inject(I18nPort).t('marketplace.professor.auctions.detail.titleFallback'),
            data: {
              editorTitleKey: 'marketplace.professor.auctions.detail.titleFallback',
              embedded: true,
              returnTo: 'auctions',
            },
            loadComponent: () =>
              import('./pages/auction-detail-manage-page/auction-detail-manage-page.component').then(
                m => m.AuctionDetailManagePageComponent,
              ),
          },
        ],
      },
    ],
  },
  {
    path: 'goals',
    title: () => inject(I18nPort).t('marketplace.goals.manage.title'),
    children: [
      {
        path: '',
        loadComponent: () =>
          import('./pages/course-goals-manage-page/course-goals-manage-page.component').then(
            m => m.CourseGoalsManagePageComponent,
          ),
        children: [
          {
            path: 'publish',
            canDeactivate: [unsavedChangesGuard],
            title: () => inject(I18nPort).t('marketplace.goals.manage.createTitle'),
            data: {
              editorTitleKey: 'marketplace.goals.manage.createTitle',
              editorKind: 'goal',
              embedded: true,
              returnTo: 'goals',
            },
            loadComponent: () =>
              import('./pages/publish-goal-page/publish-goal-page.component').then(
                m => m.PublishGoalPageComponent,
              ),
          },
          // Editing opens in the same panel as creating, over the list; the URL is the one the
          // detail page and the list's menu link to.
          {
            path: ':goalId/edit',
            canDeactivate: [unsavedChangesGuard],
            title: () => inject(I18nPort).t('marketplace.goals.manage.editTitle'),
            data: {
              editorTitleKey: 'marketplace.goals.manage.editTitle',
              embedded: true,
              returnTo: 'goals',
            },
            loadComponent: () =>
              import('./pages/edit-goal-page/edit-goal-page.component').then(
                m => m.EditGoalPageComponent,
              ),
          },
          // A card or row that cannot be edited opens its detail in the same panel. Last, so
          // `publish` and `:goalId/edit` match first.
          {
            path: ':goalId',
            pathMatch: 'full',
            title: () => inject(I18nPort).t('marketplace.goals.manage.detail.titleFallback'),
            data: {
              editorTitleKey: 'marketplace.goals.manage.detail.titleFallback',
              embedded: true,
              returnTo: 'goals',
            },
            loadComponent: () =>
              import('./pages/goal-detail-manage-page/goal-detail-manage-page.component').then(
                m => m.GoalDetailManagePageComponent,
              ),
          },
        ],
      },
    ],
  },
  {
    path: 'chests',
    title: () => inject(I18nPort).t('marketplace.chests.manage.title'),
    children: [
      {
        path: '',
        loadComponent: () =>
          import('./pages/chests-manage-page/chests-manage-page.component').then(
            m => m.ChestsManagePageComponent,
          ),
        children: [
          {
            path: 'new',
            canDeactivate: [unsavedChangesGuard],
            title: () => inject(I18nPort).t('marketplace.chests.manage.createTitle'),
            data: {
              editorTitleKey: 'marketplace.chests.manage.createTitle',
              editorKind: 'chest',
              embedded: true,
              returnTo: 'chests',
            },
            loadComponent: () =>
              import('./pages/chest-publish-manage-page/chest-publish-manage-page.component').then(
                m => m.ChestPublishManagePageComponent,
              ),
          },
          {
            path: 'publish',
            redirectTo: 'new',
            pathMatch: 'full',
          },
          // Editing opens in the same panel as creating, over the list; the URL is the one the
          // detail page and the list's menu link to.
          {
            path: ':chestId/edit',
            canDeactivate: [unsavedChangesGuard],
            title: () => inject(I18nPort).t('marketplace.chests.manage.editTitle'),
            data: {
              editorTitleKey: 'marketplace.chests.manage.editTitle',
              embedded: true,
              returnTo: 'chests',
            },
            loadComponent: () =>
              import('./pages/chest-edit-manage-page/chest-edit-manage-page.component').then(
                m => m.ChestEditManagePageComponent,
              ),
          },
          // A card or row that cannot be edited opens its detail in the same panel. Last, so
          // `new` and `:chestId/edit` match first.
          {
            path: ':chestId',
            pathMatch: 'full',
            title: () => inject(I18nPort).t('marketplace.chests.manage.detail.titleFallback'),
            data: {
              editorTitleKey: 'marketplace.chests.manage.detail.titleFallback',
              embedded: true,
              returnTo: 'chests',
            },
            loadComponent: () =>
              import('./pages/chest-detail-manage-page/chest-detail-manage-page.component').then(
                m => m.ChestDetailManagePageComponent,
              ),
          },
        ],
      },
    ],
  },
];

/**
 * Matches any course management sub-path under `manage/` (`manage/:courseId` and its children)
 * to redirect to the embedded course market at `/courses/:courseId/market/**`.
 */
export const manageCourseRedirectMatcher: UrlMatcher = (segments: UrlSegment[]) => {
  if (segments.length === 0) return null;
  return {
    consumed: segments,
    posParams: { courseId: segments[0] },
  };
};

/** Embedded course market URL, keeping the `/o/:slug` prefix of the legacy URL being redirected. */
function courseMarketTree(
  courseId: string | undefined,
  rest: string[],
  queryParams: Record<string, unknown>,
  fragment: string | null,
): UrlTree {
  const router = inject(Router);
  const prefix = organizationPathPrefix(attemptedNavigationUrl(router)?.toString() ?? '');
  return router.createUrlTree([`${prefix}/courses`, courseId, 'market', ...rest], {
    queryParams,
    fragment: fragment ?? undefined,
  });
}

export const MARKETPLACE_ROUTES: Routes = [
  {
    path: '',
    pathMatch: 'full',
    canMatch: [canPickCatalogCohort],
    loadComponent: () =>
      import('./pages/catalog-manage-list-page/catalog-manage-list-page.component').then(
        m => m.CatalogManageListPageComponent,
      ),
    data: {
      heading: DEFAULT_HEADING,
      subtitle: DEFAULT_SUBTITLE,
      status: 'ACTIVE',
    },
  },
  {
    path: '',
    pathMatch: 'full',
    loadComponent: () =>
      import('./pages/catalog-manage-list-page/catalog-manage-list-page.component').then(
        m => m.CatalogManageListPageComponent,
      ),
    data: {
      mode: 'enter',
      heading: STUDENT_HEADING,
      subtitle: STUDENT_SUBTITLE,
    },
  },
  // The student's course market lives in the course shell now; old links and bookmarks
  // (`course/:courseId/**`) land on its equivalent. Orders and the inventory have no
  // page of their own any more, so they land on the market dashboard.
  {
    path: 'course',
    children: [
      {
        matcher: manageCourseRedirectMatcher,
        redirectTo: ({ url, queryParams, fragment }): UrlTree => {
          const courseId = url[0]?.path;
          const rest = url.slice(1).map(s => s.path);
          const target = rest[0] === 'orders' || rest[0] === 'inventory' ? [] : rest;
          return courseMarketTree(courseId, target, queryParams, fragment);
        },
      },
    ],
  },
  // Auctions belong to a course (course/:courseId/auctions); the old global
  // path leads to the course picker instead of showing auctions without a course.
  { path: 'auctions', redirectTo: '', pathMatch: 'full' },
  // Offers and the inventory belong to a course: the old course-less paths
  // lead to the course picker.
  { path: 'offers/:offerId', redirectTo: '', pathMatch: 'full' },
  { path: 'inventory', redirectTo: '', pathMatch: 'full' },
  // The management screens hang from one another, so the top bar names each level: Gestión ›
  // Catálogo › Metas colectivas › the screen. A level without `title` adds no crumb.
  {
    path: 'manage',
    title: () => inject(I18nPort).t('breadcrumb.manage'),
    children: [
      {
        path: '',
        pathMatch: 'full',
        canMatch: [permissionGuard('manageCourseCatalog')],
        loadComponent: () =>
          import('./pages/catalog-manage-list-page/catalog-manage-list-page.component').then(
            m => m.CatalogManageListPageComponent,
          ),
        data: { heading: DEFAULT_HEADING, subtitle: DEFAULT_SUBTITLE },
      },
      {
        matcher: manageCourseRedirectMatcher,
        redirectTo: ({ url, queryParams, fragment }): UrlTree => {
          const courseId = url[0]?.path;
          const rest = url.slice(1).map(s => s.path);
          return courseMarketTree(courseId, rest, queryParams, fragment);
        },
      },
    ],
  },
];
