import { inject } from '@angular/core';
import { ActivatedRouteSnapshot, RedirectFunction, Router, Routes } from '@angular/router';

import { permissionGuard } from '../../core/guards/permission.guard';
import { PermissionsService } from '../../core/services/permissions.service';
import { unsavedChangesGuard } from '../../core/guards/unsaved-changes.guard';
import { I18nPort } from '../../core/i18n';

import { retiredAiAuthoringGuard } from '../course-calibration/data-access/retired-ai-authoring.guard';
import { cohortMembershipGuard } from './data-access/cohort-membership.guard';
import { courseAiUnsavedChangesGuard } from './data-access/course-ai-unsaved-changes.guard';
import { cohortAiEnabledGuard } from './data-access/cohort-ai-enabled.guard';
import { cohortCapabilityGuard } from './data-access/cohort-capability.guard';
import { cohortDashboardGuard } from './data-access/cohort-dashboard-access.guard';
import { cohortProfessorGuard } from './data-access/cohort-professor.guard';
import { roadmapCreationGuard } from './data-access/roadmap-creation.guard';
import { studentAttendanceRedirectGuard } from './data-access/student-attendance-redirect.guard';
import { courseTeacherPanelGuard } from './data-access/course-teacher-panel.guard';
import { cohortStudentGuard } from './data-access/cohort-student.guard';
import { pendingSurveyGuard } from './data-access/pending-survey.guard';
import { subjectsManagerGuard } from './data-access/subjects-manager.guard';
import { toLastCourseSection } from './data-access/course-access.guard';
import { redirectChatGuard } from '../chat/data-access/redirect-chat.guard';
import { CohortGeneralPageComponent } from './pages/cohort-general-page/cohort-general-page.component';
import { CohortLayoutPageComponent } from './pages/cohort-layout-page/cohort-layout-page.component';
import { CourseListPageComponent } from './pages/course-list-page/course-list-page.component';
import { provideRoadmapEditor } from '../roadmap/embeds';
import { ROADMAP_DATA_PROVIDERS } from '../roadmap/roadmap.providers';
import { IMPORT_QUESTIONS_PATH } from '../challenges/theoretical-challenges/data-access/course-bank';
import { RANKING_PROVIDERS } from '../ranking/ranking.providers';
import {
  courseAuthoringScope,
  courseCalibrationScope,
} from '../course-calibration/data-access/authoring-scope';
import { BackofficeStatusService } from '../admin/slices/07-admin-dashboard-shell/data-access/backoffice-status.service';

/**
 * Breadcrumb title of a route, from an i18n key. Resolved on each navigation, so it follows the
 * language; the key is the one the route already carries in `data.title`.
 */
const titleOf = (key: string) => (): string => inject(I18nPort).t(key);

/** Preserve deep-link query parameters when moving an AI settings screen. */
const redirectAiPage: RedirectFunction = route =>
  inject(Router).createUrlTree(
    [
      '/courses',
      route.params['cohortId'],
      'ai-consumption',
      route.queryParams['tab'] === 'providers' ? 'providers' : 'models',
    ],
    {
      queryParams: Object.fromEntries(
        Object.entries(route.queryParams).filter(([key]) => key !== 'tab'),
      ),
      fragment: route.fragment ?? undefined,
    },
  );

/** Redirect all legacy settings/calibration URLs, retaining the complete suffix and URL state. */
const redirectLegacyCalibration: RedirectFunction = route =>
  inject(Router).createUrlTree(
    [
      '/courses',
      route.params['cohortId'],
      'ai-consumption',
      'calibration',
      ...route.url.map(segment => segment.path),
    ],
    { queryParams: route.queryParams, fragment: route.fragment ?? undefined },
  );

/** Hands the course shell's `:cohortId` to the pages under a nested route. */
const resolveCohortId = (route: ActivatedRouteSnapshot): string =>
  route.pathFromRoot.find(r => r.params['cohortId'])?.params['cohortId'] as string;

/**
 * Routes for the courses feature.
 */
