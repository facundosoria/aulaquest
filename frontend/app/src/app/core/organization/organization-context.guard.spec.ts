import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { provideRouter, Router, RouterOutlet, UrlTree } from '@angular/router';
import { firstValueFrom, isObservable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../auth/auth.service';
import { API } from '../config/api.config';
import { provideSpanishI18n } from '../i18n/i18n-testing';
import { ApiError } from '../models/problem-details.model';
import { SessionHint, TokenStoreService } from '../services/token-store.service';
import { OrganizationContextService } from './organization-context.service';
import { organizationContextGuard, organizationSessionGuard } from './organization-context.guard';
import { routes } from '../../app.routes';

@Component({ standalone: true, imports: [RouterOutlet], template: '<router-outlet />' })
class ApplicationRouterHost {}

const route = { paramMap: { get: (key: string) => (key === 'slug' ? 'tup' : null) } };

describe('organizationContextGuard', () => {
  let load: ReturnType<typeof vi.fn>;
  let session: {
    isAuthenticated: () => boolean;
    organizationId: () => string | null;
    organizationSlug: () => string | null;
  };

  beforeEach(() => {
    load = vi.fn().mockReturnValue(of({ slug: 'tup' }));
    session = {
      isAuthenticated: () => false,
      organizationId: () => 'org-tup',
      organizationSlug: () => 'tup',
    };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: OrganizationContextService, useValue: { load, clear: vi.fn() } },
        { provide: TokenStoreService, useValue: session },
      ],
    });
  });

  afterEach(() => TestBed.resetTestingModule());

  async function activate(url: string): Promise<unknown> {
    const result = TestBed.runInInjectionContext(() =>
      organizationContextGuard(route as never, { url } as never),
    );
    return isObservable(result) ? firstValueFrom(result) : result;
  }

  it('returns true after the public organization resolves for the target route', async () => {
    await expect(activate('/o/tup/dashboard')).resolves.toBe(true);
    expect(load).toHaveBeenCalledWith('tup');
  });

  it('sends a platform session to /platform and preserves query and fragment', async () => {
    session = {
      isAuthenticated: (): boolean => true,
      organizationId: (): string | null => null,
      organizationSlug: (): string | null => null,
    };
    TestBed.overrideProvider(TokenStoreService, { useValue: session });
    const tree = (await activate('/o/tup/dashboard?tab=users#focus')) as UrlTree;
    const router = TestBed.inject(Router);
    const parsed = router.parseUrl(router.serializeUrl(tree));

    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'platform',
    ]);
    expect(parsed.queryParams['tab']).toBe('users');
    expect(parsed.fragment).toBe('focus');
  });

  it('sends platform sessions away from the legacy root organization shell', () => {
    session = {
      isAuthenticated: (): boolean => true,
      organizationId: (): string | null => null,
      organizationSlug: (): string | null => null,
    };
    TestBed.overrideProvider(TokenStoreService, { useValue: session });
    const tree = TestBed.runInInjectionContext(() =>
      organizationSessionGuard({} as never, { url: '/courses?tab=active#list' } as never),
    ) as UrlTree;
    const router = TestBed.inject(Router);
    const parsed = router.parseUrl(router.serializeUrl(tree));

    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'platform',
    ]);
    expect(parsed.queryParams['tab']).toBe('active');
    expect(parsed.fragment).toBe('list');
  });

  it('moves organization sessions from the legacy root shell into their own namespace', () => {
    session = {
      isAuthenticated: (): boolean => true,
      organizationId: (): string | null => 'org-uba',
      organizationSlug: (): string | null => 'uba',
    };
    TestBed.overrideProvider(TokenStoreService, { useValue: session });
    const tree = TestBed.runInInjectionContext(() =>
      organizationSessionGuard({} as never, { url: '/courses/c%201/general?tab=a#top' } as never),
    ) as UrlTree;
    const router = TestBed.inject(Router);
    const parsed = router.parseUrl(router.serializeUrl(tree));

    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'o',
      'uba',
      'courses',
      'c 1',
      'general',
    ]);
    expect(parsed.queryParams['tab']).toBe('a');
    expect(parsed.fragment).toBe('top');
  });

  it('lets organization sessions stay on an already scoped URL', () => {
    session = {
      isAuthenticated: (): boolean => true,
      organizationId: (): string | null => 'org-uba',
      organizationSlug: (): string | null => 'uba',
    };
    TestBed.overrideProvider(TokenStoreService, { useValue: session });
    expect(
      TestBed.runInInjectionContext(() =>
        organizationSessionGuard({} as never, { url: '/o/uba/courses' } as never),
      ),
    ).toBe(true);
  });

  it('keeps the active session and silently redirects to its organization while preserving the link', async () => {
    session = {
      isAuthenticated: () => true,
      organizationId: () => 'org-other',
      organizationSlug: () => 'other',
    };
    TestBed.overrideProvider(TokenStoreService, { useValue: session });
    const originalUrl = '/o/tup/reset?token=x#reset-token';
    const tree = (await activate(originalUrl)) as UrlTree;
    const router = TestBed.inject(Router);
    const parsed = router.parseUrl(router.serializeUrl(tree));

    expect(parsed.queryParams['token']).toBe('x');
    expect(parsed.queryParams['returnUrl']).toBeUndefined();
    expect(parsed.queryParams['notice']).toBeUndefined();
    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'o',
      'other',
      'reset',
    ]);
    expect(parsed.fragment).toBe('reset-token');
  });

  it('keeps a QR token in the fragment instead of copying it into the recovery query', async () => {
    load.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    const tree = (await activate('/o/tup/attendance/scan?source=qr#c=class-1&t=secret')) as UrlTree;
    expect(tree.queryParams['returnUrl']).toBe('/o/tup/attendance/scan?source=qr');
    expect(JSON.stringify(tree.queryParams)).not.toContain('secret');
    expect(tree.fragment).toBe('c=class-1&t=secret');
  });

  it('maps a missing slug to the neutral not-found route without user enumeration', async () => {
    load.mockReturnValue(
      throwError(
        () =>
          new ApiError(
            {
              type: '/errors/organization-not-found',
              title: 'organization-not-found',
              status: 404,
              detail: 'Not found',
              instance: '',
              requestId: 'request-1',
            },
            null,
          ),
      ),
    );
    const tree = (await activate('/o/tup/activate?token=x#secret')) as UrlTree;
    const parsed = TestBed.inject(Router).parseUrl(TestBed.inject(Router).serializeUrl(tree));

    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'o',
      'tup',
      'organization-not-found',
    ]);
    expect(parsed.fragment).toBe('secret');
    expect(parsed.queryParams['token']).toBe('x');
  });
});

