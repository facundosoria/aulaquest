import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CsvImportService } from './csv-import.service';

/**
 * Pins the single-email wire contract with the real `caseConverterInterceptor`:
 * the body leaves as `institutional_email`. The CSV upload contract lives in
 * `roster-upload.wire-contract.spec.ts`.
 */
describe('CsvImportService (courses wire contract)', () => {
  let service: CsvImportService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CsvImportService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('adds a roster entry with the institutional_email wire key', () => {
    service.addRosterEntry('cohort-1', 'usuario14@example.com').subscribe();

    const req = http.expectOne('/api/course/course-cohorts/cohort-1/student-roster/entries');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ institutional_email: 'usuario14@example.com' });
    req.flush(null);
  });
});
