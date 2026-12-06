import { TestBed } from '@angular/core/testing';
import { Type } from '@angular/core';
import { provideRouter, Route, Router, UrlTree } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { authGuard } from '../../core/auth/auth.guard';
import { AuthService } from '../../core/auth/auth.service';
import { SessionNoticeService } from '../../core/auth/session-notice.service';
import { provideFakeI18n } from '../../core/i18n/i18n-testing';
import { OrganizationContextService } from '../../core/organization/organization-context.service';
import { TokenStoreService } from '../../core/services/token-store.service';

import { AUTH_ROUTES, PLATFORM_AUTH_ROUTES } from './auth.routes';
import { InvitationPageComponent } from './pages/invitation-page/invitation-page.component';
import { rootAuthNamespaceGuard } from '../../core/auth/auth.guard';

afterEach(() => TestBed.resetTestingModule());

/** Finds a route by path, including the ones nested under the shared auth stage. */
function findRoute(routes: Route[], path: string): Route | undefined {
  for (const candidate of routes) {
    if (candidate.path === path) return candidate;
    const nested = candidate.children ? findRoute(candidate.children, path) : undefined;
    if (nested) return nested;
  }
  return undefined;
}

function routeAt(path: string): Route {
  const route = findRoute(AUTH_ROUTES, path);
  if (!route) {
    throw new Error(`Route "${path}" is not defined`);
  }
  return route;
}

