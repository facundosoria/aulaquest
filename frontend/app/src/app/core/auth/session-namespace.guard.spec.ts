import { Location } from '@angular/common';
import { provideLocationMocks } from '@angular/common/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NavigationEnd, Router, provideRouter } from '@angular/router';
import { filter, firstValueFrom, take } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { meWithRole } from '../../testing/me-with-role.testing';
import { API } from '../config/api.config';
import { authInterceptor } from '../interceptors/auth.interceptor';
import { authOrganizationInterceptor } from '../interceptors/auth-organization.interceptor';
import {
  sessionNamespaceInterceptor,
  SESSION_NAMESPACE_HEADER,
} from '../interceptors/session-namespace.interceptor';
import { OrganizationScopedStorageService } from '../organization/organization-scoped-storage.service';
import { OrganizationContextService } from '../organization/organization-context.service';
import { TokenStoreService } from '../services/token-store.service';
import { UserCapabilitiesService } from '../services/user-capabilities.service';
import { authGuard, platformGuard } from './auth.guard';
import { AuthService } from './auth.service';
import {
  organizationSessionRestoreGuard,
  platformSessionNamespaceGuard,
} from './session-namespace.guard';

@Component({ template: '' })
class Blank {}

const organizationMe = {
  ...meWithRole('PROFESSOR'),
  organizationId: 'org-a',
  organizationSlug: 'academy',
};
const platformMe = { ...meWithRole('ADMIN'), organizationId: null, organizationSlug: null };

