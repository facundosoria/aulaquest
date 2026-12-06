import { HttpClient, HttpContext, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { OrganizationContextService } from '../organization/organization-context.service';
import { TokenStoreService } from '../services/token-store.service';
import { authOrganizationInterceptor } from './auth-organization.interceptor';
import { REQUEST_SESSION_NAMESPACE } from './auth-context.tokens';

describe('authOrganizationInterceptor', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let router: { url: string };
  let contextSlug: string | null;
  let tokenSlug: string | null;

  beforeEach(() => {
    router = { url: '/o/tup/login' };
    contextSlug = 'tup';
    tokenSlug = null;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authOrganizationInterceptor])),
        provideHttpClientTesting(),
        { provide: Router, useValue: router },
        {
          provide: OrganizationContextService,
          useValue: { slug: (): string | null => contextSlug },
        },
        {
          provide: TokenStoreService,
          useValue: { organizationSlug: (): string | null => tokenSlug },
        },
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    controller.verify();
    history.replaceState({}, '', '/');
    TestBed.resetTestingModule();
  });

  it('attaches the organization slug to public auth commands and OAuth start requests', () => {
    http.post('/api/users/public/auth/login', { email: 'ana@example.com' }).subscribe();
    const login = controller.expectOne('/api/users/public/auth/login');
    expect(login.request.body).toEqual({ email: 'ana@example.com', organizationSlug: 'tup' });
    login.flush({});

    http.post('/api/users/me/git-links/GITHUB/start', {}).subscribe();
    const oauth = controller.expectOne('/api/users/me/git-links/GITHUB/start');
    expect(oauth.request.body).toEqual({ organizationSlug: 'tup' });
    oauth.flush({});
  });

  it('uses the platform namespace for platform authentication', () => {
    router.url = '/platform/login';
    http.post('/api/users/public/auth/login', { email: 'platform@example.com' }).subscribe();
    const login = controller.expectOne('/api/users/public/auth/login');
    expect(login.request.body).toEqual({ email: 'platform@example.com', namespace: 'platform' });
    login.flush({});
  });

  it('prefers the initial organization URL over stale context and session claims', () => {
    history.replaceState({}, '', '/o/tup/dashboard');
    router.url = '/';
    contextSlug = 'old';
    tokenSlug = 'old';

    http.post('/api/users/public/auth/refresh', { organizationSlug: 'old' }).subscribe();
    const refresh = controller.expectOne('/api/users/public/auth/refresh');
    expect(refresh.request.body).toEqual({ organizationSlug: 'tup' });
    refresh.flush({});
  });

  it.each(['/platform/login', '/o/other/dashboard'])(
    'preserves an explicit organization refresh while the router still shows %s',
    url => {
      router.url = url;
      contextSlug = 'other';
      tokenSlug = 'other';
      http
        .post(
          '/api/users/public/auth/refresh',
          { organizationSlug: 'academy' },
          {
            context: new HttpContext().set(REQUEST_SESSION_NAMESPACE, 'organization'),
          },
        )
        .subscribe();
      const refresh = controller.expectOne('/api/users/public/auth/refresh');
      expect(refresh.request.body).toEqual({ organizationSlug: 'academy' });
      refresh.flush({});
    },
  );
});
