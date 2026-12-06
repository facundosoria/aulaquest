import { HttpHeaders } from '@angular/common/http';
import { Injector, runInInjectionContext } from '@angular/core';
import { Observable, of } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { SKIP_CASE_CONVERSION } from '../../../core/interceptors/case-converter.interceptor';
import { AiEvaluationSummary, AiEvaluationSummaryPage } from './ai-grade-review.models';
import { AiGradeReviewService } from './ai-grade-review.service';

interface Call {
  method: string;
  url: string;
  body?: unknown;
  options?: RequestOptions;
}

class HttpStub {
  calls: Call[] = [];
  pages: AiEvaluationSummaryPage[] = [];

  get(url: string, options?: RequestOptions): Observable<unknown> {
    this.calls.push({ method: 'GET', url, options });
    const page = options?.params ? Number((options.params as Record<string, unknown>)['page']) : 0;
    return of(this.pages[page] ?? { id: 'detail' });
  }
  post(url: string, body: unknown, options?: RequestOptions): Observable<unknown> {
    this.calls.push({ method: 'POST', url, body, options });
    return of({ correction_id: 'c1' });
  }
}

function setup(): { http: HttpStub; service: AiGradeReviewService } {
  const http = new HttpStub();
  const injector = Injector.create({
    providers: [{ provide: HttpGenericService, useValue: http }, AiGradeReviewService],
  });
  return {
    http,
    service: runInInjectionContext(injector, () => injector.get(AiGradeReviewService)),
  };
}

const item = (attemptId: string): AiEvaluationSummary => ({
  attempt_id: attemptId,
  learner_id: 'l',
  state: 'PUBLISHED',
});

function headersOf(call: Call): Record<string, string> {
  const headers = call.options?.headers;
  return headers instanceof HttpHeaders ? {} : ((headers ?? {}) as Record<string, string>);
}

describe('AiGradeReviewService', () => {
  it('asks for the held evaluations of a course with the filter, quiet and in wire casing', () => {
    const { http, service } = setup();
    http.pages = [{ items: [item('a1')], total: 1, page: 0, size: 100 }];

    let result: AiEvaluationSummaryPage | undefined;
    service.doubtsPage('c/1', 0, 100).subscribe(page => (result = page));

    expect(result?.items[0]?.attempt_id).toBe('a1');
    const call = http.calls[0];
    expect(call.url).toBe('/llm/courses/c%2F1/evaluations');
    expect(call.options?.params).toEqual({ doubt: 'UNDER_REVIEW', page: 0, size: 100 });
    expect(call.options?.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(call.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(headersOf(call)['X-Request-Id']).toBeTruthy();
    expect(headersOf(call)['traceparent']).toMatch(/^00-[0-9a-f]{32}-[0-9a-f]{16}-01$/);
  });

  it('walks every page of the doubts', () => {
    const { http, service } = setup();
    http.pages = [
      { items: [item('a1'), item('a2')], total: 3, page: 0, size: 2 },
      { items: [item('a3')], total: 3, page: 1, size: 2 },
    ];

    let all: AiEvaluationSummary[] = [];
    service.doubts('c1').subscribe(rows => (all = rows));

    expect(all.map(row => row.attempt_id)).toEqual(['a1', 'a2', 'a3']);
    expect(http.calls).toHaveLength(2);
  });

  it('reads the evaluation of an attempt without its transcript', () => {
    const { http, service } = setup();

    service.evaluation('c1', 'a 1').subscribe();

    expect(http.calls[0].url).toBe('/llm/courses/c1/attempts/a%201/evaluation');
    expect(http.calls[0].options?.params).toEqual({ page: 0, size: 1 });
    expect(headersOf(http.calls[0])['Idempotency-Key']).toBeUndefined();
  });

  it('sends the answer with the idempotency key and the correlation headers', () => {
    const { http, service } = setup();

    service
      .correct(
        'c1',
        'a1',
        { origin: 'LOW_CONFIDENCE', outcome: 'UPHELD', reason: 'Correcto' },
        'key-1',
      )
      .subscribe();

    const call = http.calls[0];
    expect(call.method).toBe('POST');
    expect(call.url).toBe('/llm/courses/c1/attempts/a1/evaluation/corrections');
    expect(call.body).toEqual({ origin: 'LOW_CONFIDENCE', outcome: 'UPHELD', reason: 'Correcto' });
    expect(headersOf(call)['Idempotency-Key']).toBe('key-1');
    expect(headersOf(call)['X-Request-Id']).toBeTruthy();
    expect(call.options?.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
  });
});
