import {
  HttpResourceRef,
  HttpResourceRequest,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import {
  SKIP_CASE_CONVERSION,
  caseConverterInterceptor,
} from '../../../../../core/interceptors/case-converter.interceptor';
import { OrganizationScopedStorageService } from '../../../../../core/organization/organization-scoped-storage.service';

import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';

import {
  PARAMETERS_ENDPOINT,
  PARAMETERS_EXPORT_ENDPOINT,
  ParametersService,
} from './parameters.service';

class HttpGenericServiceStub {
  readonly capturedRequestFns: (() => string | HttpResourceRequest | undefined)[] = [];

  resource<T>(
    urlOrRequestFn: () => string | HttpResourceRequest | undefined,
  ): HttpResourceRef<T | undefined> {
    this.capturedRequestFns.push(urlOrRequestFn);
    return {} as HttpResourceRef<T | undefined>;
  }
}

describe('ParametersService', () => {
  let httpService: HttpGenericServiceStub;
  let service: ParametersService;
  const scope = signal('tpi:o:org-a:u:ana:');

  beforeEach(() => {
    scope.set('tpi:o:org-a:u:ana:');
    httpService = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: httpService },
        { provide: OrganizationScopedStorageService, useValue: { scope: scope.asReadonly() } },
      ],
    });
    service = TestBed.inject(ParametersService);
  });

  it('should query the parameters registry through HttpGenericService', () => {
    service.parametersResource();

    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.url).toBe(PARAMETERS_ENDPOINT);
    expect(request.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(PARAMETERS_ENDPOINT).toBe('/backoffice/parameters');
  });

  it('asks again when the organization or account changes, without putting it in the URL', () => {
    service.parametersResource();
    service.capabilitiesResource(() => 'T12_BACKOFFICE');
    for (const requestFn of httpService.capturedRequestFns) {
      const request = computed(() => requestFn());
      const before = request();
      scope.set('tpi:o:org-b:u:ana:');

      expect(request()).not.toBe(before);
      const url = (request() as HttpResourceRequest).url;
      expect(url).not.toContain('org-');
      expect(url).not.toContain('organization');
      scope.set('tpi:o:org-a:u:ana:');
    }
  });
});

