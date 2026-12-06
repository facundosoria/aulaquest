import { Component, signal, Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  CanMatchFn,
  provideRouter,
  Route,
  Router,
  RouterOutlet,
  Routes,
  UrlTree,
} from '@angular/router';
import { Observable, of } from 'rxjs';
import { afterEach, it } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../core/services/token-store.service';
import {
  CapabilityLoadState,
  UserCapabilitiesService,
} from '../../core/services/user-capabilities.service';
import { retiredAiAuthoringGuard } from '../course-calibration/data-access/retired-ai-authoring.guard';
import { unsavedChangesGuard } from '../../core/guards/unsaved-changes.guard';
import { meWithRole } from '../../testing/me-with-role.testing';
import { fakeTokenStore, runCanMatchGuard } from '../../testing/route-guard.testing';
import { COMMUNITY_ROUTES } from '../community/community.routes';
import { RankingPageComponent } from '../ranking/pages/ranking-page/ranking-page.component';
import { RANKING_ROUTES } from '../ranking/ranking.routes';
import { ROADMAP_ROUTES } from '../roadmap/roadmap.routes';
import { CALIBRATION_SCOPE } from '../course-calibration/data-access/authoring-scope';
import { COURSES_ROUTES } from './courses.routes';
import { RoadmapDataPort } from '../roadmap/data-access/roadmap/roadmap-data.port';
import { cohortMembershipGuard } from './data-access/cohort-membership.guard';
import { courseAiUnsavedChangesGuard } from './data-access/course-ai-unsaved-changes.guard';
import { cohortAiEnabledGuard } from './data-access/cohort-ai-enabled.guard';
import { cohortProfessorGuard } from './data-access/cohort-professor.guard';
import { studentAttendanceRedirectGuard } from './data-access/student-attendance-redirect.guard';
import { courseTeacherPanelGuard } from './data-access/course-teacher-panel.guard';
import { cohortStudentGuard } from './data-access/cohort-student.guard';
import { pendingSurveyGuard } from './data-access/pending-survey.guard';
import { subjectsManagerGuard } from './data-access/subjects-manager.guard';
import { SubjectsPageComponent } from './pages/subjects-page/subjects-page.component';
import { AccessDeniedPageComponent } from './pages/access-denied-page/access-denied-page.component';
import { AttendanceHistoryPageComponent } from './pages/attendance/attendance-history-page/attendance-history-page.component';
import { AttendanceLayoutPageComponent } from './pages/attendance/attendance-layout-page/attendance-layout-page.component';
import { AttendanceManualPageComponent } from './pages/attendance/attendance-manual-page/attendance-manual-page.component';
import { AttendanceQrPageComponent } from './pages/attendance/attendance-qr-page/attendance-qr-page.component';
import { AttendanceRankingPageComponent } from './pages/attendance/attendance-ranking-page/attendance-ranking-page.component';
import { AttendanceSettingsPageComponent } from './pages/attendance/attendance-settings-page/attendance-settings-page.component';
import { CohortInvitationsPageComponent } from './pages/cohort-invitations-page/cohort-invitations-page.component';
import { CohortGroupsPageComponent } from './pages/cohort-groups-page/cohort-groups-page.component';
import { CohortParticipantsPageComponent } from './pages/cohort-participants-page/cohort-participants-page.component';
import { CohortParametersPageComponent } from './pages/cohort-parameters-page/cohort-parameters-page.component';
import { CohortSettingsPageComponent } from './pages/cohort-settings-page/cohort-settings-page.component';
import { ChallengeIntroPageComponent } from './pages/challenge-intro-page/challenge-intro-page.component';
import { CourseListPageComponent } from './pages/course-list-page/course-list-page.component';
import { CohortGradesPageComponent } from './pages/cohort-grades-page/cohort-grades-page.component';
import { SectionSettingsPageComponent } from './pages/section-settings-page/section-settings-page.component';
import { AuctionDetailStudentPageComponent } from '../marketplace/pages/auction-detail-student-page/auction-detail-student-page.component';
import { OfferDetailPageComponent } from '../marketplace/pages/offer-detail-page/offer-detail-page.component';
import { AppealQueuePageComponent } from '../challenges/theoretical-challenges/pages/appeal-queue-page/appeal-queue-page.component';
import { ManualCorrectionPageComponent } from '../challenges/theoretical-challenges/pages/manual-correction-page/manual-correction-page.component';
import { WellbeingPageComponent } from '../notifications/wellbeing/pages/wellbeing-page/wellbeing-page.component';

const es = spanishI18n();

function routeAt(path: string): Route {
  const route = COURSES_ROUTES.find(candidate => candidate.path === path);
  if (!route) {
    throw new Error(`Route "${path}" is not defined`);
  }
  return route;
}

function providesRoadmapPort(route: Route | undefined): boolean {
  const flatten = (value: unknown): unknown[] =>
    Array.isArray(value) ? value.flatMap(flatten) : [value];
  return flatten(route?.providers ?? []).some(
    provider =>
      typeof provider === 'object' &&
      provider !== null &&
      (provider as { provide?: unknown }).provide === RoadmapDataPort,
  );
}

