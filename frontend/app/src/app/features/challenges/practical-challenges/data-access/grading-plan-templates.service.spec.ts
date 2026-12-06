import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { firstValueFrom } from 'rxjs';
import { vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { SKIP_ERROR_TOAST, authInterceptor } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../core/services/toast.service';

import { GradingPlanDocument, emptyPlanDocument } from './grading-plan.models';
import {
  GradingPlanTemplateError,
  GradingPlanTemplatesService,
  gradingPlanTemplateEndpoint,
  gradingPlanTemplatesEndpoint,
} from './grading-plan-templates.service';
import {
  planTemplateIdOf,
  planTemplateKey,
  sameTemplateName,
} from './grading-plan-templates.models';

const URL = '/api/practical-challenge/grading-plan-templates';

describe('GradingPlanTemplatesService (wire contract)', () => {
  let http: HttpTestingController;
  let service: GradingPlanTemplatesService;
  const toast = { error: vi.fn(), success: vi.fn(), warning: vi.fn(), info: vi.fn() };

  const document: GradingPlanDocument = {
    ...emptyPlanDocument('JAVA'),
    instructionSections: [{ sectionId: 'tone', title: 'Tone', content: 'Be kind' }],
    items: [
      {
        itemId: 'style',
        source: 'DETERMINISTIC',
        refType: 'DIMENSION',
        refId: 'STYLE',
        weight: 100,
        priority: 1,
        minimum: 40,
        configuration: { label: '', description: '', params: { styleChecks: ['naming'] } },
      },
    ],
  };

  const wireElement = {
    template_id: 't-1',
    name: 'Mine',
    language: 'JAVA',
    document: {
      schema_version: 1,
      language: 'JAVA',
      passing_threshold: 60,
      items: [],
      instruction_sections: [],
    },
    created_at: '2026-01-01T00:00:00Z',
    updated_at: '2026-01-02T00:00:00Z',
  };

  const problem = (status: number): object => ({
    type: 'about:blank',
    title: 'Bad',
    status,
    detail: 'internal detail the user must never see',
    instance: '/x',
    request_id: 'r-1',
  });

  const fail = (status: number) => ({
    status,
    statusText: 'x',
    headers: { 'Content-Type': 'application/problem+json' },
  });

  beforeEach(() => {
    toast.error.mockReset();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: Router, useValue: { navigate: vi.fn(), navigateByUrl: vi.fn(), url: '/x' } },
        { provide: ToastService, useValue: toast },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(GradingPlanTemplatesService);
  });

  afterEach(() => http.verify());

  it('builds the endpoints and the starting-point keys', () => {
    expect(gradingPlanTemplatesEndpoint()).toBe('/practical-challenge/grading-plan-templates');
    expect(gradingPlanTemplateEndpoint('a/b')).toBe(
      '/practical-challenge/grading-plan-templates/a%2Fb',
    );
    expect(planTemplateIdOf(planTemplateKey('t-1'))).toBe('t-1');
    expect(planTemplateIdOf('basic')).toBeNull();
    expect(sameTemplateName(' Entrega ', 'ENTREGA')).toBe(true);
  });

  it('creates with a snake_case body, document included, and reads the answer in camelCase', async () => {
    const created = firstValueFrom(service.create('Mine', document));
    const request = http.expectOne(URL);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      name: 'Mine',
      document: {
        schema_version: 1,
        language: 'JAVA',
        passing_threshold: 60,
        items: [
          {
            item_id: 'style',
            source: 'DETERMINISTIC',
            ref_type: 'DIMENSION',
            ref_id: 'STYLE',
            weight: 100,
            priority: 1,
            minimum: 40,
            configuration: {
              label: '',
              description: '',
              params: { style_checks: ['naming'] },
            },
          },
        ],
        instruction_sections: [{ section_id: 'tone', title: 'Tone', content: 'Be kind' }],
      },
    });
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(wireElement, { status: 201, statusText: 'Created' });

    const template = await created;
    expect(template.templateId).toBe('t-1');
    expect(template.document.passingThreshold).toBe(60);
    expect(template.updatedAt).toBe('2026-01-02T00:00:00Z');
  });

  it('lists by language as a raw array and replaces and deletes by id', async () => {
    const replaced = firstValueFrom(service.replace('t-1', 'Mine', document));
    const put = http.expectOne(`${URL}/t-1`);
    expect(put.request.method).toBe('PUT');
    expect(Object.keys(put.request.body as object)).toEqual(['name', 'document']);
    put.flush(wireElement);
    expect((await replaced).templateId).toBe('t-1');

    const removed = firstValueFrom(service.remove('t-1'));
    const del = http.expectOne(`${URL}/t-1`);
    expect(del.request.method).toBe('DELETE');
    expect(del.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    del.flush(null, { status: 204, statusText: 'No Content' });
    expect(await removed).toBeUndefined();
  });

  it('turns a problem+json 400 and 404 into template errors, without toast or detail', async () => {
    const bad = firstValueFrom(service.create('Mine', document)).catch((e: unknown) => e);
    http.expectOne(URL).flush(problem(400), fail(400));
    const rejected = (await bad) as GradingPlanTemplateError;
    expect(rejected).toBeInstanceOf(GradingPlanTemplateError);
    expect(rejected.isRejected).toBe(true);
    expect(rejected.isNotFound).toBe(false);

    const gone = firstValueFrom(service.remove('t-9')).catch((e: unknown) => e);
    http.expectOne(`${URL}/t-9`).flush(problem(404), fail(404));
    const missing = (await gone) as GradingPlanTemplateError;
    expect(missing.isNotFound).toBe(true);
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('keeps the list read quiet, unfiltered by language, and reads the array in camelCase', async () => {
    const list = TestBed.runInInjectionContext(() => service.list(() => true));
    TestBed.tick();
    const request = http.expectOne(candidate => candidate.url === URL);
    // Names are unique across languages, so the whole list is read and the caller narrows it.
    expect(request.request.params.has('language')).toBe(false);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush([wireElement]);
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await new Promise(resolve => setTimeout(resolve));
    }

    const [template] = list.value() ?? [];
    expect(template.templateId).toBe('t-1');
    expect(template.createdAt).toBe('2026-01-01T00:00:00Z');
    expect(template.document.passingThreshold).toBe(60);
    expect(template.document.instructionSections).toEqual([]);
  });
});
