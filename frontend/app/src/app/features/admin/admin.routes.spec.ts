import { Component, Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  CanMatchFn,
  GuardResult,
  MaybeAsync,
  PartialMatchRouteSnapshot,
  Route,
  Router,
  UrlSegment,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import {
  GROUPS,
  SECTIONS,
  SUB_SCREENS,
  matchScreen,
} from '../../core/layout/navigation/backoffice-catalog';
import { unsavedChangesGuard } from '../../core/guards/unsaved-changes.guard';
import { AUTHENTICATED_SHELL_ROUTE } from '../../core/routing/authenticated-shell.routes';
import { Role } from '../../core/models/auth.model';
import { Capability } from '../../core/services/permissions.service';
import { TokenStoreService } from '../../core/services/token-store.service';
import { UserCapabilitiesService } from '../../core/services/user-capabilities.service';

import { AdminRoutePlaceholderComponent } from './slices/08-resilience-error-api/ui/admin-route-placeholder.component';
import { BackofficeShellComponent } from './slices/08-resilience-error-api/backoffice-shell.component';
import { AdminAuditPageComponent } from './slices/11-admin-audit/pages/admin-audit-page/admin-audit-page.component';
import { ADMIN_ROUTES } from './admin.routes';
import { ParameterCatalogPageComponent } from './slices/01-parameters-catalog/pages/parameter-catalog-page/parameter-catalog-page.component';
import { ParameterHistoryPageComponent } from './slices/04-parameter-history/pages/parameter-history-page/parameter-history-page.component';
import { AdminDashboardHomeComponent } from './slices/07-admin-dashboard-shell/admin-dashboard-home.component';
import { AlertsPageComponent } from './slices/14-alerts/pages/alerts-page/alerts-page.component';
import { StudentKeysPageComponent } from './slices/10-llm-models/pages/student-keys-page/student-keys-page.component';
import { CALIBRATION_SCOPE } from '../course-calibration/data-access/authoring-scope';
import { CalibrationHubPageComponent } from '../course-calibration/pages/calibration-hub-page/calibration-hub-page.component';
import { LaunchCalibrationPageComponent } from '../course-calibration/pages/launch-calibration-page/launch-calibration-page.component';
import { AcademicSummaryPageComponent } from './slices/22-academic-summary/pages/academic-summary-page/academic-summary-page.component';
import { KpiDashboardPageComponent } from './slices/15-kpi-dashboard/pages/kpi-dashboard-page/kpi-dashboard-page.component';
import { ReportBuilderPageComponent } from './slices/15-report-builder/pages/report-builder-page/report-builder-page.component';
import { AiConsumptionUsersPageComponent } from './slices/17-ai-consumption/pages/ai-consumption-users-page/ai-consumption-users-page.component';
import { AiCreditsCoursePageComponent } from './slices/17-ai-consumption/pages/ai-credits-course-page/ai-credits-course-page.component';
import { TeacherPanelPageComponent } from './slices/16-teacher-panel/pages/teacher-panel-page/teacher-panel-page.component';
import { AiConsumptionSummaryComponent } from './slices/17-ai-consumption/pages/ai-consumption-summary/ai-consumption-summary.component';
import { AiConsumptionSystemsPageComponent } from './slices/17-ai-consumption/pages/ai-consumption-systems-page/ai-consumption-systems-page.component';
import { AiConsumptionTimeseriesPageComponent } from './slices/17-ai-consumption/pages/ai-consumption-timeseries-page/ai-consumption-timeseries-page.component';
import { DomainDetailPageComponent } from './slices/17-ai-consumption/pages/domain-detail-page/domain-detail-page.component';
import { DomainsRankingPageComponent } from './slices/17-ai-consumption/pages/domains-ranking-page/domains-ranking-page.component';
import { ConsumptionProvidersPageComponent } from './slices/17-ai-consumption/pages/consumption-providers-page/consumption-providers-page.component';

const BACKOFFICE_SHELL_ROUTE: Route | undefined = ADMIN_ROUTES.find(
  route => route.path === '' && Boolean(route.children),
);
const BACKOFFICE_ROUTES: Route[] = BACKOFFICE_SHELL_ROUTE?.children ?? [];

const REAL_ROUTE_PATHS = [
  '',
  'parameters',
  'parameters/:key/history',
  'users',
  'users/new',
  'users/:id/role',
  'whitelist',
  'alerts',
  'llm/providers',
  'llm/models',
  'llm/base-guide',
  'llm/student-keys',
  'llm/golden-set',
  'llm/golden-set/launch',
  'ai-consumption/timeseries',
  'ingestion',
  'ingestion/:team',
  'audit',
  'reports/academic-summary',
  'reports/kpis',
  'reports/builder',
  'reports/teacher',
  'reports/teacher/:courseId',
  'ai-consumption',
  'ai-consumption/domains/:domain',
  'ai-consumption/domains',
  'ai-consumption/providers',
  'ai-consumption/users',
  'ai-consumption/users/course/:courseId',
  'ai-consumption/systems',
];

const PLACEHOLDER_ROUTES: readonly (readonly [string, string])[] = [];

const REDIRECT_ROUTES: readonly (readonly [string, string])[] = [
  ['llm-providers', 'llm/providers'],
  ['calibration', 'llm/golden-set'],
  ['llm/golden-set/profile', 'llm/golden-set'],
  ['llm/golden-set/runs', 'llm/golden-set/launch'],
  ['users/:id/delete', 'users'],
];

function findRoute(path: string): Route {
  const route = BACKOFFICE_ROUTES.find(candidate => candidate.path === path);
  if (!route) {
    throw new Error(`Expected the Backoffice routes to contain a route for path "${path}"`);
  }
  return route;
}

describe('ADMIN_ROUTES', () => {
  it('wraps the Backoffice screens in the shell that shows the ErrorApi notifications', async () => {
    expect(BACKOFFICE_SHELL_ROUTE).toBeDefined();
    expect(await BACKOFFICE_SHELL_ROUTE?.loadComponent?.()).toBe(BackofficeShellComponent);
    expect(BACKOFFICE_ROUTES.length).toBeGreaterThan(0);
  });

  const ALL_PATHS: readonly string[] = [
    ...REAL_ROUTE_PATHS,
    ...PLACEHOLDER_ROUTES.map(([path]) => path),
    ...REDIRECT_ROUTES.map(([path]) => path),
  ];

  for (const path of ALL_PATHS) {
    it(`defines a route for "${path}"`, () => {
      expect(BACKOFFICE_ROUTES.some(route => route.path === path)).toBe(true);
    });
  }

  for (const [path, target] of REDIRECT_ROUTES) {
    it(`redirects "${path}" to "${target}" with a full path match`, () => {
      const route = findRoute(path);

      expect(route.redirectTo).toBe(target);
      expect(route.pathMatch).toBe('full');
    });
  }

  const LAZY_LOADED_PATHS: readonly string[] = [
    ...REAL_ROUTE_PATHS,
    ...PLACEHOLDER_ROUTES.map(([path]) => path),
  ];

  for (const path of LAZY_LOADED_PATHS) {
    it(`lazy-loads "${path}" via loadComponent instead of an eager component`, () => {
      const route = findRoute(path);

      expect(typeof route.loadComponent).toBe('function');
      expect(route.component).toBeUndefined();
      expect(route.redirectTo).toBeUndefined();
    });
  }

  for (const [path, expectedTitle] of PLACEHOLDER_ROUTES) {
    it(`resolves "${path}" to the shared placeholder with a non-empty section title`, async () => {
      const route = findRoute(path);

      const resolvedComponent = await route.loadComponent?.();
      expect(resolvedComponent).toBe(AdminRoutePlaceholderComponent);

      const sectionTitle: unknown = route.data?.['sectionTitle'];
      expect(typeof sectionTitle).toBe('string');
      expect((sectionTitle as string).length).toBeGreaterThan(0);
      expect(sectionTitle).toBe(expectedTitle);
    });
  }

  it('gives a section title only to placeholder routes, the one screen that shows it', async () => {
    // GIVEN
    const titled = BACKOFFICE_ROUTES.filter(route => route.data?.['sectionTitle'] !== undefined);

    // WHEN
    const screens: unknown[] = [];
    for (const route of titled) screens.push(await route.loadComponent?.());

    // THEN: a real screen never reads it, so on its route it would be dead copy
    expect(screens.filter(screen => screen !== AdminRoutePlaceholderComponent)).toEqual([]);
  });

  const SLICE_SCREENS: readonly (readonly [string, Type<unknown>])[] = [
    ['', AdminDashboardHomeComponent],
    ['parameters', ParameterCatalogPageComponent],
    ['parameters/:key/history', ParameterHistoryPageComponent],
    ['alerts', AlertsPageComponent],
    ['llm/student-keys', StudentKeysPageComponent],
    ['llm/golden-set', CalibrationHubPageComponent],
    ['llm/golden-set/launch', LaunchCalibrationPageComponent],
    ['ai-consumption/timeseries', AiConsumptionTimeseriesPageComponent],
    ['reports/academic-summary', AcademicSummaryPageComponent],
    ['reports/kpis', KpiDashboardPageComponent],
    ['reports/builder', ReportBuilderPageComponent],
    ['reports/teacher', TeacherPanelPageComponent],
    ['reports/teacher/:courseId', TeacherPanelPageComponent],
    ['ai-consumption/users', AiConsumptionUsersPageComponent],
    ['ai-consumption/users/course/:courseId', AiCreditsCoursePageComponent],
    ['ai-consumption', AiConsumptionSummaryComponent],
    ['ai-consumption/providers', ConsumptionProvidersPageComponent],
    ['ai-consumption/systems', AiConsumptionSystemsPageComponent],
  ];

  for (const [path, screen] of SLICE_SCREENS) {
    it(`resolves "${path}" to its slice screen`, async () => {
      expect(await findRoute(path).loadComponent?.()).toBe(screen);
    });
  }

  it('resolves "audit" to the administrative audit page of slice 11', async () => {
    const route = findRoute('audit');

    expect(await route.loadComponent?.()).toBe(AdminAuditPageComponent);
  });

  it('keeps the user and whitelist screens inside the shell, so the navigation stays visible', () => {
    const outsideShell = ADMIN_ROUTES.filter(route => route !== BACKOFFICE_SHELL_ROUTE).map(
      route => route.path,
    );

    for (const path of ['users', 'users/new', 'users/:id/role', 'users/:id/delete', 'whitelist']) {
      expect(outsideShell).not.toContain(path);
      expect(BACKOFFICE_ROUTES.some(route => route.path === path)).toBe(true);
    }
  });

  // Screens whose last crumb is the name of something that only the page has loaded: the page adds
  // it with `bindPageCrumbs`, after the section crumb the catalog gives.
  const CRUMB_ADDED_BY_THE_PAGE: readonly string[] = ['ingestion/:team'];

  // The overview ('') has no crumb on purpose: the top bar home shortcut already says it.
  const SCREENS_NEEDING_A_CRUMB: readonly Route[] = [
    ...ADMIN_ROUTES.filter(route => route !== BACKOFFICE_SHELL_ROUTE),
    ...BACKOFFICE_ROUTES.filter(route => route.path !== ''),
  ].filter(route => route.loadComponent);

  for (const route of SCREENS_NEEDING_A_CRUMB) {
    it(`gives "${route.path}" a breadcrumb: a route title, a Backoffice section or a sub-screen`, () => {
      const url = `/admin/${route.path}`;
      const covered =
        route.title !== undefined ||
        CRUMB_ADDED_BY_THE_PAGE.includes(route.path ?? '') ||
        SECTIONS.some(section => section.route === url) ||
        SUB_SCREENS.some(screen => matchScreen(url, screen.segments) !== null);

      expect(covered).toBe(true);
    });
  }

  it('keeps "parameters/:key/history" before "parameters"', () => {
    const historyIndex = BACKOFFICE_ROUTES.findIndex(
      route => route.path === 'parameters/:key/history',
    );
    const parametersIndex = BACKOFFICE_ROUTES.findIndex(route => route.path === 'parameters');

    expect(historyIndex).toBeGreaterThanOrEqual(0);
    expect(parametersIndex).toBeGreaterThanOrEqual(0);
    expect(historyIndex).toBeLessThan(parametersIndex);
  });

  it('redirects unknown sub-routes to the root admin path', () => {
    const wildcardRoute = BACKOFFICE_ROUTES.find(route => route.path === '**');
    expect(wildcardRoute).toBeDefined();
    expect(wildcardRoute?.redirectTo).toBe('');
    expect(wildcardRoute?.pathMatch).toBe('full');
  });

  it('declares the routes outside the shell before it, so its wildcard cannot capture them', () => {
    const shellIndex = ADMIN_ROUTES.findIndex(route => route === BACKOFFICE_SHELL_ROUTE);

    expect(shellIndex).toBe(ADMIN_ROUTES.length - 1);
  });

  describe('route guards', () => {
    /** Every Backoffice endpoint behind these screens is ADMIN-only in the backend. */
    const ADMIN_ONLY_PATHS: readonly string[] = [
      'parameters',
      'parameters/:key/history',
      'llm/providers',
      'llm/models',
      'llm/base-guide',
      'llm/student-keys',
      'llm/golden-set',
      'llm/golden-set/launch',
      'reports/kpis',
      // Thresholds need backoffice.alerts.write, which the GESTOR pack lacks (develop: editGlobalConfig).
      'alerts',
      // T07 llm-service answers /api/llm/admin/** to ADMIN only.
      'ai-consumption',
      'ai-consumption/providers',
      'ai-consumption/domains/:domain',
      'ai-consumption/domains',
      'ai-consumption/timeseries',
      'ai-consumption/users',
      'ai-consumption/users/course/:courseId',
      'ai-consumption/systems',
    ];

    /** Only the slice of TokenStoreService that permissionGuard and PermissionsService read. */
    function signIn(roles: Role[]): void {
      TestBed.configureTestingModule({
        providers: [
          provideRouter([]),
          {
            provide: TokenStoreService,
            useValue: {
              isAuthenticated: (): boolean => true,
              roles: (): Role[] => roles,
              isAdmin: (): boolean => roles.includes('ADMIN'),
              hasAnyRole: (allowed: Role[]): boolean => roles.some(role => allowed.includes(role)),
              organizationId: (): string => 'org-tup',
            },
          },
        ],
      });
    }

    function signInWithPermissions(roles: Role[], permissions: readonly string[]): void {
      const grants = new Set(permissions);
      TestBed.configureTestingModule({
        providers: [
          provideRouter([]),
          {
            provide: TokenStoreService,
            useValue: {
              isAuthenticated: (): boolean => true,
              roles: (): Role[] => roles,
              isAdmin: (): boolean => roles.includes('ADMIN'),
              hasAnyRole: (allowed: Role[]): boolean => roles.some(role => allowed.includes(role)),
              organizationId: (): string => 'org-tup',
            },
          },
          {
            provide: UserCapabilitiesService,
            useValue: {
              state: (): 'ready' => 'ready',
              has: (permission: string): boolean => grants.has(permission),
            },
          },
        ],
      });
    }

    function runCanMatch(path: string): MaybeAsync<GuardResult>[] {
      const guards = (findRoute(path).canMatch ?? []) as CanMatchFn[];
      return guards.map(guard =>
        TestBed.runInInjectionContext(() =>
          guard(findRoute(path), [], {} as PartialMatchRouteSnapshot),
        ),
      );
    }

    afterEach(() => TestBed.resetTestingModule());

    /** What the router does with a route of several guards: the first that does not let it in. */
    function decision(path: string): MaybeAsync<GuardResult> {
      return runCanMatch(path).find(result => result !== true) ?? true;
    }

    for (const path of ADMIN_ONLY_PATHS) {
      it(`lets an ADMIN into "${path}"`, () => {
        signIn(['ADMIN']);

        const results = runCanMatch(path);

        expect(results.length).toBe(1);
        expect(results).toEqual([true]);
      });

      it(`sends a GESTOR away from "${path}" to /dashboard`, () => {
        signIn(['GESTOR']);

        const [result] = runCanMatch(path);

        expect(result).toBeInstanceOf(UrlTree);
        expect((result as UrlTree).toString()).toBe('/dashboard');
      });
    }

    // The course usage detail reads the consumption of llm-service, not the organization reports.
    it('opens the course usage detail with the consumption code', () => {
      signInWithPermissions(['ADMIN'], ['llm.consumption.read']);

      expect(runCanMatch('ai-consumption/users/course/:courseId')).toEqual([true]);
    });

    it('keeps the course usage detail closed to the organization report code alone', () => {
      signInWithPermissions(['ADMIN'], ['backoffice.org-reports.read']);

      const [result] = runCanMatch('ai-consumption/users/course/:courseId');

      expect(result).toBeInstanceOf(UrlTree);
      expect((result as UrlTree).toString()).toBe('/dashboard');
    });

    // The audit history is read inside an organization (`backoffice.audit.read`, ADMIN pack).
    for (const path of ['audit']) {
      it(`lets an organization ADMIN holding the audit code into "${path}"`, () => {
        signInWithPermissions(['ADMIN'], ['backoffice.audit.read']);

        expect(runCanMatch(path)).toEqual([true]);
      });

      it(`sends an organization ADMIN without the audit code away from "${path}"`, () => {
        signInWithPermissions(['ADMIN'], []);

        const [result] = runCanMatch(path);

        expect(result).toBeInstanceOf(UrlTree);
        expect((result as UrlTree).toString()).toBe('/dashboard');
      });
    }

    // The terms are platform-wide: the screen lives under /platform and is not mounted here.
    it('mounts no legal terms screen in the organization Backoffice', () => {
      const mountsTerms = (route: Route): boolean =>
        route.path === 'legal/terms' && route.redirectTo === undefined;
      expect(BACKOFFICE_ROUTES.some(mountsTerms)).toBe(false);
      expect(ADMIN_ROUTES.some(mountsTerms)).toBe(false);
    });

    it('sends an old link to the organization terms screen to the platform one', () => {
      const legacy = BACKOFFICE_ROUTES.find(route => route.path === 'legal/terms');
      expect(legacy?.redirectTo).toBe('/platform/legal/terms');
      expect(legacy?.pathMatch).toBe('full');
    });

    it('lands an old link on the platform terms screen through the real router', async () => {
      const legacy = BACKOFFICE_ROUTES.find(route => route.path === 'legal/terms')!;
      @Component({ template: '' })
      class PlatformTermsStub {}
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [
          provideRouter([
            { path: 'admin', children: [legacy] },
            { path: 'platform/legal/terms', component: PlatformTermsStub },
          ]),
        ],
      });
      const harness = await RouterTestingHarness.create();

      await harness.navigateByUrl('/admin/legal/terms');

      expect(TestBed.inject(Router).url).toBe('/platform/legal/terms');
    });

    // The report builder backend serves ADMIN and PROFESSOR, but /admin does not let a PROFESSOR
    // in yet; meanwhile the guard keeps out the GESTOR, who would only get 403s.
    it('lets an ADMIN into "reports/builder"', () => {
      signIn(['ADMIN']);

      expect(runCanMatch('reports/builder')).toEqual([true]);
    });

    it('sends a GESTOR away from "reports/builder" to /dashboard', () => {
      signIn(['GESTOR']);

      const [result] = runCanMatch('reports/builder');

      expect(result).toBeInstanceOf(UrlTree);
      expect((result as UrlTree).toString()).toBe('/dashboard');
    });

    // The Backoffice serves the ingestion monitor to organization admins (backoffice.ingestion.read).
    for (const path of ['ingestion', 'ingestion/:team']) {
      it(`lets an organization ADMIN into "${path}"`, () => {
        signIn(['ADMIN']);

        expect(runCanMatch(path)).toEqual([true]);
      });

      it(`sends a GESTOR away from "${path}" to /dashboard`, () => {
        signIn(['GESTOR']);

        const [result] = runCanMatch(path);

        expect(result).toBeInstanceOf(UrlTree);
        expect((result as UrlTree).toString()).toBe('/dashboard');
      });
    }

    it('lets an ADMIN holding only backoffice.git.write into settings', () => {
      signInWithPermissions(['ADMIN'], ['backoffice.git.write']);

      expect(runCanMatch('settings')).toEqual([true]);
    });

    it('lets an ADMIN holding only backoffice.settings.write into settings', () => {
      signInWithPermissions(['ADMIN'], ['backoffice.settings.write']);

      expect(runCanMatch('settings')).toEqual([true]);
    });

    it('keeps settings closed without the SYS write or the Git grant', () => {
      signInWithPermissions(['ADMIN'], []);

      const [result] = runCanMatch('settings');

      expect(result).toBeInstanceOf(UrlTree);
      expect((result as UrlTree).toString()).toBe('/dashboard');
    });

    // The panel checks the same reports permission as its endpoint; T02 handles cohort membership.
    // It is a screen of the PROFESSOR and the GESTOR: an ADMIN reads the academic summary instead.
    for (const path of ['reports/teacher', 'reports/teacher/:courseId']) {
      it(`takes an ADMIN from "${path}" to the academic summary, not the dashboard`, () => {
        signIn(['ADMIN']);

        const result = decision(path);

        expect(result).toBeInstanceOf(UrlTree);
        expect((result as UrlTree).toString()).toBe('/admin/reports/academic-summary');
      });

      it(`sends a GESTOR away from "${path}" to /dashboard`, () => {
        signIn(['GESTOR']);

        const result = decision(path);

        expect(result).toBeInstanceOf(UrlTree);
        expect((result as UrlTree).toString()).toBe('/dashboard');
      });
    }

    it('takes an ADMIN from an old link to the panel of a course to the summary of that course', () => {
      signIn(['ADMIN']);
      const route = findRoute('reports/teacher/:courseId');
      const guard = (route.canMatch ?? [])[0] as CanMatchFn;
      const segments = ['reports', 'teacher', 'CURS-1'].map(path => new UrlSegment(path, {}));

      const result = TestBed.runInInjectionContext(() =>
        guard(route, segments, {} as PartialMatchRouteSnapshot),
      );

      expect((result as UrlTree).toString()).toBe(
        '/admin/reports/academic-summary?courseId=CURS-1',
      );
    });

    // #1716: the aggregate code opens the panel of the whole organization, not a course.
    it('keeps an ADMIN with the report codes out of the teacher panel and out of a course', () => {
      signInWithPermissions(['ADMIN'], ['backoffice.reports.read', 'backoffice.org-reports.read']);

      for (const path of ['reports/teacher', 'reports/teacher/:courseId']) {
        const result = decision(path);
        expect(result).toBeInstanceOf(UrlTree);
        expect((result as UrlTree).toString()).toBe('/dashboard');
      }
    });

    it('lets an account with only the course report code into the panel and into a course', () => {
      signInWithPermissions(['PROFESSOR'], ['backoffice.reports.read']);

      expect(decision('reports/teacher')).toBe(true);
      expect(decision('reports/teacher/:courseId')).toBe(true);
    });

    it('sends an ADMIN holding neither report code away from both teacher-panel routes', () => {
      signInWithPermissions(['ADMIN'], ['backoffice.alerts.read']);

      for (const path of ['reports/teacher', 'reports/teacher/:courseId']) {
        const result = decision(path);
        expect(result).toBeInstanceOf(UrlTree);
        expect((result as UrlTree).toString()).toBe('/dashboard');
      }
    });

    it('keeps the organization-wide report code of a GESTOR out of the teacher panel', () => {
      signInWithPermissions(['GESTOR'], ['backoffice.org-reports.read']);

      expect(decision('reports/teacher')).toBeInstanceOf(UrlTree);
    });

    it('lets a PROFESSOR with backoffice.reports.read reach the teacher-panel route', () => {
      signInWithPermissions(['PROFESSOR'], ['backoffice.reports.read']);

      expect(decision('reports/teacher/:courseId')).toBe(true);
    });

    it('lets a GESTOR with backoffice.reports.read reach the teacher-panel route', () => {
      signInWithPermissions(['GESTOR'], ['backoffice.reports.read']);

      expect(decision('reports/teacher/:courseId')).toBe(true);
    });

    it('keeps other ADMIN-only screens closed to a professor with reports access', () => {
      signInWithPermissions(['PROFESSOR'], ['backoffice.reports.read']);

      const [result] = runCanMatch('settings');

      expect(result).toBeInstanceOf(UrlTree);
      expect((result as UrlTree).toString()).toBe('/dashboard');
    });

    /** The `/admin` parent route of the authenticated shell, run as the router would. */
    function runAdminEntry(): unknown {
      const permissionsRoute = AUTHENTICATED_SHELL_ROUTE.children?.find(route => route.path === '');
      const adminEntry = permissionsRoute?.children?.find(route => route.path === 'admin');
      const guard = adminEntry?.canMatch?.[0] as CanMatchFn | undefined;

      expect(adminEntry).toBeDefined();
      expect(guard).toBeDefined();
      return TestBed.runInInjectionContext(() =>
        guard?.(adminEntry!, [], {} as PartialMatchRouteSnapshot),
      );
    }

    it('keeps the /admin shell entry closed to a professor, even with Backoffice read codes', () => {
      signInWithPermissions(
        ['PROFESSOR'],
        ['backoffice.reports.read', 'backoffice.alerts.read', 'users.users.read'],
      );

      // QA F0 (D1): the entry does not match, so the shell's wildcard answers with the 404.
      expect(runAdminEntry()).toBe(false);
    });

    for (const role of ['GESTOR', 'ADMIN'] as const) {
      it(`opens the /admin shell entry to the ${role} pack (users.users.write)`, () => {
        signInWithPermissions([role], ['users.users.write']);

        expect(runAdminEntry()).toBe(true);
      });
    }

    it('sends a GESTOR holding backoffice.alerts.read but not the write code away from the thresholds', () => {
      signInWithPermissions(['GESTOR'], ['backoffice.alerts.read']);

      const [result] = runCanMatch('alerts');

      expect(result).toBeInstanceOf(UrlTree);
      expect((result as UrlTree).toString()).toBe('/dashboard');
    });

    it('lets an ADMIN holding backoffice.alerts.write into the thresholds', () => {
      signInWithPermissions(['ADMIN'], ['backoffice.alerts.write']);

      expect(runCanMatch('alerts')).toEqual([true]);
    });

    it('keeps the Backoffice dashboard open to everyone who reaches /admin', () => {
      expect(findRoute('').canMatch).toBeUndefined();
    });
  });

  it('keeps every Backoffice path reachable: none is shadowed by a route outside the shell', () => {
    const outerPaths = new Set(
      ADMIN_ROUTES.filter(route => route !== BACKOFFICE_SHELL_ROUTE).map(route => route.path),
    );

    const shadowedPaths = BACKOFFICE_ROUTES.map(route => route.path).filter(path =>
      outerPaths.has(path),
    );

    expect(shadowedPaths).toEqual([]);
  });
});

