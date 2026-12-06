import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Route, Router, Routes, provideRouter } from '@angular/router';

import { I18nPort } from '../../core/i18n';
import { provideSpanishI18n } from '../../core/i18n/i18n-testing';
import { CHALLENGES_ROUTES } from './challenges.routes';

/** Every route, whichever group it sits in. */
const flat = (routes: readonly Route[]): Route[] =>
  routes.flatMap(route => [route, ...flat(route.children ?? [])]);
const ROUTES = flat(CHALLENGES_ROUTES);

/** Every route of the feature, including the ones behind a lazy `loadChildren`. */
const loadAll = async (routes: readonly Route[]): Promise<Route[]> => {
  const nested = await Promise.all(
    routes.map(async route => {
      const lazy = route.loadChildren ? ((await route.loadChildren()) as Routes) : [];
      return [route, ...(await loadAll([...(route.children ?? []), ...lazy]))];
    }),
  );
  return nested.flat();
};

describe('CHALLENGES_ROUTES titles', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideSpanishI18n()],
    });
  });

  it('sends the bare catalog address to the courses', () => {
    const catalog = ROUTES.find(route => route.path === '' && route.pathMatch === 'full');

    expect(catalog?.redirectTo).toBe('/courses');
    expect(catalog?.component).toBeUndefined();
  });

  it('sends the retired creation, detail and edit addresses back to where they came from', () => {
    const cohort = '3f2b8c1e-5d6a-4e7f-9a0b-1c2d3e4f5a6b';
    const redirectOf = (path: string, queryParams: Record<string, string>): string => {
      const route = ROUTES.find(candidate => candidate.path === path);
      const redirect = route?.redirectTo as (route: Partial<ActivatedRouteSnapshot>) => unknown;
      const tree = TestBed.runInInjectionContext(() => redirect({ queryParams }));
      return TestBed.inject(Router).serializeUrl(tree as ReturnType<Router['parseUrl']>);
    };

    for (const path of ['new', ':challengeId/edit', ':challengeId']) {
      expect(redirectOf(path, { returnUrl: '/courses/x/general#section-1' })).toBe(
        '/courses/x/general#section-1',
      );
      expect(redirectOf(path, { courseCohortId: cohort })).toBe(`/courses/${cohort}/general`);
      expect(redirectOf(path, { returnUrl: 'https://evil.example' })).toBe('/courses');
      expect(redirectOf(path, {})).toBe('/courses');
    }
  });

  it('sends the catalog, library and marketplace addresses to the courses', () => {
    for (const path of ['', 'library', 'marketplace']) {
      const route = ROUTES.find(candidate => candidate.path === path && candidate.redirectTo);

      expect(route?.redirectTo).toBe('/courses');
      expect(route?.pathMatch).toBe('full');
    }
  });

  it('serves no screen on the bare /challenges address, the library or the marketplace', () => {
    const bare = ROUTES.filter(
      route =>
        ['', 'library', 'marketplace'].includes(route.path ?? '') &&
        route.pathMatch === 'full' &&
        (route.component ?? route.loadComponent),
    );

    expect(bare).toEqual([]);
  });

  it('never adds "Desafíos" or a link to /challenges to the breadcrumb', async () => {
    const label = TestBed.inject(I18nPort).t('navbar.items.challenges');
    const titleOf = (route: Route): string | undefined => {
      if (typeof route.title !== 'function') return undefined;
      try {
        return TestBed.runInInjectionContext(() => (route.title as () => string)());
      } catch {
        return undefined;
      }
    };
    const all = await loadAll(CHALLENGES_ROUTES);
    const catalogCrumbs = all.filter(
      route =>
        route.data?.['breadcrumbHidden'] !== true &&
        (route.data?.['breadcrumbPath'] === '/challenges' || titleOf(route) === label),
    );

    expect(label).toBe('Desafíos');
    expect(catalogCrumbs).toEqual([]);
    // The first import of the lazy route files is slow in the test bundle.
  }, 120_000);

  it('offers no placeholder solve screen: students solve from the practical and theoretical flows', () => {
    expect(ROUTES.some(route => route.path === ':challengeId/submit')).toBe(false);
  });

  it('gives every screen a breadcrumb title, its own or the one of the group it hangs from', () => {
    const untitled = (routes: readonly Route[], inherited = false, prefix = ''): string[] =>
      routes.flatMap(route => {
        const path = [prefix, route.path].filter(Boolean).join('/');
        const titled = inherited || route.title !== undefined;
        const own = (route.component || route.loadComponent) && !titled ? [path] : [];
        return [...own, ...untitled(route.children ?? [], titled, path)];
      });

    expect(untitled(CHALLENGES_ROUTES)).toEqual([]);
  });
});