describe('session namespace navigation (#2366)', () => {
  let router: Router;
  let http: HttpTestingController;
  let auth: AuthService;
  let store: TokenStoreService;
  const platformChild = vi.fn(() => true);

  beforeEach(() => {
    localStorage.clear();
    history.replaceState({}, '', '/o/academy/dashboard');
    platformChild.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'o/:slug',
            canMatch: [organizationSessionRestoreGuard],
            children: [
              { path: 'dashboard', canActivate: [authGuard], component: Blank },
              { path: 'login', component: Blank },
            ],
          },
          {
            path: 'platform',
            canMatch: [platformSessionNamespaceGuard],
            children: [
              { path: 'login', component: Blank },
              { path: 'forgot-password', component: Blank },
              { path: 'reset', component: Blank },
              { path: 'staff-invitation', component: Blank },
              {
                path: 'organizations',
                canMatch: [platformChild],
                canActivate: [platformGuard],
                component: Blank,
              },
            ],
          },
        ]),
        provideLocationMocks(),
        provideHttpClient(
          withInterceptors([
            authInterceptor,
            authOrganizationInterceptor,
            sessionNamespaceInterceptor,
          ]),
        ),
        provideHttpClientTesting(),
        {
          provide: UserCapabilitiesService,
          useValue: { sessionEstablished: vi.fn(), clearSession: vi.fn() },
        },
        { provide: OrganizationScopedStorageService, useValue: { clearCurrentAccount: vi.fn() } },
        { provide: OrganizationContextService, useValue: { slug: (): null => null } },
      ],
    });
    router = TestBed.inject(Router);
    http = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    store = TestBed.inject(TokenStoreService);
  });

  afterEach(() => {
    try {
      http.verify();
    } finally {
      TestBed.resetTestingModule();
      localStorage.clear();
      history.replaceState({}, '', '/');
    }
  });

  it('redirects an organization member before platform children run, preserving claims and hints', async () => {
    store.setFromMe(organizationMe);
    await router.navigateByUrl('/o/academy/dashboard');
    await router.navigateByUrl('/platform/organizations?tab=details#content');
    expect(router.url).toBe('/o/academy/dashboard?tab=details#content');
    expect(platformChild).not.toHaveBeenCalled();
    expect(store.organizationSlug()).toBe('academy');
    expect(store.isAuthenticated()).toBe(true);
    expect(store.sessionHint('organization')).toBe('signed-in');
    http.expectNone(API.me);
    http.expectNone(API.platformRefresh);
  });

  it('still admits a platform session to platform children', async () => {
    store.setFromMe(platformMe);
    await router.navigateByUrl('/platform/organizations');
    expect(router.url).toBe('/platform/organizations');
    expect(platformChild).toHaveBeenCalledOnce();
  });

  it.each(['forgot-password', 'reset', 'staff-invitation'])(
    'keeps the public platform %s link reachable with an organization session',
    async path => {
      store.setFromMe(organizationMe);
      await router.navigateByUrl(`/platform/${path}#token=invitation-test`);
      expect(router.url).toBe(`/platform/${path}#token=invitation-test`);
      expect(store.isAuthenticated()).toBe(true);
      expect(store.organizationSlug()).toBe('academy');
    },
  );

  it('rehydrates before deciding about login when returning from the platform', async () => {
    localStorage.setItem('fu-session-hint:organization', '1');
    localStorage.setItem('fu-session-hint:platform', '0');
    await router.navigateByUrl('/platform/login');
    const navigation = router.navigateByUrl('/o/academy/dashboard');
    await Promise.resolve();
    await Promise.resolve();
    const me = http.expectOne(API.me);
    expect(me.request.headers.has(SESSION_NAMESPACE_HEADER)).toBe(false);
    me.flush(organizationMe);
    const refresh = http.expectOne(API.refresh);
    expect(refresh.request.headers.has(SESSION_NAMESPACE_HEADER)).toBe(false);
    expect(refresh.request.body).toEqual({ organizationSlug: 'academy' });
    refresh.flush({ expiresIn: 900 });
    const refreshedMe = http.expectOne(API.me);
    expect(refreshedMe.request.headers.has(SESSION_NAMESPACE_HEADER)).toBe(false);
    refreshedMe.flush(organizationMe);
    await navigation;
    expect(router.url).toBe('/o/academy/dashboard');
    expect(store.sessionHint('platform')).toBe('signed-out');
    expect(store.isAuthenticated()).toBe(true);
  });

  it('keeps an absent platform session from poisoning an organization reload', async () => {
    store.setFromMe(organizationMe);
    // A reload creates a fresh in-memory store but retains the namespaced hints.
    store.clear({ broadcast: false, keepHint: true });
    history.replaceState({}, '', '/platform/organizations');
    auth.restoreSessionOnBoot().subscribe();
    const me = http.expectOne(API.me);
    expect(me.request.headers.get(SESSION_NAMESPACE_HEADER)).toBe('platform');
    me.flush({}, { status: 401, statusText: 'Unauthorized' });
    http.expectOne(API.platformRefresh).flush({}, { status: 401, statusText: 'Unauthorized' });
    expect(store.sessionHint('organization')).toBe('signed-in');
    expect(store.sessionHint('platform')).toBe('signed-out');
    history.replaceState({}, '', '/o/academy/dashboard');
    auth.restoreSessionOnBoot().subscribe();
    http.expectOne(API.me).flush(organizationMe);
    http.expectOne(API.refresh).flush({ expiresIn: 900 });
    http.expectOne(API.me).flush(organizationMe);
    await router.navigateByUrl('/o/academy/dashboard');
    expect(store.isAuthenticated()).toBe(true);
    expect(router.url).toBe('/o/academy/dashboard');
  });

  it('tries organization refresh after /me expires without changing the platform hint', async () => {
    localStorage.setItem('fu-session-hint:organization', '1');
    localStorage.setItem('fu-session-hint:platform', '0');
    await router.navigateByUrl('/platform/login');
    const navigation = router.navigateByUrl('/o/academy/dashboard');
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne(API.me).flush({}, { status: 401, statusText: 'Unauthorized' });
    const refresh = http.expectOne(API.refresh);
    expect(refresh.request.body).toEqual({ organizationSlug: 'academy' });
    expect(refresh.request.headers.has(SESSION_NAMESPACE_HEADER)).toBe(false);
    refresh.flush({ expiresIn: 900 });
    // Refresh establishes the hint before /me answers, while router.url still names platform.
    expect(store.sessionHint('platform')).toBe('signed-out');
    http.expectOne(API.me).flush(organizationMe);
    await navigation;
    expect(router.url).toBe('/o/academy/dashboard');
    expect(store.organizationId()).toBe('org-a');
  });

  it('redirects to organization login only after the backend rejects both recovery requests', async () => {
    localStorage.setItem('fu-session-hint:organization', '1');
    localStorage.setItem('fu-session-hint:platform', '1');
    await router.navigateByUrl('/platform/login');
    const navigation = router.navigateByUrl('/o/academy/dashboard');
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne(API.me).flush({}, { status: 401, statusText: 'Unauthorized' });
    http.expectOne(API.refresh).flush({}, { status: 401, statusText: 'Unauthorized' });
    await navigation;
    expect(router.url).toContain('/o/academy/login');
    expect(store.sessionHint('organization')).toBe('signed-out');
    expect(store.sessionHint('platform')).toBe('signed-in');
    expect(store.isAuthenticated()).toBe(false);
  });

  it('keeps the organization session when Back reaches a platform history entry', async () => {
    await router.navigateByUrl('/platform/login');
    store.setFromMe(organizationMe);
    await router.navigateByUrl('/o/academy/dashboard');
    const navigated = firstValueFrom(
      router.events.pipe(
        filter(event => event instanceof NavigationEnd),
        take(1),
      ),
    );
    router.setUpLocationChangeListener();
    TestBed.inject(Location).back();
    await navigated;
    expect(router.url).toBe('/o/academy/dashboard');
    expect(store.isAuthenticated()).toBe(true);
    expect(store.sessionHint('organization')).toBe('signed-in');
  });

  it('keeps the platform hint when organization refresh discovers a suspended account', async () => {
    localStorage.setItem('fu-session-hint:organization', '1');
    localStorage.setItem('fu-session-hint:platform', '1');
    await router.navigateByUrl('/platform/login');
    const navigation = router.navigateByUrl('/o/academy/dashboard');
    await Promise.resolve();
    await Promise.resolve();
    http.expectOne(API.me).flush({}, { status: 401, statusText: 'Unauthorized' });
    http.expectOne(API.refresh).flush({ expiresIn: 900 });
    http.expectOne(API.me).flush({ ...organizationMe, accountStatus: 'SUSPENDED' });
    await navigation;
    expect(router.url).toContain('/o/academy/login');
    expect(store.isAuthenticated()).toBe(false);
    expect(store.sessionHint('organization')).toBe('signed-out');
    expect(store.sessionHint('platform')).toBe('signed-in');
  });
});