describe('COURSES_ROUTES', () => {
  describe('the course question bank (#204)', () => {
    const bankRoute = (): Route | undefined =>
      routeAt(':cohortId').children?.find(child => child.path === 'question-bank');

    afterEach(() => TestBed.resetTestingModule());

    it('keeps the course membership and teaching membership checks around every bank screen', () => {
      expect(routeAt(':cohortId').canActivate).toContain(cohortMembershipGuard);
      expect(bankRoute()?.canActivate).toEqual([cohortProfessorGuard]);
      expect(bankRoute()?.children?.map(child => child.path)).toEqual([
        '',
        'questions/new',
        'questions/:itemId/edit',
        'import',
      ]);
      for (const path of ['questions/new', 'questions/:itemId/edit', 'import']) {
        expect(bankRoute()?.children?.find(child => child.path === path)?.canMatch?.length).toBe(1);
      }
    });

    it.each([
      ['GESTOR', ['theoretical-challenge.item.read'], 'ready', true],
      ['PROFESSOR', ['theoretical-challenge.item.read'], 'ready', true],
      ['GESTOR', [], 'ready', false],
      ['PROFESSOR', ['practical-challenge.challenge.write'], 'ready', false],
      ['ADMIN', [], 'ready', false],
      ['STUDENT', ['theoretical-challenge.attempt.read'], 'ready', false],
      ['GESTOR', [], 'error', true],
      ['PROFESSOR', [], 'error', true],
      ['ADMIN', [], 'error', false],
      ['STUDENT', [], 'error', false],
    ] as const)('matches a %s with %j and a %s snapshot: %s', (role, granted, state, expected) => {
      const tokenStore = fakeTokenStore();
      tokenStore.role.set(role);
      tokenStore.authenticated.set(true);
      const grants = new Set<string>(granted);
      TestBed.configureTestingModule({
        providers: [
          provideRouter([]),
          { provide: TokenStoreService, useValue: tokenStore },
          {
            provide: UserCapabilitiesService,
            useValue: {
              state: signal<CapabilityLoadState>(state),
              has: (permission: string): boolean => grants.has(permission),
            },
          },
        ],
      });

      const result = runCanMatchGuard(bankRoute()?.canMatch?.[0]);
      if (expected) {
        expect(result).toBe(true);
      } else {
        expect(result).toBeInstanceOf(UrlTree);
        expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/dashboard');
      }
    });
  });

  it('registers both section and roadmap node edit pages with creation guards', () => {
    const children = routeAt(':cohortId').children ?? [];
    for (const kind of ['content', 'challenge']) {
      for (const prefix of ['general', 'general/sections/:sectionId']) {
        const edit = children.find(route => route.path === `${prefix}/${kind}/:nodeId/edit`);
        const create = children.find(route => route.path === `${prefix}/${kind}/new`);
        expect(edit?.loadComponent).toBeDefined();
        expect(edit?.canMatch?.length).toBe(create?.canMatch?.length);
        expect(edit?.canActivate).toEqual(create?.canActivate);
        expect(edit?.canDeactivate).toEqual([unsavedChangesGuard]);
      }
    }
  });

  it('resolves edit challenge node route titles with challengeNodeCreate.editTitle', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const children = routeAt(':cohortId').children ?? [];
    for (const prefix of ['general', 'general/sections/:sectionId']) {
      const edit = children.find(route => route.path === `${prefix}/challenge/:nodeId/edit`);
      const create = children.find(route => route.path === `${prefix}/challenge/new`);
      expect(typeof edit?.title).toBe('function');
      expect(typeof create?.title).toBe('function');
      const editTitle = TestBed.runInInjectionContext(() => (edit!.title as () => string)());
      const createTitle = TestBed.runInInjectionContext(() => (create!.title as () => string)());
      expect(editTitle).toBe(es.t('challengeNodeCreate.editTitle'));
      expect(createTitle).toBe(es.t('challengeNodeCreate.title'));
    }
    TestBed.resetTestingModule();
  });

  it('resolves membership on the cohort route and guards professor subroutes', () => {
    expect(routeAt(':cohortId').canActivate).toEqual([cohortMembershipGuard, pendingSurveyGuard]);
    expect(routeAt(':cohortId').canActivateChild).toEqual([pendingSurveyGuard]);
    const children = routeAt(':cohortId').children ?? [];
    for (const subroute of [
      'participants',
      'invitations',
      'attendance',
      'grades',
      'groups',
      'settings',
      'ai-consumption',
      'parameters',
    ]) {
      const child = children.find(c => c.path === subroute);
      if (subroute === 'attendance') {
        // A student goes to their own attendance first; then the professor and capability guards.
        expect(child?.canActivate?.[0]).toBe(studentAttendanceRedirectGuard);
        expect(child?.canActivate?.[1]).toBe(cohortProfessorGuard);
        expect(child?.canActivate?.length).toBe(3);
        continue;
      }
      if (subroute === 'parameters') {
        // The second guard is the cohortCapabilityGuard of the tab, built per route.
        expect(child?.canActivate?.[0]).toBe(cohortProfessorGuard);
        expect(child?.canActivate?.length).toBe(2);
        continue;
      }
      expect(child?.canActivate).toEqual([cohortProfessorGuard]);
    }
  });

  it('sends the old integrity address to the submissions to review', () => {
    const children = routeAt(':cohortId').children ?? [];
    const old = children.find(child => child.path === 'integrity');
    expect(old?.redirectTo).toBe('review-queue');
    expect(old?.pathMatch).toBe('full');
  });

  it('sends the old grades submissions address to the Entregas tab', () => {
    const children = routeAt(':cohortId').children ?? [];
    const old = children.find(child => child.path === 'grades/submissions');
    expect(old?.redirectTo).toBe('submissions');
    expect(old?.pathMatch).toBe('full');
    expect(children.find(child => child.path === 'submissions')?.loadComponent).toBeDefined();
  });

  it('guards the content tabs with the content permission instead of the membership alone', () => {
    const children = routeAt(':cohortId').children ?? [];
    for (const subroute of ['general', 'sections/:sectionId']) {
      expect(children.find(c => c.path === subroute)?.canActivate?.length).toBe(1);
    }
  });

  it('nests every cohort section under the guarded cohort route', () => {
    const childPaths = (routeAt(':cohortId').children ?? []).map(child => child.path);

    for (const section of [
      'general',
      'participants',
      'roster',
      'import',
      'pending-requests',
      'groups',
      'invitations',
      'settings',
      'ai-consumption',
      'parameters',
      'wellbeing',
    ]) {
      expect(childPaths).toContain(section);
    }
  });

  it('mounts the community as a tab under the guarded cohort layout', async () => {
    const layout = routeAt(':cohortId');
    const community = (layout.children ?? []).find(child => child.path === 'community');
    const paths = COURSES_ROUTES.map(route => route.path);

    expect(paths).not.toContain(':cohortId/community');
    expect(community?.component).toBeUndefined();
    // Guards come from the layout route: repeating them here would run them twice.
    expect(community?.canActivate).toBeUndefined();
    expect(await community?.loadChildren?.()).toBe(COMMUNITY_ROUTES);
  });

  it('lazy loads AI consumption inside the professor-only cohort context', async () => {
    const route = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'ai-consumption',
    );
    if (!route?.loadComponent) throw new Error('AI consumption is not lazy loaded');
    const { CohortAiConsumptionPageComponent } =
      await import('./pages/cohort-ai-consumption-page/cohort-ai-consumption-page.component');
    expect(await route.loadComponent()).toBe(CohortAiConsumptionPageComponent);
    expect(es.t(String(route.data?.['title']))).toBe('Consumo y presupuesto de IA');
  });

  it('mounts the student keys tab under the AI area, for the course professor', async () => {
    const route = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'ai-consumption/student-keys',
    );
    if (!route?.loadComponent) throw new Error('student keys is not lazy loaded');
    const { CohortAiStudentKeysPageComponent } =
      await import('./pages/cohort-ai-student-keys-page/cohort-ai-student-keys-page.component');

    expect(route.canActivate).toEqual([cohortProfessorGuard]);
    expect(route.data?.['section']).toBe('student-keys');
    expect(await route.loadComponent()).toBe(CohortAiStudentKeysPageComponent);
    expect(es.t('courses.routes.studentKeys.title')).toBe('Keys de alumnos');
  });

  it('lazy loads the student wellbeing dashboard inside "Mi progreso"', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const progress = children.find(child => child.path === 'progress');
    const wellbeing = progress?.children?.find(child => child.path === 'wellbeing');
    if (!wellbeing?.loadComponent) {
      throw new Error('wellbeing is not lazy loaded');
    }

    expect(progress?.canActivate).toEqual([cohortStudentGuard]);
    expect((await wellbeing.loadComponent()) as Type<unknown>).toBe(WellbeingPageComponent);
  });

  it('redirects the old student tabs into "Mi progreso"', () => {
    const children = routeAt(':cohortId').children ?? [];
    const redirectOf = (path: string): unknown =>
      children.find(child => child.path === path)?.redirectTo;

    expect(redirectOf('my-attempts')).toBe('progress/attempts');
    expect(redirectOf('my-attendance')).toBe('progress/attendance');
    expect(redirectOf('wellbeing')).toBe('progress/wellbeing');
  });

  it('redirects the retired sections tab to the integrated general page', () => {
    const sections = (routeAt(':cohortId').children ?? []).find(child => child.path === 'sections');

    expect(sections?.redirectTo).toBe('general');
    expect(sections?.pathMatch).toBe('full');
  });

  it('lazy loads section settings inside the cohort layout', async () => {
    const settings = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'general/sections/:sectionId/settings',
    );
    if (!settings?.loadComponent) throw new Error('section settings is not lazy loaded');

    expect((await settings.loadComponent()) as Type<unknown>).toBe(SectionSettingsPageComponent);
  });

  it('provides the roadmap data port to the course settings route', () => {
    const settings = (routeAt(':cohortId').children ?? []).find(child => child.path === 'settings');

    const providers = (settings?.providers ?? []) as readonly unknown[];
    expect(
      providers.some(
        provider =>
          typeof provider === 'object' &&
          provider !== null &&
          (provider as { provide?: unknown }).provide === RoadmapDataPort,
      ),
    ).toBe(true);
  });

  it('provides the roadmap data port to the challenge intro route', () => {
    const intro = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'challenges/:challengeId/intro',
    );

    expect(providesRoadmapPort(intro)).toBe(true);
  });

  // Components that inject RoadmapDataPort. The port has no `providedIn`, so a route that
  // lazy-loads one of them must have it declared on the route or on an ancestor, or the
  // component fails with NG0201 when it is created.
  it('provides the roadmap data port to every route that loads a component injecting it', async () => {
    const injectingPort: Type<unknown>[] = [
      ChallengeIntroPageComponent,
      CohortSettingsPageComponent,
      CourseListPageComponent,
      RankingPageComponent,
    ];
    const missing: string[] = [];
    const reached = new Set<Type<unknown>>();

    const walk = async (routes: Routes, inherited: boolean, trail: string): Promise<void> => {
      for (const route of routes) {
        const here = inherited || providesRoadmapPort(route);
        const path = `${trail}/${route.path ?? ''}`;
        const component = route.component ?? (await route.loadComponent?.());
        if (component && injectingPort.includes(component as Type<unknown>)) {
          reached.add(component as Type<unknown>);
          if (!here) missing.push(`${path} -> ${(component as Type<unknown>).name}`);
        }
        await walk(route.children ?? [], here, path);
      }
    };
    // Ranking is mounted apart from the courses, so it declares the port on its own.
    await walk(COURSES_ROUTES, false, '');
    await walk(RANKING_ROUTES, false, '/ranking');

    expect(missing).toEqual([]);
    // Guards the guard: each listed component must still be routed from this tree.
    expect([...reached].map(component => component.name).sort()).toEqual(
      injectingPort.map(component => component.name).sort(),
    );
  });

  it('provides the roadmap data port at the root of the roadmap routes', () => {
    expect(providesRoadmapPort(ROADMAP_ROUTES.find(route => route.path === ''))).toBe(true);
  });

  it('guards cohort-level material creation as a professor route', () => {
    const route = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'general/resources/new',
    );

    expect(route?.canActivate).toEqual([cohortProfessorGuard]);
  });

  it('leaves the course list and the access denied page unguarded', () => {
    expect(routeAt('').canActivate).toBeUndefined();
    expect(routeAt('access-denied').canActivate).toBeUndefined();
  });

  it('declares access-denied before the cohort param route so it is not treated as a cohort id', () => {
    const paths = COURSES_ROUTES.map(route => route.path);

    expect(paths.indexOf('access-denied')).toBeLessThan(paths.indexOf(':cohortId'));
  });

  it('lazy loads the participants page for the participants section', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const participants = children.find(child => child.path === 'participants');
    if (!participants?.loadComponent) {
      throw new Error('participants is not lazy loaded');
    }

    expect((await participants.loadComponent()) as Type<unknown>).toBe(
      CohortParticipantsPageComponent,
    );
    expect(es.t(String(participants.data?.['title']))).toBe('Participantes');
  });

  it('declares the trade deep link before the guarded cohort param route', () => {
    const paths = COURSES_ROUTES.map(route => route.path);

    expect(paths.indexOf(':courseId/trades/:tradeItemId')).toBeLessThan(paths.indexOf(':cohortId'));
  });

  it('lazy loads the marketplace offer detail for trade deep links', async () => {
    const loadComponent = routeAt(':courseId/trades/:tradeItemId').loadComponent;
    if (!loadComponent) {
      throw new Error('trade deep link is not lazy loaded');
    }

    expect((await loadComponent()) as Type<unknown>).toBe(OfferDetailPageComponent);
  });

  it('lazy loads the groups page for the groups section', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const groups = children.find(child => child.path === 'groups');
    if (!groups?.loadComponent) {
      throw new Error('groups is not lazy loaded');
    }

    expect((await groups.loadComponent()) as Type<unknown>).toBe(CohortGroupsPageComponent);
  });

  it('lazy loads the attendance shell with its seven screens', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const attendance = children.find(child => child.path === 'attendance');
    if (!attendance?.loadComponent) {
      throw new Error('attendance is not lazy loaded');
    }

    expect((await attendance.loadComponent()) as Type<unknown>).toBe(AttendanceLayoutPageComponent);
    const screens = new Map((attendance.children ?? []).map(child => [child.path, child]));
    expect([...screens.keys()]).toEqual([
      '',
      'manual',
      'qr/:classId',
      'exit/:classId',
      'history',
      'settings',
      'ranking',
    ]);
    expect(screens.get('')?.pathMatch).toBe('full');
    expect(screens.get('')?.redirectTo).toBe('history');
    expect((await screens.get('manual')?.loadComponent?.()) as Type<unknown>).toBe(
      AttendanceManualPageComponent,
    );
    expect((await screens.get('qr/:classId')?.loadComponent?.()) as Type<unknown>).toBe(
      AttendanceQrPageComponent,
    );
    expect((await screens.get('history')?.loadComponent?.()) as Type<unknown>).toBe(
      AttendanceHistoryPageComponent,
    );
    expect((await screens.get('settings')?.loadComponent?.()) as Type<unknown>).toBe(
      AttendanceSettingsPageComponent,
    );
    expect((await screens.get('ranking')?.loadComponent?.()) as Type<unknown>).toBe(
      AttendanceRankingPageComponent,
    );
  });

  it('lazy loads the gradebook for the grades section', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const grades = children.find(child => child.path === 'grades');
    if (!grades?.loadComponent) {
      throw new Error('grades is not lazy loaded');
    }
    expect((await grades.loadComponent()) as Type<unknown>).toBe(CohortGradesPageComponent);
  });

  it('mounts the professor correction queue under the grades section, inside the course', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const corrections = children.find(child => child.path === 'grades/corrections');
    if (!corrections?.loadComponent) {
      throw new Error('grades/corrections is not lazy loaded');
    }
    expect(corrections.canActivate).toEqual([cohortProfessorGuard]);
    expect(corrections.canMatch?.length).toBe(1);
    expect((await corrections.loadComponent()) as Type<unknown>).toBe(
      ManualCorrectionPageComponent,
    );
    expect(es.t(String(corrections.data?.['title']))).toBe('Corrección de preguntas abiertas');
  });

  it('mounts the subjects screen for a GESTOR before the cohort routes take the segment', async () => {
    const subjects = routeAt('subjects');
    const index = COURSES_ROUTES.indexOf(subjects);

    expect(index).toBeLessThan(COURSES_ROUTES.indexOf(routeAt(':cohortId')));
    expect(subjects.canMatch).toEqual([subjectsManagerGuard]);
    expect(es.t(String(subjects.data?.['title']))).toBe('Materias');
    expect((await subjects.loadComponent?.()) as Type<unknown>).toBe(SubjectsPageComponent);
  });

  it('keeps the correction queue off a GESTOR token', () => {
    const children = routeAt(':cohortId').children ?? [];
    const corrections = children.find(child => child.path === 'grades/corrections');
    const guard = corrections?.canMatch?.[0] as CanMatchFn | undefined;
    if (!guard) throw new Error('grades/corrections has no capability guard');

    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('GESTOR'));

    const snapshot = {} as Parameters<CanMatchFn>[2];
    const result = TestBed.runInInjectionContext(() => guard({}, [], snapshot));

    expect(result).toBeInstanceOf(UrlTree);
    expect((result as UrlTree).toString()).toBe('/dashboard');
  });

  describe('teacher panel tab', () => {
    const teacherPanelRoute = (): Route | undefined =>
      (routeAt(':cohortId').children ?? []).find(child => child.path === 'teacher-panel');

    /** A session of one role, with the snapshot in the given state and these codes granted. */
    function sessionOf(
      role: 'PROFESSOR' | 'GESTOR' | 'ADMIN' | 'STUDENT',
      granted: readonly string[],
      state: CapabilityLoadState = 'ready',
      routes: Route[] = [],
    ): void {
      const tokenStore = fakeTokenStore();
      tokenStore.role.set(role);
      tokenStore.authenticated.set(true);
      const grants = new Set<string>(granted);
      TestBed.configureTestingModule({
        providers: [
          provideRouter(routes),
          { provide: TokenStoreService, useValue: tokenStore },
          {
            provide: UserCapabilitiesService,
            useValue: {
              state: signal<CapabilityLoadState>(state),
              has: (permission: string): boolean => grants.has(permission),
              ensureLoaded: (): Observable<CapabilityLoadState> => of(state),
            },
          },
        ],
      });
    }

    afterEach(() => TestBed.resetTestingModule());

    it('opens the tab only after the course membership check', () => {
      expect(teacherPanelRoute()?.canMatch).toEqual([courseTeacherPanelGuard]);
      expect(teacherPanelRoute()?.canActivate).toEqual([cohortProfessorGuard]);
    });

    it.each([
      ['PROFESSOR', ['backoffice.reports.read'], 'ready', true],
      ['GESTOR', ['backoffice.reports.read'], 'ready', true],
      // The GESTOR pack without the code: the Backoffice would answer 403, so no tab.
      ['GESTOR', [], 'ready', false],
      ['ADMIN', ['backoffice.reports.read'], 'ready', false],
      // The exclusion of the ADMIN wins over the role fallback while the snapshot loads.
      ['ADMIN', [], 'loading', false],
      ['STUDENT', [], 'ready', false],
    ] as const)(
      'opens the tab to a %s with %j and a %s snapshot: %s',
      (role, granted, state, expected) => {
        sessionOf(role, granted, state);

        expect(runCanMatchGuard(teacherPanelRoute()?.canMatch?.[0]) === true).toBe(expected);
      },
    );

    /** The routes an ADMIN can land on from a link to the course tab. */
    const adminLanding = [
      {
        path: 'o/:slug/courses/:cohortId/teacher-panel',
        canMatch: [courseTeacherPanelGuard],
        component: AiRouteStub,
      },
      { path: 'o/:slug/admin/reports/teacher/:courseId', component: AiRouteStub },
      { path: 'o/:slug/admin/reports/academic-summary', component: AiRouteStub },
      { path: 'o/:slug/dashboard', component: AiRouteStub },
    ];

    it('sends an ADMIN who follows a link to the tab to the academic summary of that course', async () => {
      // GIVEN an ADMIN who reads the academic summary, inside an organization: it has no panel
      sessionOf(
        'ADMIN',
        ['backoffice.reports.read', 'backoffice.overview.read'],
        'ready',
        adminLanding,
      );
      const router = TestBed.inject(Router);

      // WHEN the link of the course tab is opened
      await router.navigateByUrl('/o/tup/courses/cohort-1/teacher-panel');

      // THEN the summary of that course, as an old Backoffice link to the panel does
      expect(router.url).toBe('/o/tup/admin/reports/academic-summary?courseId=cohort-1');
    });

    it('sends an ADMIN without the academic summary to its dashboard, never to the panel', async () => {
      // GIVEN an ADMIN with the course report code only: the panel is closed to its role
      sessionOf('ADMIN', ['backoffice.reports.read'], 'ready', adminLanding);
      const router = TestBed.inject(Router);

      // WHEN the link of the course tab is opened
      await router.navigateByUrl('/o/tup/courses/cohort-1/teacher-panel');

      // THEN the dashboard of its organization
      expect(router.url).toBe('/o/tup/dashboard');
    });

    it('still sends a student who follows the link to the dashboard', async () => {
      sessionOf('STUDENT', [], 'ready', [
        {
          path: 'o/:slug/courses/:cohortId/teacher-panel',
          canMatch: [courseTeacherPanelGuard],
          component: AiRouteStub,
        },
        { path: 'o/:slug/dashboard', component: AiRouteStub },
      ]);
      const router = TestBed.inject(Router);

      await router.navigateByUrl('/o/tup/courses/cohort-1/teacher-panel');

      expect(router.url).toBe('/o/tup/dashboard');
    });
  });

  for (const path of ['grades/corrections', 'grades/appeals']) {
    it(`opens ${path} with the theoretical correction code its backend asks for, not the engine one`, () => {
      const route = (routeAt(':cohortId').children ?? []).find(child => child.path === path);
      const grants = new Set<string>();
      const tokenStore = fakeTokenStore();
      tokenStore.role.set('PROFESSOR');
      tokenStore.authenticated.set(true);
      TestBed.configureTestingModule({
        providers: [
          provideRouter([]),
          { provide: TokenStoreService, useValue: tokenStore },
          {
            provide: UserCapabilitiesService,
            useValue: {
              state: signal<CapabilityLoadState>('ready'),
              has: (permission: string): boolean => grants.has(permission),
              ensureLoaded: (): Observable<CapabilityLoadState> => of('ready'),
            },
          },
        ],
      });

      grants.add('engine-challenge.attempt.grade');
      expect(runCanMatchGuard(route?.canMatch?.[0]) instanceof UrlTree).toBe(true);

      grants.add('theoretical-challenge.correction.write');
      expect(runCanMatchGuard(route?.canMatch?.[0])).toBe(true);
    });
  }

  it('mounts the professor appeals next to the correction queue, for the same roles (HU122)', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const appeals = children.find(child => child.path === 'grades/appeals');
    if (!appeals?.loadComponent) {
      throw new Error('grades/appeals is not lazy loaded');
    }
    expect(appeals.canActivate).toEqual([cohortProfessorGuard]);
    expect(appeals.canMatch?.length).toBe(1);
    expect((await appeals.loadComponent()) as Type<unknown>).toBe(AppealQueuePageComponent);
    expect(es.t(String(appeals.data?.['title']))).toBe('Apelaciones');
  });

  it('redirects roster, import, and pending-requests to participants', () => {
    const children = routeAt(':cohortId').children ?? [];
    const roster = children.find(child => child.path === 'roster');
    const importRoute = children.find(child => child.path === 'import');
    const pending = children.find(child => child.path === 'pending-requests');

    expect(roster?.redirectTo).toBe('participants');
    expect(roster?.pathMatch).toBe('full');
    expect(importRoute?.redirectTo).toBe('participants');
    expect(importRoute?.pathMatch).toBe('full');
    expect(pending?.redirectTo).toBe('participants');
    expect(pending?.pathMatch).toBe('full');
  });

  it('lazy loads the invitations panel for the invitations section', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const invitations = children.find(child => child.path === 'invitations');
    if (!invitations?.loadComponent) {
      throw new Error('invitations is not lazy loaded');
    }

    expect((await invitations.loadComponent()) as Type<unknown>).toBe(
      CohortInvitationsPageComponent,
    );
  });

  it('lazy loads the settings page at the root of the settings subtree', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const settings = children.find(child => child.path === 'settings');
    const index = settings?.children?.find(child => child.path === '');
    if (!index?.loadComponent) {
      throw new Error('the settings index is not lazy loaded');
    }

    expect((await index.loadComponent()) as Type<unknown>).toBe(CohortSettingsPageComponent);
  });

  it('lazy loads the parameters page, which saves each parameter on its own', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const parameters = children.find(child => child.path === 'parameters');
    if (!parameters?.loadComponent) {
      throw new Error('the parameters page is not lazy loaded');
    }

    expect((await parameters.loadComponent()) as Type<unknown>).toBe(CohortParametersPageComponent);
    // The streaks, the only draft it held, moved to the settings screen.
    expect(parameters.canDeactivate).toBeUndefined();
    expect(parameters.children).toBeUndefined();
  });

  it('asks before leaving the general page, where a resumed import can run', () => {
    const general = (routeAt(':cohortId').children ?? []).find(child => child.path === 'general');
    expect(general?.canDeactivate).toEqual([unsavedChangesGuard]);
  });

  it('asks before leaving the settings page with unsaved changes, not its inner screens', () => {
    const settings = (routeAt(':cohortId').children ?? []).find(child => child.path === 'settings');
    const index = settings?.children?.find(child => child.path === '');
    const calibration = settings?.children?.find(child => child.path === 'calibration');

    expect(index?.canDeactivate).toEqual([unsavedChangesGuard]);
    expect(settings?.canDeactivate).toBeUndefined();
    expect(calibration?.canDeactivate).toBeUndefined();
  });

  it('asks before leaving the question editor with unsaved edits, not the bank (HU59)', () => {
    const bank = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'question-bank',
    );
    const editor = (path: string): Route | undefined =>
      bank?.children?.find(child => child.path === path);

    expect(editor('questions/:itemId/edit')?.canDeactivate).toEqual([unsavedChangesGuard]);
    expect(editor('questions/new')?.canDeactivate).toEqual([unsavedChangesGuard]);
    expect(editor('')?.canDeactivate).toBeUndefined();
  });

  it.each(['community', 'progress'])(
    'shows %s as a tab of the course, with the course header, for every role',
    path => {
      const route = (routeAt(':cohortId').children ?? []).find(child => child.path === path);

      expect(route).toBeDefined();
      expect(route?.data?.['outsideCourse']).toBeUndefined();
    },
  );

  it('hands the cohort id as courseId to both market screens, each under its own guard', () => {
    // Two routes share the path: the managing one (professor) and the student one, shown outside
    // the course, which the `canMatch` on the catalog capability keeps apart.
    const markets = (routeAt(':cohortId').children ?? []).filter(child => child.path === 'market');
    const route = {
      pathFromRoot: [{ params: {} }, { params: { cohortId: 'c-7' } }, { params: {} }],
    } as unknown as ActivatedRouteSnapshot;
    const resolveOf = (market: Route | undefined): ((snapshot: ActivatedRouteSnapshot) => string) =>
      market?.resolve?.['courseId'] as (snapshot: ActivatedRouteSnapshot) => string;

    const managing = markets.find(market => market.canActivate?.includes(cohortProfessorGuard));
    const student = markets.find(market => market.data?.['outsideCourse'] === true);

    expect(managing?.canActivate).toEqual([cohortProfessorGuard]);
    expect(student?.canActivate).toEqual([cohortStudentGuard]);
    expect(resolveOf(managing)(route)).toBe('c-7');
    expect(resolveOf(student)(route)).toBe('c-7');
  });

  it('embeds the course market for students under the student guard, except for catalog managers', () => {
    const markets = (routeAt(':cohortId').children ?? []).filter(child => child.path === 'market');
    const market = markets.find(child => child.canActivate?.[0] === cohortStudentGuard);

    expect(markets.length).toBe(2);
    expect(market?.canActivate).toEqual([cohortStudentGuard]);
    // The student market is skipped for whoever manages the catalog, who falls through to the other.
    expect(market?.canMatch?.length).toBe(1);
    expect(markets[0]?.canActivate).toEqual([cohortStudentGuard]);
  });

  it('opens one auction of the student market on its own page, under the same student guard', async () => {
    const markets = (routeAt(':cohortId').children ?? []).filter(child => child.path === 'market');
    const market = markets.find(child => child.canActivate?.[0] === cohortStudentGuard);
    const detail = market?.children?.find(child => child.path === 'auctions/:auctionId');
    if (!detail?.loadComponent) {
      throw new Error('the student auction detail is not lazy loaded');
    }

    expect(detail.canActivate).toBeUndefined();
    expect(detail.title).toBeDefined();
    expect((await detail.loadComponent()) as Type<unknown>).toBe(AuctionDetailStudentPageComponent);
  });

  it('keeps the unsaved-changes guard on the course list route', () => {
    expect(routeAt('').canDeactivate).toEqual([unsavedChangesGuard]);
  });

  it('hangs every calibration screen from AI calibration, under one professor guard', () => {
    const calibration = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'ai-consumption/calibration',
    );
    const group = calibration?.children?.find(child => child.path === '');

    expect(calibration?.canActivate).toEqual([cohortProfessorGuard]);
    expect((group?.children ?? []).map(child => child.path).filter(path => path !== '')).toEqual([
      'create',
      'review/:draftId',
      'assistant',
      'launch',
      'history',
      'runs/:runId',
    ]);
  });

  it('guards the copilot with the rubric capability, and leaves without asking (the progress is on the server)', () => {
    const calibration = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'ai-consumption/calibration',
    )!;
    const assistant = calibration.children![0].children!.find(route => route.path === 'assistant');
    expect(assistant?.canActivate?.length).toBe(1);
    expect(assistant?.canDeactivate).toBeUndefined();
    expect(assistant?.loadComponent).toBeDefined();
  });

  it('gives the hub, the copilot and the launch the course calibration scope, shared with the admin', () => {
    const calibration = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'ai-consumption/calibration',
    )!;
    const routes = calibration.children![0].children!;
    for (const path of ['', 'assistant', 'launch']) {
      const providers = (routes.find(route => route.path === path)?.providers ?? []).flat(2) as {
        provide?: unknown;
      }[];
      expect(providers.some(provider => provider?.provide === CALIBRATION_SCOPE)).toBe(true);
    }
  });

  it('keeps every calibration page and its lazy component', async () => {
    const calibration = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'ai-consumption/calibration',
    )!;
    const routes = calibration.children![0].children!;
    const cases: [string[], string][] = [
      [[''], 'CalibrationHubPageComponent'],
      [['create'], 'AuthoringFlowPageComponent'],
      [['assistant'], 'CalibrationCopilotPageComponent'],
      [['launch'], 'LaunchCalibrationPageComponent'],
      [['history'], 'CalibrationHistoryPageComponent'],
      [['runs/:runId'], 'CalibrationRunPageComponent'],
    ];
    for (const [path, name] of cases) {
      let siblings = routes;
      let found: Route | undefined;
      for (const segment of path) {
        found = siblings.find(route => route.path === segment);
        expect(found).toBeDefined();
        siblings = found?.children ?? [];
      }
      expect(((await found?.loadComponent?.()) as Type<unknown>)?.name.replace(/^_/, '')).toBe(
        name,
      );
    }
  });

  it('asks before leaving a calibration editor with unsaved edits, not its lists', () => {
    const calibration = (routeAt(':cohortId').children ?? []).find(
      child => child.path === 'ai-consumption/calibration',
    );
    const group = calibration?.children?.find(child => child.path === '');
    const at = (path: string): Route | undefined =>
      group?.children?.find(child => child.path === path);

    // Creating a rubric asks before leaving it unfinished; launching asks before dropping the
    // scores modified in the run drawer and not launched yet; the follow-up of a run holds none.
    expect(at('create')?.canDeactivate).toEqual([unsavedChangesGuard]);
    // `create` sends the retired organization-AI mode to the assistant, then checks the capability.
    expect(at('create')?.canActivate?.length).toBe(2);
    expect(at('create')?.canActivate?.[0]).toBe(retiredAiAuthoringGuard);
    expect(at('launch')?.canDeactivate).toEqual([unsavedChangesGuard]);
    // The follow-up keeps score corrections locally until the teacher applies or discards them.
    expect(at('runs/:runId')?.loadComponent).toBeDefined();
    expect(at('runs/:runId')?.canDeactivate).toEqual([unsavedChangesGuard]);
    // The lists have nothing to lose.
    expect(at('history')?.loadComponent).toBeDefined();
    expect(at('history')?.canDeactivate).toBeUndefined();
  });

  // Screens whose last crumb is a name only the page has loaded (a section of the course): the page
  // adds it with `bindPageCrumbs`.
  const CRUMB_ADDED_BY_THE_PAGE = ['general/sections/:sectionId/settings', 'sections/:sectionId'];

  /** Screens of the course, with whether the route or one above it gives them a breadcrumb title. */
  function screens(routes: readonly Route[], inherited = false, prefix = ''): [string, boolean][] {
    return routes.flatMap(route => {
      const path = [prefix, route.path].filter(Boolean).join('/');
      const titled = inherited || route.title !== undefined;
      const own: [string, boolean][] =
        route.loadComponent || route.component ? [[path, titled]] : [];
      return [...own, ...screens(route.children ?? [], titled, path)];
    });
  }

  it('gives every screen of the course a breadcrumb title, its own or inherited', () => {
    const untitled = screens(routeAt(':cohortId').children ?? [])
      .filter(([path, titled]) => !titled && !CRUMB_ADDED_BY_THE_PAGE.includes(path))
      .map(([path]) => path);

    expect(untitled).toEqual([]);
  });

  it('lazy loads the access denied page', async () => {
    const loadComponent = routeAt('access-denied').loadComponent;
    if (!loadComponent) {
      throw new Error('access-denied is not lazy loaded');
    }

    expect((await loadComponent()) as Type<unknown>).toBe(AccessDeniedPageComponent);
  });
  it('lets only an enrolled student of a course with AI read their own credits', async () => {
    const route = (routeAt(':cohortId').children ?? []).find(item => item.path === 'my-ai-credits');
    expect(route?.canActivate).toEqual([cohortStudentGuard, cohortAiEnabledGuard]);
    expect(await route?.loadComponent?.()).toBeDefined();
  });
  it('guards professor credit pages including the agreed student detail URL', async () => {
    for (const path of ['ai-consumption/credits/students/:studentId']) {
      const route = (routeAt(':cohortId').children ?? []).find(item => item.path === path);
      expect(route?.canActivate).toEqual([cohortProfessorGuard, cohortAiEnabledGuard]);
      expect(await route?.loadComponent?.()).toBeDefined();
    }
  });
});

