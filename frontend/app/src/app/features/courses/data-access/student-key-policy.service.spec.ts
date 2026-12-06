import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { StudentKeyPolicyService } from './student-key-policy.service';

describe('StudentKeyPolicyService catalog', () => {
  let service: StudentKeyPolicyService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(StudentKeyPolicyService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('catalog_course_readsTheCatalogAndCamelCasesIt', () => {
    let teachersCanAdd: boolean | undefined;
    service.catalog('c/1').subscribe(catalog => (teachersCanAdd = catalog.teachersCanAdd));

    const request = http.expectOne('/api/llm/courses/c%2F1/student-key-catalog');
    expect(request.request.method).toBe('GET');
    request.flush({ teachers_can_add: true, known: [], providers: [], models: [] });

    expect(teachersCanAdd).toBe(true);
  });

  it('addCatalogProvider_knownId_postsTheKnownIdOnly', () => {
    service.addCatalogProvider('c1', { knownId: 'groq' }).subscribe();

    const request = http.expectOne('/api/llm/courses/c1/student-key-catalog/providers');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ known_id: 'groq' });
    request.flush({});
  });

  it('addCatalogProvider_ownUrl_postsLabelAndBaseUrl', () => {
    service
      .addCatalogProvider('c1', { label: 'Mi proveedor', baseUrl: 'https://llm.example.com/v1' })
      .subscribe();

    const request = http.expectOne('/api/llm/courses/c1/student-key-catalog/providers');
    expect(request.request.body).toEqual({
      label: 'Mi proveedor',
      base_url: 'https://llm.example.com/v1',
    });
    request.flush({});
  });

  it('removeCatalogProvider_id_deletesThatProvider', () => {
    service.removeCatalogProvider('c1', 'p-1').subscribe();

    const request = http.expectOne('/api/llm/courses/c1/student-key-catalog/providers/p-1');
    expect(request.request.method).toBe('DELETE');
    request.flush(null);
  });

  it('addCatalogModel_draft_postsProviderModelAndAcceptance', () => {
    service
      .addCatalogModel('c1', { provider: 'groq', modelId: 'llama-3', acceptRetention: true })
      .subscribe();

    const request = http.expectOne('/api/llm/courses/c1/student-key-catalog/models');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      provider: 'groq',
      model_id: 'llama-3',
      accept_retention: true,
    });
    request.flush({});
  });

  it('removeCatalogModel_deploymentId_deletesThatModel', () => {
    service.removeCatalogModel('c1', 'd-1').subscribe();

    const request = http.expectOne('/api/llm/courses/c1/student-key-catalog/models/d-1');
    expect(request.request.method).toBe('DELETE');
    request.flush(null);
  });
});
