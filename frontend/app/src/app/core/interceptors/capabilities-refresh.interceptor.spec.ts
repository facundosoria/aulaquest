import {
  HttpClient,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { meWithRole } from '../../testing/me-with-role.testing';
import { API } from '../config/api.config';
import { TokenStoreService } from '../services/token-store.service';
import { UserCapabilitiesService } from '../services/user-capabilities.service';
import { capabilitiesRefreshInterceptor } from './capabilities-refresh.interceptor';

describe('capabilitiesRefreshInterceptor', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let capabilities: {
    refreshAfterMutation: ReturnType<typeof vi.fn>;
    refreshAfterForbidden: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    capabilities = {
      refreshAfterMutation: vi.fn(),
      refreshAfterForbidden: vi.fn(),
    };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([capabilitiesRefreshInterceptor])),
        provideHttpClientTesting(),
        { provide: UserCapabilitiesService, useValue: capabilities },
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    controller.verify();
    TestBed.resetTestingModule();
  });

  it('refreshes after a successful Users mutation', () => {
    http.post('/api/users', { email: 'user@example.test' }).subscribe();
    controller.expectOne('/api/users').flush({});

    expect(capabilities.refreshAfterMutation).toHaveBeenCalledOnce();
    expect(capabilities.refreshAfterForbidden).not.toHaveBeenCalled();
  });

  it('refreshes after a 403 without replaying the original request or clearing the session', () => {
    const receivedError = vi.fn();
    http.get('/api/users').subscribe({ error: receivedError });
    controller.expectOne('/api/users').flush({}, { status: 403, statusText: 'Forbidden' });

    expect(receivedError).toHaveBeenCalledOnce();
    expect(receivedError.mock.calls[0]?.[0]).toBeInstanceOf(HttpErrorResponse);
    expect(capabilities.refreshAfterForbidden).toHaveBeenCalledOnce();
    expect(capabilities.refreshAfterMutation).not.toHaveBeenCalled();
    controller.expectNone('/api/users');
  });

  it('does not recursively refresh a failed capabilities request', () => {
    const receivedError = vi.fn();
    http.get('/api/users/me/capabilities').subscribe({ error: receivedError });
    controller
      .expectOne('/api/users/me/capabilities')
      .flush({}, { status: 403, statusText: 'Forbidden' });

    expect(receivedError).toHaveBeenCalledOnce();
    expect(capabilities.refreshAfterForbidden).not.toHaveBeenCalled();
  });
});

/**
 * Cross-check of the 403 path against the real snapshot: a gate 403 (pending account, onboarding,
 * terms) is not an authorization denial, so the refresh it triggers is useless. What must NOT
 * happen is a loop: the refused reload is a capabilities request, which is excluded from the
 * refresh trigger, and the 2 s dedupe keeps a burst of gate 403s to a single reload.
 */
describe('capabilitiesRefreshInterceptor 403 bursts against the real snapshot', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let capabilities: UserCapabilitiesService;

  const session = {
    ...meWithRole('ADMIN'),
    organizationId: 'org-1',
    organizationSlug: 'tup',
  };

  const gateProblem = {
    type: 'https://tpi.utn.frc/errors/pending-account',
    title: 'Account pending',
    status: 403,
    detail: 'The account still has to be validated.',
  };

  const settled = (): Promise<void> => TestBed.inject(ApplicationRef).whenStable();

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([capabilitiesRefreshInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
    TestBed.inject(TokenStoreService).setFromMe(session);
    capabilities = TestBed.inject(UserCapabilitiesService);
    capabilities.sessionEstablished();
    TestBed.tick();
    controller.expectOne(API.meCapabilities).flush({
      user_id: session.id,
      organization_id: session.organizationId,
      version: 1,
      permissions: [],
    });
    await settled();
    TestBed.tick();
  });

  afterEach(() => {
    controller.verify();
    TestBed.resetTestingModule();
  });

  it('does not loop when the reload it triggered is itself refused by the gate', async () => {
    http.get('/api/notifications').subscribe({ error: () => undefined });
    controller
      .expectOne('/api/notifications')
      .flush(gateProblem, { status: 403, statusText: 'Forbidden' });
    TestBed.tick();

    // The one reload the 403 triggers is refused by the same gate: it must not trigger another.
    controller
      .expectOne(API.meCapabilities)
      .flush(gateProblem, { status: 403, statusText: 'Forbidden' });
    await settled();
    TestBed.tick();

    controller.expectNone(API.meCapabilities);
    expect(capabilities.state()).toBe('error');
  });

  it('collapses a burst of gate 403s into a single reload', async () => {
    http.get('/api/notifications').subscribe({ error: () => undefined });
    http.get('/api/alerts').subscribe({ error: () => undefined });
    http.get('/api/users').subscribe({ error: () => undefined });
    controller
      .expectOne('/api/notifications')
      .flush(gateProblem, { status: 403, statusText: 'Forbidden' });
    controller.expectOne('/api/alerts').flush(gateProblem, {
      status: 403,
      statusText: 'Forbidden',
    });
    controller.expectOne('/api/users').flush(gateProblem, {
      status: 403,
      statusText: 'Forbidden',
    });
    TestBed.tick();

    controller.expectOne(API.meCapabilities).flush({
      user_id: session.id,
      organization_id: session.organizationId,
      version: 2,
      permissions: [],
    });
    await settled();
    TestBed.tick();

    controller.expectNone(API.meCapabilities);
  });
});
