import { TestBed } from '@angular/core/testing';
import {
  HttpErrorResponse,
  HttpResourceRef,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Observable, of, throwError } from 'rxjs';

import { HttpGenericService, RequestOptions } from '../../../../../core/http/http-generic.service';
import {
  caseConverterInterceptor,
  SKIP_CASE_CONVERSION,
} from '../../../../../core/interceptors/case-converter.interceptor';
import { ParameterToEdit, UpdateParameterPayload } from './parameter-mutation.models';
import { ParameterMutationService } from './parameter-mutation.service';

/**
 * Minimal shape of the backend's ErrorApi body, just for these assertions.
 * Replace with Luciano's canonical model (Slice 8) once it merges here.
 */
interface ErrorApiBody {
  message: string;
}

class HttpGenericServiceStub {
  putEndpoint = '';
  putBody: UpdateParameterPayload | undefined;
  putOptions: RequestOptions | undefined;
  putResponse: Observable<ParameterToEdit> = of({ key: 'PAR-13', value: 5, version: 2 });

  deleteEndpoint = '';
  deleteResponse: Observable<ParameterToEdit> = of({ key: 'PAR-13', value: 5, version: 2 });

  resource<T>(): HttpResourceRef<T | undefined> {
    return {} as HttpResourceRef<T | undefined>;
  }

  put<T>(endpoint: string, body: UpdateParameterPayload, options?: RequestOptions): Observable<T> {
    this.putEndpoint = endpoint;
    this.putBody = body;
    this.putOptions = options;
    return this.putResponse as unknown as Observable<T>;
  }

  delete<T>(endpoint: string): Observable<T> {
    this.deleteEndpoint = endpoint;
    return this.deleteResponse as unknown as Observable<T>;
  }
}

describe('ParameterMutationService', () => {
  let service: ParameterMutationService;
  let httpService: HttpGenericServiceStub;

  beforeEach(() => {
    httpService = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpService }],
    });
    service = TestBed.inject(ParameterMutationService);
  });

  it('sends the PUT to /backoffice/parameters/{key}', () => {
    service.update('PAR-13', { value: 5, reason: 'Ajuste de sprint' }).subscribe();

    expect(httpService.putEndpoint).toBe('/backoffice/parameters/PAR-13');
    expect(httpService.putBody).toEqual({ value: 5, reason: 'Ajuste de sprint' });
  });

  it('sends the DELETE to /backoffice/parameters/{key}', () => {
    service.deleteParameter('PAR-13').subscribe();

    expect(httpService.deleteEndpoint).toBe('/backoffice/parameters/PAR-13');
  });

  it('sends an empty string when the reason is omitted or empty', () => {
    service.update('PAR-13', { value: 5, reason: '' }).subscribe();

    expect(httpService.putBody?.reason).toBe('');
  });

  it('sets the Idempotency-Key header on the request', () => {
    service.update('PAR-13', { value: 5, reason: 'Ajuste' }, 'test-key-123').subscribe();

    expect(httpService.putOptions?.headers).toEqual({ 'Idempotency-Key': 'test-key-123' });
  });

  it('skips case conversion for the request body', () => {
    service.update('PAR-13', { value: 5, reason: 'Ajuste' }).subscribe();

    expect(httpService.putOptions?.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
  });

  it('propagates 409 Conflict when a version conflict occurs', () => {
    httpService.putResponse = throwError(
      () =>
        new HttpErrorResponse({
          status: 409,
          error: {
            timestamp: '2026-09-23T00:00:00Z',
            status: 409,
            error: 'Conflict',
            message: 'El parámetro fue modificado por otro usuario.',
          },
        }),
    );
    let caught: HttpErrorResponse | undefined;

    service.update('PAR-13', { value: 5, reason: 'Ajuste' }).subscribe({
      error: err => (caught = err as HttpErrorResponse),
    });

    expect(caught?.status).toBe(409);
    expect((caught?.error as ErrorApiBody).message).toContain('modificado por otro usuario');
  });

  it('propagates 422 Unprocessable Entity when validation fails on backend', () => {
    httpService.putResponse = throwError(
      () =>
        new HttpErrorResponse({
          status: 422,
          error: {
            timestamp: '2026-09-23T00:00:00Z',
            status: 422,
            error: 'Unprocessable Entity',
            message: 'El valor para PAR-04 debe ser un porcentaje entre 0 y 100.',
          },
        }),
    );
    let caught: HttpErrorResponse | undefined;

    service.update('PAR-04', { value: 150, reason: 'Ajuste de sprint' }).subscribe({
      error: err => (caught = err as HttpErrorResponse),
    });

    expect(caught?.status).toBe(422);
  });
});

describe('ParameterMutationService wire contract', () => {
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpTesting.verify();
  });

  it('update_valueWithCamelCaseKeys_sendsThemVerbatimAndReadsTheResponseUntouched', () => {
    // GIVEN
    const service = TestBed.inject(ParameterMutationService);
    const value = { levelCurve: [100, 250], maxLives: 3 };
    let result: ParameterToEdit | undefined;

    // WHEN
    service
      .update('PAR-09', { value, reason: 'Balance adjustment', name: 'Curva de nivel' }, 'key-1')
      .subscribe(r => {
        result = r;
      });
    const request = httpTesting.expectOne('/api/backoffice/parameters/PAR-09');
    request.flush({ key: 'PAR-09', value, version: 3 });

    // THEN
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      value,
      reason: 'Balance adjustment',
      name: 'Curva de nivel',
    });
    expect(result).toEqual({ key: 'PAR-09', value, version: 3 });
  });

  it('deleteParameter_validKey_sendsDeleteRequest', () => {
    // GIVEN
    const service = TestBed.inject(ParameterMutationService);
    let result: ParameterToEdit | undefined;

    // WHEN
    service.deleteParameter('PAR-09').subscribe(r => {
      result = r;
    });
    const request = httpTesting.expectOne('/api/backoffice/parameters/PAR-09');
    request.flush({ key: 'PAR-09', value: 3, version: 4, status: 'DEPRECATED' });

    // THEN
    expect(request.request.method).toBe('DELETE');
    expect(result).toEqual({
      key: 'PAR-09',
      value: 3,
      version: 4,
      status: 'DEPRECATED',
    } as unknown as ParameterToEdit);
  });
});
