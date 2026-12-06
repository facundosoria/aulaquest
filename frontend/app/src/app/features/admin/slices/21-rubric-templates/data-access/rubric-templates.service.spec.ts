import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { DRAFT_DIMENSION_WEIGHT, RubricTemplatesService } from './rubric-templates.service';

describe('RubricTemplatesService (wire contract)', () => {
  let http: HttpTestingController;
  let service: RubricTemplatesService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(RubricTemplatesService);
  });

  afterEach(() => http.verify());

  it('creates a draft with the name and the five dimensions llm-service requires', () => {
    service.create('Institucional').subscribe();

    const request = http.expectOne('/api/llm/admin/rubric-templates');
    expect(request.request.method).toBe('POST');
    const body = request.request.body as {
      name: string;
      dimensions: {
        key: string;
        label: string | null;
        anchors: Record<string, unknown> | null;
        weight: number | null;
      }[];
    };
    expect(body.name).toBe('Institucional');
    expect(body.dimensions.map(dimension => dimension.key)).toEqual([
      'AUTONOMY',
      'CLARITY',
      'PROGRESSION',
      'COMPLIANCE',
      'EFFICIENCY',
    ]);
    // The same shape the editor saves: a create without the five dimensions is a 422.
    for (const dimension of body.dimensions) {
      expect(Object.keys(dimension.anchors ?? {})).toEqual(['low', 'medium', 'high']);
      // llm-service stores these columns as NOT NULL, even in a draft (`label`) and with
      // `weight > 0`: nulls are rejected with a 422 no matter the name.
      expect(dimension.label).toBe('');
      expect(dimension.weight).toBe(DRAFT_DIMENSION_WEIGHT);
    }
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({});
  });

  it('saves a draft with its revision as If-Match', () => {
    service.save('t1', 7, { name: 'Institucional', dimensions: [] }).subscribe();

    const request = http.expectOne('/api/llm/admin/rubric-templates/t1');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.headers.get('If-Match')).toBe('7');
    request.flush({});
  });

  it('publishes a draft and starts the next version of a published template', () => {
    service.publish('t1').subscribe();
    service.nextVersion('t2').subscribe();

    const publish = http.expectOne('/api/llm/admin/rubric-templates/t1/publish');
    const next = http.expectOne('/api/llm/admin/rubric-templates/t2/next-version');
    expect(publish.request.method).toBe('POST');
    expect(next.request.method).toBe('POST');
    publish.flush(null);
    next.flush({});
  });

  it('retires a published template with DELETE, quiet: the screen explains a refusal', () => {
    service.retire('t 1').subscribe();

    const request = http.expectOne('/api/llm/admin/rubric-templates/t%201');
    expect(request.request.method).toBe('DELETE');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null, { status: 204, statusText: 'No Content' });
  });
});
