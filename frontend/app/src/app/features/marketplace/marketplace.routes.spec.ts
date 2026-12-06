import { provideSpanishI18n } from '../../core/i18n/i18n-testing';
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  Route,
  Router,
  Routes,
  provideRouter,
  withComponentInputBinding,
} from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Observable, of } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { unsavedChangesGuard } from '../../core/guards/unsaved-changes.guard';
import { BreadcrumbService } from '../../core/layout/breadcrumb/breadcrumb.service';
import { Role } from '../../core/models/auth.model';
import { TokenStoreService } from '../../core/services/token-store.service';
import { CohortContextFacade } from '../courses/data-access/cohort-context.facade';
import { CohortMembershipService } from '../courses/data-access/cohort-membership.service';
import { cohortProfessorGuard } from '../courses/data-access/cohort-professor.guard';
import { MembershipRole } from '../courses/data-access/course-cohort.models';
import { CoursesService } from '../courses/data-access/courses.service';
import { COURSES_ROUTES } from '../courses/courses.routes';
import { CatalogSummaryService } from './data-access/catalog-summary.service';
import { DEFAULT_HEADING } from './pages/catalog-manage-list-page/catalog-manage-list-page.component';
import { MANAGE_COURSE_ROUTES, MARKETPLACE_ROUTES } from './marketplace.routes';

@Component({ standalone: true, template: '' })
class Blank {}

function blankRoutes(routes: Routes): Routes {
  return routes.map(route => ({
    ...route,
    ...(route.component || route.loadComponent
      ? { component: Blank, loadComponent: undefined }
      : {}),
    ...(route.children ? { children: blankRoutes(route.children) } : {}),
  }));
}

/** Only the slice of TokenStoreService permissionGuard and PermissionsService read. */
interface TokenStoreStub {
  isAuthenticated: () => boolean;
  roles: () => Role[];
  isAdmin: () => boolean;
  hasAnyRole: (allowed: Role[]) => boolean;
  organizationId: () => string | null;
}

function stubStore(roles: Role[]): TokenStoreStub {
  return {
    isAuthenticated: () => true,
    roles: () => roles,
    isAdmin: () => roles.includes('ADMIN'),
    hasAnyRole: (allowed: Role[]) => roles.some(role => allowed.includes(role)),
    // An organization session: a platform one (null) is denied every organization capability.
    organizationId: () => 'org-1',
  };
}

/** Config path of the screen on display, joined from the routes it hangs from. */
function screenPath(router: Router): string {
  const parts: string[] = [];
  let node = router.routerState.snapshot.root.firstChild?.firstChild ?? null;
  for (; node; node = node.firstChild) {
    if (node.routeConfig?.path) parts.push(node.routeConfig.path);
  }
  return parts.join('/');
}

/** The real `market` route of the course shell, exactly as COURSES_ROUTES declares it. */
function courseMarketRoute(): Route {
  const cohortShell = COURSES_ROUTES.find(route => route.path === ':cohortId');
  // The student's market comes first; the professor's is the one that lazy-loads MANAGE_COURSE_ROUTES.
  const market = cohortShell?.children?.find(
    route => route.path === 'market' && !!route.loadChildren,
  );
  if (!market) throw new Error('COURSES_ROUTES no longer declares :cohortId/market');
  return market;
}

/**
 * The course shell slice the legacy redirect lands on: the real `market` route (title, guard and
 * `courseId` resolver) with its lazy MANAGE_COURSE_ROUTES loaded eagerly as blank screens.
 */
function courseMarketRoutes(): Routes {
  return [
    { path: 'courses/:cohortId/general', component: Blank },
    {
      path: 'courses/:cohortId',
      children: [
        {
          ...courseMarketRoute(),
          loadChildren: undefined,
          children: blankRoutes(MANAGE_COURSE_ROUTES),
        },
      ],
    },
  ];
}

/** The professor's cohort membership the real cohortProfessorGuard reads. */
interface MembershipStub {
  role: string;
}

