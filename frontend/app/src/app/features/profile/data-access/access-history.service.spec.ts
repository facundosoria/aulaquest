import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { AccessHistoryService } from './access-history.service';

/** GET /api/users/me/access-history as users-service writes it on the wire. */
const PAGE_WIRE = {
  content: [
    {
      logged_in_at: '2026-10-07T12:00:00Z',
      ip_address: '190.1.2.3',
      user_agent: 'Mozilla/5.0',
      country: 'AR',
      city: 'Rosario',
    },
    {
      logged_in_at: '2026-10-06T09:30:00Z',
      ip_address: '10.0.0.1',
      user_agent: null,
      country: null,
      city: null,
    },
  ],
  page: 1,
  size: 10,
  total_elements: 12,
  total_pages: 2,
  retention_days: 30,
};

describe('AccessHistoryService (users-service access-history wire contract)', () => {
  let service: AccessHistoryService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(AccessHistoryService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('asks for the zero-based page and size, and reads the answer as camelCase', async () => {
    const page = signal(1);
    const resource = TestBed.runInInjectionContext(() =>
      service.historyResource(
        () => page(),
        () => 10,
      ),
    );
    TestBed.tick();

    const request = http.expectOne('/api/users/me/access-history?page=1&size=10');
    expect(request.request.method).toBe('GET');
    // The panel shows a failed read itself and absorbs the 400 of a page that no longer exists.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(PAGE_WIRE);
    await TestBed.inject(ApplicationRef).whenStable();

    const value = resource.value();
    expect(value?.totalElements).toBe(12);
    expect(value?.totalPages).toBe(2);
    expect(value?.retentionDays).toBe(30);
    expect(value?.content[0]).toEqual({
      loggedInAt: '2026-10-07T12:00:00Z',
      ipAddress: '190.1.2.3',
      userAgent: 'Mozilla/5.0',
      country: 'AR',
      city: 'Rosario',
    });
    expect(value?.content[1].country).toBeNull();
  });

  it('asks again when the page signal changes', async () => {
    const page = signal(0);
    TestBed.runInInjectionContext(() =>
      service.historyResource(
        () => page(),
        () => 10,
      ),
    );
    TestBed.tick();
    http.expectOne('/api/users/me/access-history?page=0&size=10').flush(PAGE_WIRE);
    await TestBed.inject(ApplicationRef).whenStable();

    page.set(1);
    TestBed.tick();
    http.expectOne('/api/users/me/access-history?page=1&size=10').flush(PAGE_WIRE);
  });
});
