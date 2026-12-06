import { HttpClient, HttpContext, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { OrganizationContextService } from '../organization/organization-context.service';
import { TokenStoreService } from '../services/token-store.service';
import { SILENT_AUTH_CHECK } from './auth-context.tokens';
import { organizationScopeInterceptor } from './organization-scope.interceptor';

describe('organizationScopeInterceptor', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let userRevision: number;
  let organizationRevision: number;

  beforeEach(() => {
    userRevision = 0;
    organizationRevision = 0;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([organizationScopeInterceptor])),
        provideHttpClientTesting(),
        { provide: TokenStoreService, useValue: { scopeRevision: () => userRevision } },
        { provide: OrganizationContextService, useValue: { revision: () => organizationRevision } },
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    controller.verify();
    TestBed.resetTestingModule();
  });

  it('drops a response that arrives after the account scope changes', () => {
    const next = vi.fn();
    http.get('/api/courses').subscribe(next);
    const request = controller.expectOne('/api/courses');

    userRevision += 1;
    request.flush({ content: [] });

    expect(next).not.toHaveBeenCalled();
  });

  it('drops a response that arrives after the organization context changes', () => {
    const next = vi.fn();
    http.get('/api/courses').subscribe(next);
    const request = controller.expectOne('/api/courses');

    organizationRevision += 1;
    request.flush({ content: [] });

    expect(next).not.toHaveBeenCalled();
  });

  it.each([401, 500])('drops a %i error after the account scope changes', status => {
    const error = vi.fn();
    http.get('/api/courses').subscribe({ error });
    const request = controller.expectOne('/api/courses');

    userRevision += 1;
    request.flush(
      { type: '/errors/request-failed', title: 'Request failed', status },
      { status, statusText: status === 401 ? 'Unauthorized' : 'Server Error' },
    );

    expect(error).not.toHaveBeenCalled();
  });

  it('never drops a static asset such as an i18n dictionary when the scope changes', async () => {
    // The dictionary loads in an app initializer through firstValueFrom: a dropped response
    // completes empty, rejects with EmptyError and aborts the boot.
    const dictionary = firstValueFrom(http.get('assets/i18n/es.json'));
    const request = controller.expectOne('assets/i18n/es.json');

    userRevision += 1;
    organizationRevision += 1;
    request.flush({ hello: 'Hola' });

    await expect(dictionary).resolves.toEqual({ hello: 'Hola' });
  });

  it('allows silent /me restoration before the organization route is known', () => {
    const next = vi.fn();
    http
      .get('/api/users/me', { context: new HttpContext().set(SILENT_AUTH_CHECK, true) })
      .subscribe(next);
    controller.expectOne('/api/users/me').flush({ id: 'student-1' });
    expect(next).toHaveBeenCalledOnce();
  });
});
