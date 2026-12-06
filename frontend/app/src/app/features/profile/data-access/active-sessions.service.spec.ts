import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { ActiveSessionsService } from './active-sessions.service';

/** GET /api/users/auth/sessions as users-service writes it on the wire. */
const ACTIVE_SESSIONS_WIRE = [
  {
    id: 'sid-current',
    device: 'Windows',
    browser: 'Chrome',
    ip_address: '192.0.2.10',
    country: 'AR',
    city: 'Rosario',
    started_at: '2026-10-06T12:00:00Z',
    last_used_at: '2026-10-06T12:30:00Z',
    current: true,
  },
];

describe('ActiveSessionsService (users-service wire contract)', () => {
  let service: ActiveSessionsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(ActiveSessionsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads active sessions from snake_case as camelCase', async () => {
    const resource = TestBed.runInInjectionContext(() => service.activeSessionsResource());
    TestBed.tick();

    const request = http.expectOne('/api/users/auth/sessions');
    expect(request.request.method).toBe('GET');
    // The page shows a failed read in its own callout, with a retry.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(ACTIVE_SESSIONS_WIRE);
    await TestBed.inject(ApplicationRef).whenStable();

    const session = resource.value()?.[0];
    expect(session?.ipAddress).toBe('192.0.2.10');
    expect(session?.startedAt).toBe('2026-10-06T12:00:00Z');
    expect(session?.lastUsedAt).toBe('2026-10-06T12:30:00Z');
  });

  it('closes one session through the authenticated users endpoint', () => {
    let completed = false;
    service.closeSession('sid-2').subscribe(() => (completed = true));

    const request = http.expectOne('/api/users/auth/sessions/sid-2');
    expect(request.request.method).toBe('DELETE');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null);

    expect(completed).toBe(true);
  });

  it('closes all sessions except the current one', () => {
    service.closeOtherSessions().subscribe();

    const request = http.expectOne('/api/users/auth/sessions');
    expect(request.request.method).toBe('DELETE');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null);
  });
});
