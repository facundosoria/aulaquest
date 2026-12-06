import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { Observable } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';

import { TrustedDevice, TrustedDevicesApi } from './trusted-devices.api';

describe('TrustedDevicesApi', () => {
  let api: TrustedDevicesApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    api = TestBed.inject(TrustedDevicesApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the list in camelCase', async () => {
    const resource = TestBed.runInInjectionContext(() => api.listResource());
    TestBed.tick();

    const req = http.expectOne('/api/users/auth/trusted-devices');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.request.body).toBeNull();
    expect(req.request.withCredentials).toBe(false);
    req.flush({
      max_devices: 5,
      trimmed: 1,
      items: [
        {
          id: 'd1',
          device: 'Windows',
          browser: 'Chrome',
          ip_address: '10.0.0.1',
          country: 'AR',
          city: 'Córdoba',
          created_at: '2026-10-01T10:00:00Z',
          last_used_at: '2026-10-02T10:00:00Z',
          current: true,
        },
      ],
    });

    await vi.waitFor(() => {
      TestBed.tick();
      expect(resource.hasValue()).toBe(true);
    });
    const list = resource.value();
    expect(list?.maxDevices).toBe(5);
    expect(list?.trimmed).toBe(1);
    expect(list?.items[0].ipAddress).toBe('10.0.0.1');
    expect(list?.items[0].lastUsedAt).toBe('2026-10-02T10:00:00Z');
  });

  it.each([401, 500])(
    'exposes a failed list read (status %i) as the resource error',
    async status => {
      const resource = TestBed.runInInjectionContext(() => api.listResource());
      TestBed.tick();

      http
        .expectOne('/api/users/auth/trusted-devices')
        .flush({ code: 'DEVICE_ERROR' }, { status, statusText: 'Request failed' });
      await vi.waitFor(() => {
        TestBed.tick();
        expect(resource.error()).toBeInstanceOf(HttpErrorResponse);
      });
      expect(resource.hasValue()).toBe(false);
    },
  );

  it('renames a device with a PATCH and reads the updated item', () => {
    let item: TrustedDevice | undefined;
    api.rename('d1', 'Notebook de casa').subscribe(value => (item = value));

    const req = http.expectOne('/api/users/auth/trusted-devices/d1');
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ name: 'Notebook de casa' });
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ id: 'd1', name: 'Notebook de casa', last_used_at: '2026-10-02T10:00:00Z' });

    expect(item?.name).toBe('Notebook de casa');
    expect(item?.lastUsedAt).toBe('2026-10-02T10:00:00Z');
  });

  it('revokes one device by id', () => {
    const complete = vi.fn();
    const error = vi.fn();
    api.revoke('d1').subscribe({ complete, error });

    const req = http.expectOne('/api/users/auth/trusted-devices/d1');
    expect(req.request.method).toBe('DELETE');
    expect(req.request.body).toBeNull();
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null, { status: 204, statusText: 'No Content' });
    expect(complete).toHaveBeenCalledOnce();
    expect(error).not.toHaveBeenCalled();
  });

  it('revokes every device', () => {
    const complete = vi.fn();
    const error = vi.fn();
    api.revokeAll().subscribe({ complete, error });

    const req = http.expectOne('/api/users/auth/trusted-devices');
    expect(req.request.method).toBe('DELETE');
    expect(req.request.body).toBeNull();
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null, { status: 204, statusText: 'No Content' });
    expect(complete).toHaveBeenCalledOnce();
    expect(error).not.toHaveBeenCalled();
  });

  it.each([null, '', '  '])('reads the server-cleared name for input %j', name => {
    let item: TrustedDevice | undefined;
    api.rename('d1', name).subscribe(value => (item = value));
    const req = http.expectOne('/api/users/auth/trusted-devices/d1');
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ name });
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ id: 'd1', name: null });

    expect(item?.name).toBeNull();
  });

  it('reads the server-trimmed name while preserving the rename payload', () => {
    let item: TrustedDevice | undefined;
    api.rename('d1', '  Work laptop  ').subscribe(value => (item = value));
    const req = http.expectOne('/api/users/auth/trusted-devices/d1');
    expect(req.request.body).toEqual({ name: '  Work laptop  ' });
    req.flush({ id: 'd1', name: 'Work laptop' });

    expect(item?.name).toBe('Work laptop');
  });

  it.each([
    { operation: 'rename', status: 422, url: '/api/users/auth/trusted-devices/d1' },
    { operation: 'rename', status: 404, url: '/api/users/auth/trusted-devices/d1' },
    { operation: 'revoke', status: 403, url: '/api/users/auth/trusted-devices/d1' },
    { operation: 'revokeAll', status: 409, url: '/api/users/auth/trusted-devices' },
  ] as const)('propagates $operation errors with status $status', ({ operation, status, url }) => {
    const request: Observable<unknown> = {
      rename: () => api.rename('d1', 'Work'),
      revoke: () => api.revoke('d1'),
      revokeAll: () => api.revokeAll(),
    }[operation]();
    let error: HttpErrorResponse | undefined;
    request.subscribe({ error: (value: HttpErrorResponse) => (error = value) });
    http.expectOne(url).flush(
      {
        code: 'DEVICE_ERROR',
        request_id: 'r-device',
        errors: [{ field: 'name', code: 'INVALID' }],
      },
      { status, statusText: 'Request failed' },
    );
    expect(error).toBeInstanceOf(HttpErrorResponse);
    expect(error?.status).toBe(status);
    expect(error?.url).toBe(url);
    expect(error?.error).toEqual({
      code: 'DEVICE_ERROR',
      requestId: 'r-device',
      errors: [{ field: 'name', code: 'INVALID' }],
    });
  });

  it('routes every operation through the shared HTTP service', () => {
    const shared = TestBed.inject(HttpGenericService);
    const readResource = vi.spyOn(shared, 'resource');
    const patch = vi.spyOn(shared, 'patch');
    const remove = vi.spyOn(shared, 'delete');

    TestBed.runInInjectionContext(() => api.listResource());
    TestBed.tick();
    http
      .expectOne('/api/users/auth/trusted-devices')
      .flush({ max_devices: 0, trimmed: 0, items: [] });
    api.rename('d1', null).subscribe();
    http.expectOne('/api/users/auth/trusted-devices/d1').flush({ id: 'd1', name: null });
    api.revoke('d1').subscribe();
    http.expectOne('/api/users/auth/trusted-devices/d1').flush(null);
    api.revokeAll().subscribe();
    http.expectOne('/api/users/auth/trusted-devices').flush(null);

    expect(readResource).toHaveBeenCalledOnce();
    expect(patch).toHaveBeenCalledOnce();
    expect(patch.mock.calls[0].slice(0, 2)).toEqual([
      '/api/users/auth/trusted-devices/d1',
      { name: null },
    ]);
    expect(remove.mock.calls.map(([url]) => url)).toEqual([
      '/api/users/auth/trusted-devices/d1',
      '/api/users/auth/trusted-devices',
    ]);
  });
});