describe('AI usage routes (17-ai-consumption: domains and domain detail)', () => {
  it('resolves "ai-consumption/domains" to DomainsRankingPageComponent', async () => {
    const route = findRoute('ai-consumption/domains');
    expect(await route.loadComponent?.()).toBe(DomainsRankingPageComponent);
  });

  it('resolves "ai-consumption/domains/:domain" to DomainDetailPageComponent', async () => {
    const route = findRoute('ai-consumption/domains/:domain');
    expect(await route.loadComponent?.()).toBe(DomainDetailPageComponent);
  });

  it('systemsRoute_adminOnly_resolvesTheSystemsTabListedLastInTheAiUsageGroup', async () => {
    // GIVEN
    const route = findRoute('ai-consumption/systems');
    const aiUsage = GROUPS.find(group => group.id === 'ai-usage');

    // WHEN
    const screen = await route.loadComponent?.();
    const section = aiUsage?.sections.at(-1);

    // THEN
    expect(screen).toBe(AiConsumptionSystemsPageComponent);
    expect(section).toEqual({
      id: 'ai-systems',
      labelKey: 'admin.backoffice.sections.aiSystems',
      route: '/admin/ai-consumption/systems',
      capability: 'viewAiConsumption',
    });
  });
});

/** Routes whose `canMatch` guard must stay pinned (05-N3, guard specs). */
const GUARDED_ROUTES: readonly { path: string; capability: Capability }[] = [
  { path: 'users/new', capability: 'createUsers' },
  { path: 'settings', capability: 'openSystemSettings' },
  { path: 'parameters', capability: 'readParameters' },
  { path: 'parameters/:key/history', capability: 'readParameters' },
  { path: 'llm/providers', capability: 'viewAiProviders' },
  { path: 'llm/base-guide', capability: 'viewAiCalibration' },
];

