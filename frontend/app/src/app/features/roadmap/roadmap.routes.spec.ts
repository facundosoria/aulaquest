import { provideSpanishI18n } from '../../core/i18n/i18n-testing';
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  Route,
  ResolveFn,
  Router,
  RouterStateSnapshot,
  UrlTree,
  convertToParamMap,
  provideRouter,
} from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { unsavedChangesGuard } from '../../core/guards/unsaved-changes.guard';
import { TokenStoreService } from '../../core/services/token-store.service';
import { DesktopOnlyOutletComponent } from '../../core/ui/desktop-gate/desktop-only-outlet.component';
import { fakeTokenStore, runCanMatchGuard } from '../../testing/route-guard.testing';
import { RoadmapDataPort } from './data-access/roadmap/roadmap-data.port';
import { provideSessionRole } from './data-access/session/roadmap-role.testing';
import { ROADMAP_ROUTES } from './roadmap.routes';
import { GraphEditorPageComponent } from './pages/graph-editor-page/graph-editor-page.component';
import { emptyRequirementDraft } from './domain/requirement-picker';

@Component({ template: '' })
class CoursesStub {}

describe('ROADMAP_ROUTES', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter(ROADMAP_ROUTES),
        provideSessionRole('teacher'),
      ],
    });
  });

  it('redirects the feature root to the home of the current role', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/');
    expect(TestBed.inject(Router).url).toBe('/teacher');
  });

  it('sends unknown paths (like the old /login) to the home of the current role', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/login');
    expect(TestBed.inject(Router).url).toBe('/teacher');
  });

  it.each([
    ['/teacher/build/test-cohort', '/teacher/course/test-cohort/map'],
    ['/teacher/section/test-cohort', '/teacher/course/test-cohort/map'],
    ['/teacher/map/test-cohort', '/teacher/course/test-cohort/map'],
    ['/teacher/course/test-cohort', '/teacher/course/test-cohort/map'],
    ['/teacher/course/test-cohort/list', '/teacher/course/test-cohort/map'],
    [
      '/teacher/course/test-cohort/graph?roadmap=r2&node=n1',
      '/teacher/course/test-cohort/map?roadmap=r2&node=n1',
    ],
  ])('opens %s on the map of the course (%s)', async (url, target) => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    expect(TestBed.inject(Router).url).toBe(target);
  });

  it.each(['/teacher', '/student', '/badges/test-cohort'])(
    'renders %s with the data ports provided by the route injector',
    async url => {
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(url);
      expect(harness.routeNativeElement?.textContent?.length ?? 0).toBeGreaterThan(0);
      expect(() => TestBed.inject(RoadmapDataPort)).toThrow();
    },
  );
});

describe('ROADMAP_ROUTES for a student', () => {
  it.each(['/', '/student/avatar'])(
    'sends %s straight to Courses, not to a blank screen',
    async url => {
      TestBed.configureTestingModule({
        providers: [
          provideSpanishI18n(),
          provideRouter([{ path: 'courses', component: CoursesStub }, ...ROADMAP_ROUTES]),
          provideSessionRole('student'),
        ],
      });
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(url);

      expect(TestBed.inject(Router).url).toBe('/courses');
    },
  );
});

describe('ROADMAP_ROUTES teacher subtree guard', () => {
  const tokenStore = fakeTokenStore();
  const TEACHER_PATHS = [
    'teacher',
    'teacher/course/:id/requirements',
    'teacher/course/:id',
    'teacher/progress/:id',
  ];

  const teacherRoutes = (): Route[] => {
    const shell = ROADMAP_ROUTES.find(route => route.path === '' && route.children);
    return TEACHER_PATHS.map(path => {
      const route = shell?.children?.find(candidate => candidate.path === path);
      if (!route) throw new Error(`Missing roadmap route ${path}`);
      return route;
    });
  };

  beforeEach(() => {
    tokenStore.authenticated.set(true);
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: TokenStoreService, useValue: tokenStore }],
    });
  });

  it('puts a single canMatch on every teacher route', () => {
    for (const route of teacherRoutes()) expect(route.canMatch).toHaveLength(1);
  });

  it('sends a student away from the builder to the dashboard', () => {
    tokenStore.role.set('STUDENT');
    for (const route of teacherRoutes()) {
      const result = runCanMatchGuard(route.canMatch?.[0]);
      expect(result).toBeInstanceOf(UrlTree);
      expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/dashboard');
    }
  });

  it.each(['PROFESSOR', 'GESTOR', 'ADMIN'] as const)('lets a %s into the builder', role => {
    tokenStore.role.set(role);
    for (const route of teacherRoutes()) expect(runCanMatchGuard(route.canMatch?.[0])).toBe(true);
  });

  it('lets an anonymous visitor through so the shell keeps the deep link', () => {
    tokenStore.authenticated.set(false);
    for (const route of teacherRoutes()) expect(runCanMatchGuard(route.canMatch?.[0])).toBe(true);
  });
});