function setup(
  roles: Role[],
  membership: MembershipStub = { role: MembershipRole.Professor },
): Router {
  TestBed.configureTestingModule({
    providers: [
      provideSpanishI18n(),
      provideRouter([
        { path: 'dashboard', component: Blank },
        ...courseMarketRoutes(),
        {
          path: 'marketplace',
          children: blankRoutes(MARKETPLACE_ROUTES),
        },
        {
          path: 'o/:slug',
          children: [
            ...courseMarketRoutes(),
            { path: 'marketplace', children: blankRoutes(MARKETPLACE_ROUTES) },
          ],
        },
      ]),
      { provide: TokenStoreService, useValue: stubStore(roles) },
      {
        provide: CohortMembershipService,
        useValue: {
          getMembership: (
            cohortId: string,
          ): Observable<{ courseCohortId: string; role: string; canRead: boolean }> =>
            of({ courseCohortId: cohortId, role: membership.role, canRead: true }),
        },
      },
      {
        provide: CohortContextFacade,
        useValue: {
          membership: (): null => null,
          hasMembershipErrorFor: (): boolean => false,
          setMembership: (): void => undefined,
          setMembershipFailure: (): void => undefined,
          loadCohort: (): void => undefined,
        },
      },
    ],
  });
  return TestBed.inject(Router);
}

/** The snapshot of the course market route on display. */
function marketSnapshot(router: Router): ActivatedRouteSnapshot | null {
  let node: ActivatedRouteSnapshot | null = router.routerState.snapshot.root;
  while (node && node.routeConfig?.path !== 'market') node = node.firstChild;
  return node;
}