/** Only the slice of TokenStoreService the guards and PermissionsService read. */
interface GuardStoreStub {
  isAuthenticated: () => boolean;
  roles: () => Role[];
  isAdmin: () => boolean;
  organizationId: () => string | null;
  hasAnyRole: (allowed: Role[]) => boolean;
  accountStatus: () => 'ACTIVE';
  mustChangePassword: () => boolean;
  onboardingPending: () => boolean;
}

function stubStoreForGuards(authenticated: boolean, roles: Role[]): GuardStoreStub {
  const store: GuardStoreStub = {
    isAuthenticated: () => authenticated,
    roles: () => roles,
    isAdmin: () => roles.includes('ADMIN'),
    organizationId: () => 'org-tup',
    hasAnyRole: allowed => roles.some(role => allowed.includes(role)),
    accountStatus: () => 'ACTIVE',
    mustChangePassword: () => false,
    onboardingPending: () => false,
  };
  return store;
}

/** Finds a route whether it is declared outside the shell or among its children. */
function findAnyRoute(path: string): Route {
  const route =
    ADMIN_ROUTES.find(candidate => candidate.path === path) ??
    BACKOFFICE_ROUTES.find(candidate => candidate.path === path);
  if (!route) {
    throw new Error(`Expected the Admin routes to contain a route for path "${path}"`);
  }
  return route;
}

