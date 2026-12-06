import { ApplicationRef, Component } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { NavigationEnd, Router, Routes, provideRouter } from '@angular/router';
import { afterEach, describe, expect, it } from 'vitest';

import { authGuard, platformGuard } from '../auth/auth.guard';
import { API } from '../config/api.config';
import { provideFakeI18n } from '../i18n/i18n-testing';
import { authInterceptor } from '../interceptors/auth.interceptor';
import { capabilitiesRefreshInterceptor } from '../interceptors/capabilities-refresh.interceptor';
import { MeResponse, Role } from '../models/auth.model';
import { TokenStoreService } from '../services/token-store.service';
import { UserCapabilitiesService } from '../services/user-capabilities.service';
import { meWithRole } from '../../testing/me-with-role.testing';
import { hiddenPermissionGuard, permissionGuard } from './permission.guard';

@Component({ standalone: true, template: '' })
class Blank {}

/** A session restored in memory: the claims are there, the HttpOnly cookies may already be gone. */
function sessionFor(role: Role, organizationId: string | null): MeResponse {
  return {
    ...meWithRole(role),
    organizationId,
    organizationSlug: null,
  };
}

function shellRoutes(): Routes {
  return [
    { path: 'platform/login', component: Blank },
    { path: 'dashboard', component: Blank },
    {
      path: '',
      canActivate: [authGuard],
      children: [
        { path: 'admin/users', canMatch: [permissionGuard('manageUsers')], component: Blank },
      ],
    },
  ];
}

function platformRoutes(): Routes {
  return [
    { path: 'platform/access-denied', component: Blank },
    {
      path: 'platform',
      canActivate: [platformGuard],
      children: [
        {
          path: 'organizations',
          canMatch: [permissionGuard('readPlatformOrganizations', '/platform/access-denied')],
          component: Blank,
        },
      ],
    },
  ];
}

/** The same shell, but the route hides itself from whoever lacks the capability. */
function hiddenShellRoutes(): Routes {
  return [
    { path: 'platform/login', component: Blank },
    {
      path: '',
      canActivate: [authGuard],
      children: [
        { path: 'admin/users', canMatch: [hiddenPermissionGuard('manageUsers')], component: Blank },
      ],
    },
  ];
}

interface Harness {
  readonly router: Router;
  readonly http: HttpTestingController;
  readonly tokenStore: TokenStoreService;
  readonly capabilities: UserCapabilitiesService;
}

function setup(routes: Routes, me: MeResponse): Harness {
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes),
      provideHttpClient(withInterceptors([authInterceptor, capabilitiesRefreshInterceptor])),
      provideHttpClientTesting(),
      provideFakeI18n(),
    ],
  });
  const tokenStore = TestBed.inject(TokenStoreService);
  tokenStore.setFromMe(me);
  const capabilities = TestBed.inject(UserCapabilitiesService);
  // AuthService calls this once /me populated the claims; the first capability request starts here.
  capabilities.sessionEstablished();
  return {
    router: TestBed.inject(Router),
    http: TestBed.inject(HttpTestingController),
    tokenStore,
    capabilities,
  };
}

/** Lets effects and microtasks run: zoneless TestBed has no automatic change detection. */
async function settle(): Promise<void> {
  TestBed.tick();
  await TestBed.inject(ApplicationRef).whenStable();
  TestBed.tick();
}

function capabilitiesUnavailable(): { status: number; statusText: string } {
  return { status: 503, statusText: 'Service Unavailable' };
}

function sessionClosed(): { status: number; statusText: string } {
  return { status: 401, statusText: 'Unauthorized' };
}

