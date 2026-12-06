import { HttpClient, HttpContext, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import {
  SESSION_NAMESPACE_HEADER,
  sessionNamespaceInterceptor,
} from './session-namespace.interceptor';
import { REQUEST_SESSION_NAMESPACE } from './auth-context.tokens';

describe('sessionNamespaceInterceptor', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let router: { url: string };

  beforeEach(() => {
    router = { url: '/platform/organizations' };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([sessionNamespaceInterceptor])),
        provideHttpClientTesting(),
        { provide: Router, useValue: router },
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

  it('marks API calls made from the platform namespace', () => {
    http.get('/api/users/platform/organizations').subscribe();

    const req = controller.expectOne('/api/users/platform/organizations');
    expect(req.request.headers.get(SESSION_NAMESPACE_HEADER)).toBe('platform');
    req.flush([]);
  });

  it('leaves organization calls on the original cookie', () => {
    router.url = '/o/tup/dashboard';
    http.get('/api/users/me').subscribe();

    const req = controller.expectOne('/api/users/me');
    expect(req.request.headers.has(SESSION_NAMESPACE_HEADER)).toBe(false);
    req.flush({});
  });

  it('does not tag requests that are not for the API', () => {
    http.get('/assets/i18n/es.json').subscribe();

    const req = controller.expectOne('/assets/i18n/es.json');
    expect(req.request.headers.has(SESSION_NAMESPACE_HEADER)).toBe(false);
    req.flush({});
  });

  it('uses the explicit organization session while the previous page still belongs to platform', () => {
    http
      .get('/api/users/me', {
        context: new HttpContext().set(REQUEST_SESSION_NAMESPACE, 'organization'),
      })
      .subscribe();
    const req = controller.expectOne('/api/users/me');
    expect(req.request.headers.has(SESSION_NAMESPACE_HEADER)).toBe(false);
    req.flush({});
  });

  it('uses the explicit platform session while the router still shows an organization', () => {
    router.url = '/o/academy/dashboard';
    http
      .get('/api/users/me', {
        context: new HttpContext().set(REQUEST_SESSION_NAMESPACE, 'platform'),
      })
      .subscribe();
    const req = controller.expectOne('/api/users/me');
    expect(req.request.headers.get(SESSION_NAMESPACE_HEADER)).toBe('platform');
    req.flush({});
  });
});