@Component({ template: '' })
class AiRouteStub {}

@Component({ imports: [RouterOutlet], template: '<router-outlet />' })
class AiRouteShellStub {}

describe('legacy course AI redirects', () => {
  it('preserves query parameters and hash across legacy calibration redirects', async () => {
    const children = routeAt(':cohortId').children ?? [];
    const settings = children.find(route => route.path === 'settings')!;
    const legacyAi = settings.children!.find(route => route.path === 'ai')!;
    const calibration = settings.children!.find(route => route.path === 'calibration')!;

    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'courses/:cohortId',
            component: AiRouteShellStub,
            children: [
              {
                path: 'settings',
                children: [legacyAi, calibration],
              },
              { path: 'ai-consumption/providers', component: AiRouteStub },
              { path: 'ai-consumption/models', component: AiRouteStub },
              {
                path: 'ai-consumption/calibration',
                component: AiRouteShellStub,
                children: [
                  { path: '', component: AiRouteStub },
                  { path: 'history', component: AiRouteStub },
                  { path: 'runs/:runId', component: AiRouteStub },
                ],
              },
            ],
          },
        ]),
      ],
    });
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/courses/c1/settings/ai?source=old#keys');
    expect(router.url).toBe('/courses/c1/ai-consumption/models?source=old#keys');
    await router.navigateByUrl('/courses/c1/settings/ai?tab=providers&source=old#keys');
    expect(router.url).toBe('/courses/c1/ai-consumption/providers?source=old#keys');
    await router.navigateByUrl('/courses/c1/settings/ai?tab=other&source=old');
    expect(router.url).toBe('/courses/c1/ai-consumption/models?source=old');
    await router.navigateByUrl('/courses/c1/settings/calibration?tab=rubric#section');
    expect(router.url).toBe('/courses/c1/ai-consumption/calibration?tab=rubric#section');
    await router.navigateByUrl('/courses/c1/settings/calibration/history?x=1');
    expect(router.url).toBe('/courses/c1/ai-consumption/calibration/history?x=1');
    await router.navigateByUrl('/courses/c1/settings/calibration/runs/run-123?x=1#detail');
    expect(router.url).toBe('/courses/c1/ai-consumption/calibration/runs/run-123?x=1#detail');
  });
  it('protects every course AI section from losing unsaved settings', () => {
    const children = routeAt(':cohortId').children ?? [];
    for (const path of [
      'ai-consumption',
      'ai-consumption/credits',
      'ai-consumption/providers',
      'ai-consumption/models',
    ]) {
      expect(children.find(route => route.path === path)?.canDeactivate).toEqual([
        courseAiUnsavedChangesGuard,
      ]);
    }
    const calibration = children.find(route => route.path === 'ai-consumption/calibration');
    expect(
      calibration?.children?.[0].children?.find(route => route.path === '')?.canDeactivate,
    ).toEqual([courseAiUnsavedChangesGuard]);
  });
  it('keeps the route metadata of the moved screens', () => {
    const children = routeAt(':cohortId').children ?? [];
    for (const [path, key] of [
      ['ai-consumption/providers', 'aiSettings'],
      ['ai-consumption/models', 'aiSettings'],
      ['ai-consumption/calibration', 'calibration'],
    ]) {
      const data = children.find(route => route.path === path)?.data;
      expect(data?.['title']).toBe(`courses.routes.${key}.title`);
      expect(data?.['description']).toBe(`courses.routes.${key}.description`);
    }
  });
  it('guards providers and calibration without requiring enabled AI', () => {
    const children = routeAt(':cohortId').children ?? [];
    for (const path of [
      'ai-consumption/providers',
      'ai-consumption/models',
      'ai-consumption/calibration',
      'ai-consumption/credits',
      'ai-consumption',
    ]) {
      expect(children.find(route => route.path === path)?.canActivate).toEqual([
        cohortProfessorGuard,
      ]);
    }
  });
});

