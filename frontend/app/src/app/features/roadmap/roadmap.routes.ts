import { inject } from '@angular/core';
import { Router, type ResolveFn, type Routes, type UrlTree } from '@angular/router';

import { permissionGuard } from '../../core/guards/permission.guard';
import { unsavedChangesGuard } from '../../core/guards/unsaved-changes.guard';
import { I18nPort } from '../../core/i18n';
import { DesktopOnlyOutletComponent } from '../../core/ui/desktop-gate/desktop-only-outlet.component';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../core/organization/organization-route.util';
import { RoadmapRoleService } from './data-access/session/roadmap-role.service';
import { RoadmapShellComponent } from './pages/roadmap-shell/roadmap-shell.component';
import { ROADMAP_PROVIDERS } from './roadmap.providers';

/**
 * Where `/roadmap` goes: the teacher home, relative to /roadmap, or Courses for a student, whose
 * former home only redirects there. Redirecting to the `student` path instead chains two redirects
 * and the router leaves a blank screen.
 */
function homeOfCurrentRole(): string {
  return inject(RoadmapRoleService).role() === 'TEACHER' ? 'teacher' : '/courses';
}

/**
 * The builder and the progress screens of the teacher: students are sent to the dashboard. Hiding
 * the entry points is UX; this keeps a typed URL from opening the editing controls.
 */
const TEACHER_ONLY = [permissionGuard('editRoadmap')];

/** Economy's backpack, where the old Roadmap inventory now leads. */
/**
 * Title of a tab of the course builder. The chest tab is not a route: it opens over the current one
 * with `?tab=cofre`, so while it is open the trail and the browser tab name it, not the route below.
 */
const courseTabTitle =
  (titleKey: string): ResolveFn<string> =>
  route =>
    inject(I18nPort).t(
      route.queryParamMap.get('tab') === 'cofre' ? 'courseEditor.tabChest' : titleKey,
    );

const ECONOMY_INVENTORY_PATH = '/accounting/inventory';

/**
 * Sends a saved link to the old Roadmap inventory to Economy's backpack, in the same organization
 * (`/o/:slug`) it was opened in, and with its query (`?course=`) and fragment.
 */
function toEconomyInventory({
  queryParams,
  fragment,
}: {
  queryParams: UrlTree['queryParams'];
  fragment: string | null;
}): UrlTree {
  const router = inject(Router);
  const navigation = router.currentNavigation();
  const from = navigation ? router.serializeUrl(navigation.extractedUrl) : router.url;
  const target = scopeOrganizationPath(organizationPathPrefix(from), ECONOMY_INVENTORY_PATH);
  return router.createUrlTree([target], { queryParams, fragment: fragment ?? undefined });
}

/**
 * Routes of the roadmap feature, mounted by the app under `/roadmap`.
 * Every path below is relative to that prefix.
 */
