import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../../core/http';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { OrganizationScopedStorageService } from '../../../../../core/organization/organization-scoped-storage.service';
import { GitLinkSettingsService } from './git-link-settings.service';

const ENDPOINT = '/api/users/me/organization/settings/git-link';
const AUTHOR_ID = '0b6f5c2e-7d1a-4c3b-9e8f-1a2b3c4d5e6f';

function wire(gitLinkRequired: boolean): Record<string, unknown> {
  return {
    git_link_required: gitLinkRequired,
    updated_at: '2026-10-19T10:00:00Z',
    updated_by: AUTHOR_ID,
    updated_by_name: 'Ada Lovelace',
  };
}

describe('GitLinkSettingsService', () => {
  const scope = signal('tpi:o:org-a:u:ada:');
  let service: GitLinkSettingsService;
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
    service = TestBed.inject(GitLinkSettingsService);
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

    // The settings screen shows a failure beside the switch, so the read is never toasted.
    const req = http.expectOne(ENDPOINT);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(wire(true));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()).toEqual({
      gitLinkRequired: true,
      updatedAt: '2026-10-19T10:00:00Z',
      updatedBy: AUTHOR_ID,
      updatedByName: 'Ada Lovelace',
    });
  });

  it('never reads the platform-wide admin route', () => {
    TestBed.runInInjectionContext(() => service.settingsResource(() => true));
    TestBed.tick();

    http.expectNone('/api/users/admin/settings/git-link');
    http.expectOne(ENDPOINT).flush(wire(true));
  });

  it('reads the value of the new organization instead of keeping the previous one', async () => {
    const resource = TestBed.runInInjectionContext(() => service.settingsResource(() => true));
    TestBed.tick();
    http.expectOne(ENDPOINT).flush(wire(true));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.gitLinkRequired).toBe(true);

    scope.set('tpi:o:org-b:u:ada:');
    TestBed.tick();

    // Organization A's answer is gone while B's is on its way, so a draft cannot start from it.
    expect(resource.hasValue()).toBe(false);
    http.expectOne(ENDPOINT).flush(wire(false));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.gitLinkRequired).toBe(false);
  });

  it('sends git_link_required with PUT to the organization route and reads the camelCased answer', () => {
    let result: unknown;
    service.update(false).subscribe(value => (result = value));
    const req = http.expectOne(ENDPOINT);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ git_link_required: false });
    // The settings screen shows the failure next to the switch and in its save summary.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(wire(false));
    expect(result).toEqual({
      gitLinkRequired: false,
      updatedAt: '2026-10-19T10:00:00Z',
      updatedBy: AUTHOR_ID,
      updatedByName: 'Ada Lovelace',
    });
  });
});
