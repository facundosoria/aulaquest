import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../../core/http';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { OrganizationScopedStorageService } from '../../../../../core/organization/organization-scoped-storage.service';
import { MascotSettingsService } from './mascot-settings.service';

const ENDPOINT = '/api/users/me/organization/settings/mascot';

function wire(
  mascot: string,
  onSignIn: boolean,
  forStudents: boolean,
  forStaff: boolean,
): Record<string, unknown> {
  return {
    organization_id: 'org-a',
    mascot,
    on_sign_in: onSignIn,
    for_students: forStudents,
    for_staff: forStaff,
  };
}

describe('MascotSettingsService', () => {
  const scope = signal('tpi:o:org-a:u:ada:');
  let service: MascotSettingsService;
  let http: HttpTestingController;

  beforeEach(() => {
    scope.set('tpi:o:org-a:u:ada:');
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: OrganizationScopedStorageService, useValue: { scope: scope.asReadonly() } },
      ],
    });
    service = TestBed.inject(MascotSettingsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the organization setting only while the capability is enabled', async () => {
    const enabled = signal(false);
    const resource = TestBed.runInInjectionContext(() => service.settingsResource(() => enabled()));
    TestBed.tick();

    http.expectNone(ENDPOINT);
    enabled.set(true);
    TestBed.tick();

    // The settings screen shows a failed read beside the fields, so the read is never toasted.
    const req = http.expectOne(ENDPOINT);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(wire('ROBOT', true, true, false));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()).toEqual({
      organizationId: 'org-a',
      mascot: 'ROBOT',
      onSignIn: true,
      forStudents: true,
      forStaff: false,
    });
  });

  it('reads the value of the new organization instead of keeping the previous one', async () => {
    const resource = TestBed.runInInjectionContext(() => service.settingsResource(() => true));
    TestBed.tick();
    http.expectOne(ENDPOINT).flush(wire('ROBOT', true, true, true));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.mascot).toBe('ROBOT');

    scope.set('tpi:o:org-b:u:ada:');
    TestBed.tick();

    // Organization A's answer is gone while B's is on its way, so a draft cannot start from it.
    expect(resource.hasValue()).toBe(false);
    http.expectOne(ENDPOINT).flush(wire('NONE', false, false, false));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.mascot).toBe('NONE');
  });

  it('sends the four fields snake_cased with PUT and reads the camelCased answer', () => {
    let result: unknown;
    service
      .update({ mascot: 'ROBOT', onSignIn: true, forStudents: false, forStaff: true })
      .subscribe(value => (result = value));

    const req = http.expectOne(ENDPOINT);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({
      mascot: 'ROBOT',
      on_sign_in: true,
      for_students: false,
      for_staff: true,
    });
    // The settings screen shows the failure next to the fields and in its save summary.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(wire('ROBOT', true, false, true));
    expect(result).toEqual({
      organizationId: 'org-a',
      mascot: 'ROBOT',
      onSignIn: true,
      forStudents: false,
      forStaff: true,
    });
  });
});
