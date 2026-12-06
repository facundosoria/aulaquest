import { HttpContext, HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { EMPTY, Observable } from 'rxjs';
import { expect } from 'vitest';

import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { SKIP_CASE_CONVERSION } from '../../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { GoldenSetCaseInput } from '../../../../course-calibration/data-access/calibration.models';

import {
  INSTITUTIONAL_GOLDEN_SETS_ENDPOINT,
  InstitutionalGoldenSetsService,
} from './institutional-golden-sets.service';

interface Call {
  method: 'post' | 'patch' | 'delete';
  url: string;
  body?: unknown;
  options?: { context?: HttpContext };
}

class HttpGenericServiceStub {
  readonly requestFns: (() => string | HttpResourceRequest | undefined)[] = [];
  readonly calls: Call[] = [];

  resource<T>(
    urlOrRequestFn: () => string | HttpResourceRequest | undefined,
  ): HttpResourceRef<T | undefined> {
    this.requestFns.push(urlOrRequestFn);
    return {
      hasValue: () => false,
      value: () => undefined,
      isLoading: () => false,
      error: () => undefined,
      reload: () => true,
    } as unknown as HttpResourceRef<T | undefined>;
  }

  post<T, B>(url: string, body: B, options?: { context?: HttpContext }): Observable<T> {
    this.calls.push({ method: 'post', url, body, options });
    return EMPTY;
  }

  patch<T, B>(url: string, body: B, options?: { context?: HttpContext }): Observable<T> {
    this.calls.push({ method: 'patch', url, body, options });
    return EMPTY;
  }

  delete<T>(url: string, options?: { context?: HttpContext }): Observable<T> {
    this.calls.push({ method: 'delete', url, options });
    return EMPTY;
  }
}

const CASE: GoldenSetCaseInput = {
  transcript: [{ role: 'STUDENT', content: 'No entiendo la recursión', position: 0 }],
  challengeContext: null,
  metadata: null,
  reference_scores: { AUTONOMY: 80, CLARITY: 70, PROGRESSION: 60, COMPLIANCE: 90, EFFICIENCY: 75 },
  score_justifications: null,
};

describe('InstitutionalGoldenSetsService', () => {
  let http: HttpGenericServiceStub;
  let service: InstitutionalGoldenSetsService;
  const readGranted = signal(true);

  beforeEach(() => {
    http = new HttpGenericServiceStub();
    readGranted.set(true);
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: http },
        { provide: PermissionsService, useValue: { can: (): boolean => readGranted() } },
      ],
    });
    service = TestBed.inject(InstitutionalGoldenSetsService);
  });

  function lastCall(): Call {
    return http.calls[http.calls.length - 1];
  }

  it('keeps list and detail requests idle without GoldenSet read access and reacts to revocation', () => {
    service.goldenSetsResource();
    service.detailResource(() => 'gs1');
    expect(http.requestFns.every(request => request() !== undefined)).toBe(true);
    readGranted.set(false);
    expect(http.requestFns.map(request => request())).toEqual([undefined, undefined]);
    readGranted.set(true);
    expect(http.requestFns.every(request => request() !== undefined)).toBe(true);
  });

  it('lists the institutional versions keeping the wire casing and without the global toast', () => {
    service.goldenSetsResource();

    const request = http.requestFns[0]() as HttpResourceRequest;

    expect(INSTITUTIONAL_GOLDEN_SETS_ENDPOINT).toBe('/llm/admin/golden-sets');
    expect(request.url).toBe(INSTITUTIONAL_GOLDEN_SETS_ENDPOINT);
    expect(request.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('loads one version by id and stays idle without one', () => {
    let id: string | undefined = undefined;
    service.detailResource(() => id);

    expect(http.requestFns[0]()).toBeUndefined();

    id = 'gs 1';
    const request = http.requestFns[0]() as HttpResourceRequest;
    expect(request.url).toBe('/llm/admin/golden-sets/gs%201');
    expect(request.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
  });

  it('creates the first draft with its name', () => {
    service.create('Golden set 2026').subscribe();

    expect(lastCall()).toMatchObject({
      method: 'post',
      url: '/llm/admin/golden-sets',
      body: { name: 'Golden set 2026' },
    });
    expect(lastCall().options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('adds, replaces and removes a case of a draft', () => {
    service.addCase('gs1', CASE).subscribe();
    service.updateCase('gs1', 'case/1', CASE).subscribe();
    service.deleteCase('gs1', 'case/1').subscribe();

    expect(http.calls.map(call => [call.method, call.url])).toEqual([
      ['post', '/llm/admin/golden-sets/gs1/cases'],
      ['patch', '/llm/admin/golden-sets/gs1/cases/case%2F1'],
      ['delete', '/llm/admin/golden-sets/gs1/cases/case%2F1'],
    ]);
    expect(http.calls[0].body).toBe(CASE);
    expect(http.calls[1].body).toBe(CASE);
    expect(http.calls[1].options?.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
  });

  it('publishes, creates the next version and deletes a draft without a body', () => {
    service.publish('gs1').subscribe();
    service.nextVersion('gs1').subscribe();
    service.deleteDraft('gs1').subscribe();

    expect(http.calls.map(call => [call.method, call.url, call.body])).toEqual([
      ['post', '/llm/admin/golden-sets/gs1/publish', undefined],
      ['post', '/llm/admin/golden-sets/gs1/next-version', undefined],
      ['delete', '/llm/admin/golden-sets/gs1', undefined],
    ]);
    expect(http.calls[2].options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});
