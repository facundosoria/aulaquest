import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { WhitelistRequest } from '../../admin/data-access/admin-users.model';
import { AdminUsersService } from '../../admin/data-access/admin-users.service';
import { ProfileService } from './profile.service';

describe('Whitelist requests (users-service wire contract)', () => {
  let service: ProfileService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(ProfileService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('posts the self-service request to /api/users/whitelist/requests', () => {
    let response: WhitelistRequest | undefined;
    service
      .createWhitelistRequest({ email: 'usuario20@example.com', reason: 'Nuevo profesor' })
      .subscribe(value => (response = value));

    const req = http.expectOne('/api/users/whitelist/requests');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ email: 'usuario20@example.com', reason: 'Nuevo profesor' });
    // The drawer explains every failure in its own callout.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ id: 'wr-1' });

    expect(response?.id).toBe('wr-1');
  });

  it('sends the whitelist rejection reason in snake_case', () => {
    TestBed.inject(AdminUsersService)
      .reviewWhitelistRequest('wr-1', {
        approve: false,
        rejectionReason: 'Missing justification',
      })
      .subscribe();

    const req = http.expectOne('/api/users/whitelist/requests/wr-1');
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({
      approve: false,
      rejection_reason: 'Missing justification',
    });
    expect(req.request.body).not.toHaveProperty('rejectionReason');
    req.flush(null);
  });

  it('reads the whitelist rejection reason from snake_case as camelCase', () => {
    let response: WhitelistRequest[] | undefined;
    TestBed.inject(AdminUsersService)
      .listWhitelistRequests()
      .subscribe(value => (response = value));

    const req = http.expectOne(r => r.url === '/api/users/whitelist/requests/paged');
    expect(req.request.method).toBe('GET');
    req.flush({
      content: [
        {
          id: 'wr-1',
          email: 'usuario20@example.com',
          status: 'REJECTED',
          rejection_reason: 'Missing justification',
        },
      ],
      page: 0,
      size: 20,
      total_elements: 1,
      total_pages: 1,
    });

    expect(response?.[0].rejectionReason).toBe('Missing justification');
    expect(response?.[0]).not.toHaveProperty('rejection_reason');
  });

  it('counts the review queue through the summary endpoint, reading its snake_case total', async () => {
    const summary = TestBed.runInInjectionContext(() => service.whitelistRequestsSummaryResource());
    TestBed.tick();

    const req = http.expectOne('/api/users/whitelist/requests/summary');
    expect(req.request.method).toBe('GET');
    expect(req.request.params.keys()).toEqual([]);
    // The profile shows its own failure state, so the interceptor must not toast it too.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ total_elements: 9, pending: 3, approved: 4, rejected: 1, expired: 1 });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(summary.value()).toEqual({
      totalElements: 9,
      pending: 3,
      approved: 4,
      rejected: 1,
      expired: 1,
    });
  });
});