describe('AUTH_ROUTES', () => {
  it('registers the invitation magic link as a public route without guards', () => {
    const invitation = routeAt('invitation');

    expect(invitation.canActivate).toBeUndefined();
    expect(invitation.canMatch).toBeUndefined();
  });

  it('lazy loads the invitation acceptance page', async () => {
    const loadComponent = routeAt('invitation').loadComponent;
    if (!loadComponent) {
      throw new Error('invitation is not lazy loaded');
    }

    expect((await loadComponent()) as Type<unknown>).toBe(InvitationPageComponent);
  });

  it('keeps the other public email links unguarded', () => {
    expect(routeAt('activate').canActivate).toBeUndefined();
    expect(routeAt('reset').canActivate).toBeUndefined();
  });

  it('routes an unscoped root login to the platform while preserving its destination', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const router = TestBed.inject(Router);
    const result = TestBed.runInInjectionContext(() =>
      rootAuthNamespaceGuard(
        {} as never,
        {
          url: '/login?campaign=mail&returnUrl=%2Fdashboard%3Ftab%3D1#focus',
        } as never,
      ),
    );

    expect(result).toBeInstanceOf(UrlTree);
    if (!(result instanceof UrlTree)) throw new Error('The root login should redirect');
    const parsed = router.parseUrl(router.serializeUrl(result));
    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'platform',
      'login',
    ]);
    expect(parsed.queryParams['campaign']).toBe('mail');
    expect(parsed.queryParams['returnUrl']).toBe('/dashboard?tab=1');
    expect(parsed.fragment).toBe('focus');
  });

  it('keeps a root login on the platform when its returnUrl is a platform page', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const router = TestBed.inject(Router);
    const result = TestBed.runInInjectionContext(() =>
      rootAuthNamespaceGuard(
        {} as never,
        { url: '/login?returnUrl=%2Fplatform%2Forganizations' } as never,
      ),
    );

    if (!(result instanceof UrlTree)) throw new Error('The root login should redirect');
    expect(router.serializeUrl(result)).toBe(
      '/platform/login?returnUrl=%2Fplatform%2Forganizations',
    );
  });

  it('keeps a root login in the organization named by its returnUrl', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const router = TestBed.inject(Router);
    const result = TestBed.runInInjectionContext(() =>
      rootAuthNamespaceGuard(
        {} as never,
        {
          url: '/login?returnUrl=%2Fo%2Ftup%2Fdashboard%3Ftab%3Dusers#continue',
        } as never,
      ),
    );

    expect(result).toBeInstanceOf(UrlTree);
    if (!(result instanceof UrlTree)) throw new Error('The root login should redirect');
    const parsed = router.parseUrl(router.serializeUrl(result));
    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'o',
      'tup',
      'login',
    ]);
    expect(parsed.queryParams['returnUrl']).toBe('/o/tup/dashboard?tab=users');
    expect(parsed.fragment).toBe('continue');
  });

  it('routes root recovery screens into the platform or returnUrl organization namespace', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const router = TestBed.inject(Router);
    const platformResult = TestBed.runInInjectionContext(() =>
      rootAuthNamespaceGuard({} as never, { url: '/forgot-password?source=login' } as never),
    );
    const organizationResult = TestBed.runInInjectionContext(() =>
      rootAuthNamespaceGuard(
        {} as never,
        {
          url: '/forgot-password?returnUrl=%2Fo%2Futn%2Fdashboard',
        } as never,
      ),
    );

    if (!(platformResult instanceof UrlTree) || !(organizationResult instanceof UrlTree)) {
      throw new Error('Root recovery screens should redirect to an auth namespace');
    }
    expect(
      router
        .parseUrl(router.serializeUrl(platformResult))
        .root.children['primary']?.segments.map(segment => segment.path),
    ).toEqual(['platform', 'forgot-password']);
    expect(
      router
        .parseUrl(router.serializeUrl(organizationResult))
        .root.children['primary']?.segments.map(segment => segment.path),
    ).toEqual(['o', 'utn', 'forgot-password']);
  });

  for (const authenticated of [true, false]) {
    it(`opens password recovery with an ${authenticated ? 'active' : 'absent'} session`, async () => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter([
            { path: 'platform', children: PLATFORM_AUTH_ROUTES },
            { path: 'o/:slug', children: AUTH_ROUTES },
            ...AUTH_ROUTES,
          ]),
          provideFakeI18n(),
          { provide: AuthService, useValue: {} },
          { provide: OrganizationContextService, useValue: { organization: () => null } },
          {
            provide: TokenStoreService,
            useValue: { isAuthenticated: (): boolean => authenticated },
          },
        ],
      });
      const harness = await RouterTestingHarness.create();

      await harness.navigateByUrl('/forgot-password');

      expect(TestBed.inject(Router).url).toBe('/platform/forgot-password');
      expect(harness.routeNativeElement?.querySelector('form')).not.toBeNull();
    });
  }

  it('routes an anonymous unscoped shell URL to the platform login', () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: TokenStoreService,
          useValue: { isAuthenticated: (): boolean => false, organizationSlug: (): null => null },
        },
        { provide: SessionNoticeService, useValue: { lossReason: (): null => null } },
      ],
    });
    const router = TestBed.inject(Router);
    const result = TestBed.runInInjectionContext(() =>
      authGuard({ pathFromRoot: [] } as never, { url: '/dashboard' } as never),
    );

    expect(result).toBeInstanceOf(UrlTree);
    if (!(result instanceof UrlTree)) throw new Error('The anonymous route should redirect');
    expect(router.serializeUrl(result)).toBe('/platform/login?returnUrl=%2Fdashboard');
  });

  it('opens the platform staff invitation without a guard, so the token fragment survives', () => {
    const route = PLATFORM_AUTH_ROUTES.find(entry => entry.path === 'staff-invitation');

    expect(route).toBeDefined();
    expect(route?.canActivate).toBeUndefined();
    expect(route?.children?.[0]?.canActivate).toBeUndefined();
    expect(route?.children?.[0]?.data).toEqual({ authWide: true });
  });
});

describe('PLATFORM_AUTH_ROUTES', () => {
  it('gives platform accounts their own terms screen, behind the session guard', () => {
    const terms = PLATFORM_AUTH_ROUTES.find(route => route.path === 'accept-terms');

    expect(terms?.loadComponent).toBeDefined();
    expect(terms?.canActivate).toHaveLength(1);
  });
});
