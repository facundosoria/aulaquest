import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../../core/http';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import {
  TrustedDevicesSettingsService,
  toTrustedDevicesSetting,
} from './trusted-devices-settings.service';

const URL = '/api/users/me/organization/settings/trusted-devices';

describe('TrustedDevicesSettingsService', () => {
  let service: TrustedDevicesSettingsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(TrustedDevicesSettingsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('settingResource_organizationAnswer_readsTheDevices', async () => {
    // GIVEN
    const resource = TestBed.runInInjectionContext(() => service.settingResource(() => true));
    TestBed.tick();

    // WHEN
    const request = http.expectOne(URL);
    // The settings screen shows a failed read beside the field, with a retry.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ organization_id: 'org-a', trusted_devices_max: 5 });
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN
    expect(resource.value()).toEqual({ devices: 5 });
  });

  it('settingResource_disabled_makesNoRequest', () => {
    // GIVEN / WHEN
    const resource = TestBed.runInInjectionContext(() => service.settingResource(() => false));
    TestBed.tick();

    // THEN
    http.expectNone(URL);
    expect(resource.value()).toBeUndefined();
    resource.destroy();
  });

  it('settingResource_valueOutOfRange_endsInErrorInsteadOfShowingIt', async () => {
    // GIVEN
    const resource = TestBed.runInInjectionContext(() => service.settingResource(() => true));
    TestBed.tick();

    // WHEN
    http.expectOne(URL).flush({ organization_id: 'org-a', trusted_devices_max: 11 });
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN
    expect(resource.status()).toBe('error');
    expect(resource.hasValue()).toBe(false);
  });

  it.each([3, 0])('update_%d_putsItInSnakeCaseAndReturnsTheSentValue', devices => {
    // GIVEN
    let result: unknown;

    // WHEN
    service.update(devices).subscribe(value => (result = value));
    const req = http.expectOne(URL);
    req.flush({ organization_id: 'org-a', trusted_devices_max: devices });

    // THEN
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ trusted_devices_max: devices });
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(result).toEqual({ devices });
  });

  it.each([
    ['an empty body (204)', null, 204],
    ['a body that is not JSON', 'not json at all', 200],
    ['another shape', { saved: true }, 200],
    ['a value outside 0..10', { trusted_devices_max: 11 }, 200],
  ])('update_%s_stillReportsTheSaveAsDone', (_label, body, status) => {
    // GIVEN
    let result: unknown;
    let failure: unknown;

    // WHEN
    service.update(7).subscribe({
      next: value => (result = value),
      error: (error: unknown) => (failure = error),
    });
    http.expectOne(URL).flush(body, { status, statusText: 'OK' });

    // THEN
    expect(failure).toBeUndefined();
    expect(result).toEqual({ devices: 7 });
  });
});

describe('toTrustedDevicesSetting', () => {
  it.each([0, 1, 5, 10])('accepts %d devices', devices => {
    expect(toTrustedDevicesSetting({ trustedDevicesMax: devices })).toEqual({ devices });
  });

  it.each([
    ['below the range', { trustedDevicesMax: -1 }],
    ['above the range', { trustedDevicesMax: 11 }],
    ['a fraction', { trustedDevicesMax: 5.5 }],
    ['text', { trustedDevicesMax: '5' }],
    ['null', { trustedDevicesMax: null }],
    ['a missing value', {}],
    ['a body that is not an object', 'x'],
    ['an empty body', null],
  ])('rejects %s', (_label, raw) => {
    expect(() => toTrustedDevicesSetting(raw)).toThrow();
  });
});
