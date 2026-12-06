import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { PlatformCalibrationBundleService } from './platform-calibration-bundle.service';

describe('PlatformCalibrationBundleService (wire contract)', () => {
  let http: HttpTestingController;
  let service: PlatformCalibrationBundleService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(PlatformCalibrationBundleService);
  });

  afterEach(() => http.verify());

  it('downloads the generic package of the platform as a blob, quietly', () => {
    service.downloadPackage().subscribe();

    const request = http.expectOne('/api/llm/admin/calibration-package');
    expect(request.request.method).toBe('GET');
    expect(request.request.responseType).toBe('blob');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(new Blob(['zip']));
  });

  it('validates the bundle as the agent wrote it, without converting its keys', () => {
    const bundle = { schema_version: 2, golden_cases: [{ reference_scores: { claridad: 70 } }] };
    let result: unknown;
    service.validate(bundle).subscribe(value => (result = value));

    const request = http.expectOne('/api/llm/admin/rubric-authoring/calibration-bundles:validate');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual(bundle);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ valid: true, errors: [], warnings: [] });
    expect(result).toEqual({ valid: true, errors: [], warnings: [] });
  });

  it('creates the template and the golden set with the idempotency key and a request id', () => {
    let created: unknown;
    service.create({ schema_version: 2 }, 'key-9').subscribe(value => (created = value));

    const request = http.expectOne('/api/llm/admin/rubric-authoring/calibration-bundles');
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toBe('key-9');
    expect(request.request.headers.get('X-Request-Id')).toEqual(expect.any(String));
    request.flush({ rubric_template_id: 't1', golden_set_id: 'g1', warnings: [] });
    expect(created).toEqual({ rubric_template_id: 't1', golden_set_id: 'g1', warnings: [] });
  });
});
