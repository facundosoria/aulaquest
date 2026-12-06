import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { PlatformOrganizationSummaryExportService } from './platform-organization-summary-export.service';

describe('PlatformOrganizationSummaryExportService', () => {
  const ORGANIZATION = '20000000-0000-4000-8000-000000000002';
  const BASE = `/backoffice/platform/organizations/${ORGANIZATION}/summary-exports`;
  let service: PlatformOrganizationSummaryExportService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        PlatformOrganizationSummaryExportService,
      ],
    });
    service = TestBed.inject(PlatformOrganizationSummaryExportService);
    http = TestBed.inject(HttpTestingController);
    service.forOrganization(ORGANIZATION);
  });

  afterEach(() => http.verify());

  it('posts only the period and the language to the platform route of the organization', () => {
    service
      .request({
        exportType: 'ORGANIZATION_SUMMARY',
        format: 'PDF',
        organizationSummary: {
          from: '2026-10-01',
          to: '2026-10-31',
          courses: [{ id: 'cohort-1', name: 'Ignored' }],
        },
      })
      .subscribe();

    const request = http.expectOne(req => req.url.endsWith(BASE));
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ from: '2026-10-01', to: '2026-10-31', language: 'es' });
    request.flush({});
  });

  it('reads the status and the file of a job under the same route', () => {
    service.status('job-1').subscribe();
    http.expectOne(req => req.url.endsWith(`${BASE}/job-1`)).flush({});

    service.download('job-1').subscribe();
    http.expectOne(req => req.url.endsWith(`${BASE}/job-1/download`)).flush(new Blob());
  });
});