describe('permissionGuard with a session the server already ended', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('ends on the login with the attempted URL when GET /me/capabilities answers 401', async () => {
    const harness = setup(shellRoutes(), sessionFor('ADMIN', 'org-1'));
    const landed: string[] = [];
    harness.router.events.subscribe(event => {
      if (event instanceof NavigationEnd) landed.push(event.urlAfterRedirects);
    });
    const navigation = harness.router.navigateByUrl('/admin/users');
    TestBed.tick();

    harness.http.expectOne(API.meCapabilities).flush(
      {
        type: 'https://tpi.utn.frc/errors/session-closed',
        title: 'Session closed',
        status: 401,
        detail: 'The session is no longer valid.',
      },
      sessionClosed(),
    );

    await navigation;
    await settle();

    expect(harness.tokenStore.isAuthenticated()).toBe(false);
    expect(harness.router.url.startsWith('/platform/login')).toBe(true);
    // The deep link the person asked for must survive: this is exactly what authGuard's
    // returnUrl is for, and a redirect that loses it strands them on the dashboard later.
    expect(harness.router.url).toContain('returnUrl=%2Fadmin%2Fusers');
    expect(harness.router.url).not.toContain('/dashboard');
    expect(harness.router.url).not.toContain('access-denied');
    // One landing, not a redirect fight with the guard: login wins once and stays.
    expect(landed.filter(url => url.includes('/login'))).toHaveLength(1);
    harness.http.expectNone(API.meCapabilities);
  });
});

describe('hiddenPermissionGuard with a session the server already ended', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('ends on the login with the attempted URL, not on the 404, when GET /me/capabilities answers 401', async () => {
    const harness = setup(hiddenShellRoutes(), sessionFor('ADMIN', 'org-1'));
    const navigation = harness.router.navigateByUrl('/admin/users');
    TestBed.tick();

    harness.http.expectOne(API.meCapabilities).flush(
      {
        type: 'https://tpi.utn.frc/errors/session-closed',
        title: 'Session closed',
        status: 401,
        detail: 'The session is no longer valid.',
      },
      sessionClosed(),
    );

    await navigation;
    await settle();

    expect(harness.tokenStore.isAuthenticated()).toBe(false);
    expect(harness.router.url.startsWith('/platform/login')).toBe(true);
    expect(harness.router.url).toContain('returnUrl=%2Fadmin%2Fusers');
  });
});

describe('permissionGuard when the capability snapshot cannot be loaded', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
  });

  /**
   * Current behavior, documented on purpose: a Users outage does not hide the whole
   * organization. PermissionsService falls back to the role table, and ADMIN keeps
   * `manageUsers`. This is a deliberate trade-off, not a fail-open: the backend still
   * authorizes every request.
   */
  it('keeps a role-backed organization capability open during a 5xx, through the role fallback', async () => {
    const harness = setup(shellRoutes(), sessionFor('ADMIN', 'org-1'));
    const navigation = harness.router.navigateByUrl('/admin/users');
    TestBed.tick();

    harness.http
      .expectOne(API.meCapabilities)
      .flush({ title: 'Unavailable', status: 503 }, capabilitiesUnavailable());

    await navigation;
    await settle();

    expect(harness.capabilities.state()).toBe('error');
    expect(harness.router.url).toBe('/admin/users');
  });

  /** Fail closed: a platform capability has no role fallback, so an unknown snapshot denies it. */
  it('denies a platform capability during a 5xx', async () => {
    const harness = setup(platformRoutes(), sessionFor('ADMIN', null));
    const navigation = harness.router.navigateByUrl('/platform/organizations');
    TestBed.tick();

    harness.http
      .expectOne(API.meCapabilities)
      .flush({ title: 'Unavailable', status: 503 }, capabilitiesUnavailable());

    await navigation;
    await settle();

    expect(harness.capabilities.state()).toBe('error');
    expect(harness.router.url.startsWith('/platform/access-denied')).toBe(true);
    expect(harness.router.url).toContain('returnUrl=%2Fplatform%2Forganizations');
  });

  /** Failure of a network read (no response) keeps the same closed behavior. */
  it('denies a platform capability when the snapshot request fails without a response', async () => {
    const harness = setup(platformRoutes(), sessionFor('ADMIN', null));
    const navigation = harness.router.navigateByUrl('/platform/organizations');
    TestBed.tick();

    harness.http
      .expectOne(API.meCapabilities)
      .flush(null, { status: 0, statusText: 'Unknown Error' });

    await navigation;
    await settle();

    expect(harness.capabilities.state()).toBe('error');
    expect(harness.router.url.startsWith('/platform/access-denied')).toBe(true);
  });
});