describe('MARKETPLACE_ROUTES · /marketplace entry point', () => {
  it('shows a PROFESSOR the cohort picker, titled as managing vitrinas', async () => {
    const router = setup(['PROFESSOR']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/marketplace');

    expect(router.url).toBe('/marketplace');
    const matched = router.routerState.snapshot.root.firstChild?.firstChild;
    expect(matched?.routeConfig?.canMatch?.length).toBe(1);
    expect(matched?.data['heading']).toBe(DEFAULT_HEADING);
  });

  it.each<Role>(['STUDENT', 'GESTOR', 'ADMIN'])(
    'gives %s the course picker in enter mode, without redirecting',
    async role => {
      const router = setup([role]);
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl('/marketplace');

      expect(router.url).toBe('/marketplace');
      const matched = router.routerState.snapshot.root.firstChild?.firstChild;
      expect(matched?.routeConfig?.path).toBe('');
      expect(matched?.routeConfig?.canMatch).toBeUndefined();
      expect(matched?.data['mode']).toBe('enter');
    },
  );
});

describe('MARKETPLACE_ROUTES · manage cohort-picker route', () => {
  it('matches /marketplace/manage for a PROFESSOR', async () => {
    const router = setup(['PROFESSOR']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/marketplace/manage');

    expect(router.url).toBe('/marketplace/manage');
    const matched = screenPath(router);
    expect(matched).toBe('manage');
  });

  it('redirects a STUDENT away from /marketplace/manage', async () => {
    const router = setup(['STUDENT']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/marketplace/manage');

    expect(router.url).toBe('/dashboard');
  });

  it('redirects a GESTOR away from /marketplace/manage', async () => {
    const router = setup(['GESTOR']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/marketplace/manage');

    expect(router.url).toBe('/dashboard');
  });

  it.each<Role>(['STUDENT', 'GESTOR', 'PROFESSOR'])(
    'redirects /marketplace/manage/:courseId to /courses/:courseId/market for %s',
    async role => {
      const router = setup([role]);
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl('/marketplace/manage/c-1');

      expect(router.url).toBe('/courses/c-1/market');
    },
  );

  it.each([
    ['/marketplace/manage/c-1/publish', '/courses/c-1/market/publish'],
    ['/marketplace/manage/c-1/edit/o-1', '/courses/c-1/market/edit/o-1'],
    ['/marketplace/manage/c-1/sales', '/courses/c-1/market/movements'],
    ['/marketplace/manage/c-1/auctions', '/courses/c-1/market/auctions'],
    ['/marketplace/manage/c-1/auctions/new', '/courses/c-1/market/auctions/new'],
    ['/marketplace/manage/c-1/auctions/a-1', '/courses/c-1/market/auctions/a-1'],
    ['/marketplace/manage/c-1/auctions/a-1/edit', '/courses/c-1/market/auctions/a-1/edit'],
    ['/marketplace/manage/c-1/goals', '/courses/c-1/market/goals'],
    ['/marketplace/manage/c-1/goals/publish', '/courses/c-1/market/goals/publish'],
    ['/marketplace/manage/c-1/goals/g-1', '/courses/c-1/market/goals/g-1'],
    ['/marketplace/manage/42/goals/1/edit', '/courses/42/market/goals/1/edit'],
    ['/marketplace/manage/c-1/chests', '/courses/c-1/market/chests'],
    ['/marketplace/manage/c-1/chests/new', '/courses/c-1/market/chests/new'],
    ['/marketplace/manage/c-1/chests/publish', '/courses/c-1/market/chests/new'],
    ['/marketplace/manage/c-1/chests/ch-1', '/courses/c-1/market/chests/ch-1'],
    ['/marketplace/manage/c-1/chests/ch-1/edit', '/courses/c-1/market/chests/ch-1/edit'],
    [
      '/marketplace/manage/c-1/sales?period=30d&tab=items#summary',
      '/courses/c-1/market/movements?period=30d&tab=items#summary',
    ],
  ])('redirects legacy %s to %s preserving the nested path', async (legacyUrl, redirectedUrl) => {
    const router = setup(['PROFESSOR']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(legacyUrl);

    expect(router.url).toBe(redirectedUrl);
  });

  it('keeps the organization prefix of the legacy URL', async () => {
    const router = setup(['PROFESSOR']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/o/tup/marketplace/course/c-1/goals?returnTo=%2Fx');

    expect(router.url).toBe('/o/tup/courses/c-1/market/goals?returnTo=%2Fx');
  });

  it('redirects /courses/:cohortId/market/chests/publish to /chests/new', async () => {
    const router = setup(['PROFESSOR']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/courses/c-1/market/chests/publish');

    expect(router.url).toBe('/courses/c-1/market/chests/new');
  });

  it.each([
    '/courses/c-1/market/publish',
    '/courses/c-1/market/edit/o-1',
    '/courses/c-1/market/auctions/new',
    '/courses/c-1/market/auctions/a-1/edit',
    '/courses/c-1/market/goals/publish',
    '/courses/c-1/market/goals/g-1/edit',
    '/courses/c-1/market/chests/new',
    '/courses/c-1/market/chests/ch-1/edit',
  ])('protects %s with unsavedChangesGuard', async url => {
    const router = setup(['PROFESSOR']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);

    let leaf = router.routerState.snapshot.root;
    while (leaf.firstChild) leaf = leaf.firstChild;
    expect(leaf.routeConfig?.canDeactivate).toEqual([unsavedChangesGuard]);
  });

  it.each([
    [
      '/courses/c-1/market/auctions/new',
      {
        embedded: true,
        editorKind: 'auction',
        editorTitleKey: 'marketplace.professor.auctions.form.createTitle',
        returnTo: 'auctions',
      },
    ],
    [
      '/courses/c-1/market/goals/publish',
      {
        embedded: true,
        editorKind: 'goal',
        editorTitleKey: 'marketplace.goals.manage.createTitle',
        returnTo: 'goals',
      },
    ],
    [
      '/courses/c-1/market/chests/new',
      {
        embedded: true,
        editorKind: 'chest',
        editorTitleKey: 'marketplace.chests.manage.createTitle',
        returnTo: 'chests',
      },
    ],
  ])('configures embedded create route at %s with drawer data', async (url, expectedData) => {
    const router = setup(['PROFESSOR']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);

    let leaf = router.routerState.snapshot.root;
    while (leaf.firstChild) leaf = leaf.firstChild;
    expect(leaf.data).toEqual(expect.objectContaining(expectedData));
  });

  it.each([
    [
      '/courses/c-1/market/auctions/a-1/edit',
      {
        embedded: true,
        editorTitleKey: 'marketplace.professor.auctions.form.editTitle',
        returnTo: 'auctions',
      },
      { auctionId: 'a-1' },
    ],
    [
      '/courses/c-1/market/goals/g-1/edit',
      {
        embedded: true,
        editorTitleKey: 'marketplace.goals.manage.editTitle',
        returnTo: 'goals',
      },
      { goalId: 'g-1' },
    ],
    [
      '/courses/c-1/market/chests/ch-1/edit',
      {
        embedded: true,
        editorTitleKey: 'marketplace.chests.manage.editTitle',
        returnTo: 'chests',
      },
      { chestId: 'ch-1' },
    ],
  ])(
    'opens the edit route %s in the section drawer, without a kind',
    async (url, expectedData, expectedParams) => {
      const router = setup(['PROFESSOR']);
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(url);

      let leaf = router.routerState.snapshot.root;
      while (leaf.firstChild) leaf = leaf.firstChild;
      expect(leaf.data).toEqual(expect.objectContaining(expectedData));
      expect(leaf.data['editorKind']).toBeUndefined();
      expect(leaf.params).toEqual(expect.objectContaining(expectedParams));
      // The list stays the parent: it hosts the drawer.
      expect(leaf.parent?.routeConfig?.path).toBe('');
    },
  );

  it.each([
    [
      '/courses/c-1/market/auctions/a-1',
      'marketplace.professor.auctions.detail.titleFallback',
      'auctions',
      { auctionId: 'a-1' },
    ],
    [
      '/courses/c-1/market/goals/g-1',
      'marketplace.goals.manage.detail.titleFallback',
      'goals',
      { goalId: 'g-1' },
    ],
    [
      '/courses/c-1/market/chests/ch-1',
      'marketplace.chests.manage.detail.titleFallback',
      'chests',
      { chestId: 'ch-1' },
    ],
  ])(
    'opens the detail route %s in the section drawer, over the list',
    async (url, editorTitleKey, returnTo, expectedParams) => {
      const router = setup(['PROFESSOR']);
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(url);

      let leaf = router.routerState.snapshot.root;
      while (leaf.firstChild) leaf = leaf.firstChild;
      expect(leaf.data).toEqual(
        expect.objectContaining({ embedded: true, editorTitleKey, returnTo }),
      );
      expect(leaf.data['editorKind']).toBeUndefined();
      expect(leaf.params).toEqual(expect.objectContaining(expectedParams));
      expect(leaf.parent?.routeConfig?.path).toBe('');
    },
  );

  it('keeps cohortProfessorGuard on the real course market route', () => {
    expect(courseMarketRoute().canActivate).toContain(cohortProfessorGuard);
  });

  it.each<[string, string]>([
    [MembershipRole.Student, '/courses/c-1/general'],
    [MembershipRole.Professor, '/courses/c-1/market/publish'],
    [MembershipRole.Manager, '/courses/c-1/market/publish'],
    [MembershipRole.ReadOnlyProfessor, '/courses/c-1/market/publish'],
  ])(
    'lets the real cohortProfessorGuard decide where a cohort %s lands after the redirect',
    async (cohortRole, expectedUrl) => {
      const router = setup(['PROFESSOR'], { role: cohortRole });
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl('/marketplace/manage/c-1/publish');

      expect(router.url).toBe(expectedUrl);
    },
  );

  it.each(['/marketplace/manage/c-1', '/marketplace/manage/c-1/goals/g-1/edit'])(
    'hands the cohort id to the market pages as courseId through the real resolver (%s)',
    async legacyUrl => {
      const router = setup(['PROFESSOR']);
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(legacyUrl);

      expect(marketSnapshot(router)?.data['courseId']).toBe('c-1');
    },
  );
});

describe('MARKETPLACE_ROUTES · picker heading through the real router input binding', () => {
  const emptyPage = signal({ content: [], totalElements: 0, totalPages: 0 });
  const idleResource = {
    value: emptyPage.asReadonly(),
    isLoading: signal(false).asReadonly(),
    error: signal(undefined).asReadonly(),
    hasValue: (): boolean => true,
    reload: (): void => undefined,
  };

  let statusArgs: (() => string)[] = [];

  async function headingAt(url: string, roles: Role[]): Promise<string> {
    statusArgs = [];
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter(
          [
            { path: 'dashboard', component: Blank },
            { path: 'marketplace', children: MARKETPLACE_ROUTES },
          ],
          withComponentInputBinding(),
        ),
        { provide: TokenStoreService, useValue: stubStore(roles) },
        {
          provide: CoursesService,
          useValue: {
            getMyCohortsResource: (status: () => string): typeof idleResource => {
              statusArgs.push(status);
              return idleResource;
            },
          },
        },
        {
          provide: CatalogSummaryService,
          useValue: { summaryResource: (): typeof idleResource => idleResource },
        },
      ],
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    return (
      harness.routeNativeElement?.querySelector('generic-title, h1')?.textContent ?? ''
    ).trim();
  }

  it('keeps the "Tienda" heading at /marketplace/manage', async () => {
    expect(await headingAt('/marketplace/manage', ['PROFESSOR'])).toBe('Tienda');
  });

  it('shows the "Tienda" heading at /marketplace for a PROFESSOR', async () => {
    expect(await headingAt('/marketplace', ['PROFESSOR'])).toBe('Tienda');
  });

  it('shows the "Tienda" heading at /marketplace for a STUDENT', async () => {
    expect(await headingAt('/marketplace', ['STUDENT'])).toBe('Tienda');
  });

  it('asks Cursos only for the ACTIVE cohorts of a STUDENT at /marketplace', async () => {
    await headingAt('/marketplace', ['STUDENT']);

    expect(statusArgs.map(status => status())).toEqual(['ACTIVE']);
  });

  it('asks Cursos only for the ACTIVE cohorts of a PROFESSOR at /marketplace', async () => {
    await headingAt('/marketplace', ['PROFESSOR']);

    expect(statusArgs.map(status => status())).toEqual(['ACTIVE']);
  });

  it('asks Cursos for every status for a PROFESSOR at /marketplace/manage', async () => {
    await headingAt('/marketplace/manage', ['PROFESSOR']);

    expect(statusArgs.map(status => status())).toEqual(['ALL']);
  });
});

describe('MARKETPLACE_ROUTES · legacy student course market', () => {
  it.each([
    ['/marketplace/course/c-1', '/courses/c-1/market'],
    ['/marketplace/course/c-1/auctions', '/courses/c-1/market/auctions'],
    ['/marketplace/course/c-1/goals/g-1', '/courses/c-1/market/goals/g-1'],
    ['/marketplace/course/c-1/chests', '/courses/c-1/market/chests'],
    ['/marketplace/course/c-1/orders', '/courses/c-1/market'],
    ['/marketplace/course/c-1/inventory', '/courses/c-1/market'],
    ['/marketplace/course/c-1/goals?tab=open#top', '/courses/c-1/market/goals?tab=open#top'],
  ])('redirects %s to %s inside the course shell', async (legacyUrl, redirectedUrl) => {
    const router = setup(['PROFESSOR']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(legacyUrl);

    expect(router.url).toBe(redirectedUrl);
  });
});

describe('MARKETPLACE_ROUTES · legacy auctions path', () => {
  it('sends /marketplace/auctions to the course picker instead of course-less auctions', async () => {
    const router = setup(['STUDENT']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/marketplace/auctions');

    expect(router.url).toBe('/marketplace');
  });
});

describe('MARKETPLACE_ROUTES · course-scoped offers and inventory', () => {
  it.each(['/marketplace/offers/7', '/marketplace/inventory'])(
    'sends the course-less %s to the course picker',
    async url => {
      const router = setup(['STUDENT']);
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(url);

      expect(router.url).toBe('/marketplace');
    },
  );
});

describe('MARKETPLACE_ROUTES · breadcrumb of the management screens', () => {
  async function trailAt(url: string): Promise<string[]> {
    setup(['PROFESSOR']);
    const crumbs = TestBed.inject(BreadcrumbService);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    return crumbs.items().map(item => item.label);
  }

  it('shows the breadcrumb trail for /marketplace/manage', async () => {
    expect(await trailAt('/marketplace/manage')).toEqual(['Tienda', 'Gestión']);
  });

  it.each([
    ['/marketplace/manage/c-1', ['Mis cursos', 'Economía']],
    ['/marketplace/manage/c-1/publish', ['Mis cursos', 'Economía', 'Publicar ítem']],
    ['/marketplace/manage/c-1/goals', ['Mis cursos', 'Economía', 'Metas colectivas']],
    [
      '/marketplace/manage/c-1/goals/g-1',
      ['Mis cursos', 'Economía', 'Metas colectivas', 'Detalle de la meta'],
    ],
    [
      '/marketplace/manage/c-1/goals/g-1/edit',
      ['Mis cursos', 'Economía', 'Metas colectivas', 'Editar meta colectiva'],
    ],
    ['/marketplace/manage/c-1/sales', ['Mis cursos', 'Economía', 'Movimientos']],
    ['/marketplace/manage/c-1/auctions', ['Mis cursos', 'Economía', 'Subastas']],
    [
      '/marketplace/manage/c-1/auctions/new',
      ['Mis cursos', 'Economía', 'Subastas', 'Nueva subasta'],
    ],
    [
      '/marketplace/manage/c-1/auctions/a-1/edit',
      ['Mis cursos', 'Economía', 'Subastas', 'Editar subasta'],
    ],
    ['/marketplace/manage/c-1/chests', ['Mis cursos', 'Economía', 'Cofres']],
    ['/marketplace/manage/c-1/chests/new', ['Mis cursos', 'Economía', 'Cofres', 'Crear cofre']],
    ['/marketplace/manage/c-1/chests/publish', ['Mis cursos', 'Economía', 'Cofres', 'Crear cofre']],
    [
      '/marketplace/manage/c-1/chests/ch-1',
      ['Mis cursos', 'Economía', 'Cofres', 'Detalle del cofre'],
    ],
    [
      '/marketplace/manage/c-1/chests/ch-1/edit',
      ['Mis cursos', 'Economía', 'Cofres', 'Editar cofre'],
    ],
  ])('shows every level it hangs from after redirecting %s', async (url, expected) => {
    expect(await trailAt(url)).toEqual(expected);
  });
});
