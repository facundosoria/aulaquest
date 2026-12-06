import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { API } from '../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../core/http/http-context-tokens';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { LOGO_MAX_BYTES, LogoTooLargeError } from './organization-logo.models';
import { PlatformOrganizationsService } from './platform-organizations.service';

describe('PlatformOrganizationsService', () => {
  let http: HttpTestingController;
  let service: PlatformOrganizationsService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(PlatformOrganizationsService);
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('reads the whole directory quietly: the platform home shows a failed read itself', () => {
    TestBed.runInInjectionContext(() => service.all(() => true));
    TestBed.tick();

    const request = http.expectOne(`${API.platformOrganizations}?page=0&size=100`);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ items: [], page: 0, size: 100, total_elements: 0, total_pages: 1 });
  });

  it('reads the directory from page 0 and maps the Users snake_case page contract', async () => {
    const resource = TestBed.runInInjectionContext(() => service.all(() => true));
    TestBed.tick();

    const request = http.expectOne(`${API.platformOrganizations}?page=0&size=100`);
    expect(request.request.method).toBe('GET');
    request.flush({
      items: [
        {
          id: 'org-1',
          slug: 'engineering',
          name: 'Engineering',
          status: 'ACTIVE',
          created_at: '2026-10-01T00:00:00Z',
          updated_at: '2026-10-02T00:00:00Z',
          initial_admin_invitation_id: 'inv-1',
          initial_admin_invitation: null,
        },
      ],
      page: 0,
      size: 100,
      total_elements: 1,
      total_pages: 1,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.items[0]?.createdAt).toBe('2026-10-01T00:00:00Z');
    expect(resource.value()?.items[0]?.initialAdminInvitationId).toBe('inv-1');
    expect(resource.value()?.totalElements).toBe(1);
  });

  it('loads an organization by id and converts its invitation details', async () => {
    const id = signal<string | undefined>('org-1');
    const resource = TestBed.runInInjectionContext(() => service.organization(id));
    TestBed.tick();

    const request = http.expectOne(API.platformOrganization('org-1'));
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      id: 'org-1',
      slug: 'engineering',
      name: 'Engineering',
      status: 'ACTIVE',
      created_at: '2026-10-01T00:00:00Z',
      updated_at: '2026-10-02T00:00:00Z',
      initial_admin_invitation_id: 'inv-1',
      initial_admin_invitation: {
        id: 'inv-1',
        email: 'admin@example.com',
        role: 'ADMIN',
        state: 'ISSUED',
        expires_at: '2026-10-08T00:00:00Z',
      },
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.initialAdminInvitation?.email).toBe('admin@example.com');
    expect(resource.value()?.initialAdminInvitation?.expiresAt).toBe('2026-10-08T00:00:00Z');
  });

  it('creates an organization with the initial administrator email in snake_case', () => {
    let createdId: string | undefined;
    service
      .create({
        slug: 'engineering',
        name: 'Engineering',
        initialAdminEmail: 'admin@example.com',
      })
      .subscribe(result => (createdId = result.id));

    const request = http.expectOne(API.platformOrganizations);
    expect(request.request.method).toBe('POST');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({
      slug: 'engineering',
      name: 'Engineering',
      initial_admin_email: 'admin@example.com',
    });
    request.flush({
      id: 'org-1',
      slug: 'engineering',
      name: 'Engineering',
      status: 'ACTIVE',
      created_at: '2026-10-01T00:00:00Z',
      updated_at: '2026-10-01T00:00:00Z',
      initial_admin_invitation_id: 'inv-1',
      initial_admin_invitation: {
        id: 'inv-1',
        email: 'admin@example.com',
        role: 'ADMIN',
        state: 'ISSUED',
        expires_at: '2026-10-08T00:00:00Z',
      },
    });

    expect(createdId).toBe('org-1');
  });

  it('suspends an organization through its dedicated POST action', () => {
    service.suspend('org-1').subscribe();

    const request = http.expectOne(API.suspendPlatformOrganization('org-1'));
    expect(request.request.method).toBe('POST');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({});
    request.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('reactivates an organization through its dedicated POST action', () => {
    service.reactivate('org-1').subscribe();

    const request = http.expectOne(API.reactivatePlatformOrganization('org-1'));
    expect(request.request.method).toBe('POST');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({});
    request.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('replaces the complete allowed email-domain list', () => {
    service
      .updateAllowedEmailDomains('org-1', {
        allowedEmailDomains: ['frc.utn.edu.ar', 'example.edu'],
      })
      .subscribe();

    const request = http.expectOne(API.platformOrganizationEmailDomains('org-1'));
    expect(request.request.method).toBe('PUT');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({
      allowed_email_domains: ['frc.utn.edu.ar', 'example.edu'],
    });
    request.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('reads the Git link requirement of an organization quietly', async () => {
    const id = signal<string | undefined>('org-1');
    const resource = TestBed.runInInjectionContext(() => service.gitLinkRequired(id));
    TestBed.tick();

    const request = http.expectOne(API.platformOrganizationGitLinkSettings('org-1'));
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ git_link_required: false });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()).toEqual({ gitLinkRequired: false });
  });

  it('does not read the Git link requirement without an organization id', () => {
    const id = signal<string | undefined>(undefined);
    TestBed.runInInjectionContext(() => service.gitLinkRequired(id));
    TestBed.tick();

    http.expectNone(API.platformOrganizationGitLinkSettings('org-1'));
  });

  it('puts the Git link requirement with snake_case fields', () => {
    let emitted = false;
    service.updateGitLinkRequired('org-1', false).subscribe(() => (emitted = true));

    const request = http.expectOne(API.platformOrganizationGitLinkSettings('org-1'));
    expect(request.request.method).toBe('PUT');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({ git_link_required: false });
    request.flush({ git_link_required: false });
    expect(emitted).toBe(true);
  });

  it('puts the branding with snake_case fields', () => {
    service
      .updateBranding('org-1', {
        displayName: 'Ingeniería',
        primaryColor: null,
      })
      .subscribe();

    const request = http.expectOne(API.platformOrganizationBranding('org-1'));
    expect(request.request.method).toBe('PUT');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({
      display_name: 'Ingeniería',
      primary_color: null,
    });
    request.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('asks for a presigned logo upload with the file type and size', () => {
    const file = new File(['x'], 'logo.png', { type: 'image/png' });
    let key = '';
    service.requestLogoUpload(file).subscribe(r => (key = r.key));

    const request = http.expectOne(API.platformOrganizationLogoUploadUrl);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ content_type: 'image/png', size: 1 });
    request.flush({
      url: 'https://storage/put',
      key: 'logos/k',
      expires_at: '2026-10-01T00:00:00Z',
    });
    expect(key).toBe('logos/k');
  });

  it('confirms the uploaded logo key and emits the updated organization', () => {
    let logoUrl: string | null | undefined;
    service.confirmLogo('org-1', 'logos/k').subscribe(o => (logoUrl = o.logoUrl));

    const request = http.expectOne(API.platformOrganizationLogo('org-1'));
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ key: 'logos/k' });
    request.flush({ id: 'org-1', logo_url: '/api/users/public/organizations/eng/logo/2' });
    expect(logoUrl).toBe('/api/users/public/organizations/eng/logo/2');
  });

  it('deletes the logo', () => {
    service.deleteLogo('org-1').subscribe();

    const request = http.expectOne(API.platformOrganizationLogo('org-1'));
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('uploads a logo: presign, PUT bytes, confirm', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, status: 200 });
    vi.stubGlobal('fetch', fetchMock);
    const file = new File(['x'], 'logo.png', { type: 'image/png' });
    let logoUrl: string | null | undefined;
    service.uploadLogo('org-1', file).subscribe(o => (logoUrl = o.logoUrl));

    // The file is shrunk first (async), so the presign request goes out a tick later.
    (await vi.waitFor(() => http.expectOne(API.platformOrganizationLogoUploadUrl))).flush({
      url: 'https://storage/put',
      key: 'logos/k',
      expires_at: 'x',
    });
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());
    http.expectOne(API.platformOrganizationLogo('org-1')).flush({ logo_url: '/logo/1' });

    expect(fetchMock.mock.calls[0][0]).toBe('https://storage/put');
    expect(logoUrl).toBe('/logo/1');
    vi.unstubAllGlobals();
  });

  it('uploads a logo for a new organization and returns only the key', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, status: 200 }));
    const file = new File(['x'], 'logo.png', { type: 'image/png' });
    let key = '';
    service.uploadLogoFile(file).subscribe(k => (key = k));

    // The file is shrunk first (async), so the presign request goes out a tick later.
    (await vi.waitFor(() => http.expectOne(API.platformOrganizationLogoUploadUrl))).flush({
      url: 'https://storage/put',
      key: 'logos/k',
      expires_at: 'x',
    });
    await vi.waitFor(() => expect(key).toBe('logos/k'));
    vi.unstubAllGlobals();
  });

  it('rejects a logo that is still over 2 MiB after shrinking, before asking for a presigned url', async () => {
    const file = new File(['x'], 'logo.png', { type: 'image/png' });
    Object.defineProperty(file, 'size', { value: LOGO_MAX_BYTES + 1 });
    let error: unknown;
    service.uploadLogoFile(file).subscribe({ error: (e: unknown) => (error = e) });

    await vi.waitFor(() => expect(error).toBeInstanceOf(LogoTooLargeError));
    http.expectNone(API.platformOrganizationLogoUploadUrl);
  });
});
