import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { API } from '../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../core/http/http-context-tokens';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { PlatformAccountsService } from './platform-accounts.service';

describe('PlatformAccountsService', () => {
  let http: HttpTestingController;
  let service: PlatformAccountsService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(PlatformAccountsService);
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('reads the whole directory quietly only when the screen shows the failure itself', () => {
    TestBed.runInInjectionContext(() => service.all(() => true, { quiet: true }));
    TestBed.tick();
    const quietRead = http.expectOne(`${API.platformAccounts}?page=0&size=100`);
    expect(quietRead.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    quietRead.flush({ items: [], page: 0, size: 100, total_elements: 0, total_pages: 1 });

    // The account access page only uses it to protect the last active account: the toast stays.
    TestBed.runInInjectionContext(() => service.all(() => true));
    TestBed.tick();
    const toastedRead = http.expectOne(`${API.platformAccounts}?page=0&size=100`);
    expect(toastedRead.request.context.get(SKIP_ERROR_TOAST)).toBe(false);
    toastedRead.flush({ items: [], page: 0, size: 100, total_elements: 0, total_pages: 1 });
  });

  it('reads the directory from page 0 and converts account fields from snake_case', async () => {
    const resource = TestBed.runInInjectionContext(() => service.all(() => true));
    TestBed.tick();

    const request = http.expectOne(`${API.platformAccounts}?page=0&size=100`);
    expect(request.request.method).toBe('GET');
    request.flush({
      items: [
        {
          id: 'account-1',
          email: 'operator@example.edu',
          role: 'ADMIN',
          status: 'ACTIVE',
          organization_id: null,
          created_at: '2026-10-01T00:00:00Z',
        },
      ],
      page: 0,
      size: 100,
      total_elements: 1,
      total_pages: 1,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.items[0]?.createdAt).toBe('2026-10-01T00:00:00Z');
    expect(resource.value()?.items[0]?.organizationId).toBeNull();
    expect(resource.value()?.totalElements).toBe(1);
  });

  it('invites by email with the packs and reads the invitation from snake_case', () => {
    let expiresAt = '';
    service
      .invite({ email: 'ada@example.edu', packIds: ['pack-1'] })
      .subscribe(invitation => (expiresAt = invitation.expiresAt));

    const request = http.expectOne(API.platformAccountInvitations);
    expect(request.request.method).toBe('POST');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({ email: 'ada@example.edu', pack_ids: ['pack-1'] });
    request.flush({
      id: 'invitation-1',
      email: 'ada@example.edu',
      state: 'ISSUED',
      pack_ids: ['pack-1'],
      expires_at: '2026-10-08T00:00:00Z',
      created_at: '2026-10-01T00:00:00Z',
    });

    expect(expiresAt).toBe('2026-10-08T00:00:00Z');
  });

  it('resends and revokes a pending invitation through its own endpoints', () => {
    service.resendInvitation('invitation-1').subscribe();
    const resend = http.expectOne(API.resendPlatformAccountInvitation('invitation-1'));
    expect(resend.request.method).toBe('POST');
    resend.flush(null, { status: 204, statusText: 'No Content' });

    service.revokeInvitation('invitation-1').subscribe();
    const revoke = http.expectOne(API.platformAccountInvitation('invitation-1'));
    expect(revoke.request.method).toBe('DELETE');
    revoke.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('uses the dedicated suspension and reactivation actions', () => {
    service.suspend('account-1').subscribe();
    const suspend = http.expectOne(API.suspendPlatformAccount('account-1'));
    expect(suspend.request.method).toBe('POST');
    expect(suspend.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    suspend.flush(null, { status: 204, statusText: 'No Content' });

    service.reactivate('account-1').subscribe();
    const reactivate = http.expectOne(API.reactivatePlatformAccount('account-1'));
    expect(reactivate.request.method).toBe('POST');
    expect(reactivate.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    reactivate.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('keeps the global toast out of every change, since the page names the failure itself', () => {
    service.invite({ email: 'new@example.edu', packIds: [] }).subscribe();
    service.resendInvitation('invitation-1').subscribe();
    service.revokeInvitation('invitation-1').subscribe();
    service.suspend('account-1').subscribe();
    service.reactivate('account-1').subscribe();

    const requests = [
      http.expectOne(API.platformAccountInvitations),
      http.expectOne(API.resendPlatformAccountInvitation('invitation-1')),
      http.expectOne(API.platformAccountInvitation('invitation-1')),
      http.expectOne(API.suspendPlatformAccount('account-1')),
      http.expectOne(API.reactivatePlatformAccount('account-1')),
    ];
    for (const request of requests) {
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush(null, { status: 204, statusText: 'No Content' });
    }
  });
});