export const ROADMAP_ROUTES: Routes = [
  {
    path: '',
    component: RoadmapShellComponent,
    providers: ROADMAP_PROVIDERS,
    children: [
      // The mock session always has a role: the root goes to the home of the current one.
      { path: '', pathMatch: 'full', redirectTo: homeOfCurrentRole },
      {
        path: 'teacher',
        canMatch: TEACHER_ONLY,
        title: () => inject(I18nPort).t('teacherHome.heading'),
        loadComponent: () =>
          import('./pages/teacher-home-page/teacher-home-page.component').then(
            m => m.TeacherHomePageComponent,
          ),
      },
      // Simplified requirements picker: the prerequisites of a node or a unit, with AND / OR groups
      // and a minimum XP per group. It sits before the course editor so its own path wins.
      {
        path: 'teacher/course/:id/requirements',
        canMatch: TEACHER_ONLY,
        title: () => inject(I18nPort).t('requirementsPicker.sideTitle'),
        // Back, the sidebar or a link with unsaved prerequisites ask before discarding them.
        canDeactivate: [unsavedChangesGuard],
        loadComponent: () =>
          import('./pages/requirements-picker-page/requirements-picker-page.component').then(
            m => m.RequirementsPickerPageComponent,
          ),
      },
      // Map of the course roadmap. Its nodes are edited in the course content of Courses.
      {
        path: 'teacher/course/:id',
        canMatch: TEACHER_ONLY,
        title: () => inject(I18nPort).t('breadcrumb.courseBuilder'),
        // Avoids a self-looping crumb on `/map`; CourseEditorPageComponent binds `Mis cursos › <Course>`.
        data: { breadcrumbHidden: true },
        loadComponent: () =>
          import('./pages/course-editor-page/course-editor-page.component').then(
            m => m.CourseEditorPageComponent,
          ),
        children: [
          { path: '', pathMatch: 'full', redirectTo: 'map' },
          { path: 'list', redirectTo: 'map' },
          // Unified graph editor: units and nodes with their unlock rules.
          {
            path: 'map',
            title: courseTabTitle('graphEditor.title'),
            canDeactivate: [unsavedChangesGuard],
            runGuardsAndResolvers: 'paramsOrQueryParamsChange',
            loadComponent: () =>
              import('./pages/graph-editor-page/graph-editor-page.component').then(
                m => m.GraphEditorPageComponent,
              ),
          },
          { path: 'graph', pathMatch: 'full', redirectTo: 'map' },
          // Roadmaps of the course: allow several, create, rename, primary, XP mode, archive (T-57.3).
          {
            path: 'roadmaps',
            title: courseTabTitle('courseEditor.tabRoadmaps'),
            loadComponent: () =>
              import('./pages/course-roadmaps-page/course-roadmaps-page.component').then(
                m => m.CourseRoadmapsPageComponent,
              ),
          },
          {
            path: 'roadmaps/setup',
            title: () => inject(I18nPort).t('roadmapSetup.title'),
            loadComponent: () =>
              import('./pages/roadmap-setup-page/roadmap-setup-page.component').then(
                m => m.RoadmapSetupPageComponent,
              ),
          },
          {
            // Reuses the existing badge catalog; the parent `:id` is the course cohort.
            path: 'badges',
            title: courseTabTitle('breadcrumb.badge'),
            loadComponent: () =>
              import('./pages/badges-catalog-page/badges-catalog-page.component').then(
                m => m.BadgesCatalogPageComponent,
              ),
          },
        ],
      },
      // Progress of the students of a group, for the teacher (HU-45, T-45.3).
      {
        path: 'teacher/progress/:id',
        canMatch: TEACHER_ONLY,
        title: () => inject(I18nPort).t('groupProgress.title'),
        loadComponent: () =>
          import('./pages/group-progress-page/group-progress-page.component').then(
            m => m.GroupProgressPageComponent,
          ),
      },
      // Former paths of the separate editors, kept so saved links still open the course map.
      { path: 'teacher/build/:id', redirectTo: 'teacher/course/:id/map' },
      { path: 'teacher/section/:id', redirectTo: 'teacher/course/:id/map' },
      { path: 'teacher/map/:id', redirectTo: 'teacher/course/:id/map' },
      // The student enters a course from My courses (/courses); this former home only redirects.
      { path: 'student', pathMatch: 'full', redirectTo: '/courses' },
      // The 3D views, not created outside a desktop. The shell shows the notice.
      {
        path: '',
        component: DesktopOnlyOutletComponent,
        data: { gateInParent: true },
        children: [
          // Worlds hub of the course
          {
            path: 'play/:id',
            title: () => inject(I18nPort).t('hexWorld.worlds'),
            loadComponent: () =>
              import('./pages/worlds-page/worlds-page.component').then(m => m.WorldsPageComponent),
          },
          // 3D hexagon map per section
          {
            path: 'play/:id/:sectionId',
            title: () => inject(I18nPort).t('hexWorld.contents'),
            loadComponent: () =>
              import('./pages/hex-world-page/hex-world-page.component').then(
                m => m.HexWorldPageComponent,
              ),
          },
          {
            path: 'student/play/:sectionId',
            title: () => inject(I18nPort).t('hexWorld.contents'),
            loadComponent: () =>
              import('./pages/hex-world-page/hex-world-page.component').then(
                m => m.HexWorldPageComponent,
              ),
          },
        ],
      },
      {
        path: 'badges/:id',
        title: () => inject(I18nPort).t('badges.mine.title'),
        loadComponent: () =>
          import('./pages/badges-catalog-page/badges-catalog-page.component').then(
            m => m.BadgesCatalogPageComponent,
          ),
      },
      // The student's backpack lives in Economy, with its rows (practical, theory, exercises
      // only). A saved link to the old Roadmap inventory lands there; `?course=` is kept.
      { path: 'student/inventory', redirectTo: toEconomyInventory },
      { path: '**', redirectTo: homeOfCurrentRole },
    ],
  },
];
