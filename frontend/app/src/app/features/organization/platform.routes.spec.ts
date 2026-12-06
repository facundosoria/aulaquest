import '@angular/compiler';

import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { ToastService } from '../../core/services/toast.service';
import { PermissionsService } from '../../core/services/permissions.service';
import { TokenStoreService } from '../../core/services/token-store.service';
import { UserCapabilitiesService } from '../../core/services/user-capabilities.service';

import { MainLayoutComponent } from '../../core/layout/main-layout/main-layout.component';
import { LegalTermsPageComponent } from '../admin/slices/18-legal-terms/pages/legal-terms-page/legal-terms-page.component';
import { PlatformBasePacksPageComponent } from './pages/platform-base-packs-page/platform-base-packs-page.component';
import { PLATFORM_ROUTES } from './platform.routes';

describe('platform feature routes', () => {
  const root = PLATFORM_ROUTES.find(route => route.path === '');
  const rootChildren = root?.children ?? [];
  const shell = rootChildren.find(
    route => route.path === '' && route.component === MainLayoutComponent,
  );
  const pages = shell?.children ?? [];

  it('keeps the access-denied route and platform sign-in outside the authenticated layout', () => {
    expect(root?.canActivate).toBeDefined();
    expect(rootChildren.find(route => route.path === 'access-denied')?.canActivate).toBeDefined();
    expect(rootChildren.some(route => route.path === '' && route.loadChildren)).toBe(true);
  });

  it('answers an unknown path of a platform session with a 404 inside the layout, after sign-in', () => {
    // Review #2444: a hidden route (/platform/profile/ai-keys) must land on a 404 with the topbar
    // and sidebar, not on the bare app wildcard. The sign-in routes keep matching first.
    const signIn = rootChildren.findIndex(route => route.path === '' && route.loadChildren);
    const notFoundIndex = rootChildren.findIndex(
      (route, index) => index > signIn && route.component === MainLayoutComponent,
    );
    const notFound = rootChildren[notFoundIndex];

    expect(signIn).toBeGreaterThan(-1);
    expect(notFoundIndex).toBeGreaterThan(signIn);
    expect(notFound?.canMatch).toBeDefined();
    expect(notFound?.canActivate).toBeDefined();
    expect(notFound?.children?.map(route => route.path)).toEqual(['**']);
    expect(rootChildren.at(-1)).toEqual({ path: '**', redirectTo: 'login' });
  });

  it('mounts the organization directory, creation, detail, account access, and permissions screens', () => {
    expect(shell?.canActivate).toBeDefined();
    expect(shell?.canMatch).toBeDefined();
    expect(pages.map(route => route.path)).toEqual([
      'profile',
      'terms',
      'organizations/new',
      'organizations/:organizationId',
      'accounts/:accountId/access',
      'accounts',
      'permissions',
      'base-packs',
      'legal/terms',
      'help-manuals',
      '',
    ]);
    expect(pages.find(route => route.path === 'accounts/:accountId/access')?.data?.['scope']).toBe(
      'platform',
    );
    expect(pages.find(route => route.path === 'permissions')?.data?.['scope']).toBe('platform');
  });

  it('exposes the base packs screen to platform access readers', async () => {
    const route = pages.find(candidate => candidate.path === 'base-packs');

    expect(route?.canMatch).toBeDefined();
    expect(await route?.loadComponent?.()).toBe(PlatformBasePacksPageComponent);
  });

  it('mounts the platform-wide legal terms screen behind its own capability', async () => {
    const route = pages.find(candidate => candidate.path === 'legal/terms');

    expect(route?.canMatch).toBeDefined();
    expect(await route?.loadComponent?.()).toBe(LegalTermsPageComponent);
  });

  it('mounts no platform audit screen', () => {
    expect(pages.some(route => route.path === 'audit')).toBe(false);
  });
});

describe('platform console with a gate pending', () => {
  afterEach(() => TestBed.resetTestingModule());

  function setup(gates: { password: boolean; terms: boolean }): Router {
    const root = PLATFORM_ROUTES.find(route => route.path === '');
    const shell = (root?.children ?? []).find(
      route => route.path === '' && route.component === MainLayoutComponent,
    );
    if (!shell) throw new Error('The platform console shell is missing');
    @Component({ template: '' })
    class StubPage {}
    TestBed.configureTestingModule({
      providers: [
        // Same sibling order as PLATFORM_ROUTES: access-denied, the console shell, then the auth screens.
        provideRouter([
          {
            path: 'platform',
            children: [
              { path: 'access-denied', component: StubPage },
              { ...shell, component: StubPage },
              { path: 'change-password', component: StubPage },
              { path: 'accept-terms', component: StubPage },
            ],
          },
        ]),
        {
          provide: TokenStoreService,
          useValue: {
            isAuthenticated: (): boolean => true,
            organizationSlug: (): null => null,
            organizationId: (): null => null,
            mustChangePassword: (): boolean => gates.password,
            termsReacceptanceRequired: (): boolean => gates.terms,
          },
        },
        { provide: ToastService, useValue: { toasts: (): unknown[] => [], info: vi.fn() } },
        // The backend refuses the snapshot while a gate is pending: every capability is denied.
        { provide: PermissionsService, useValue: { can: (): boolean => false } },
        {
          provide: UserCapabilitiesService,
          useValue: {
            state: (): string => 'error',
            ensureLoaded: (): Observable<string> => of('error'),
          },
        },
      ],
    });
    return TestBed.inject(Router);
  }

  it('sends the account to the terms before the capability checks can deny the console', async () => {
    const router = setup({ password: false, terms: true });

    await router.navigateByUrl('/platform');
    expect(router.url).toBe('/platform/accept-terms');

    await router.navigateByUrl('/platform/accept-terms');
    expect(router.url).toBe('/platform/accept-terms');
  });

  it('asks for the password change even when the terms are accepted and the capabilities fail', async () => {
    const router = setup({ password: true, terms: false });

    await router.navigateByUrl('/platform');

    expect(router.url).toBe('/platform/change-password');
  });

  it('evaluates the capabilities normally once no gate is pending', async () => {
    const router = setup({ password: false, terms: false });

    await router.navigateByUrl('/platform');

    expect(router.url).toBe('/platform/access-denied?returnUrl=%2Fplatform');
  });

  it('asks for the password change before the terms when the account owes both', async () => {
    const gates = { password: true, terms: true };
    const router = setup(gates);

    await router.navigateByUrl('/platform');
    expect(router.url).toBe('/platform/change-password');

    await router.navigateByUrl('/platform/change-password');
    expect(router.url).toBe('/platform/change-password');

    gates.password = false;
    await router.navigateByUrl('/platform');
    expect(router.url).toBe('/platform/accept-terms');
  });
});
