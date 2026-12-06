import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';
import { TeacherRulesService } from './teacher-rules-api';
import { teacherRuleProblem } from './teacher-rules.problem';
import { criterionProblem, RULE_MAX_LENGTH, shortId } from './teacher-rules.models';

describe('criterionProblem', () => {
  it('asks for a sentence', () => {
    expect(criterionProblem('')).toBe('required');
    expect(criterionProblem('   ')).toBe('required');
    expect(criterionProblem('Pedir que explique el caso límite.')).toBeNull();
  });

  it('allows up to 300 characters and no more', () => {
    expect(criterionProblem('a'.repeat(RULE_MAX_LENGTH))).toBeNull();
    expect(criterionProblem('a'.repeat(RULE_MAX_LENGTH + 1))).toBe('tooLong');
    expect(criterionProblem(` ${'a'.repeat(RULE_MAX_LENGTH)} `)).toBeNull();
  });

  it.each([
    'Usar `while` siempre',
    '```java\nint a;\n```',
    'for (int i = 0; i < n; i++) { x++; }',
    'const f = (a) => a',
    '<script>alert(1)</script>',
    'SELECT nombre FROM alumnos',
  ])('rejects code: %s', text => {
    expect(criterionProblem(text)).toBe('code');
  });

  it('lets an ordinary sentence with punctuation through', () => {
    expect(criterionProblem('Valorar la explicación (aunque sea breve); no el código.')).toBeNull();
  });

  it('shortens an id', () => {
    expect(shortId('123e4567-e89b-12d3-a456-426614174000')).toBe('123e4567');
  });
});

describe('teacherRuleProblem', () => {
  const wrapped = (status: number, detail?: string): ApiError =>
    new ApiError(
      { type: 'about:blank', title: 't', status, ...(detail ? { detail } : {}) } as ProblemDetails,
      null,
    );

  it.each([
    [400, 'validation'],
    [422, 'validation'],
    [401, 'forbidden'],
    [403, 'forbidden'],
    [404, 'notFound'],
    [409, 'conflict'],
    [503, 'unavailable'],
    [0, 'unavailable'],
  ])('status %i is %s', (status, kind) => {
    expect(teacherRuleProblem(wrapped(status)).kind).toBe(kind);
  });

  it('drops the detail of the problem, and reads a failure that is not HTTP as unavailable', () => {
    expect(teacherRuleProblem(wrapped(409, ' ya existe '))).toEqual({
      kind: 'conflict',
      codeKey: undefined,
    });
    expect(teacherRuleProblem(new Error('x'))).toEqual({ kind: 'unavailable', codeKey: undefined });
  });
});

describe('TeacherRulesService (wire contract)', () => {
  let http: HttpTestingController;
  let service: TeacherRulesService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(TeacherRulesService);
  });

  afterEach(() => http.verify());

  it('lists the rules of the course, with trace headers and without the global toast', () => {
    service.list('c1').subscribe();
    const call = http.expectOne(request => request.url.endsWith('/llm/courses/c1/teacher-rules'));
    expect(call.request.method).toBe('GET');
    expect(call.request.headers.get('traceparent')).toMatch(/^00-[0-9a-f]{32}-[0-9a-f]{16}-01$/);
    expect(call.request.headers.get('X-Request-Id')).toBeTruthy();
    expect(call.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    call.flush({ items: [], active_count: 0, active_limit: 20, version: 0 });
  });

  it('asks for the proposal of a case with its attempt_id in snake_case', () => {
    let rule: unknown;
    service.propose('c1', 'a1').subscribe(value => (rule = value));
    const call = http.expectOne(request => request.url.endsWith('/c1/teacher-rule-proposals'));
    expect(call.request.method).toBe('POST');
    expect(call.request.body).toEqual({ attempt_id: 'a1' });
    call.flush({ id: 'r1', origin_attempt_id: 'a1', conflicts: [] });
    expect(rule).toMatchObject({ id: 'r1', origin_attempt_id: 'a1' });
  });

  it('sends the decision on a rule: edited criterion and the rules to retire', () => {
    service
      .decide('c1', 'r1', { action: 'APPROVE', criterion: 'Texto', retire_rule_ids: ['r0'] })
      .subscribe();
    const call = http.expectOne(request => request.url.endsWith('/c1/teacher-rules/r1/decision'));
    expect(call.request.method).toBe('POST');
    expect(call.request.body).toEqual({
      action: 'APPROVE',
      criterion: 'Texto',
      retire_rule_ids: ['r0'],
    });
    call.flush({ rule: {}, version: 2, recalibration_required: true });
  });
});
