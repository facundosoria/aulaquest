import {
  Component,
  EnvironmentInjector,
  createEnvironmentInjector,
  inject,
  runInInjectionContext,
} from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';

import { I18nPort } from '../../i18n';
import { provideFakeI18n } from '../../i18n/i18n-testing';
import { Role } from '../../models/auth.model';
import { PermissionsService } from '../../services/permissions.service';
import { TokenStoreService } from '../../services/token-store.service';
import { BreadcrumbService } from './breadcrumb.service';
import { NavigationHistoryService } from '../navigation/navigation-history.service';

@Component({ template: '' })
class PageStub {}

describe('BreadcrumbService', () => {
  const setup = (): { service: BreadcrumbService; router: Router } => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'courses',
            children: [
              { path: '', component: PageStub, title: 'Mis cursos' },
              { path: ':id/settings', component: PageStub, title: 'Ajustes' },
            ],
          },
          { path: 'other', component: PageStub },
          {
            path: 'challenges/:id/edit',
            title: 'Challenge editor',
            children: [{ path: '', component: PageStub, title: 'Edit challenge' }],
          },
          // Titled like the home crumb, as the real route is.
          { path: 'dashboard', component: PageStub, title: 'Inicio' },
        ]),
        provideFakeI18n({
          'navbar.items.courses': 'Cursos',
          'navbar.items.dashboard': 'Inicio',
        }),
      ],
    });
    return { service: TestBed.inject(BreadcrumbService), router: TestBed.inject(Router) };
  };

  it('starts with the shell section and adds the titled routes after it', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/courses/7/settings');

    expect(service.items().map(item => item.label)).toEqual(['Inicio', 'Ajustes']);
  });

  it('uses the entry screen as the challenge parent, preserving its filters', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/courses/7/settings?tab=rules#items');
    TestBed.tick();
    TestBed.inject(NavigationHistoryService).rememberLabel(router.url, 'Ajustes', service.trail());
    await router.navigateByUrl('/challenges/c/edit');
    TestBed.tick();
    expect(service.parent()).toEqual({
      label: 'Ajustes',
      path: '/courses/7/settings?tab=rules#items',
    });
    expect(service.trail().at(-1)?.label).toBe('Edit challenge');
  });

  it('never offers the challenge editor itself as its parent on direct entry', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/challenges/c/edit');
    TestBed.tick();
    expect(service.parent()?.path).not.toBe('/challenges/c/edit');
    expect(service.trail().filter(crumb => crumb.path === '/challenges/c/edit')).toHaveLength(1);
  });

  it('does not repeat a title already said by the section', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/courses');

    expect(service.items().map(item => item.label)).toEqual(['Inicio']);
  });

  it('is empty on the role home, which the home crumb already names', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/dashboard');

    expect(service.items()).toEqual([]);
  });

  it('is empty on a route with no section and no title', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/other');

    expect(service.items()).toEqual([]);
  });

  it('translates a route title again when the language changes', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'other',
            component: PageStub,
            title: (): string => inject(I18nPort).t('navbar.items.courses'),
          },
        ]),
        provideFakeI18n({
          'navbar.items.courses': 'Cursos',
          'navbar.items.dashboard': 'Inicio',
        }),
      ],
    });
    const service = TestBed.inject(BreadcrumbService);
    await TestBed.inject(Router).navigateByUrl('/other');
    expect(service.items().map(item => item.label)).toEqual(['Cursos']);

    const i18n = TestBed.inject(I18nPort);
    vi.spyOn(i18n, 't').mockReturnValue('Courses');
    await i18n.setLang('en');

    expect(service.items().map(item => item.label)).toEqual(['Courses']);
  });

  it('gives the crumb before the current page as the parent, and none on a section home', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/courses/7/settings');
    // The student's Inicio is its home: the crumb leads there.
    expect(service.parent()).toEqual({ label: 'Inicio', path: '/dashboard' });

    await router.navigateByUrl('/dashboard');
    expect(service.parent()).toBeNull();
  });

  it('appends the crumbs a page binds after the route ones', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/courses');
    TestBed.runInInjectionContext(() =>
      service.bindPageCrumbs(() => [{ label: 'Programación IV' }]),
    );
    expect(service.items().at(-1)?.label).toBe('Programación IV');
  });

  it('keeps the shell section ahead of crumbs bound before the route ones', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/courses/7/settings');
    TestBed.runInInjectionContext(() =>
      service.bindPageCrumbs(() => [{ label: 'Programación IV' }], 'before'),
    );

    expect(service.items().map(item => item.label)).toEqual([
      'Inicio',
      'Programación IV',
      'Ajustes',
    ]);
  });

  it('does not repeat the section title when route and section share the same title with leading crumbs', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'courses',
            title: 'Cursos',
            children: [{ path: ':id/settings', component: PageStub, title: 'Ajustes' }],
          },
        ]),
        provideFakeI18n({
          'navbar.items.courses': 'Cursos',
          'navbar.items.dashboard': 'Inicio',
        }),
      ],
    });
    const service = TestBed.inject(BreadcrumbService);
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/courses/7/settings');
    TestBed.runInInjectionContext(() =>
      service.bindPageCrumbs(() => [{ label: 'Comisión 101' }], 'before'),
    );

    expect(service.items().map(item => item.label)).toEqual(['Inicio', 'Comisión 101', 'Ajustes']);
  });

  it('replaces the shell section with the crumbs a page binds for the section', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/courses/7/settings');
    TestBed.runInInjectionContext(() =>
      service.bindPageCrumbs(() => [{ label: 'Programación IV' }], 'section'),
    );

    expect(service.items().map(item => item.label)).toEqual(['Programación IV', 'Ajustes']);
  });

  it('brings the shell section back when the page that replaced it is destroyed', async () => {
    const { service, router } = setup();
    await router.navigateByUrl('/courses/7/settings');
    const host = TestBed.inject(EnvironmentInjector);
    const page = createEnvironmentInjector([], host);
    runInInjectionContext(page, () =>
      service.bindPageCrumbs(() => [{ label: 'Programación IV' }], 'section'),
    );
    expect(service.items().map(item => item.label)).toEqual(['Programación IV', 'Ajustes']);

    page.destroy();

    expect(service.items().map(item => item.label)).toEqual(['Inicio', 'Ajustes']);
  });

  describe('route titled like the shell section', () => {
    const titled = (): { service: BreadcrumbService; router: Router } => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter([
            {
              path: 'courses',
              title: 'Cursos',
              children: [{ path: ':id/settings', component: PageStub, title: 'Ajustes' }],
            },
          ]),
          provideFakeI18n({
            'navbar.items.courses': 'Cursos',
            'navbar.items.dashboard': 'Inicio',
          }),
        ],
      });
      return { service: TestBed.inject(BreadcrumbService), router: TestBed.inject(Router) };
    };

    it('is dropped when a page replaced the section, so it does not come back after the page crumbs', async () => {
      const { service, router } = titled();
      await router.navigateByUrl('/courses/7/settings');
      TestBed.runInInjectionContext(() =>
        service.bindPageCrumbs(
          () => [{ label: 'Cursos' }, { label: 'Programación IV' }],
          'section',
        ),
      );

      expect(service.items().map(item => item.label)).toEqual([
        'Cursos',
        'Programación IV',
        'Ajustes',
      ]);
    });

    it('is dropped only once, so a later route crumb with the same title stays', async () => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter([
            {
              path: 'courses',
              title: 'Cursos',
              children: [
                {
                  path: ':id',
                  title: 'Detalle',
                  children: [{ path: 'settings', component: PageStub, title: 'Cursos' }],
                },
              ],
            },
          ]),
          provideFakeI18n({
            'navbar.items.courses': 'Cursos',
            'navbar.items.dashboard': 'Inicio',
          }),
        ],
      });
      const service = TestBed.inject(BreadcrumbService);
      await TestBed.inject(Router).navigateByUrl('/courses/7/settings');
      TestBed.runInInjectionContext(() =>
        service.bindPageCrumbs(() => [{ label: 'Programación IV' }], 'section'),
      );

      expect(service.items().map(item => item.label)).toEqual([
        'Programación IV',
        'Detalle',
        'Cursos',
      ]);
    });

    it('is dropped together with the child routes that inherit its title', async () => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter([
            {
              path: 'courses',
              title: 'Cursos',
              children: [{ path: ':id/settings', component: PageStub }],
            },
          ]),
          provideFakeI18n({
            'navbar.items.courses': 'Cursos',
            'navbar.items.dashboard': 'Inicio',
          }),
        ],
      });
      const service = TestBed.inject(BreadcrumbService);
      await TestBed.inject(Router).navigateByUrl('/courses/7/settings');
      TestBed.runInInjectionContext(() =>
        service.bindPageCrumbs(
          () => [{ label: 'Cursos' }, { label: 'Programación IV' }],
          'section',
        ),
      );

      expect(service.items().map(item => item.label)).toEqual(['Cursos', 'Programación IV']);
    });

    it('is absorbed by the section when no page replaced it', async () => {
      const { service, router } = titled();
      await router.navigateByUrl('/courses/7/settings');

      expect(service.items().map(item => item.label)).toEqual(['Inicio', 'Ajustes']);
    });

    it('is dropped after the crumbs a page binds before the routes, so the section is said once', async () => {
      const { service, router } = titled();
      await router.navigateByUrl('/courses/7/settings');
      TestBed.runInInjectionContext(() =>
        service.bindPageCrumbs(() => [{ label: 'Programación IV' }], 'before'),
      );

      expect(service.items().map(item => item.label)).toEqual([
        'Inicio',
        'Programación IV',
        'Ajustes',
      ]);
    });

    it('is dropped from the course market trail, under the course the course layout binds', async () => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter([
            {
              path: 'courses',
              title: 'Cursos',
              children: [
                {
                  path: ':id',
                  component: PageStub,
                  children: [
                    {
                      path: 'market',
                      title: 'Mercado',
                      children: [
                        { path: 'catalog', component: PageStub },
                        { path: 'goals/:goalId', component: PageStub, title: 'Meta' },
                      ],
                    },
                  ],
                },
              ],
            },
          ]),
          provideFakeI18n({
            'navbar.items.courses': 'Cursos',
            'navbar.items.dashboard': 'Inicio',
          }),
        ],
      });
      const service = TestBed.inject(BreadcrumbService);
      const router = TestBed.inject(Router);
      TestBed.runInInjectionContext(() =>
        service.bindPageCrumbs(() => [{ label: 'Programación IV' }], 'before'),
      );

      await router.navigateByUrl('/courses/7/market/catalog');
      expect(service.items().map(item => item.label)).toEqual([
        'Inicio',
        'Programación IV',
        'Mercado',
      ]);

      await router.navigateByUrl('/courses/7/market/goals/9');
      expect(service.items().map(item => item.label)).toEqual([
        'Inicio',
        'Programación IV',
        'Mercado',
        'Meta',
      ]);
    });
  });

  describe('parent crumb named by the page', () => {
    const grouped = (): { service: BreadcrumbService; router: Router } => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter([
            {
              path: 'area',
              children: [
                {
                  path: '',
                  title: 'Grupo',
                  data: { breadcrumbPath: '/area/lista' },
                  children: [
                    { path: 'lista', component: PageStub, title: 'Grupo' },
                    { path: 'detalle', component: PageStub, title: 'Detalle' },
                  ],
                },
              ],
            },
            { path: 'solo', component: PageStub, title: 'Solo' },
            { path: 'courses/:id/general', component: PageStub },
          ]),
          provideFakeI18n({}),
        ],
      });
      return { service: TestBed.inject(BreadcrumbService), router: TestBed.inject(Router) };
    };

    it('replaces the route crumb above the page and sends the click to its path', async () => {
      const { service, router } = grouped();
      await router.navigateByUrl('/area/detalle');
      TestBed.runInInjectionContext(() =>
        service.bindParentCrumb(() => ({ label: 'Programación IV', path: '/courses/7/general' })),
      );

      expect(service.items().map(item => item.label)).toEqual(['Programación IV', 'Detalle']);

      service.go(service.items()[0]);
      await vi.waitFor(() => expect(router.url).toBe('/courses/7/general'));
    });

    it('replaces the route crumb above the page with multiple crumbs when an array is provided', async () => {
      const { service, router } = grouped();
      await router.navigateByUrl('/area/detalle');
      TestBed.runInInjectionContext(() =>
        service.bindParentCrumb(() => [
          { label: 'Cursos', path: '/courses' },
          { label: 'Programación IV', path: '/courses/7/general' },
        ]),
      );

      expect(service.items().map(item => item.label)).toEqual([
        'Cursos',
        'Programación IV',
        'Detalle',
      ]);
      expect(service.parent()).toEqual({ label: 'Programación IV', path: '/courses/7/general' });

      service.go(service.items()[1]);
      await vi.waitFor(() => expect(router.url).toBe('/courses/7/general'));
    });

    it('keeps the route crumb while the page does not know its parent yet', async () => {
      const { service, router } = grouped();
      await router.navigateByUrl('/area/detalle');
      TestBed.runInInjectionContext(() => service.bindParentCrumb(() => null));

      expect(service.items().map(item => item.label)).toEqual(['Grupo', 'Detalle']);
    });

    it('goes ahead of the page when it has no route crumb above it', async () => {
      const { service, router } = grouped();
      await router.navigateByUrl('/solo');
      TestBed.runInInjectionContext(() =>
        service.bindParentCrumb(() => ({ label: 'Programación IV', path: '/courses/7/general' })),
      );

      expect(service.items().map(item => item.label)).toEqual(['Programación IV', 'Solo']);
    });

    it('brings the route crumb back when the page that named its parent is destroyed', async () => {
      const { service, router } = grouped();
      await router.navigateByUrl('/area/detalle');
      const page = createEnvironmentInjector([], TestBed.inject(EnvironmentInjector));
      runInInjectionContext(page, () =>
        service.bindParentCrumb(() => ({ label: 'Programación IV', path: '/courses/7/general' })),
      );
      expect(service.items().map(item => item.label)).toEqual(['Programación IV', 'Detalle']);

      page.destroy();

      expect(service.items().map(item => item.label)).toEqual(['Grupo', 'Detalle']);
    });

    it('does nothing on a route with no crumbs at all', async () => {
      const { service, router } = setup();
      await router.navigateByUrl('/other');
      TestBed.runInInjectionContext(() =>
        service.bindParentCrumb(() => ({ label: 'Programación IV', path: '/courses/7/general' })),
      );

      expect(service.items()).toEqual([]);
    });
  });

  it('leaves out the routes above one that starts the trail, which belong to its URL only', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'area',
            title: 'Area',
            children: [
              {
                path: 'sub',
                title: 'Sub',
                children: [
                  {
                    path: '',
                    title: 'Grupo',
                    data: { breadcrumbRoot: true },
                    children: [{ path: 'detalle', component: PageStub, title: 'Detalle' }],
                  },
                ],
              },
            ],
          },
        ]),
        provideFakeI18n({}),
      ],
    });
    const service = TestBed.inject(BreadcrumbService);
    await TestBed.inject(Router).navigateByUrl('/area/sub/detalle');

    expect(service.items().map(item => item.label)).toEqual(['Grupo', 'Detalle']);
  });

  it('starts the trail at its route also when a group above it stays out of the trail', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'area',
            title: 'Area',
            data: { breadcrumbHidden: true },
            children: [
              {
                path: 'sub',
                title: 'Sub',
                children: [
                  {
                    path: '',
                    title: 'Grupo',
                    data: { breadcrumbRoot: true },
                    children: [{ path: 'detalle', component: PageStub, title: 'Detalle' }],
                  },
                ],
              },
            ],
          },
        ]),
        provideFakeI18n({}),
      ],
    });
    const service = TestBed.inject(BreadcrumbService);
    await TestBed.inject(Router).navigateByUrl('/area/sub/detalle');

    expect(service.items().map(item => item.label)).toEqual(['Grupo', 'Detalle']);
  });

  it('sends the crumb of a grouping route to its breadcrumbPath, not to its own URL', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'area',
            children: [
              {
                path: '',
                title: 'Grupo',
                data: { breadcrumbPath: '/area/lista' },
                children: [
                  { path: 'lista', component: PageStub, title: 'Grupo' },
                  { path: 'detalle', component: PageStub, title: 'Detalle' },
                ],
              },
            ],
          },
        ]),
        provideFakeI18n({}),
      ],
    });
    const service = TestBed.inject(BreadcrumbService);
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/area/detalle');

    expect(service.items().map(item => item.label)).toEqual(['Grupo', 'Detalle']);

    service.go(service.items()[0]);
    await vi.waitFor(() => expect(router.url).toBe('/area/lista'));
  });

  it('leaves a grouping route out of the trail when it is marked breadcrumbHidden', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'area',
            children: [
              {
                path: '',
                title: 'Grupo',
                data: { breadcrumbHidden: true },
                children: [{ path: 'detalle', component: PageStub, title: 'Detalle' }],
              },
            ],
          },
        ]),
        provideFakeI18n({}),
      ],
    });
    const service = TestBed.inject(BreadcrumbService);
    await TestBed.inject(Router).navigateByUrl('/area/detalle');

    expect(service.items().map(item => item.label)).toEqual(['Detalle']);
  });

  it('builds the breadcrumbPath of a grouping route from the route when it is a function', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'area',
            children: [
              {
                path: '',
                title: 'Grupo',
                data: {
                  breadcrumbPath: (route: ActivatedRouteSnapshot): string =>
                    `/area/lista?curso=${route.firstChild?.paramMap.get('id') ?? ''}`,
                },
                children: [
                  { path: 'lista', component: PageStub, title: 'Grupo' },
                  { path: ':id/detalle', component: PageStub, title: 'Detalle' },
                ],
              },
            ],
          },
        ]),
        provideFakeI18n({}),
      ],
    });
    const service = TestBed.inject(BreadcrumbService);
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/area/7/detalle');

    service.go(service.items()[0]);
    await vi.waitFor(() => expect(router.url).toBe('/area/lista?curso=7'));
  });

  it.each<[Role, string[]]>([
    ['ADMIN', ['Monitoreo', 'Monitor de datos']],
    ['PROFESSOR', ['Monitor de datos']],
  ])('takes the section from the menu of the %s session', async (role, expected) => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'admin/ingestion',
            component: PageStub,
            title: 'Monitor de datos',
          },
        ]),
        provideFakeI18n({ 'admin.backoffice.groups.monitoring': 'Monitoreo' }),
        {
          provide: TokenStoreService,
          useValue: {
            roles: (): Role[] => [role],
            hasAnyRole: (allowed: readonly Role[]): boolean => allowed.includes(role),
            // An organization session: platform sessions (null) get the platform menu instead.
            organizationId: (): string | null => 'org-1',
          },
        },
      ],
    });
    const service = TestBed.inject(BreadcrumbService);
    await TestBed.inject(Router).navigateByUrl('/admin/ingestion');

    expect(service.items().map(item => item.label)).toEqual(expected);
  });

  it('keeps organization Backoffice breadcrumb destinations inside the slug route', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'o/:slug/admin/users',
            children: [
              { path: '', component: PageStub, title: 'Usuarios' },
              { path: 'new', component: PageStub, title: 'Nuevo usuario' },
            ],
          },
        ]),
        provideFakeI18n({}),
        { provide: TokenStoreService, useValue: { roles: (): Role[] => ['ADMIN'] } },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
      ],
    });
    const service = TestBed.inject(BreadcrumbService);
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/o/acme/admin/users/new');

    expect(service.items().map(item => item.label)).toEqual([
      'admin.backoffice.groups.accounts',
      'Nuevo usuario',
    ]);

    service.go(service.items()[0]);
    await vi.waitFor(() => expect(router.url).toBe('/o/acme/admin/users'));
  });

  it('uses platform navigation rather than the global-role menu under /platform', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'platform/accounts', component: PageStub, title: 'Cuentas de plataforma' },
        ]),
        provideFakeI18n({
          'organization.platform.navigation.accounts': 'Cuentas',
        }),
        { provide: TokenStoreService, useValue: { roles: (): Role[] => [] } },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
      ],
    });
    const service = TestBed.inject(BreadcrumbService);
    await TestBed.inject(Router).navigateByUrl('/platform/accounts');

    expect(service.items().map(item => item.label)).toEqual(['Cuentas', 'Cuentas de plataforma']);
  });
});
