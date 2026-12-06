import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { API } from '../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../core/http/http-context-tokens';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { OrganizationDomainsService } from './organization-domains.service';

const SETTINGS = '/api/backoffice/system-settings';

function settingsWith(domains: unknown): unknown[] {
  return [
    { key: 'SYS-01', value: 'es', version: 1 },
    { key: 'SYS-06', value: domains, version: 3 },
  ];
}

describe('OrganizationDomainsService', () => {
  const organizationId = signal<string | null>('org-a');
  let http: HttpTestingController;
  let service: OrganizationDomainsService;

  beforeEach(() => {
    organizationId.set('org-a');
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        {
          provide: TokenStoreService,
          useValue: {
            isAuthenticated: signal(true).asReadonly(),
            organizationId: organizationId.asReadonly(),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(OrganizationDomainsService);
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('reads the domains of the organization from the Backoffice settings (SYS-06)', async () => {
    const policy = service.currentOrganization();
    TestBed.tick();

    const request = http.expectOne(SETTINGS);
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(settingsWith(['example.edu']));
    await TestBed.inject(ApplicationRef).whenStable();

    expect(policy.value()).toEqual({
      organizationId: 'org-a',
      allowedEmailDomains: ['example.edu'],
    });
  });

  it('never reads the domains from the Users organization route', () => {
    service.currentOrganization();
    TestBed.tick();

    http.expectNone(req => req.url.includes('/api/users/me/organization/allowed-email-domains'));
    http.expectOne(SETTINGS).flush(settingsWith(['example.edu']));
  });

  it('reads an empty list as no restriction instead of failing or inventing a default', async () => {
    const policy = service.currentOrganization();
    TestBed.tick();

    http.expectOne(SETTINGS).flush(settingsWith([]));
    await TestBed.inject(ApplicationRef).whenStable();

    expect(policy.error()).toBeUndefined();
    expect(policy.hasValue()).toBe(true);
    expect(policy.value()?.allowedEmailDomains).toEqual([]);
  });

  it('fails when the settings carry no SYS-06, instead of reading it as unrestricted', async () => {
    const policy = service.currentOrganization();
    TestBed.tick();

    http.expectOne(SETTINGS).flush([{ key: 'SYS-01', value: 'es', version: 1 }]);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(policy.hasValue()).toBe(false);
    expect(policy.error()).toBeDefined();
  });

  it('shows no policy while the settings load', () => {
    const policy = service.currentOrganization();
    TestBed.tick();

    expect(policy.hasValue()).toBe(false);
    expect(policy.error()).toBeUndefined();
    http.expectOne(SETTINGS).flush(settingsWith(['a.edu']));
  });

  it('drops the policy of organization A and reads the one of B when the scope changes', async () => {
    const policy = service.currentOrganization();
    TestBed.tick();
    http.expectOne(SETTINGS).flush(settingsWith(['a.edu']));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(policy.value()?.allowedEmailDomains).toEqual(['a.edu']);

    organizationId.set('org-b');
    TestBed.tick();

    expect(policy.hasValue()).toBe(false);
    http.expectOne(SETTINGS).flush(settingsWith(['b.edu']));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(policy.value()).toEqual({
      organizationId: 'org-b',
      allowedEmailDomains: ['b.edu'],
    });
  });

  it('saves the full list as SYS-06, `[]` included', () => {
    let saved = false;
    service.updateCurrentOrganization([]).subscribe(() => (saved = true));

    const update = http.expectOne(`${SETTINGS}/SYS-06`);
    expect(update.request.method).toBe('PUT');
    expect(update.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(update.request.body).toEqual({ value: [] });
    update.flush({ key: 'SYS-06', value: [], version: 4 });
    expect(saved).toBe(true);
  });

  it('previews the impact in Users and sends the normalized list', () => {
    let impact: unknown;
    service.previewCurrentOrganization(['frc.utn.edu.ar']).subscribe(value => (impact = value));
    const preview = http.expectOne(API.myOrganizationEmailDomainsImpact);
    expect(preview.request.method).toBe('POST');
    expect(preview.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(preview.request.body).toEqual({ domains: ['frc.utn.edu.ar'] });
    preview.flush({
      accounts_total: 12,
      accounts_outside: 2,
      domains_in_use_elsewhere: { 'frc.utn.edu.ar': 3 },
    });
    expect(impact).toEqual({
      accountsTotal: 12,
      accountsOutside: 2,
      domainsInUseElsewhere: { 'frc.utn.edu.ar': 3 },
    });
  });
});