describe('organization bootstrap retry with the application router', () => {
  let fixture: ComponentFixture<ApplicationRouterHost>;
  let host: HTMLElement;
  let router: Router;
  let http: HttpTestingController;
  const navigationEvents: string[] = [];

  async function waitForOrganizationRequest(): Promise<TestRequest> {
    let request: TestRequest | undefined;
    await vi.waitFor(() => {
      request ??= http.match(API.publicOrganization('tup'))[0];
      expect(request).toBeDefined();
    });
    if (!request) throw new Error('The organization bootstrap request was not started');
    return request;
  }

  beforeEach(() => {
    navigationEvents.length = 0;
    TestBed.configureTestingModule({
      imports: [ApplicationRouterHost],
      providers: [
        provideRouter(routes),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        {
          provide: AuthService,
          useValue: { clearLocalSession: vi.fn(), login: vi.fn() },
        },
        {
          provide: TokenStoreService,
          useValue: {
            isAuthenticated: () => false,
            // The server already said there is no organization session: the route is matched
            // without restoring one first.
            sessionHint: (): SessionHint => 'signed-out',
            organizationId: () => null,
            organizationSlug: () => null,
          },
        },
      ],
    });
    fixture = TestBed.createComponent(ApplicationRouterHost);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    router = TestBed.inject(Router);
    router.events.subscribe(event => navigationEvents.push(event.constructor.name));
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    fixture.destroy();
    http.verify();
    TestBed.resetTestingModule();
  });

  it('retries the public bootstrap when the original scoped route is revisited', async () => {
    const originalUrl = '/o/tup/login?campaign=welcome#activation-token';
    const firstNavigation = router.navigateByUrl(originalUrl);
    const firstRequest = await waitForOrganizationRequest();
    firstRequest.flush(
      { type: '/errors/unavailable', title: 'Unavailable', status: 503 },
      { status: 503, statusText: 'Service Unavailable' },
    );
    await firstNavigation;
    expect(router.url).toContain('/o/tup/organization-unavailable');
    const unavailableUrl = router.parseUrl(router.url);
    expect(unavailableUrl.fragment).toBe('activation-token');
    expect(unavailableUrl.queryParams['campaign']).toBe('welcome');
    expect(unavailableUrl.queryParams['returnUrl']).toBe(
      '/o/tup/login?campaign=welcome#activation-token',
    );

    expect(host.querySelector('app-organization-context-error-page')).not.toBeNull();
    const retryNavigation = router.navigateByUrl(originalUrl);
    const retryRequest = await waitForOrganizationRequest();
    retryRequest.flush({
      slug: 'tup',
      name: 'Tecnicatura Universitaria en Programación',
      logoUrl: null,
      primaryColor: null,
      accessMethods: ['PASSWORD'],
      selfRegistration: false,
    });
    TestBed.flushEffects();
    await retryNavigation;

    await vi.waitFor(() =>
      expect(router.url, navigationEvents.join(' → ')).toBe(
        '/o/tup/login?campaign=welcome#activation-token',
      ),
    );
    fixture.detectChanges();
    expect(host.querySelector('app-login-page')).not.toBeNull();
    expect(host.querySelector('a[href="/o/tup/forgot-password"]')).not.toBeNull();
    expect(TestBed.inject(OrganizationContextService).organization()?.slug).toBe('tup');
  });
});