describe('ParametersService wire contract', () => {
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        {
          provide: OrganizationScopedStorageService,
          useValue: { scope: signal('tpi:o:org-a:u:ana:').asReadonly() },
        },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpTesting.verify();
  });

  it('downloadParametersExport_tabAndFormat_asksTheExportEndpointForAFile', () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);
    let received: Blob | undefined;

    // WHEN
    service.downloadParametersExport('SYSTEM', 'PDF').subscribe(blob => (received = blob));
    const request = httpTesting.expectOne(
      candidate => candidate.url === '/api/backoffice/parameters/export',
    );
    request.flush(new Blob(['%PDF-1.4'], { type: 'application/pdf' }));

    // THEN
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('type')).toBe('SYSTEM');
    expect(request.request.params.get('format')).toBe('PDF');
    expect(request.request.responseType).toBe('blob');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(received?.size).toBeGreaterThan(0);
    expect(PARAMETERS_EXPORT_ENDPOINT).toBe('/backoffice/parameters/export');
  });

  it('downloadParametersExport_courseExcel_sendsTheCourseTabAndTheXlsxFormat', () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);

    // WHEN
    service.downloadParametersExport('COURSE', 'XLSX').subscribe();
    const request = httpTesting.expectOne(
      candidate => candidate.url === '/api/backoffice/parameters/export',
    );
    request.flush(new Blob(['PK']));

    // THEN
    expect(request.request.params.get('type')).toBe('COURSE');
    expect(request.request.params.get('format')).toBe('XLSX');
  });

  it('parametersResource_snakeCaseResponse_readsCamelCaseFields', async () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);
    const resource = TestBed.runInInjectionContext(() => service.parametersResource());
    TestBed.tick();

    // WHEN
    httpTesting.expectOne('/api/backoffice/parameters').flush([
      {
        key: 'PAR-01',
        name: 'Base points',
        description: 'Base points of a challenge',
        value: 10,
        version: 3,
        status: 'CONFIRMED',
        value_type: 'NUMBER',
        consumers: ['T03'],
        updated_at: '2026-10-01T10:00:00Z',
      },
    ]);
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN
    expect(resource.value()).toEqual([
      {
        key: 'PAR-01',
        name: 'Base points',
        description: 'Base points of a challenge',
        value: 10,
        version: 3,
        status: 'CONFIRMED',
        valueType: 'NUMBER',
        consumers: ['T03'],
        updatedAt: '2026-10-01T10:00:00Z',
      },
    ]);
  });

  // The `value` of a parameter is free JSON that the edit form sends back as is (the mutation
  // skips the converter), so it must be read exactly as stored: since Backoffice V31 PAR-12 is
  // { initial_lives, max_lives }, and reading it as camelCase made every save answer 400.
  it('parametersResource_valueWithSnakeCaseKey_keepsTheKeyAsStored', async () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);
    const resource = TestBed.runInInjectionContext(() => service.parametersResource());
    TestBed.tick();

    // WHEN
    httpTesting.expectOne('/api/backoffice/parameters').flush([
      {
        key: 'PAR-12',
        value: { initial_lives: 3, max_lives: 3 },
        version: 2,
        status: 'CONFIRMED',
      },
    ]);
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN
    expect(resource.value()?.[0].value).toEqual({ initial_lives: 3, max_lives: 3 });
  });

  it('parametersResource_levelKeysAndCamelCaseKeys_keepTheKeysAsStored', async () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);
    const resource = TestBed.runInInjectionContext(() => service.parametersResource());
    TestBed.tick();

    // WHEN
    httpTesting.expectOne('/api/backoffice/parameters').flush([
      {
        key: 'PAR-07',
        value: { avatarBorder: 150, badgeGlow: 300 },
        version: 1,
        status: 'CONFIRMED',
      },
      { key: 'PAR-09', value: { level_1: 0, level_2: 250 }, version: 1, status: 'CONFIRMED' },
    ]);
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN
    expect(resource.value()?.map(param => param.value)).toEqual([
      { avatarBorder: 150, badgeGlow: 300 },
      { level_1: 0, level_2: 250 },
    ]);
  });

  it('catalogPageResource_query_sendsPageSizeTypeAndOnlyTheFiltersThatApply', async () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);
    const resource = TestBed.runInInjectionContext(() =>
      service.catalogPageResource(() => ({
        type: 'COURSE',
        status: 'ACTIVE',
        search: 'vidas',
        sort: { column: 'name', direction: 'desc' },
        page: 2,
        size: 20,
      })),
    );
    TestBed.tick();

    // WHEN
    const request = httpTesting.expectOne(
      candidate => candidate.url === '/api/backoffice/parameters',
    );
    request.flush({
      content: [
        {
          key: 'PAR-12',
          value: { initial_lives: 3, max_lives: 3 },
          version: 2,
          status: 'CONFIRMED',
          value_type: 'JSON',
          parameter_type: 'COURSE',
        },
      ],
      page: 2,
      size: 20,
      total_elements: 41,
      total_pages: 3,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN: the filters travel as the Backoffice names them, the value keeps its stored keys
    const params = request.request.params;
    expect(params.get('page')).toBe('2');
    expect(params.get('size')).toBe('20');
    expect(params.get('type')).toBe('COURSE');
    expect(params.get('status')).toBe('ACTIVE');
    expect(params.get('q')).toBe('vidas');
    expect(params.get('sort')).toBe('name,desc');
    expect(request.request.context.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(resource.value()).toEqual({
      items: [
        {
          key: 'PAR-12',
          value: { initial_lives: 3, max_lives: 3 },
          version: 2,
          status: 'CONFIRMED',
          valueType: 'JSON',
          parameterType: 'COURSE',
        },
      ],
      total: 41,
    });
  });

  it('catalogPageResource_noFilters_sendsNeitherStatusNorSearchNorSort', () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);
    TestBed.runInInjectionContext(() =>
      service.catalogPageResource(() => ({ type: 'SYSTEM', page: 0, size: 10 })),
    );
    TestBed.tick();

    // WHEN
    const request = httpTesting.expectOne(
      candidate => candidate.url === '/api/backoffice/parameters',
    );
    request.flush({ content: [], total_elements: 0 });

    // THEN
    expect(request.request.params.keys().sort()).toEqual(['page', 'size', 'type']);
  });

  it('catalogPageResource_bodyIsNotAnEnvelope_readsAsAnEmptyPage', async () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);
    const resource = TestBed.runInInjectionContext(() =>
      service.catalogPageResource(() => ({ type: 'COURSE', page: 0, size: 10 })),
    );
    TestBed.tick();

    // WHEN
    httpTesting.expectOne(candidate => candidate.url === '/api/backoffice/parameters').flush(null);
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN
    expect(resource.error()).toBeUndefined();
    expect(resource.value()).toEqual({ items: [], total: 0 });
  });

  it('catalogTab_severalPages_readsThemOneAfterAnotherAndEmitsTheWholeTab', () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);
    let received: string[] | undefined;
    const parameter = (key: string): object => ({ key, value: 1, version: 1, status: 'CONFIRMED' });

    // WHEN
    service.catalogTab('SYSTEM').subscribe(parameters => (received = parameters.map(p => p.key)));
    const first = httpTesting.expectOne(
      candidate =>
        candidate.url === '/api/backoffice/parameters' && candidate.params.get('page') === '0',
    );
    first.flush({
      content: Array.from({ length: 100 }, (_, index) => parameter(`SYS-${index}`)),
      total_elements: 101,
    });
    const second = httpTesting.expectOne(
      candidate =>
        candidate.url === '/api/backoffice/parameters' && candidate.params.get('page') === '1',
    );
    second.flush({ content: [parameter('SYS-100')], total_elements: 101 });

    // THEN: the whole tab, whatever its status, with no global toast
    expect(first.request.params.get('size')).toBe('100');
    expect(first.request.params.get('type')).toBe('SYSTEM');
    expect(first.request.params.has('status')).toBe(false);
    expect(first.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(received?.length).toBe(101);
    expect(received?.at(-1)).toBe('SYS-100');
  });

  it('catalogTab_onePage_asksOnlyOnce', () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);
    let received: number | undefined;

    // WHEN
    service.catalogTab('COURSE').subscribe(parameters => (received = parameters.length));
    httpTesting
      .expectOne(candidate => candidate.url === '/api/backoffice/parameters')
      .flush({ content: [{ key: 'PAR-01', value: 1, version: 1 }], total_elements: 1 });

    // THEN: verify() in afterEach fails on any further request
    expect(received).toBe(1);
  });

  const notAnArray: { label: string; body: object | null }[] = [
    { label: 'Null', body: null },
    {
      label: 'AnEnvelope',
      body: { data: [{ key: 'PAR-01', value: 10, version: 1, status: 'CONFIRMED' }] },
    },
  ];

  for (const { label, body } of notAnArray) {
    it(`parametersResource_bodyIs${label}_readsAsNoParameters`, async () => {
      // GIVEN
      const service = TestBed.inject(ParametersService);
      const resource = TestBed.runInInjectionContext(() => service.parametersResource());
      TestBed.tick();

      // WHEN
      httpTesting.expectOne('/api/backoffice/parameters').flush(body);
      await TestBed.inject(ApplicationRef).whenStable();

      // THEN
      expect(resource.error()).toBeUndefined();
      expect(resource.value()).toEqual([]);
    });
  }

  it('createParameter_validPayload_postsToBackofficeParametersAndReturnsResponse', () => {
    // GIVEN
    const service = TestBed.inject(ParametersService);
    const requestPayload = {
      param_key: 't10.unit.characters_limit',
      name: 'Character limit',
      description: 'Max chars',
      owner_microservice: 'T10_ROADMAP',
      parameter_type: 'COURSE' as const,
      value_type: 'INTEGER' as const,
      default_value: 50,
      validation_rules: { min: 1, max: 100 },
    };
    const expectedResponse = {
      ...requestPayload,
      created_at: '2026-10-19T10:00:00Z',
    };

    // WHEN
    let actualResponse: unknown;
    service.createParameter(requestPayload).subscribe(res => {
      actualResponse = res;
    });

    const req = httpTesting.expectOne('/api/backoffice/parameters');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(requestPayload);
    expect(req.request.context.get(SKIP_CASE_CONVERSION)).toBe(true);
    req.flush(expectedResponse);

    // THEN
    expect(actualResponse).toEqual(expectedResponse);
  });

  it('capabilitiesResource_validOwner_queriesCapabilitiesWithSkipCaseConversion', () => {
    const service = TestBed.inject(ParametersService);
    const ownerSignal = (): string => 'T10_ROADMAP';
    TestBed.runInInjectionContext(() => service.capabilitiesResource(ownerSignal));
    TestBed.tick();

    const req = httpTesting.expectOne('/api/backoffice/parameters/capabilities?owner=T10_ROADMAP');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_CASE_CONVERSION)).toBe(true);
    req.flush({
      owner_microservice: 'T10_ROADMAP',
      catalog_version: 1,
      parameters: [],
      rejected: [],
    });
  });

  it('capabilitiesResource_undefinedOwner_doesNotMakeRequest', () => {
    const service = TestBed.inject(ParametersService);
    const ownerSignal = (): string | undefined => undefined;
    TestBed.runInInjectionContext(() => service.capabilitiesResource(ownerSignal));
    TestBed.tick();

    httpTesting.expectNone(req => req.url.includes('capabilities'));
  });

  it('parametersResource_dynamicAndCapabilitiesFields_mappedCorrectly', async () => {
    const service = TestBed.inject(ParametersService);
    const resource = TestBed.runInInjectionContext(() => service.parametersResource());
    TestBed.tick();

    httpTesting.expectOne('/api/backoffice/parameters').flush([
      {
        key: 't10.unit.characters_limit',
        name: 'Chars limit',
        value: 10,
        version: 1,
        status: 'CONFIRMED',
        owner_microservice: 'T10_ROADMAP',
        origin: 'DECLARED',
        readiness: 'READY',
        drift: false,
      },
    ]);
    await TestBed.inject(ApplicationRef).whenStable();

    const param = resource.value()?.[0];
    expect(param?.key).toBe('t10.unit.characters_limit');
    expect(param?.dynamic).toBe(true);
    expect(param?.ownerMicroservice).toBe('T10_ROADMAP');
    expect(param?.origin).toBe('DECLARED');
    expect(param?.readiness).toBe('READY');
    expect(param?.drift).toBe(false);
  });
});
