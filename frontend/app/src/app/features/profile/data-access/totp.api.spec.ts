import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { TotpApi } from './totp.api';

describe('TotpApi', () => {
  let api: TotpApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(TotpApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the status without the global error toast, because the panel shows the failure', async () => {
    const status = TestBed.runInInjectionContext(() => api.statusResource());
    TestBed.tick();

    const req = http.expectOne('/api/users/me/totp');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ enabled: false, pending: false, recoveryCodesRemaining: 0 });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(status.value()).toEqual({ enabled: false, pending: false, recoveryCodesRemaining: 0 });
    status.destroy();
  });

  it('leaves a failed command to the panel, which shows it in its drawer or modal', () => {
    api.setup('secret').subscribe({ error: () => undefined });
    api.confirm('123456').subscribe({ error: () => undefined });
    api.disable('secret', '123456').subscribe({ error: () => undefined });
    api.regenerateRecoveryCodes('123456').subscribe({ error: () => undefined });

    const requests = http.match(req => req.url.startsWith('/api/users/me/totp'));
    expect(requests).toHaveLength(4);
    for (const req of requests) {
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      req.flush(null, { status: 500, statusText: 'Server Error' });
    }
  });

  it('starts the setup with the password', () => {
    api.setup('secret').subscribe();

    const req = http.expectOne('/api/users/me/totp/setup');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ password: 'secret' });
    req.flush({ secret: 'KEY', otpauthUri: 'otpauth://totp/x' });
  });

  it('confirms with the first code', () => {
    api.confirm('123456').subscribe();

    const req = http.expectOne('/api/users/me/totp/confirm');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ code: '123456' });
    req.flush({ recoveryCodes: [] });
  });

  it('turns it off with a DELETE that carries the password and the code', () => {
    api.disable('secret', '123456').subscribe();

    const req = http.expectOne('/api/users/me/totp');
    expect(req.request.method).toBe('DELETE');
    expect(req.request.body).toEqual({ password: 'secret', code: '123456' });
    req.flush(null);
  });

  it('asks for new recovery codes with a code from the app', () => {
    api.regenerateRecoveryCodes('123456').subscribe();

    const req = http.expectOne('/api/users/me/totp/recovery-codes');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ code: '123456' });
    req.flush({ recoveryCodes: [] });
  });
});
