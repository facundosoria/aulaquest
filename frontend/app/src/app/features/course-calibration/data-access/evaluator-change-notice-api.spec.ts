import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Injector, runInInjectionContext } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import {
  CANDIDATE_NOT_ACTIVATABLE_CODE,
  EvaluatorChangeNotice,
  EvaluatorChangeNoticeService,
  noticeFailureOf,
} from './evaluator-change-notice-api';

const NOTICE: EvaluatorChangeNotice = {
  kept_deployment_id: 'd4',
  kept_model: 'claude-sonnet-5-5',
  offered_deployment_id: 'd5',
  offered_model: 'gpt-4.1',
  created_at: '2026-11-06T12:00:00Z',
};

describe('EvaluatorChangeNoticeService (wire contract)', () => {
  let http: HttpTestingController;
  let service: EvaluatorChangeNoticeService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(EvaluatorChangeNoticeService);
  });

  afterEach(() => http.verify());

  function read(courseId: string | undefined): ReturnType<typeof service.noticeResource> {
    const ref = runInInjectionContext(TestBed.inject(Injector), () =>
      service.noticeResource(() => courseId),
    );
    TestBed.inject(ApplicationRef).tick();
    TestBed.tick();
    return ref;
  }

  it('reads the notice of the course quietly and keeps its wire casing', async () => {
    const ref = read('c 1');
    const request = http.expectOne('/api/llm/courses/c%201/evaluator-change-notice');
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(NOTICE);
    await TestBed.inject(ApplicationRef).whenStable();
    expect(ref.value()).toEqual(NOTICE);
  });

  it('takes a 204 for "no notice"', async () => {
    const ref = read('c1');
    http
      .expectOne('/api/llm/courses/c1/evaluator-change-notice')
      .flush(null, { status: 204, statusText: 'No Content' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(ref.value()).toBeNull();
    expect(ref.error()).toBeUndefined();
  });

  it('stays idle without a course', () => {
    read(undefined);
    http.expectNone(() => true);
  });

  it.each(['KEEP', 'SWITCH'] as const)('posts the %s decision quietly', decision => {
    let answer: EvaluatorChangeNotice | undefined;
    service.decide('c1', decision).subscribe(notice => (answer = notice));
    const request = http.expectOne('/api/llm/courses/c1/evaluator-change-notice/decision');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ decision });
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(NOTICE);
    expect(answer).toEqual(NOTICE);
  });
});

describe('noticeFailureOf', () => {
  const failure = (status: number, error: unknown = null): HttpErrorResponse =>
    new HttpErrorResponse({ status, error });

  it('tells apart each refusal of the contract', () => {
    expect(noticeFailureOf(failure(404))).toBe('gone');
    expect(noticeFailureOf(failure(403))).toBe('forbidden');
    expect(noticeFailureOf(failure(409, { code: CANDIDATE_NOT_ACTIVATABLE_CODE }))).toBe(
      'notActivatable',
    );
  });

  it('takes a notice answered or changed meanwhile (409 CONFLICT) as changed', () => {
    expect(noticeFailureOf(failure(409, { code: 'CONFLICT' }))).toBe('changed');
    expect(noticeFailureOf(failure(409, { code: 'OTHER' }))).toBe('changed');
    expect(noticeFailureOf(failure(409))).toBe('changed');
  });

  it('takes anything else for a failure to retry', () => {
    expect(noticeFailureOf(failure(500))).toBe('failed');
    expect(noticeFailureOf(failure(0))).toBe('failed');
    expect(noticeFailureOf(new Error('x'))).toBe('failed');
  });
});
