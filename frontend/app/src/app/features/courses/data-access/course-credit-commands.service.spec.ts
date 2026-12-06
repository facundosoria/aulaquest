import {
  HttpErrorResponse,
  type HttpInterceptorFn,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { TimeoutError, catchError, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ApiError, toProblemDetails } from '../../../core/models/problem-details.model';
import {
  CREDIT_COMMAND_LIMITS,
  CREDIT_COMMAND_TIMEOUT_MS,
  CourseCreditCommandsService,
  type CourseCreditCommand,
  isValidCreditAllocation,
  isValidCreditReason,
} from './course-credit-commands.service';

const command: CourseCreditCommand = {
  subjectId: 'teacher',
  cohortId: 'cohort',
  studentIds: ['student'],
  credits: '50000',
  reason: 'Authorized top-up',
};
const base = '/api/llm/courses/cohort/ai-budget/students';
/** Rethrows a problem body as ApiError, the way the auth interceptor hands errors to callers. */
const problemAsApiError: HttpInterceptorFn = (req, next) =>
  next(req).pipe(
    catchError((error: unknown) => {
      const problem = error instanceof HttpErrorResponse ? toProblemDetails(error.error) : null;
      return throwError(() => (problem ? new ApiError(problem, null) : error));
    }),
  );

describe('CourseCreditCommandsService', () => {
  let http: HttpTestingController;
  let service: CourseCreditCommandsService;
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CourseCreditCommandsService);
  });
  afterEach(() => http.verify());
  it('accepts only canonical positive multiples of ten without rounding', () => {
    // 9999999999990 is the contract maximum: 13 digits (OpenAPI 4.29.0, maxLength 13).
    for (const amount of ['10', '50000', '9999999999990'])
      expect(isValidCreditAllocation(amount)).toBe(true);
    for (const amount of [
      '99999999999990',
      '90071992547409930',
      '',
      '0',
      '00',
      '010',
      '1',
      '11',
      '-10',
      '+10',
      '10.0',
      '10,0',
      '10 ',
      ' 10',
      '10\n',
      '1e3',
      '50_000',
      '100000000000000000000000000000',
    ])
      expect(isValidCreditAllocation(amount)).toBe(false);
  });
  it('sends exact credits and reason to the individual top-up endpoint, never a replacement', () => {
    service.execute(command).subscribe();
    http.expectNone(base + '/student/credit-allocation');
    const req = http.expectOne(base + '/student/top-ups/credits');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ credits: '50000', reason: command.reason });
    expect(req.request.headers.get('Idempotency-Key')).toMatch(/^[\da-f-]{36}$/);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ policy_version: 'CREDITS_V1' });
  });
  it('uses an atomic bulk top-up and never fans it out nor replaces totals', () => {
    service.execute({ ...command, studentIds: ['b', 'a', 'a'] }).subscribe();
    http.expectNone(base + '/bulk/credit-allocation');
    const req = http.expectOne(base + '/bulk/top-ups/credits');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      student_ids: ['a', 'b'],
      credits: '50000',
      reason: command.reason,
    });
    req.flush({ policy_version: 'CREDITS_V1' });
  });
  it('retains a top-up key on uncertain retries and changes it after confirmed success', () => {
    const topUp = { ...command };
    service.execute(topUp).subscribe({ error: () => undefined });
    const first = http.expectOne(base + '/student/top-ups/credits');
    const key = first.request.headers.get('Idempotency-Key');
    first.flush({}, { status: 503, statusText: 'Unavailable' });
    service.execute({ ...topUp }).subscribe();
    const retry = http.expectOne(base + '/student/top-ups/credits');
    expect(retry.request.headers.get('Idempotency-Key')).toBe(key);
    expect(retry.request.body).toEqual({ credits: '50000', reason: command.reason });
    retry.flush({ policy_version: 'CREDITS_V1' });
    service.execute(topUp).subscribe();
    const next = http.expectOne(base + '/student/top-ups/credits');
    expect(next.request.headers.get('Idempotency-Key')).not.toBe(key);
    next.flush({ policy_version: 'CREDITS_V1' });
  });
  it('uses one atomic incremental bulk and retains the immutable operation after a timeout', () => {
    const bulk = { ...command, studentIds: ['b', 'a', 'a'] };
    service.execute(bulk).subscribe({ error: () => undefined });
    const first = http.expectOne(base + '/bulk/top-ups/credits');
    const key = first.request.headers.get('Idempotency-Key');
    expect(first.request.body).toEqual({
      student_ids: ['a', 'b'],
      credits: '50000',
      reason: command.reason,
    });
    first.error(new ProgressEvent('timeout'));
    let rejected = false;
    service.execute({ ...bulk, credits: '10' }).subscribe({
      error: () => {
        rejected = true;
      },
    });
    expect(rejected).toBe(true);
    http.expectNone(() => true);
    expect(service.pending('teacher', 'cohort')?.studentIds).toEqual(['a', 'b']);
    service.execute(bulk).subscribe();
    const retry = http.expectOne(base + '/bulk/top-ups/credits');
    expect(retry.request.headers.get('Idempotency-Key')).toBe(key);
    retry.flush({ operation_id: key, items: [{ student_id: 'b' }, { student_id: 'a' }] });
    expect(service.pending('teacher', 'cohort')).toBeUndefined();
  });
  it.each([400, 401, 403, 422])('allows correction after a definitive rejection: %s', status => {
    const topUp = { ...command };
    service.execute(topUp).subscribe({ error: () => undefined });
    http.expectOne(base + '/student/top-ups/credits').flush({}, { status, statusText: 'Rejected' });
    expect(service.pending('teacher', 'cohort')).toBeUndefined();
  });
  describe('with problem bodies delivered as ApiError, as the auth interceptor does in the app', () => {
    beforeEach(() => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(withInterceptors([problemAsApiError, caseConverterInterceptor])),
          provideHttpClientTesting(),
        ],
      });
      http = TestBed.inject(HttpTestingController);
      service = TestBed.inject(CourseCreditCommandsService);
    });
    function problem(status: number, code: string, error: string): Record<string, unknown> {
      return { type: 'about:blank', title: 'Rejected', status, code, params: {}, error };
    }
    it.each([
      [409, 'LLM_ALLOCATION_EXCEEDS_BUDGET', 'budget_exceeded'],
      [422, 'LLM_VALIDATION_ERROR', 'invalid_amount'],
      [403, 'LLM_FORBIDDEN', 'forbidden'],
    ])('releases the operation after a definitive %s', (status, code, error) => {
      let received: unknown;
      service.execute(command).subscribe({ error: (failure: unknown) => (received = failure) });
      http
        .expectOne(base + '/student/top-ups/credits')
        .flush(problem(status, code, error), { status, statusText: 'Rejected' });
      expect(received).toBeInstanceOf(ApiError);
      expect(service.pending('teacher', 'cohort')).toBeUndefined();
    });
    it('keeps the operation after a server failure, which may follow a committed top-up', () => {
      service.execute(command).subscribe({ error: () => undefined });
      http
        .expectOne(base + '/student/top-ups/credits')
        .flush(problem(503, 'LLM_DEPENDENCY_UNAVAILABLE', 'dependency_unavailable'), {
          status: 503,
          statusText: 'Unavailable',
        });
      expect(service.pending('teacher', 'cohort')).toBeDefined();
    });
  });
  it('gives up waiting after 30 s but keeps the operation and its key, so a retry cannot add twice', () => {
    vi.useFakeTimers();
    try {
      const topUp = { ...command };
      let received: unknown;
      service.execute(topUp).subscribe({ error: (failure: unknown) => (received = failure) });
      const first = http.expectOne(base + '/student/top-ups/credits');
      const key = first.request.headers.get('Idempotency-Key');
      vi.advanceTimersByTime(CREDIT_COMMAND_TIMEOUT_MS);
      expect(received).toBeInstanceOf(TimeoutError);
      expect(first.cancelled).toBe(true);
      expect(service.pending('teacher', 'cohort')).toEqual({ ...topUp, studentIds: ['student'] });
      service.execute(topUp).subscribe();
      const retry = http.expectOne(base + '/student/top-ups/credits');
      expect(retry.request.headers.get('Idempotency-Key')).toBe(key);
      retry.flush({ policy_version: 'CREDITS_V1' });
      expect(service.pending('teacher', 'cohort')).toBeUndefined();
    } finally {
      vi.useRealTimers();
    }
  });
  it('does not automatically retry a conflicting idempotency key', () => {
    service.execute(command).subscribe({ error: () => undefined });
    http
      .expectOne(base + '/student/top-ups/credits')
      .flush({ code: 'LLM_IDEMPOTENCY_KEY_REUSED' }, { status: 409, statusText: 'Conflict' });
    http.expectNone(() => true);
    expect(service.pending('teacher', 'cohort')).toBeDefined();
  });
  it('requires comments of up to 500 characters', () => {
    expect(isValidCreditReason('x'.repeat(CREDIT_COMMAND_LIMITS.reason))).toBe(true);
    expect(isValidCreditReason('x'.repeat(CREDIT_COMMAND_LIMITS.reason + 1))).toBe(false);
    expect(isValidCreditReason('   ')).toBe(false);
  });
  it.each([
    ['comments over 500 characters', { reason: 'x'.repeat(501) }],
    ['a top-up without comments', { reason: ' ' }],
    ['more than 500 recipients', { studentIds: Array.from({ length: 501 }, (_, i) => `s${i}`) }],
    ['credits of 14 digits', { credits: '99999999999990' }],
  ])('sends nothing for %s', (_label, change) => {
    let failed = false;
    service.execute({ ...command, ...change }).subscribe({
      error: () => {
        failed = true;
      },
    });
    expect(failed).toBe(true);
    http.expectNone(() => true);
  });
  it('sends a bulk top-up of exactly 500 recipients', () => {
    const studentIds = Array.from({ length: CREDIT_COMMAND_LIMITS.recipients }, (_, i) => `s${i}`);
    service.execute({ ...command, studentIds }).subscribe();
    const req = http.expectOne(base + '/bulk/top-ups/credits');
    expect((req.request.body as { student_ids: string[] }).student_ids).toHaveLength(500);
    req.flush({ policy_version: 'CREDITS_V1' });
  });
});
