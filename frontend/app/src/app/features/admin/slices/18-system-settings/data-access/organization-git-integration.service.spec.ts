import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { OrganizationGitIntegrationService } from './organization-git-integration.service';

const ENDPOINT = '/api/backoffice/git-integrations/organization-repository';
const ORG_A = '00000000-0000-4000-8000-000000000001';
const ORG_B = '00000000-0000-4000-8000-000000000002';

describe('OrganizationGitIntegrationService', () => {
  let service: OrganizationGitIntegrationService;
  let http: HttpTestingController;
  let canManage: ReturnType<typeof signal<boolean>>;
  let organizationId: ReturnType<typeof signal<string | null>>;

  beforeEach(() => {
    canManage = signal(true);
    organizationId = signal<string | null>(ORG_A);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'manageOrganizationGit' && canManage(),
          },
        },
        {
          provide: TokenStoreService,
          useValue: { organizationId: (): string | null => organizationId() },
        },
      ],
    });
    service = TestBed.inject(OrganizationGitIntegrationService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('loads the organization endpoint without calling resolved or Courses', async () => {
    const resource = TestBed.runInInjectionContext(() => service.integrationResource());
    TestBed.tick();
    const request = http.expectOne(ENDPOINT);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      provider: 'GITHUB',
      organization: 'org-login',
      organization_id: ORG_A,
      api_base_url: 'https://api.github.com',
      installation_id: 123,
      enabled: false,
      status: 'ACTIVE',
      updated_at: '2026-10-24T12:00:00Z',
    });
    await Promise.resolve();

    expect(resource.value()?.organization).toBe('org-login');
    expect(resource.value()?.organizationId).toBe(ORG_A);
    expect(resource.value()?.installationId).toBe(123);
    expect(resource.value()?.enabled).toBe(false);
    http.expectNone(`${ENDPOINT}/resolved`);
    resource.destroy();
  });

  it('does not request anything without the organization capability', () => {
    canManage.set(false);
    const resource = TestBed.runInInjectionContext(() => service.integrationResource());
    TestBed.tick();

    http.expectNone(ENDPOINT);
    expect(resource.value()).toBeUndefined();
    resource.destroy();
  });

  it('does not request anything without an organization session', () => {
    organizationId.set(null);
    const resource = TestBed.runInInjectionContext(() => service.integrationResource());
    TestBed.tick();

    http.expectNone(ENDPOINT);
    expect(resource.value()).toBeUndefined();
    resource.destroy();
  });

  it('rejects a response that belongs to another organization', async () => {
    const resource = TestBed.runInInjectionContext(() => service.integrationResource());
    TestBed.tick();
    http.expectOne(ENDPOINT).flush({
      provider: 'GITHUB',
      organization: 'org-b',
      organization_id: ORG_B,
      api_base_url: 'https://api.github.com',
      installation_id: 999,
      enabled: true,
      status: 'ACTIVE',
      updated_at: '2026-10-24T12:00:00Z',
    });
    await Promise.resolve();

    expect(resource.hasValue()).toBe(false);
    expect(resource.error()).toBeDefined();
    resource.destroy();
  });

  it('rejects a response without the organization id', async () => {
    const resource = TestBed.runInInjectionContext(() => service.integrationResource());
    TestBed.tick();
    http.expectOne(ENDPOINT).flush({
      provider: 'GITHUB',
      organization: 'org-login',
      api_base_url: 'https://api.github.com',
      installation_id: 123,
      enabled: true,
      status: 'ACTIVE',
      updated_at: '2026-10-24T12:00:00Z',
    });
    await Promise.resolve();

    expect(resource.hasValue()).toBe(false);
    expect(resource.error()).toBeDefined();
    resource.destroy();
  });

  it('rejects a null organization id', async () => {
    const resource = TestBed.runInInjectionContext(() => service.integrationResource());
    TestBed.tick();
    http.expectOne(ENDPOINT).flush({
      provider: 'GITHUB',
      organization: 'org-login',
      organization_id: null,
      api_base_url: 'https://api.github.com',
      installation_id: 123,
      enabled: true,
      status: 'ACTIVE',
      updated_at: '2026-10-24T12:00:00Z',
    });
    await Promise.resolve();

    expect(resource.hasValue()).toBe(false);
    expect(resource.error()).toBeDefined();
    resource.destroy();
  });

  it('refetches for another organization instead of keeping the previous installation', async () => {
    const resource = TestBed.runInInjectionContext(() => service.integrationResource());
    TestBed.tick();
    http.expectOne(ENDPOINT).flush({
      provider: 'GITHUB',
      organization: 'org-a-login',
      organization_id: ORG_A,
      api_base_url: 'https://api.github.com',
      installation_id: 1,
      enabled: true,
      status: 'ACTIVE',
      updated_at: '2026-10-24T12:00:00Z',
    });
    await Promise.resolve();
    expect(resource.value()?.organization).toBe('org-a-login');

    organizationId.set(ORG_B);
    TestBed.tick();
    http.expectOne(ENDPOINT).flush({
      provider: 'GITHUB',
      organization: 'org-b-login',
      organization_id: ORG_B,
      api_base_url: 'https://api.github.com',
      installation_id: 2,
      enabled: true,
      status: 'ACTIVE',
      updated_at: '2026-10-24T12:00:00Z',
    });
    await Promise.resolve();

    expect(resource.value()?.organization).toBe('org-b-login');
    expect(resource.value()?.installationId).toBe(2);
    resource.destroy();
  });

  it('starts an installation with the focal return path and no organization id', () => {
    let response: unknown;
    service.startInstallation(`/o/${ORG_A}/admin/settings`).subscribe(value => (response = value));
    const request = http.expectOne(`${ENDPOINT}/installations`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ return_path: `/o/${ORG_A}/admin/settings` });
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      authorization_url: 'https://github.com/apps/example/installations/new?state=opaque',
      expires_at: '2026-10-24T12:00:00Z',
    });

    expect(response).toEqual({
      authorizationUrl: 'https://github.com/apps/example/installations/new?state=opaque',
      expiresAt: '2026-10-24T12:00:00Z',
    });
  });
});
