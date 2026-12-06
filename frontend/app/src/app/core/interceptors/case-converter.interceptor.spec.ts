import {
  HttpClient,
  HttpContext,
  HttpErrorResponse,
  HttpRequest,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom, throwError } from 'rxjs';

import {
  caseConverterInterceptor,
  SKIP_CASE_CONVERSION,
  skipCaseConversion,
} from './case-converter.interceptor';

describe('caseConverterInterceptor', () => {
  let http: HttpClient;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('converts a camelCase request body to snake_case and a snake_case response to camelCase', async () => {
    const promise = firstValueFrom(http.post('/api/resource', { firstName: 'Ana' }));
    const request = controller.expectOne('/api/resource');
    expect(request.request.body).toEqual({ first_name: 'Ana' });
    request.flush({ first_name: 'Ana' });

    const response = (await promise) as { firstName: string };
    expect(response.firstName).toBe('Ana');
  });

  it('preserves literal dynamic keys inside parameters while converting the payload shape', () => {
    http
      .patch('/api/course/course-cohorts/cohort-1/configuration', {
        courseCohortId: 'cohort-1',
        parameters: {
          'PAR-03': { optional: 60, mandatory: 100 },
        },
      })
      .subscribe();

    const request = controller.expectOne('/api/course/course-cohorts/cohort-1/configuration');
    const requestBody = request.request.body as {
      course_cohort_id: string;
      parameters: Record<string, { optional: number; mandatory: number }>;
    };
    expect(requestBody).toEqual({
      course_cohort_id: 'cohort-1',
      parameters: {
        'PAR-03': { optional: 60, mandatory: 100 },
      },
    });
    expect(requestBody.parameters['PAR-03']).toBeDefined();
    expect(requestBody.parameters['_p_a_r-03']).toBeUndefined();
    request.flush({ course_cohort_id: 'cohort-1', parameters: { 'PAR-03': { optional: 60 } } });
  });

  it('keeps the opaque PAR-01 difficulty key when reading and writing the map', async () => {
    const read = firstValueFrom(http.get('/api/roadmap/courses/cohort-1/effective-parameters'));
    controller
      .expectOne('/api/roadmap/courses/cohort-1/effective-parameters')
      .flush({ difficulty_options: { very_hard: 900 } });
    const response = (await read) as { difficultyOptions: Record<string, number> };
    expect(response.difficultyOptions).toEqual({ very_hard: 900 });
    expect(response.difficultyOptions['veryHard']).toBeUndefined();

    const write = firstValueFrom(
      http.patch('/api/roadmap/nodes/node-1', { difficultyOptions: { very_hard: 900 } }),
    );
    const request = controller.expectOne('/api/roadmap/nodes/node-1');
    expect(request.request.body).toEqual({ difficulty_options: { very_hard: 900 } });
    request.flush({});
    await write;
  });

  it('keeps the course import ref keys of section_ids and material_ids untouched', async () => {
    const read = firstValueFrom(http.get('/api/courses/imports/import-1'));
    controller.expectOne('/api/courses/imports/import-1').flush({
      import_id: 'import-1',
      section_ids: { a_b: '1', aB: '2' },
      material_ids: { m_1: '3' },
    });
    const response = (await read) as {
      importId: string;
      sectionIds: Record<string, string>;
      materialIds: Record<string, string>;
    };
    expect(response.importId).toBe('import-1');
    expect(response.sectionIds).toEqual({ a_b: '1', aB: '2' });
    expect(response.materialIds).toEqual({ m_1: '3' });
  });

  it('bypasses the conversion for a request that sets SKIP_CASE_CONVERSION', () => {
    const context = new HttpContext().set(SKIP_CASE_CONVERSION, true);
    http
      .post('/api/users/public/registration/student', { firstNames: 'Ana' }, { context })
      .subscribe();

    const req = controller.expectOne('/api/users/public/registration/student');
    expect(req.request.body).toEqual({ firstNames: 'Ana' });
    req.flush({ firstNames: 'Ana' });
  });

  it('bypasses the conversion for a request whose context comes from skipCaseConversion()', () => {
    let body: unknown;
    http
      .get('/api/backoffice/parameters', { context: skipCaseConversion() })
      .subscribe(b => (body = b));

    controller.expectOne('/api/backoffice/parameters').flush({ initial_lives: 3 });
    expect(body).toEqual({ initial_lives: 3 });
  });

  it('leaves a camelCase response body untouched when the request bypasses conversion', () => {
    const context = new HttpContext().set(SKIP_CASE_CONVERSION, true);
    let body: unknown;
    http.get('/api/users/me', { context }).subscribe(b => (body = b));

    controller.expectOne('/api/users/me').flush({ firstNames: 'Ana' });
    expect(body).toEqual({ firstNames: 'Ana' });
  });

  it('still converts a response body to camelCase for a non-bypassed request', () => {
    let body: unknown;
    http.get('/api/v1/marketplace/offers/1').subscribe(b => (body = b));

    controller.expectOne('/api/v1/marketplace/offers/1').flush({ coin_price: 400 });
    expect(body).toEqual({ coinPrice: 400 });
  });

  it('leaves FormData request bodies untouched', async () => {
    const formData = new FormData();
    formData.append('file', new Blob(['x'], { type: 'text/csv' }), 'padron.csv');

    const promise = firstValueFrom(http.post('/api/upload', formData));
    const request = controller.expectOne('/api/upload');
    expect(request.request.body).toBe(formData);
    request.flush({ status: 'ok' });
    await promise;
  });

  it('leaves Blob request bodies untouched', async () => {
    const blob = new Blob(['raw'], { type: 'application/octet-stream' });

    const promise = firstValueFrom(http.post('/api/binary', blob));
    const request = controller.expectOne('/api/binary');
    expect(request.request.body).toBe(blob);
    request.flush({ status: 'ok' });
    await promise;
  });

  it('passes Blob responses through without key conversion', async () => {
    const source = new Blob(['legajo,nombre\n11999,Patricia'], { type: 'text/csv' });

    const promise = firstValueFrom(http.get('/api/export', { responseType: 'blob' }));
    const request = controller.expectOne('/api/export');
    request.flush(source);
    const response = await promise;

    expect(response).toBe(source);
    expect(await response.text()).toBe('legajo,nombre\n11999,Patricia');
  });

  it('converts snake_case keys of an error body to camelCase', () => {
    let error: HttpErrorResponse | undefined;
    http.get('/api/users/me').subscribe({ error: (e: HttpErrorResponse) => (error = e) });

    controller
      .expectOne('/api/users/me')
      .flush(
        { type: 'account-gate', request_id: 'r-1', account_status: 'PENDING_COURSE' },
        { status: 403, statusText: 'Forbidden' },
      );

    expect(error?.status).toBe(403);
    expect(error?.error).toEqual({
      type: 'account-gate',
      requestId: 'r-1',
      accountStatus: 'PENDING_COURSE',
    });
  });

  it('converts nested and array structures inside an error body', () => {
    let error: HttpErrorResponse | undefined;
    http.get('/api/x').subscribe({ error: (e: HttpErrorResponse) => (error = e) });

    controller
      .expectOne('/api/x')
      .flush(
        { errors: [{ field_name: 'email' }], retry_after_seconds: 900 },
        { status: 429, statusText: 'Too Many Requests' },
      );

    expect(error?.error).toEqual({ errors: [{ fieldName: 'email' }], retryAfterSeconds: 900 });
  });

  it('converts dynamic map keys inside an error body to camelCase', () => {
    let error: HttpErrorResponse | undefined;
    http.get('/api/validation').subscribe({ error: (e: HttpErrorResponse) => (error = e) });

    controller
      .expectOne('/api/validation')
      .flush(
        { errors: { field_name: 'required' } },
        { status: 422, statusText: 'Unprocessable Entity' },
      );

    expect(error?.error).toEqual({ errors: { fieldName: 'required' } });
  });

  const networkErrors: [string, object][] = [
    ['TypeError', new TypeError('Failed to fetch')],
    ['ProgressEvent', new ProgressEvent('error')],
    ['ErrorEvent', new ErrorEvent('error', { message: 'Network failed' })],
  ];

  for (const [label, source] of networkErrors) {
    it(`preserves a status 0 ${label} error body`, () => {
      let received: unknown;
      // Exercise the interceptor error path with native fetch failure payloads.
      caseConverterInterceptor(new HttpRequest('GET', '/api/network'), () =>
        throwError(() => new HttpErrorResponse({ error: source, status: 0 })),
      ).subscribe({
        error: (error: HttpErrorResponse): void => {
          received = error.error as unknown;
        },
      });

      expect(received).toBe(source);
    });
  }

  it('leaves string and null error bodies untouched', () => {
    const errors: HttpErrorResponse[] = [];
    http
      .get('/api/a', { responseType: 'text' })
      .subscribe({ error: (e: HttpErrorResponse) => errors.push(e) });
    http.get('/api/b').subscribe({ error: (e: HttpErrorResponse) => errors.push(e) });

    controller.expectOne('/api/a').flush('plain text', { status: 500, statusText: 'Server Error' });
    controller.expectOne('/api/b').flush(null, { status: 500, statusText: 'Server Error' });

    expect(errors[0].error).toBe('plain text');
    expect(errors[1].error).toBeNull();
  });

  it('passes a Blob error body through untouched', () => {
    const source = new Blob(['x'], { type: 'application/octet-stream' });
    let error: HttpErrorResponse | undefined;
    http
      .get('/api/export', { responseType: 'blob' })
      .subscribe({ error: (e: HttpErrorResponse) => (error = e) });

    controller.expectOne('/api/export').flush(source, { status: 500, statusText: 'Server Error' });

    expect(error?.status).toBe(500);
    expect(error?.error).toBe(source);
    expect(error?.error instanceof Blob).toBe(true);
  });

  it('preserves a nested SyntaxError and its sibling text on an invalid-JSON parse error', () => {
    const parseError = new SyntaxError('Unexpected token < in JSON at position 0');
    let error: HttpErrorResponse | undefined;

    caseConverterInterceptor(new HttpRequest('GET', '/api/x'), () =>
      throwError(
        () =>
          new HttpErrorResponse({
            error: { error: parseError, text: '<html>not json</html>' },
            status: 200,
          }),
      ),
    ).subscribe({
      error: (e: HttpErrorResponse): void => {
        error = e;
      },
    });

    const body = error?.error as { error: unknown; text: string };
    expect(body.error).toBe(parseError);
    expect(body.error).toBeInstanceOf(SyntaxError);
    expect((body.error as SyntaxError).message).toBe('Unexpected token < in JSON at position 0');
    expect(body.text).toBe('<html>not json</html>');
  });

  it('does not convert the error body of a request that sets SKIP_CASE_CONVERSION', () => {
    const context = new HttpContext().set(SKIP_CASE_CONVERSION, true);
    let error: HttpErrorResponse | undefined;
    http
      .get('/api/market/x', { context })
      .subscribe({ error: (e: HttpErrorResponse) => (error = e) });

    controller
      .expectOne('/api/market/x')
      .flush({ request_id: 'r-1' }, { status: 400, statusText: 'Bad Request' });

    expect(error?.error).toEqual({ request_id: 'r-1' });
  });
});
