import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Route, Router, provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../core/i18n/i18n-testing';
import { BreadcrumbService } from '../../core/layout/breadcrumb/breadcrumb.service';
import { PermissionsService } from '../../core/services/permissions.service';
import { TokenStoreService } from '../../core/services/token-store.service';
import { CHALLENGES_ROUTES } from './challenges.routes';

@Component({ selector: 'app-challenges-crumb-stub', template: '' })
class ScreenStub {}

/** The real route tree, lazy groups included, with every screen swapped for an empty stub. */
const withStubScreens = async (routes: readonly Route[]): Promise<Route[]> =>
  Promise.all(
    routes.map(async route => {
      const lazy = route.loadChildren ? ((await route.loadChildren()) as Route[]) : [];
      const children = [...(route.children ?? []), ...lazy];
      const { title, data, path, pathMatch, redirectTo } = route;
      const base: Route = { title, data, path, pathMatch, redirectTo };
      if (children.length) return { ...base, children: await withStubScreens(children) };
      return redirectTo ? base : { ...base, component: ScreenStub };
    }),
  );

describe('breadcrumb of the challenge screens', () => {
  it('never shows "Desafíos", also on the lazy practical group that inherits its title', async () => {
    const children = await withStubScreens(CHALLENGES_ROUTES);
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([{ path: 'challenges', children }]),
        { provide: PermissionsService, useValue: { can: () => true } },
        {
          provide: TokenStoreService,
          useValue: { roles: () => ['PROFESSOR'], hasAnyRole: () => true },
        },
      ],
    });
    const router = TestBed.inject(Router);
    const breadcrumbs = TestBed.inject(BreadcrumbService);
    const seen: Record<string, string[]> = {};

    for (const url of [
      '/challenges/practical/setup/x',
      '/challenges/practical/edit/x',
      '/challenges/theoretical/history/x',
    ]) {
      await router.navigateByUrl(url);
      seen[url] = breadcrumbs.items().map(item => item.label);
    }

    expect(Object.values(seen).flat()).not.toContain('Desafíos');
    expect(seen['/challenges/practical/setup/x']).toEqual(['Configuración del práctico']);
    expect(seen['/challenges/practical/edit/x']).toEqual(['Edición de desafío']);
  }, 120_000);
});