describe('course section shortcuts of the shell menu', () => {
  it('sends /courses/<section> to that section of the last course, before the course routes take it as an id', () => {
    const cohort = COURSES_ROUTES.findIndex(route => route.path === ':cohortId');

    for (const path of ['progress', 'community', 'market', 'movements', 'grades', 'ai']) {
      const index = COURSES_ROUTES.findIndex(route => route.path === path);
      const route = COURSES_ROUTES[index];

      expect(index).toBeGreaterThan(-1);
      expect(index).toBeLessThan(cohort);
      expect(route.pathMatch).toBe('full');
      expect(route.canActivate?.length).toBe(1);
      expect(route.children).toEqual([]);
    }
  });

  it('rejects professor auction/goal action segments on student market detail routes so students hit the professor redirect (R16)', () => {
    const children = routeAt(':cohortId').children ?? [];
    const studentMarket = children.find(
      route =>
        route.path === 'market' && route.children?.some(c => c.path === 'auctions/:auctionId'),
    );
    const auctionDetail = studentMarket?.children?.find(c => c.path === 'auctions/:auctionId');
    const goalDetail = studentMarket?.children?.find(c => c.path === 'goals/:goalId');

    const matchAuction = auctionDetail?.canMatch?.[0] as CanMatchFn | undefined;
    const matchGoal = goalDetail?.canMatch?.[0] as CanMatchFn | undefined;
    expect(matchAuction).toBeDefined();
    expect(matchGoal).toBeDefined();

    const seg = (path: string): { path: string } => ({ path });
    const snapshot = {} as Parameters<CanMatchFn>[2];
    expect(
      matchAuction?.(
        auctionDetail!,
        [seg('auctions'), seg('new')] as Parameters<CanMatchFn>[1],
        snapshot,
      ),
    ).toBe(false);
    expect(
      matchAuction?.(
        auctionDetail!,
        [seg('auctions'), seg('edit')] as Parameters<CanMatchFn>[1],
        snapshot,
      ),
    ).toBe(false);
    expect(
      matchAuction?.(
        auctionDetail!,
        [seg('auctions'), seg('11111111-2222-4333-8444-555555555555')] as Parameters<CanMatchFn>[1],
        snapshot,
      ),
    ).toBe(true);

    expect(
      matchGoal?.(
        goalDetail!,
        [seg('goals'), seg('publish')] as Parameters<CanMatchFn>[1],
        snapshot,
      ),
    ).toBe(false);
    expect(
      matchGoal?.(goalDetail!, [seg('goals'), seg('new')] as Parameters<CanMatchFn>[1], snapshot),
    ).toBe(false);
    expect(
      matchGoal?.(goalDetail!, [seg('goals'), seg('42')] as Parameters<CanMatchFn>[1], snapshot),
    ).toBe(true);
  });
});