describe('admin route guards (05-N3)', () => {
  afterEach(() => TestBed.resetTestingModule());

  // The teacher's hub and launch, over the platform scope: same screens, other data.
  for (const path of ['llm/golden-set', 'llm/golden-set/launch']) {
    it(`gives "${path}" the platform's calibration scope`, () => {
      const providers = (findAnyRoute(path).providers ?? []).flat(2) as { provide?: unknown }[];
      expect(providers.some(provider => provider?.provide === CALIBRATION_SCOPE)).toBe(true);
    });
  }

  // The review and run of a calibration and the base guide hold pending edits: leaving them asks first.
  for (const path of [
    'llm/golden-set/review/:rubricId',
    'llm/golden-set/runs/:runId',
    'llm/base-guide',
  ]) {
    it(`holds back leaving "${path}" with the unsaved-changes guard`, () => {
      expect(findAnyRoute(path).canDeactivate).toContain(unsavedChangesGuard);
    });
  }

  // Confirming a rubric or new cases also starts the calibration: both capabilities are needed.
  for (const path of ['llm/golden-set/create']) {
    it(`guards "${path}" with the authoring and the launch capabilities`, () => {
      expect(findAnyRoute(path).canMatch?.length).toBe(2);
    });
  }

  function setup(authenticated: boolean, roles: Role[]): void {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: TokenStoreService, useValue: stubStoreForGuards(authenticated, roles) },
      ],
    });
  }

  function runGuard(route: Route): unknown {
    const guard = route.canMatch?.[0] as CanMatchFn | undefined;
    if (!guard) {
      throw new Error(`Expected route "${route.path}" to declare a guard`);
    }
    return TestBed.runInInjectionContext(() => guard(route, [], {} as PartialMatchRouteSnapshot));
  }

  for (const { path, capability } of GUARDED_ROUTES) {
    it(`guards "${path}" with a single ${capability} canMatch`, () => {
      expect(findAnyRoute(path).canMatch?.length).toBe(1);
    });

    it(`lets an anonymous visitor pass through "${path}" so the shell keeps the deep link`, () => {
      const route = findAnyRoute(path);
      setup(false, []);
      expect(runGuard(route)).toBe(true);
    });

    it(`lets an ADMIN through "${path}" (${capability})`, () => {
      const route = findAnyRoute(path);
      setup(true, ['ADMIN']);
      expect(runGuard(route)).toBe(true);
    });

    it(`redirects a GESTOR from "${path}" to /dashboard (${capability})`, () => {
      const route = findAnyRoute(path);
      setup(true, ['GESTOR']);
      const result = runGuard(route);
      expect(result).toBeInstanceOf(UrlTree);
      expect((result as UrlTree).toString()).toBe('/dashboard');
    });

    it(`redirects a PROFESSOR from "${path}" to /dashboard (${capability})`, () => {
      const route = findAnyRoute(path);
      setup(true, ['PROFESSOR']);
      const result = runGuard(route);
      expect(result).toBeInstanceOf(UrlTree);
      expect((result as UrlTree).toString()).toBe('/dashboard');
    });
  }

  it('redirects even an organization ADMIN from the notification triggers without the grant', () => {
    const route = findAnyRoute('notification-triggers');
    expect(route.canMatch?.length).toBe(1);
    setup(true, ['ADMIN']);
    const result = runGuard(route);
    expect(result).toBeInstanceOf(UrlTree);
    expect((result as UrlTree).toString()).toBe('/dashboard');
  });
});