describe('ROADMAP_ROUTES 3D views', () => {
  const shellChildren = (): Route[] =>
    ROADMAP_ROUTES.find(route => route.path === '' && route.children)?.children ?? [];
  const desktopOnlyGroup = (): Route | undefined =>
    shellChildren().find(route => route.component === DesktopOnlyOutletComponent);

  it('keeps the archipelago and the islands behind the desktop-only outlet', () => {
    expect(desktopOnlyGroup()?.children?.map(route => route.path)).toEqual([
      'play/:id',
      'play/:id/:sectionId',
      'student/play/:sectionId',
    ]);
  });

  it('leaves the notice to the roadmap shell, so it does not show twice', () => {
    expect(desktopOnlyGroup()?.data).toEqual({ gateInParent: true });
  });

  it('leaves the screens without a 3D view out of the group', () => {
    const paths = shellChildren().map(route => route.path);

    expect(paths).toContain('student/inventory');
    expect(paths).toContain('badges/:id');
  });
});

describe('course map routing', () => {
  it('mounts the graph editor with the unsaved changes guard and redirects the legacy graph path', async () => {
    const shell = ROADMAP_ROUTES.find(route => route.path === '' && route.children);
    const course = shell?.children?.find(route => route.path === 'teacher/course/:id');
    const map = course?.children?.find(route => route.path === 'map');
    const graph = course?.children?.find(route => route.path === 'graph');
    const { GraphEditorPageComponent } =
      await import('./pages/graph-editor-page/graph-editor-page.component');
    expect(map?.canDeactivate).toEqual([unsavedChangesGuard]);
    expect(map?.runGuardsAndResolvers).toBe('paramsOrQueryParamsChange');
    expect(await map?.loadComponent?.()).toBe(GraphEditorPageComponent);
    expect(graph?.redirectTo).toBe('map');
    expect(graph?.pathMatch).toBe('full');
  });

  describe('titles of the course builder tabs', () => {
    const tabTitle = (path: string, query: Record<string, string>): string => {
      TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
      const shell = ROADMAP_ROUTES.find(route => route.path === '' && route.children);
      const course = shell?.children?.find(route => route.path === 'teacher/course/:id');
      const title = course?.children?.find(route => route.path === path)
        ?.title as ResolveFn<string>;
      const route = { queryParamMap: convertToParamMap(query) } as ActivatedRouteSnapshot;
      return TestBed.runInInjectionContext(() => title(route, {} as RouterStateSnapshot)) as string;
    };

    it.each([
      ['map', 'Mapa de aprendizaje'],
      ['roadmaps', 'Mapas del curso'],
      ['badges', 'Insignias'],
    ])('names the %s tab in the breadcrumb', (path, label) => {
      expect(tabTitle(path, {})).toBe(label);
    });

    it.each(['map', 'roadmaps', 'badges'])(
      'names the chest, not the %s tab, while the chest is open',
      path => {
        expect(tabTitle(path, { tab: 'cofre' })).toBe('Cofre del tesoro');
      },
    );
  });
});

describe('map unsaved changes guard', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideRouter([])] }));

  it.each(['clean', 'dirty', 'saving', 'error'] as const)(
    'delegates navigation for a %s rule',
    async state => {
      const drafts = signal(new Map(state === 'clean' ? [] : [['node', emptyRequirementDraft()]]));
      const page = Object.create(GraphEditorPageComponent.prototype) as GraphEditorPageComponent;
      Object.assign(page, {
        drafts,
        stashes: signal(new Map()),
        confirmLeave: signal(false),
        saveState: signal(state === 'clean' || state === 'dirty' ? 'idle' : state),
      });
      const decision = TestBed.runInInjectionContext(() =>
        unsavedChangesGuard(
          page,
          {} as ActivatedRouteSnapshot,
          {} as RouterStateSnapshot,
          { url: '/courses' } as RouterStateSnapshot,
        ),
      );
      if (state === 'clean') {
        expect(decision).toBe(true);
      } else {
        expect(page.confirmLeave()).toBe(true);
        page.resolveLeave(false);
        expect(await decision).toBe(false);
        expect(drafts().size).toBe(1);
      }
    },
  );
});

@Component({ template: '' })
class BackpackStub {}

describe('ROADMAP_ROUTES old inventory', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([
          {
            path: 'o/:slug',
            children: [
              { path: 'roadmap', children: ROADMAP_ROUTES },
              { path: 'accounting/inventory', component: BackpackStub },
            ],
          },
          { path: 'roadmap', children: ROADMAP_ROUTES },
          { path: 'accounting/inventory', component: BackpackStub },
        ]),
        provideSessionRole('student'),
      ],
    });
  });

  it.each([
    ['/o/tup/roadmap/student/inventory?course=c-1', '/o/tup/accounting/inventory?course=c-1'],
    ['/roadmap/student/inventory?course=c-1', '/accounting/inventory?course=c-1'],
  ])('sends %s to the Economy backpack of the same organization', async (url, target) => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    expect(TestBed.inject(Router).url).toBe(target);
  });
});
