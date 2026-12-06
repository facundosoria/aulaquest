import { ApplicationRef } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { API } from '../config/api.config';
import {
  sessionNamespaceInterceptor,
  SESSION_NAMESPACE_HEADER,
} from '../interceptors/session-namespace.interceptor';
import { PermissionsService } from './permissions.service';
import { TokenStoreService } from './token-store.service';
import {
  CapabilityLoadState,
  UserCapabilitiesService,
  parseUserCapabilities,
} from './user-capabilities.service';
import { meWithRole } from '../../testing/me-with-role.testing';

const settled = (): Promise<void> => TestBed.inject(ApplicationRef).whenStable();

const session = (
  userId: string,
  organizationId: string | null,
): ReturnType<typeof meWithRole> & {
  id: string;
  email: string;
  organizationId: string | null;
  organizationSlug: string | null;
} => ({
  ...meWithRole('ADMIN'),
  id: userId,
  email: `${userId}@example.test`,
  organizationId,
  organizationSlug: organizationId ? 'tup' : null,
});

describe('parseUserCapabilities', () => {
  it('accepts the Users snake_case response and its standard data envelope', () => {
    expect(
      parseUserCapabilities({
        data: {
          user_id: 'user-1',
          organization_id: 'org-1',
          version: 4,
          permissions: ['users.users.read'],
        },
      }),
    ).toEqual({
      userId: 'user-1',
      organizationId: 'org-1',
      version: 4,
      permissions: ['users.users.read'],
    });
  });

  it('preserves a null platform organization id after case conversion', () => {
    expect(
      parseUserCapabilities({
        userId: 'platform-operator',
        organizationId: null,
        version: 1,
        permissions: ['platform.organization.write'],
      }).organizationId,
    ).toBeNull();
  });

  it('rejects malformed capability payloads', () => {
    expect(() =>
      parseUserCapabilities({
        user_id: 'user-1',
        organization_id: null,
        version: -1,
        permissions: ['users.users.read'],
      }),
    ).toThrow('Users contract');
  });
});