export const COURSES_ROUTES: Routes = [
  {
    path: '',
    component: CourseListPageComponent,
    providers: ROADMAP_DATA_PROVIDERS,
    canDeactivate: [unsavedChangesGuard],
  },
  {
    // Before the `:cohortId` routes, which would otherwise take "subjects" as a course id.
    path: 'subjects',
    title: titleOf('courses.subjects.title'),
    canMatch: [subjectsManagerGuard],
    loadComponent: () =>
      import('./pages/subjects-page/subjects-page.component').then(m => m.SubjectsPageComponent),
    data: { title: 'courses.subjects.title' },
  },
  {
    path: 'access-denied',
    title: titleOf('courses.accessDenied.title'),
    loadComponent: () =>
      import('./pages/access-denied-page/access-denied-page.component').then(
        m => m.AccessDeniedPageComponent,
      ),
  },
  { path: 'import', redirectTo: '' },
  {
    path: ':courseId/trades/:tradeItemId',
    loadComponent: () =>
      import('../marketplace/pages/offer-detail-page/offer-detail-page.component').then(
        m => m.OfferDetailPageComponent,
      ),
  },
  {
    path: ':cohortId/chat',
    canActivate: [redirectChatGuard, pendingSurveyGuard],
    children: [],
  },
  // Shortcuts of the shell menu to a section of the course opened last (NAV-15). Before the
  // `:cohortId` routes, which would otherwise take the section name as a course id; componentless,
  // because the guard always leaves: to the course, or to the list when there is none to go to.
  {
    path: 'progress',
    pathMatch: 'full',
    canActivate: [toLastCourseSection('progress')],
    children: [],
  },
  {
    path: 'community',
    pathMatch: 'full',
    canActivate: [toLastCourseSection('community')],
    children: [],
  },
  {
    path: 'market',
    pathMatch: 'full',
    canActivate: [toLastCourseSection('market')],
    children: [],
  },
  {
    path: 'movements',
    pathMatch: 'full',
    canActivate: [toLastCourseSection('market', 'movements')],
    children: [],
  },
  {
    path: 'grades',
    pathMatch: 'full',
    canActivate: [toLastCourseSection('grades')],
    children: [],
  },
  {
    path: 'ai',
    pathMatch: 'full',
    canActivate: [toLastCourseSection('ai-consumption')],
    children: [],
  },
  {
    path: 'surveys',
    canMatch: [permissionGuard('respondSurveys')],
    loadComponent: () =>
      import('./pages/survey-list-page/survey-list-page.component').then(
        m => m.SurveyListPageComponent,
      ),
    data: {
      title: 'surveys.list.title',
    },
  },
  {
    path: ':cohortId/survey',
    canActivate: [cohortMembershipGuard],
    // Answers not sent yet are lost on leaving: the page asks first.
    canDeactivate: [unsavedChangesGuard],
    loadComponent: () =>
      import('./pages/survey-respond-page/survey-respond-page.component').then(
        m => m.SurveyRespondPageComponent,
      ),
    data: {
      title: 'surveys.respond.title',
    },
  },
  {
    path: ':cohortId',
    component: CohortLayoutPageComponent,
    canActivate: [cohortMembershipGuard, pendingSurveyGuard],
    canActivateChild: [pendingSurveyGuard],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'general' },
      // A tab of the course: the layout owns the header, the tabs and the guards.
      {
        path: 'community',
        data: { preload: true },
        loadChildren: () => import('../community/community.routes').then(m => m.COMMUNITY_ROUTES),
      },
      {
        path: 'general/resources/new',
        title: titleOf('courses.resourcesEditor.addTitle'),
        canActivate: [cohortProfessorGuard],
        loadComponent: () =>
          import('./pages/cohort-material-create-page/cohort-material-create-page.component').then(
            m => m.CohortMaterialCreatePageComponent,
          ),
      },
      {
        path: 'general/sections/:sectionId/settings',
        canActivate: [cohortProfessorGuard],
        // Changes not saved are lost on leaving: the page asks first.
        canDeactivate: [unsavedChangesGuard],
        loadComponent: () =>
          import('./pages/section-settings-page/section-settings-page.component').then(
            m => m.SectionSettingsPageComponent,
          ),
      },
      // «Código HTML»: the professor writes an HTML page for the section and previews it.
      {
        path: 'general/sections/:sectionId/html-page',
        title: titleOf('courses.htmlPage.title'),
        canActivate: [cohortProfessorGuard],
        canDeactivate: [unsavedChangesGuard],
        loadComponent: () =>
          import('./pages/section-html-page-editor-page/section-html-page-editor-page.component').then(
            m => m.SectionHtmlPageEditorPageComponent,
          ),
      },
      // The same page for a unit that exists only in its roadmap: the page belongs to the course.
      {
        path: 'general/html-page',
        title: titleOf('courses.htmlPage.title'),
        canActivate: [cohortProfessorGuard],
        canDeactivate: [unsavedChangesGuard],
        loadComponent: () =>
          import('./pages/section-html-page-editor-page/section-html-page-editor-page.component').then(
            m => m.SectionHtmlPageEditorPageComponent,
          ),
      },
      // «Repositorio de GitHub»: the professor chooses what students see of a repository.
      {
        path: 'general/sections/:sectionId/repository',
        title: titleOf('courses.repositorySelection.routeTitle'),
        canActivate: [cohortProfessorGuard],
        canDeactivate: [unsavedChangesGuard],
        // Its own roadmap store: a published repository gets its node, so it is never loose.
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('./pages/repository-selection-page/repository-selection-page.component').then(
            m => m.RepositorySelectionPageComponent,
          ),
      },
      // The same page for a unit that exists only in its roadmap: the repository belongs to the course.
      {
        path: 'general/repository',
        title: titleOf('courses.repositorySelection.routeTitle'),
        canActivate: [cohortProfessorGuard],
        canDeactivate: [unsavedChangesGuard],
        // Its own roadmap store: a published repository gets its node, so it is never loose.
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('./pages/repository-selection-page/repository-selection-page.component').then(
            m => m.RepositorySelectionPageComponent,
          ),
      },
      // «Añadir a la sección → Desafío»: the challenge and its node set once, the content last.
      {
        path: 'general/sections/:sectionId/challenge/:nodeId/edit',
        title: titleOf('challengeNodeCreate.editTitle'),
        canMatch: [permissionGuard('editRoadmap')],
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('../roadmap/pages/challenge-node-create-page/challenge-node-create-page.component').then(
            m => m.ChallengeNodeCreatePageComponent,
          ),
      },
      {
        path: 'general/sections/:sectionId/challenge/new',
        title: titleOf('challengeNodeCreate.title'),
        canMatch: [permissionGuard('editRoadmap')],
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('../roadmap/pages/challenge-node-create-page/challenge-node-create-page.component').then(
            m => m.ChallengeNodeCreatePageComponent,
          ),
      },
      // The same page for a unit that exists only in its roadmap.
      {
        path: 'general/challenge/:nodeId/edit',
        title: titleOf('challengeNodeCreate.editTitle'),
        canMatch: [permissionGuard('editRoadmap')],
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('../roadmap/pages/challenge-node-create-page/challenge-node-create-page.component').then(
            m => m.ChallengeNodeCreatePageComponent,
          ),
      },
      {
        path: 'general/challenge/new',
        title: titleOf('challengeNodeCreate.title'),
        canMatch: [permissionGuard('editRoadmap')],
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('../roadmap/pages/challenge-node-create-page/challenge-node-create-page.component').then(
            m => m.ChallengeNodeCreatePageComponent,
          ),
      },
      // «Añadir a la sección → Subsección»: the form of the side sheet as a page, like the challenge.
      {
        path: 'general/sections/:sectionId/subsection/new',
        canMatch: [permissionGuard('editRoadmap')],
        title: titleOf('courses.sectionForm.titles.newSubsection'),
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('./pages/subsection-create-page/subsection-create-page.component').then(
            m => m.SubsectionCreatePageComponent,
          ),
      },
      // «Nueva sección»: the same page, for a top-level section.
      {
        path: 'general/section/new',
        canMatch: [permissionGuard('editRoadmap')],
        title: titleOf('courses.sectionForm.titles.newSection'),
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        data: { kind: 'section' },
        loadComponent: () =>
          import('./pages/subsection-create-page/subsection-create-page.component').then(
            m => m.SubsectionCreatePageComponent,
          ),
      },
      // «Editar sección» / «Editar subsección»: the editor of the drawer, as a page.
      {
        path: 'general/sections/:sectionId/edit',
        title: titleOf('courses.sectionForm.titles.editSection'),
        canActivate: [cohortProfessorGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('./pages/section-edit-page/section-edit-page.component').then(
            m => m.SectionEditPageComponent,
          ),
      },
      {
        path: 'general/subsection/new',
        canMatch: [permissionGuard('editRoadmap')],
        title: titleOf('courses.sectionForm.titles.newSubsection'),
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('./pages/subsection-create-page/subsection-create-page.component').then(
            m => m.SubsectionCreatePageComponent,
          ),
      },
      // «Añadir contenido → Actividad o recurso»: the node editor as a page, like the challenge.
      {
        path: 'general/sections/:sectionId/content/:nodeId/edit',
        canMatch: [permissionGuard('editRoadmap')],
        title: titleOf('courseBuilder.editNodeHeading'),
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('../roadmap/pages/content-node-create-page/content-node-create-page.component').then(
            m => m.ContentNodeCreatePageComponent,
          ),
      },
      {
        path: 'general/sections/:sectionId/content/new',
        canMatch: [permissionGuard('editRoadmap')],
        title: titleOf('roadmapNodes.newContentHeading'),
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('../roadmap/pages/content-node-create-page/content-node-create-page.component').then(
            m => m.ContentNodeCreatePageComponent,
          ),
      },
      // The same page for a unit that exists only in its roadmap.
      {
        path: 'general/content/:nodeId/edit',
        canMatch: [permissionGuard('editRoadmap')],
        title: titleOf('courseBuilder.editNodeHeading'),
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('../roadmap/pages/content-node-create-page/content-node-create-page.component').then(
            m => m.ContentNodeCreatePageComponent,
          ),
      },
      {
        path: 'general/content/new',
        canMatch: [permissionGuard('editRoadmap')],
        title: titleOf('roadmapNodes.newContentHeading'),
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('../roadmap/pages/content-node-create-page/content-node-create-page.component').then(
            m => m.ContentNodeCreatePageComponent,
          ),
      },
      // «Añadir a la sección → Actividad o recurso»: the wizard of the resources as a page.
      {
        path: 'general/sections/:sectionId/resource-wizard',
        canMatch: [permissionGuard('editRoadmap')],
        title: titleOf('resourceWizard.newTitle'),
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('../roadmap/pages/resource-wizard-page/resource-wizard-page.component').then(
            m => m.ResourceWizardPageComponent,
          ),
      },
      // The same page for a unit that exists only in its roadmap.
      {
        path: 'general/resource-wizard',
        canMatch: [permissionGuard('editRoadmap')],
        title: titleOf('resourceWizard.newTitle'),
        canActivate: [roadmapCreationGuard],
        canDeactivate: [unsavedChangesGuard],
        providers: provideRoadmapEditor(),
        loadComponent: () =>
          import('../roadmap/pages/resource-wizard-page/resource-wizard-page.component').then(
            m => m.ResourceWizardPageComponent,
          ),
      },
      // An HTML page of the course, shown as a web page and never as source.
      {
        path: 'general/pages/:contentId',
        title: titleOf('courses.htmlPage.viewTitle'),
        loadComponent: () =>
          import('./pages/course-html-page-view-page/course-html-page-view-page.component').then(
            m => m.CourseHtmlPageViewPageComponent,
          ),
        // «Marcar como leído» registers the reading through the roadmap store.
        providers: provideRoadmapEditor(),
      },
      {
        path: 'general/interactive/:contentId',
        title: titleOf('courses.interactiveHtml.viewTitle'),
        loadComponent: () =>
          import('./pages/course-html-page-view-page/course-html-page-view-page.component').then(
            m => m.CourseHtmlPageViewPageComponent,
          ),
        providers: provideRoadmapEditor(),
      },
      // The course content also edits the roadmap nodes of each section: one roadmap store per page.
      {
        path: 'general',
        data: { preload: true },
        title: titleOf('courses.nav.general'),
        // A member without content permission (an ADMIN) lands on the participants instead.
        canActivate: [cohortCapabilityGuard('readCourseContent', 'participants')],
        // A resumed import that runs here asks before an in-app navigation cuts it off.
        canDeactivate: [unsavedChangesGuard],
        component: CohortGeneralPageComponent,
        providers: provideRoadmapEditor(),
      },
      { path: 'sections', pathMatch: 'full', redirectTo: 'general' },
      // The counters of the whole cohort. It has its own guard: Courses and Roadmap refuse the
      // read-only professor that `cohortProfessorGuard` lets into the other professor tabs.
      {
        path: 'dashboard',
        title: titleOf('courses.routes.dashboard.title'),
        canActivate: [cohortProfessorGuard, cohortDashboardGuard],
        loadComponent: () =>
          import('./pages/cohort-dashboard-page/cohort-dashboard-page.component').then(
            m => m.CohortDashboardPageComponent,
          ),
        data: {
          title: 'courses.routes.dashboard.title',
          description: 'courses.routes.dashboard.description',
        },
      },
      // The teacher panel of the cohort (HU12), moved from the Backoffice into the course of the
      // professor. The route asks the teaching membership of the cohort (manager, professor or
      // read-only professor, the same staff roles the Backoffice accepts from T02) and the panel
      // of the course staff (PROFESSOR or GESTOR, never an ADMIN visiting the course); the
      // Backoffice checks the T02 membership again on every read.
      {
        path: 'teacher-panel',
        title: titleOf('courses.routes.teacherPanel.title'),
        // An ADMIN following a link to the tab lands on the same course in the Backoffice panel.
        canMatch: [courseTeacherPanelGuard],
        canActivate: [cohortProfessorGuard],
        providers: [BackofficeStatusService],
        loadComponent: () =>
          import('./pages/cohort-teacher-panel-page/cohort-teacher-panel-page.component').then(
            m => m.CohortTeacherPanelPageComponent,
          ),
        data: {
          title: 'courses.routes.teacherPanel.title',
          description: 'courses.routes.teacherPanel.description',
        },
      },
      {
        path: 'files/:contentId',
        title: titleOf('courses.preview.routeTitle'),
        loadComponent: () =>
          import('./pages/content-preview-page/content-preview-page.component').then(
            m => m.ContentPreviewPageComponent,
          ),
        // «Marcar como leído» registers the reading through the roadmap store.
        providers: provideRoadmapEditor(),
      },
      {
        path: 'repositories/:contentId/file',
        title: titleOf('courses.repository.routeTitle'),
        loadComponent: () =>
          import('./pages/repository-file-page/repository-file-page.component').then(
            m => m.RepositoryFilePageComponent,
          ),
      },
      {
        path: 'repositories/:contentId',
        title: titleOf('courses.repository.routeTitle'),
        loadComponent: () =>
          import('./pages/repository-viewer-page/repository-viewer-page.component').then(
            m => m.RepositoryViewerPageComponent,
          ),
      },
      {
        path: 'challenges/:challengeId/intro',
        title: () => inject(I18nPort).t('courses.challengeIntro.routeTitle'),
        canActivate: [cohortStudentGuard],
        // Without a `nodeId` the intro reads the course map to find the node, so it needs the roadmap data port.
        providers: ROADMAP_DATA_PROVIDERS,
        loadComponent: () =>
          import('./pages/challenge-intro-page/challenge-intro-page.component').then(
            m => m.ChallengeIntroPageComponent,
          ),
      },
      {
        // NAV-14: "Mi progreso" groups the summary, the attempts, the attendance and the wellbeing
        // of the course as sections of one tab. The old tabs redirect below.
        path: 'progress',
        data: { preload: true },
        title: titleOf('dashboard.studentProgress.title'),
        canActivate: [cohortStudentGuard],
        providers: RANKING_PROVIDERS,
        loadComponent: () =>
          import('./pages/student-progress-layout-page/student-progress-layout-page.component').then(
            m => m.StudentProgressLayoutPageComponent,
          ),
        children: [
          {
            path: '',
            pathMatch: 'full',
            loadComponent: () =>
              import('./pages/student-progress-page/student-progress-page.component').then(
                m => m.StudentProgressPageComponent,
              ),
          },
          {
            path: 'attempts',
            title: () => inject(I18nPort).t('courses.nav.myAttempts'),
            loadComponent: () =>
              import('./pages/cohort-attempts-page/cohort-attempts-page.component').then(
                m => m.CohortAttemptsPageComponent,
              ),
          },
          {
            path: 'attendance',
            title: titleOf('courses.routes.attendance.title'),
            loadComponent: () =>
              import('./pages/attendance/attendance-student-layout-page/attendance-student-layout-page.component').then(
                m => m.AttendanceStudentLayoutPageComponent,
              ),
            data: {
              title: 'courses.routes.attendance.title',
              description: 'courses.routes.attendance.description',
            },
            children: [
              {
                path: '',
                pathMatch: 'full',
                loadComponent: () =>
                  import('./pages/attendance/attendance-student-page/attendance-student-page.component').then(
                    m => m.AttendanceStudentPageComponent,
                  ),
              },
              {
                path: 'ranking',
                title: () => inject(I18nPort).t('courses.attendance.ranking.title'),
                loadComponent: () =>
                  import('./pages/attendance/attendance-ranking-page/attendance-ranking-page.component').then(
                    m => m.AttendanceRankingPageComponent,
                  ),
              },
            ],
          },
          {
            path: 'wellbeing',
            title: () => inject(I18nPort).t('wellbeing.title'),
            resolve: { cohortId: resolveCohortId },
            loadComponent: () =>
              import('../notifications/wellbeing/pages/wellbeing-page/wellbeing-page.component').then(
                m => m.WellbeingPageComponent,
              ),
          },
        ],
      },
      { path: 'my-attempts', redirectTo: 'progress/attempts' },
      { path: 'my-attendance', redirectTo: 'progress/attendance' },
      { path: 'wellbeing', redirectTo: 'progress/wellbeing' },
      {
        // A professor, manager or admin of the course reads the progress of one student. The id is
        // the user id of the student, the one Roadmap, Accounting and Motor call `studentId`.
        path: 'students/:studentId/progress',
        title: titleOf('dashboard.studentProgress.staff.routeTitle'),
        canActivate: [cohortProfessorGuard],
        providers: RANKING_PROVIDERS,
        loadComponent: () =>
          import('./pages/staff-student-progress-page/staff-student-progress-page.component').then(
            m => m.StaffStudentProgressPageComponent,
          ),
      },
      {
        path: 'sections/:sectionId',
        title: titleOf('courses.sectionDetail.breadcrumbSection'),
        data: { breadcrumbHidden: true },
        canActivate: [cohortCapabilityGuard('readCourseContent', 'participants')],
        loadComponent: () =>
          import('./pages/cohort-section-detail-page/cohort-section-detail-page.component').then(
            m => m.CohortSectionDetailPageComponent,
          ),
        // Same section container as `general`: it lists the unit's challenges from the roadmap store.
        providers: provideRoadmapEditor(),
      },
      {
        path: 'participants',
        title: titleOf('courses.routes.participants.title'),
        canActivate: [cohortProfessorGuard],
        loadComponent: () =>
          import('./pages/cohort-participants-page/cohort-participants-page.component').then(
            m => m.CohortParticipantsPageComponent,
          ),
        data: {
          title: 'courses.routes.participants.title',
          description: 'courses.routes.participants.description',
        },
      },
      {
        path: 'roster',
        redirectTo: 'participants',
        pathMatch: 'full',
      },
      {
        path: 'import',
        redirectTo: 'participants',
        pathMatch: 'full',
      },
      {
        path: 'invitations',
        title: titleOf('courses.routes.invitations.title'),
        canActivate: [cohortProfessorGuard],
        loadComponent: () =>
          import('./pages/cohort-invitations-page/cohort-invitations-page.component').then(
            m => m.CohortInvitationsPageComponent,
          ),
        data: {
          title: 'courses.routes.invitations.title',
          description: 'courses.routes.invitations.description',
        },
      },
      {
        path: 'pending-requests',
        redirectTo: 'participants',
        pathMatch: 'full',
      },
      {
        path: 'attendance',
        title: titleOf('courses.routes.attendance.title'),
        canActivate: [
          studentAttendanceRedirectGuard,
          cohortProfessorGuard,
          cohortCapabilityGuard('readCourseAttendance', 'participants'),
        ],
        loadComponent: () =>
          import('./pages/attendance/attendance-layout-page/attendance-layout-page.component').then(
            m => m.AttendanceLayoutPageComponent,
          ),
        data: {
          title: 'courses.routes.attendance.title',
          description: 'courses.routes.attendance.description',
        },
        children: [
          // Taking attendance starts from the card of today's class, above the history.
          { path: '', pathMatch: 'full', redirectTo: 'history' },
          {
            path: 'manual',
            title: () => inject(I18nPort).t('courses.attendance.start.manual.title'),
            canDeactivate: [unsavedChangesGuard],
            loadComponent: () =>
              import('./pages/attendance/attendance-manual-page/attendance-manual-page.component').then(
                m => m.AttendanceManualPageComponent,
              ),
          },
          {
            path: 'qr/:classId',
            title: () => inject(I18nPort).t('breadcrumb.attendanceQr'),
            canDeactivate: [unsavedChangesGuard],
            loadComponent: () =>
              import('./pages/attendance/attendance-qr-page/attendance-qr-page.component').then(
                m => m.AttendanceQrPageComponent,
              ),
          },
          {
            path: 'exit/:classId',
            title: () => inject(I18nPort).t('courses.attendance.start.qrExit.title'),
            loadComponent: () =>
              import('./pages/attendance/attendance-exit-page/attendance-exit-page.component').then(
                m => m.AttendanceExitPageComponent,
              ),
          },
          {
            path: 'history',
            title: () => inject(I18nPort).t('breadcrumb.attendanceHistory'),
            loadComponent: () =>
              import('./pages/attendance/attendance-history-page/attendance-history-page.component').then(
                m => m.AttendanceHistoryPageComponent,
              ),
          },
          {
            path: 'settings',
            title: () => inject(I18nPort).t('courses.nav.settings'),
            loadComponent: () =>
              import('./pages/attendance/attendance-settings-page/attendance-settings-page.component').then(
                m => m.AttendanceSettingsPageComponent,
              ),
          },
          {
            path: 'ranking',
            title: () => inject(I18nPort).t('courses.attendance.ranking.title'),
            loadComponent: () =>
              import('./pages/attendance/attendance-ranking-page/attendance-ranking-page.component').then(
                m => m.AttendanceRankingPageComponent,
              ),
          },
        ],
      },
      {
        // Old links to the student's wallet and inventory of this course: Billetera is global now,
        // so they land on `/accounting?course=` (COURSE_INVENTORY_ROUTES).
        path: 'inventory',
        canActivate: [cohortStudentGuard],
        loadChildren: () =>
          import('../accounting/accounting.routes').then(m => m.COURSE_INVENTORY_ROUTES),
      },
      {
        path: 'ranking/settings',
        title: titleOf('ranking.settings.title'),
        canActivate: [cohortProfessorGuard],
        loadComponent: () =>
          import('../ranking/pages/ranking-settings-page/ranking-settings-page.component').then(
            m => m.RankingSettingsPageComponent,
          ),
      },
      {
        // The course's own ranking, inside the layout. `/ranking/:courseId` redirects here.
        path: 'ranking',
        data: { preload: true },
        title: titleOf('ranking.page.title'),
        providers: ROADMAP_DATA_PROVIDERS,
        loadComponent: () =>
          import('../ranking/pages/ranking-page/ranking-page.component').then(
            m => m.RankingPageComponent,
          ),
      },
      {
        // The student's notebook: the course agent answering only from the sources they choose.
        path: 'notebook',
        title: titleOf('courses.notebook.pageTitle'),
        canActivate: [cohortStudentGuard, cohortAiEnabledGuard],
        loadComponent: () =>
          import('./pages/course-notebook-page/course-notebook-page.component').then(
            m => m.CourseNotebookPageComponent,
          ),
      },
      {
        path: 'my-ai-credits',
        title: titleOf('myAiCredits.title'),
        canActivate: [cohortStudentGuard, cohortAiEnabledGuard],
        loadComponent: () =>
          import('./pages/my-ai-credits-page/my-ai-credits-page.component').then(
            m => m.MyAiCreditsPageComponent,
          ),
        data: { title: 'myAiCredits.title', description: 'myAiCredits.description' },
      },
      {
        path: 'grades',
        title: titleOf('courses.routes.grades.title'),
        canActivate: [cohortProfessorGuard],
        // Asks before leaving with final statuses picked and not saved.
        canDeactivate: [unsavedChangesGuard],
        loadComponent: () =>
          import('./pages/cohort-grades-page/cohort-grades-page.component').then(
            m => m.CohortGradesPageComponent,
          ),
        data: {
          preload: true,
          title: 'courses.routes.grades.title',
          description: 'courses.routes.grades.description',
        },
      },
      // The integrity tab became the submissions to review: a saved link keeps working.
      { path: 'integrity', redirectTo: 'review-queue', pathMatch: 'full' },
      {
        path: 'review-queue',
        title: titleOf('courses.routes.reviewQueue.title'),
        canMatch: [permissionGuard('viewAttemptEvidence')],
        canActivate: [cohortProfessorGuard],
        loadComponent: () =>
          import('./pages/cohort-review-queue-page/cohort-review-queue-page.component').then(
            m => m.CohortReviewQueuePageComponent,
          ),
        data: {
          title: 'courses.routes.reviewQueue.title',
          description: 'courses.routes.reviewQueue.description',
        },
      },
      // The submissions list was opened from the grades tab: a saved link keeps working.
      { path: 'grades/submissions', redirectTo: 'submissions', pathMatch: 'full' },
      {
        // The Entregas tab: the challenges of the course with their submission counts, the way
        // into each tracking. Same capability the tracking of a challenge asks for.
        path: 'submissions',
        title: titleOf('courses.routes.gradesSubmissions.title'),
        canMatch: [permissionGuard('authorChallenges')],
        canActivate: [cohortProfessorGuard],
        loadComponent: () =>
          import('./pages/cohort-submissions-page/cohort-submissions-page.component').then(
            m => m.CohortSubmissionsPageComponent,
          ),
        data: {
          title: 'courses.routes.gradesSubmissions.title',
          description: 'courses.routes.gradesSubmissions.description',
        },
      },
      {
        // TEMPORARY, while the challenges screen is retired: the professor's manual correction
        // queue, reached from the gradebook and kept inside the course shell.
        path: 'grades/corrections',
        title: titleOf('courses.routes.gradesCorrections.title'),
        // The queue is the theoretical one: its backend asks for the theoretical correction code.
        canMatch: [permissionGuard('correctTheoreticalAnswers')],
        canActivate: [cohortProfessorGuard],
        canDeactivate: [unsavedChangesGuard],
        loadComponent: () =>
          import('../challenges/theoretical-challenges/pages/manual-correction-page/manual-correction-page.component').then(
            m => m.ManualCorrectionPageComponent,
          ),
        data: {
          title: 'courses.routes.gradesCorrections.title',
          description: 'courses.routes.gradesCorrections.description',
        },
      },
      {
        // HU122: the appeals the professor has to resolve, next to the correction queue. This is
        // the only route to them: the professor reaches theory from the course, not /challenges.
        path: 'grades/appeals',
        title: titleOf('courses.routes.gradesAppeals.title'),
        // Resolving an appeal regrades the answer: the same code as the correction queue.
        canMatch: [permissionGuard('correctTheoreticalAnswers')],
        canActivate: [cohortProfessorGuard],
        loadComponent: () =>
          import('../challenges/theoretical-challenges/pages/appeal-queue-page/appeal-queue-page.component').then(
            m => m.AppealQueuePageComponent,
          ),
        data: {
          title: 'courses.routes.gradesAppeals.title',
          description: 'courses.routes.gradesAppeals.description',
        },
      },
      {
        // #204: the course bank has its own permission; practical authoring does not open it.
        path: 'question-bank',
        title: () => inject(I18nPort).t('theoryBankUi.title'),
        canMatch: [permissionGuard('readTheoreticalBank')],
        canActivate: [cohortProfessorGuard],
        children: [
          {
            path: '',
            pathMatch: 'full',
            title: () => inject(I18nPort).t('theoryBankUi.title'),
            loadComponent: () =>
              import('../challenges/theoretical-challenges/pages/theory-bank-page/theory-bank-page.component').then(
                m => m.TheoryBankPageComponent,
              ),
          },
          {
            path: 'questions/new',
            canMatch: [permissionGuard('writeTheoreticalBank')],
            canDeactivate: [unsavedChangesGuard],
            title: () => inject(I18nPort).t('theoryBankUi.editor.newTitle'),
            loadComponent: () =>
              import('../challenges/theoretical-challenges/pages/question-editor-page/question-editor-page.component').then(
                m => m.QuestionEditorPageComponent,
              ),
          },
          {
            path: 'questions/:itemId/edit',
            canMatch: [permissionGuard('writeTheoreticalBank')],
            canDeactivate: [unsavedChangesGuard],
            title: () => inject(I18nPort).t('theoryBankUi.editor.editTitle'),
            loadComponent: () =>
              import('../challenges/theoretical-challenges/pages/question-editor-page/question-editor-page.component').then(
                m => m.QuestionEditorPageComponent,
              ),
          },
          {
            // HU108: import questions into this course's bank from a file. Same constant as the bank button.
            path: IMPORT_QUESTIONS_PATH,
            canMatch: [permissionGuard('writeTheoreticalBank')],
            title: () => inject(I18nPort).t('theoryBankUi.import.title'),
            loadComponent: () =>
              import('../challenges/theoretical-challenges/pages/question-import-page/question-import-page.component').then(
                m => m.QuestionImportPageComponent,
              ),
          },
        ],
      },
      {
        path: 'market',
        title: titleOf('courses.nav.market'),
        canMatch: [(): boolean => !inject(PermissionsService).can('manageCourseCatalog')],
        canActivate: [cohortStudentGuard],
        // Tienda is a global section: no course header or tabs, the market's own course switcher.
        data: { preload: true, outsideCourse: true, breadcrumbRoot: true },
        resolve: {
          courseId: (route: ActivatedRouteSnapshot) =>
            route.pathFromRoot.find(r => r.params['cohortId'])?.params['cohortId'] as string,
        },
        children: [
          {
            path: '',
            pathMatch: 'full',
            loadComponent: () =>
              import('../marketplace/pages/market-dashboard-page/market-dashboard-page.component').then(
                m => m.MarketDashboardPageComponent,
              ),
          },
          {
            path: 'catalog',
            // Names the market tab in the trail (Inicio › Tienda › Catálogo), as the others do.
            title: titleOf('marketplace.header.tabs.store'),
            loadComponent: () =>
              import('../marketplace/pages/catalog-page/catalog-page.component').then(
                m => m.CatalogPageComponent,
              ),
          },
          {
            path: 'auctions',
            title: titleOf('marketplace.studentAuctions.title'),
            loadComponent: () =>
              import('../marketplace/pages/course-auctions-student-page/course-auctions-student-page.component').then(
                m => m.CourseAuctionsStudentPageComponent,
              ),
          },
          {
            path: 'auctions/:auctionId',
            // Teacher-only segments ("new", "edit") fall through to the professor market route
            // where cohortProfessorGuard redirects students, just like `/market/publish`.
            canMatch: [
              (_route, segments): boolean => {
                const id = segments[1]?.path;
                return id !== 'new' && id !== 'edit';
              },
            ],
            title: titleOf('breadcrumb.auction'),
            loadComponent: () =>
              import('../marketplace/pages/auction-detail-student-page/auction-detail-student-page.component').then(
                m => m.AuctionDetailStudentPageComponent,
              ),
          },
          {
            path: 'goals',
            title: titleOf('marketplace.misc.header.section.goals'),
            loadComponent: () =>
              import('../marketplace/pages/course-goals-student-page/course-goals-student-page.component').then(
                m => m.CourseGoalsStudentPageComponent,
              ),
          },
          {
            path: 'goals/:goalId',
            // Teacher-only creation segments fall through to cohortProfessorGuard like `/market/publish`.
            canMatch: [
              (_route, segments): boolean => {
                const id = segments[1]?.path;
                return id !== 'publish' && id !== 'new';
              },
            ],
            title: titleOf('breadcrumb.goal'),
            loadComponent: () =>
              import('../marketplace/pages/goal-detail-student-page/goal-detail-student-page.component').then(
                m => m.GoalDetailStudentPageComponent,
              ),
          },
          {
            path: 'offers/:offerId',
            title: titleOf('breadcrumb.offer'),
            loadComponent: () =>
              import('../marketplace/pages/offer-detail-page/offer-detail-page.component').then(
                m => m.OfferDetailPageComponent,
              ),
          },
          {
            path: 'chests',
            title: titleOf('marketplace.chests.student.title'),
            loadComponent: () =>
              import('../marketplace/pages/course-chests-student-page/course-chests-student-page.component').then(
                m => m.CourseChestsStudentPageComponent,
              ),
          },
        ],
      },
      {
        // The professor's course market (catalog, auctions, goals, sales), inside the course shell.
        // The market pages read `courseId`, so it is handed over from this route's `:cohortId`.
        path: 'market',
        data: { preload: true, breadcrumbRoot: true },
        title: titleOf('courses.nav.economy'),
        canActivate: [cohortProfessorGuard],
        resolve: {
          courseId: (route: ActivatedRouteSnapshot) =>
            route.pathFromRoot.find(r => r.params['cohortId'])?.params['cohortId'] as string,
        },
        loadChildren: () =>
          import('../marketplace/marketplace.routes').then(m => m.MANAGE_COURSE_ROUTES),
      },
      {
        path: 'groups',
        title: titleOf('courses.routes.groups.title'),
        canActivate: [cohortProfessorGuard],
        loadComponent: () =>
          import('./pages/cohort-groups-page/cohort-groups-page.component').then(
            m => m.CohortGroupsPageComponent,
          ),
        data: {
          title: 'courses.routes.groups.title',
          description: 'courses.routes.groups.description',
        },
      },
      {
        path: 'ai-consumption/providers',
        title: titleOf('courses.routes.aiSettings.title'),
        canActivate: [cohortProfessorGuard],
        canDeactivate: [courseAiUnsavedChangesGuard],
        loadComponent: () =>
          import('./pages/cohort-ai-settings-page/cohort-ai-settings-page.component').then(
            m => m.CohortAiSettingsPageComponent,
          ),
        data: {
          title: 'courses.routes.aiSettings.title',
          description: 'courses.routes.aiSettings.description',
          section: 'providers',
        },
      },
      {
        path: 'ai-consumption/models',
        title: titleOf('courses.routes.aiSettings.title'),
        canActivate: [cohortProfessorGuard],
        canDeactivate: [courseAiUnsavedChangesGuard],
        loadComponent: () =>
          import('./pages/cohort-ai-settings-page/cohort-ai-settings-page.component').then(
            m => m.CohortAiSettingsPageComponent,
          ),
        data: {
          title: 'courses.routes.aiSettings.title',
          description: 'courses.routes.aiSettings.description',
          section: 'models',
        },
      },
      {
        path: 'ai-consumption/notebook',
        title: titleOf('courses.routes.notebookSettings.title'),
        canActivate: [cohortProfessorGuard],
        canDeactivate: [courseAiUnsavedChangesGuard],
        loadComponent: () =>
          import('./pages/cohort-ai-notebook-page/cohort-ai-notebook-page.component').then(
            m => m.CohortAiNotebookPageComponent,
          ),
        data: {
          title: 'courses.routes.notebookSettings.title',
          description: 'courses.routes.notebookSettings.description',
          section: 'notebook',
        },
      },
      {
        path: 'ai-consumption/calibration',
        title: titleOf('courses.nav.aiConsumption'),
        canActivate: [cohortProfessorGuard],
        data: {
          title: 'courses.routes.calibration.title',
          description: 'courses.routes.calibration.description',
          breadcrumbPath: (route: ActivatedRouteSnapshot): string =>
            `/courses/${route.parent?.params['cohortId']}/ai-consumption/providers`,
        },
        children: [
          {
            path: '',
            title: titleOf('courses.routes.calibration.title'),
            children: [
              {
                // The hub: state, the course AI choices and the four ways to calibrate.
                path: '',
                pathMatch: 'full',
                providers: [courseCalibrationScope()],
                canDeactivate: [courseAiUnsavedChangesGuard],
                loadComponent: () =>
                  import('../course-calibration/pages/calibration-hub-page/calibration-hub-page.component').then(
                    m => m.CalibrationHubPageComponent,
                  ),
                data: {
                  title: 'courses.routes.calibration.title',
                  description: 'courses.routes.calibration.description',
                },
              },
              {
                // Creating a rubric by hand or with another AI (`?mode=manual|external|scores`). The
                // organization AI is only the platform's now: the assistant replaced it in a course.
                path: 'create',
                providers: [courseAuthoringScope()],
                title: titleOf('calibrationFlow.routes.create'),
                canActivate: [
                  retiredAiAuthoringGuard,
                  cohortCapabilityGuard('createCourseRubric', 'ai-consumption/calibration'),
                ],
                // Leaving in the middle asks first, from any link or the Back button.
                canDeactivate: [unsavedChangesGuard],
                loadComponent: () =>
                  import('../course-calibration/pages/authoring-flow-page/authoring-flow-page.component').then(
                    m => m.AuthoringFlowPageComponent,
                  ),
                data: {
                  title: 'calibrationFlow.routes.create',
                  description: 'calibrationFlow.routes.createDescription',
                },
              },
              {
                // The draft the teacher loaded from the agent's file, reviewed before calibrating.
                path: 'review/:draftId',
                title: titleOf('calibrationFlow.routes.review'),
                canActivate: [
                  cohortCapabilityGuard('viewCourseCalibration', 'ai-consumption/providers'),
                ],
                // Edits of the review that are not saved ask before they are lost.
                canDeactivate: [unsavedChangesGuard],
                loadComponent: () =>
                  import('../course-calibration/pages/calibration-review-page/calibration-review-page.component').then(
                    m => m.CalibrationReviewPageComponent,
                  ),
                data: {
                  title: 'calibrationFlow.routes.review',
                  description: 'calibrationFlow.routes.reviewDescription',
                },
              },
              {
                // The calibration copilot: the assistant guides the teacher through the stages. The
                // progress lives on the server, so leaving needs no confirmation.
                path: 'assistant',
                // The scope gives the page the hub address, to leave for the review of the draft.
                providers: [courseCalibrationScope()],
                title: titleOf('calibrationCopilot.title'),
                canActivate: [
                  cohortCapabilityGuard('createCourseRubric', 'ai-consumption/calibration'),
                ],
                loadComponent: () =>
                  import('../course-calibration/pages/calibration-copilot-page/calibration-copilot-page.component').then(
                    m => m.CalibrationCopilotPageComponent,
                  ),
                data: {
                  title: 'calibrationCopilot.title',
                  description: 'calibrationCopilot.description',
                },
              },
              {
                path: 'launch',
                providers: [courseCalibrationScope()],
                title: titleOf('calibrationFlow.routes.launch'),
                canActivate: [
                  cohortCapabilityGuard('viewCourseCalibration', 'ai-consumption/providers'),
                ],
                // Scores modified in the drawer and not launched are asked about before leaving.
                canDeactivate: [unsavedChangesGuard],
                loadComponent: () =>
                  import('../course-calibration/pages/launch-calibration-page/launch-calibration-page.component').then(
                    m => m.LaunchCalibrationPageComponent,
                  ),
                data: {
                  title: 'calibrationFlow.routes.launch',
                  description: 'calibrationFlow.routes.launchDescription',
                },
              },
              {
                path: 'history',
                title: titleOf('courses.routes.calibrationHistory.title'),
                loadComponent: () =>
                  import('../course-calibration/pages/calibration-history-page/calibration-history-page.component').then(
                    m => m.CalibrationHistoryPageComponent,
                  ),
                data: {
                  title: 'courses.routes.calibrationHistory.title',
                  description: 'courses.routes.calibrationHistory.description',
                },
              },
              {
                path: 'runs/:runId',
                canDeactivate: [unsavedChangesGuard],
                title: titleOf('courses.routes.calibrationRun.title'),
                loadComponent: () =>
                  import('../course-calibration/pages/calibration-run-page/calibration-run-page.component').then(
                    m => m.CalibrationRunPageComponent,
                  ),
                data: {
                  title: 'courses.routes.calibrationRun.title',
                  description: 'courses.routes.calibrationRun.description',
                },
              },
            ],
          },
        ],
      },
      // What the course offers to the students' own keys: the same panel as the Backoffice, for
      // the providers and models the organization enabled.
      {
        path: 'ai-consumption/student-keys',
        title: titleOf('courses.routes.studentKeys.title'),
        canActivate: [cohortProfessorGuard],
        loadComponent: () =>
          import('./pages/cohort-ai-student-keys-page/cohort-ai-student-keys-page.component').then(
            m => m.CohortAiStudentKeysPageComponent,
          ),
        data: {
          title: 'courses.routes.studentKeys.title',
          description: 'courses.routes.studentKeys.description',
          section: 'student-keys',
        },
      },
      {
        path: 'ai-consumption/credits/students/:studentId',
        title: titleOf('courseAiCredits.studentTitle'),
        canActivate: [cohortProfessorGuard, cohortAiEnabledGuard],
        loadComponent: () =>
          import('./pages/course-student-ai-credits-page/course-student-ai-credits-page.component').then(
            m => m.CourseStudentAiCreditsPageComponent,
          ),
        data: {
          title: 'courseAiCredits.studentTitle',
          description: 'courseAiCredits.studentDescription',
        },
      },
      {
        path: 'ai-consumption/credits',
        title: titleOf('courseAiCredits.title'),
        canActivate: [cohortProfessorGuard],
        canDeactivate: [courseAiUnsavedChangesGuard],
        loadComponent: () =>
          import('./pages/cohort-ai-credits-page/cohort-ai-credits-page.component').then(
            m => m.CohortAiCreditsPageComponent,
          ),
        data: { title: 'courseAiCredits.title', description: 'courseAiCredits.description' },
      },
      {
        path: 'ai-consumption',
        title: titleOf('courses.routes.aiConsumption.title'),
        canActivate: [cohortProfessorGuard],
        canDeactivate: [courseAiUnsavedChangesGuard],
        loadComponent: () =>
          import('./pages/cohort-ai-consumption-page/cohort-ai-consumption-page.component').then(
            m => m.CohortAiConsumptionPageComponent,
          ),
        data: {
          preload: true,
          title: 'courses.routes.aiConsumption.title',
          description: 'courses.routes.aiConsumption.description',
        },
      },
      // Course parameters remain a dedicated screen; each parameter saves on its own. A read-only
      // professor opens it too: the page locks the editor, and cohortProfessorGuard keeps students out.
      {
        path: 'parameters',
        title: () => inject(I18nPort).t('courses.nav.parameters'),
        canActivate: [
          cohortProfessorGuard,
          cohortCapabilityGuard('configureCohortParameters', 'participants'),
        ],
        loadComponent: () =>
          import('./pages/cohort-parameters-page/cohort-parameters-page.component').then(
            m => m.CohortParametersPageComponent,
          ),
      },
      // Settings keeps redirects for the former course AI screens.
      {
        path: 'settings',
        title: () => inject(I18nPort).t('courses.nav.settings'),
        canActivate: [cohortProfessorGuard],
        // The settings page clones the cohort roadmap, so it needs the roadmap data port.
        providers: provideRoadmapEditor(),
        children: [
          {
            path: '',
            pathMatch: 'full',
            // Leaving with unsaved settings asks first, from any link or the Back button.
            canDeactivate: [unsavedChangesGuard],
            loadComponent: () =>
              import('./pages/cohort-settings-page/cohort-settings-page.component').then(
                m => m.CohortSettingsPageComponent,
              ),
          },
          {
            path: 'ai',
            pathMatch: 'full',
            redirectTo: redirectAiPage,
          },
          {
            path: 'calibration',
            children: [{ path: '**', redirectTo: redirectLegacyCalibration }],
          },
        ],
      },
      {
        path: 'survey',
        title: titleOf('breadcrumb.survey'),
        loadComponent: () =>
          import('./pages/survey-respond-page/survey-respond-page.component').then(
            m => m.SurveyRespondPageComponent,
          ),
      },
    ],
  },
];
