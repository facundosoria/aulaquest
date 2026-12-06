import { TestBed } from '@angular/core/testing';
import { type Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpErrorResponse } from '@angular/common/http';

import {
  HttpGenericService,
  type RequestOptions,
} from '../../../../core/http/http-generic.service';

import { CourseImportApi } from './course-import.api';
import type { CourseImportCreateRequest, CourseImportResponse } from './course-import.api.models';

const IMPORT_ID = '11111111-1111-4111-8111-111111111111';

const REQUEST: CourseImportCreateRequest = {
  importId: IMPORT_ID,
  payload: {} as unknown as CourseImportCreateRequest['payload'],
};

function response(status: CourseImportResponse['status']): CourseImportResponse {
  return {
    importId: IMPORT_ID,
    cohortId: '33333333-3333-4333-8333-333333333333',
    status,
    sectionIds: {},
    materialIds: {},
    steps: [],
  };
}

class HttpGenericServiceStub {
  postResult: unknown = response('QUEUED');
  postFailure: unknown;
  getResult: unknown = response('IN_PROGRESS');
  readonly getEndpoints: string[] = [];

  post<T>(_endpoint: string, _body: unknown, _options?: RequestOptions): Observable<T> {
    return this.postFailure ? throwError(() => this.postFailure) : of(this.postResult as T);
  }

  get<T>(endpoint: string, _options?: RequestOptions): Observable<T> {
    this.getEndpoints.push(endpoint);
    return of(this.getResult as T);
  }
}

describe('CourseImportApi', () => {
  let api: CourseImportApi;
  let http: HttpGenericServiceStub;

  beforeEach(() => {
    http = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [CourseImportApi, { provide: HttpGenericService, useValue: http }],
    });
    api = TestBed.inject(CourseImportApi);
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('polls a queued creation until the course exists', async () => {
    vi.useFakeTimers();
    http.postResult = response('QUEUED');
    http.getResult = response('IN_PROGRESS');
    let status = '';

    api.create(REQUEST).subscribe(result => (status = result.status));
    await vi.advanceTimersByTimeAsync(1000);

    expect(status).toBe('IN_PROGRESS');
    expect(http.getEndpoints).toEqual([`/course/course-imports/${IMPORT_ID}`]);
  });

  it('returns a synchronous creation without polling', () => {
    http.postResult = response('IN_PROGRESS');
    let status = '';

    api.create(REQUEST).subscribe(result => (status = result.status));

    expect(status).toBe('IN_PROGRESS');
    expect(http.getEndpoints).toEqual([]);
  });

  it('reports a failed creation with its code and violations', () => {
    http.postResult = {
      ...response('FAILED'),
      lastErrorCode: 'COURSE_IMPORT_NAME_TAKEN',
      violations: [
        { code: 'COURSE_IMPORT_NAME_TAKEN', path: 'cohort.display_name', message: 'taken' },
      ],
    };
    let failure: unknown;

    api.create(REQUEST).subscribe({ error: (error: unknown) => (failure = error) });

    expect(failure).toBeInstanceOf(HttpErrorResponse);
    expect((failure as HttpErrorResponse).status).toBe(400);
    expect(((failure as HttpErrorResponse).error as { code?: string }).code).toBe(
      'COURSE_IMPORT_NAME_TAKEN',
    );
  });

  it('reports a transport failure as it is', () => {
    http.postFailure = new HttpErrorResponse({ status: 503 });
    let failure: unknown;

    api.create(REQUEST).subscribe({ error: (error: unknown) => (failure = error) });

    expect((failure as HttpErrorResponse).status).toBe(503);
  });
});