describe('UserCapabilitiesService', () => {
  let capabilities: UserCapabilitiesService;
  let tokenStore: TokenStoreService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([sessionNamespaceInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    tokenStore = TestBed.inject(TokenStoreService);
    capabilities = TestBed.inject(UserCapabilitiesService);
    http = TestBed.inject(HttpTestingController);
  });

  function establishSession(userId: string, organizationId: string | null): void {
    tokenStore.setFromMe(session(userId, organizationId));
    capabilities.sessionEstablished();
    TestBed.tick();
  }

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
    history.replaceState({}, '', '/');
    vi.restoreAllMocks();
  });

  it('waits for the authenticated session before requesting capabilities', async () => {
    TestBed.tick();
    http.expectNone(API.meCapabilities);

    establishSession('user-1', 'org-1');
    const request = http.expectOne(API.meCapabilities);
    expect(request.request.method).toBe('GET');
    request.flush({
      user_id: 'user-1',
      organization_id: 'org-1',
      version: 1,
      permissions: [],
    });
    await settled();
    TestBed.tick();
  });

  it.each([
    { previousUrl: '/platform/login', organizationId: 'org-1', expectedHeader: null },
    { previousUrl: '/o/academy/dashboard', organizationId: null, expectedHeader: 'platform' },
  ])(
    'loads the restored identity namespace while the router still shows $previousUrl',
    async ({ previousUrl, organizationId, expectedHeader }) => {
      history.replaceState({}, '', previousUrl);
      establishSession('restored-user', organizationId);
      const request = http.expectOne(API.meCapabilities);
      expect(request.request.headers.get(SESSION_NAMESPACE_HEADER)).toBe(expectedHeader);
      request.flush({ userId: 'restored-user', organizationId, version: 1, permissions: [] });
      await settled();
      expect(capabilities.state()).toBe('ready');
    },
  );

  it('loads once for concurrent guards and stores the permission snapshot in memory', async () => {
    establishSession('user-1', 'org-1');
    const first: string[] = [];
    const second: string[] = [];
    capabilities.ensureLoaded().subscribe(state => first.push(state));
    capabilities.ensureLoaded().subscribe(state => second.push(state));
    const request = http.expectOne(API.meCapabilities);
    expect(request.request.method).toBe('GET');
    expect(capabilities.state()).toBe('loading');
    request.flush({
      user_id: 'user-1',
      organization_id: 'org-1',
      version: 2,
      permissions: ['users.users.read'],
    });
    await settled();
    TestBed.tick();

    expect(capabilities.state()).toBe('ready');
    expect(capabilities.has('users.users.read')).toBe(true);
    expect(first).toEqual(['ready']);
    expect(second).toEqual(['ready']);
  });

  it('keeps capabilities empty when the endpoint fails', async () => {
    establishSession('user-1', 'org-1');
    http
      .expectOne(API.meCapabilities)
      .flush({ title: 'Unavailable' }, { status: 503, statusText: 'Unavailable' });
    await settled();
    TestBed.tick();

    expect(capabilities.state()).toBe('error');
    expect(capabilities.has('users.users.read')).toBe(false);
  });

  it('makes can() fall back to the role table for organizations and stay closed for the platform when the endpoint fails', async () => {
    const permissions = TestBed.inject(PermissionsService);
    establishSession('user-1', 'org-1');
    http
      .expectOne(API.meCapabilities)
      .flush({ title: 'Unavailable' }, { status: 503, statusText: 'Unavailable' });
    await settled();
    TestBed.tick();
    expect(capabilities.state()).toBe('error');
    expect(permissions.can('manageUsers')).toBe(true);
    expect(permissions.can('managePlatformOrganizations')).toBe(false);

    tokenStore.setFromMe(session('operator-1', null));
    expect(permissions.can('managePlatformOrganizations')).toBe(false);
    expect(permissions.can('manageUsers')).toBe(false);
  });

  it('settles a waiting permission guard when the capability request is forbidden', async () => {
    establishSession('platform-operator', null);
    const states: CapabilityLoadState[] = [];
    capabilities.ensureLoaded().subscribe(state => states.push(state));
    http.expectOne(API.meCapabilities).flush(
      {
        type: 'https://tpi.utn.frc/errors/onboarding-pending',
        title: 'Onboarding pending',
        status: 403,
        detail: 'Complete the onboarding before continuing.',
      },
      { status: 403, statusText: 'Forbidden' },
    );
    await settled();
    TestBed.tick();

    expect(capabilities.state()).toBe('error');
    expect(states).toEqual(['error']);
  });

  it('drops a resolved snapshot when the session changes organization', async () => {
    establishSession('user-1', 'org-1');
    const firstRequest = http.expectOne(API.meCapabilities);
    tokenStore.setFromMe(session('user-1', 'org-2'));
    TestBed.tick();

    expect(capabilities.state()).toBe('loading');
    expect(capabilities.has('users.users.read')).toBe(false);
    expect(firstRequest.cancelled).toBe(true);
    http.expectOne(API.meCapabilities).flush({
      user_id: 'user-1',
      organization_id: 'org-2',
      version: 1,
      permissions: [],
    });
    await settled();
    TestBed.tick();

    expect(capabilities.state()).toBe('ready');
    expect(capabilities.has('users.users.read')).toBe(false);
  });

  it('refreshes a stale snapshot when the window regains focus', async () => {
    const clock = vi.spyOn(Date, 'now').mockReturnValue(10_000);
    establishSession('user-1', 'org-1');
    http.expectOne(API.meCapabilities).flush({
      user_id: 'user-1',
      organization_id: 'org-1',
      version: 1,
      permissions: [],
    });
    await settled();
    TestBed.tick();

    clock.mockReturnValue(66_000);
    window.dispatchEvent(new Event('focus'));
    TestBed.tick();
    const refresh = http.expectOne(API.meCapabilities);
    expect(refresh.request.method).toBe('GET');
    refresh.flush({
      user_id: 'user-1',
      organization_id: 'org-1',
      version: 2,
      permissions: ['users.users.read'],
    });
    await settled();
    TestBed.tick();

    expect(capabilities.has('users.users.read')).toBe(true);
  });

  it('deduplicates repeated authorization-triggered capability refreshes', async () => {
    establishSession('user-1', 'org-1');
    http.expectOne(API.meCapabilities).flush({
      user_id: 'user-1',
      organization_id: 'org-1',
      version: 1,
      permissions: [],
    });
    await settled();
    TestBed.tick();

    capabilities.refreshAfterForbidden();
    capabilities.refreshAfterForbidden();
    TestBed.tick();
    const refresh = http.expectOne(API.meCapabilities);
    refresh.flush({
      user_id: 'user-1',
      organization_id: 'org-1',
      version: 2,
      permissions: ['users.users.read'],
    });
    await settled();
    TestBed.tick();

    expect(capabilities.has('users.users.read')).toBe(true);
    http.expectNone(API.meCapabilities);
  });

  it('preserves capabilities while a refresh is in flight (reloading state)', async () => {
    establishSession('user-1', 'org-1');
    http.expectOne(API.meCapabilities).flush({
      user_id: 'user-1',
      organization_id: 'org-1',
      version: 1,
      permissions: ['users.users.read'],
    });
    await settled();
    TestBed.tick();

    expect(capabilities.has('users.users.read')).toBe(true);

    capabilities.refresh(true).subscribe();
    TestBed.tick();

    // While the refresh request is in flight, capabilities must NOT drop
    expect(capabilities.has('users.users.read')).toBe(true);

    const refresh = http.expectOne(API.meCapabilities);
    refresh.flush({
      user_id: 'user-1',
      organization_id: 'org-1',
      version: 2,
      permissions: ['users.users.read'],
    });
    await settled();
    TestBed.tick();

    expect(capabilities.has('users.users.read')).toBe(true);
  });

  it('clears the permission snapshot as soon as the session ends', async () => {
    establishSession('user-1', 'org-1');
    http.expectOne(API.meCapabilities).flush({
      user_id: 'user-1',
      organization_id: 'org-1',
      version: 1,
      permissions: ['users.users.read'],
    });
    await settled();
    TestBed.tick();

    expect(capabilities.has('users.users.read')).toBe(true);
    tokenStore.clear({ broadcast: false });

    expect(capabilities.state()).toBe('error');
    expect(capabilities.has('users.users.read')).toBe(false);
    http.expectNone(API.meCapabilities);
  });

  it('drops the capabilities when a refresh fails', async () => {
    establishSession('user-1', 'org-1');
    http.expectOne(API.meCapabilities).flush({
      user_id: 'user-1',
      organization_id: 'org-1',
      version: 1,
      permissions: ['users.users.read'],
    });
    await settled();
    TestBed.tick();
    expect(capabilities.has('users.users.read')).toBe(true);

    capabilities.refresh(true).subscribe({ error: () => undefined });
    TestBed.tick();
    http
      .expectOne(API.meCapabilities)
      .flush({ title: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });
    await settled();
    TestBed.tick();

    expect(capabilities.has('users.users.read')).toBe(false);
  });
});
