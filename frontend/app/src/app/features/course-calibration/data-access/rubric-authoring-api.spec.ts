import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { PLATFORM_SCOPE } from './authoring-scope';
import {
  authoringErrorCode,
  blockedUntilOf,
  bundleErrorsOf,
  RubricAuthoringService,
} from './rubric-authoring-api';
import { AUTHORING_POLICY_MESSAGE_KEYS, RubricBundle } from './rubric-authoring.models';

const dimensions = [{ key: 'claridad', name: 'Claridad', weight: 100, description: 'Explica.' }];
const bundle: RubricBundle = { schema_version: 1, dimensions: [], golden_cases: [] };

describe('rubric authoring (wire contract)', () => {
  let http: HttpTestingController;
  let service: RubricAuthoringService;
  const base = '/api/llm/courses/c%201/rubric-authoring';
  const adminBase = '/api/llm/admin/rubric-authoring';

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(RubricAuthoringService);
  });

  afterEach(() => http.verify());

  it('asks for the suggested prompt and the template for another AI in snake_case', () => {
    service.previewPrompt('c 1', dimensions, 4).subscribe();
    const preview = http.expectOne(`${base}/prompt-previews`);
    expect(preview.request.method).toBe('POST');
    expect(preview.request.body).toEqual({ dimensions, case_count: 4 });
    preview.flush({ user_prompt: 'p', template_version: 'v1', case_count: 4 });

    service.externalTemplate('c 1', { dimensions, userPrompt: 'p', caseCount: 3 }).subscribe();
    expect(http.expectOne(`${base}/external-templates`).request.body).toEqual({
      dimensions,
      user_prompt: 'p',
      case_count: 3,
    });
  });

  it('reads the prompt saved with a rubric version, and a 404 as none saved', () => {
    const answers: (string | null)[] = [];
    service.detailedPrompt('c 1', 'v 1').subscribe(value => answers.push(value));
    const read = http.expectOne('/api/llm/courses/c%201/rubrics/v%201/detailed-prompt');
    expect(read.request.method).toBe('GET');
    read.flush({
      rubric_version_id: 'v 1',
      detailed_prompt: 'Armá una rúbrica',
      origin: 'EDITED',
      approved_at: '2026-11-01T10:00:00Z',
    });
    service.detailedPrompt('c 1', 'v 2').subscribe(value => answers.push(value));
    http
      .expectOne('/api/llm/courses/c%201/rubrics/v%202/detailed-prompt')
      .flush({ code: 'LLM_RESOURCE_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    expect(answers).toEqual(['Armá una rúbrica', null]);

    let failed = false;
    service.detailedPrompt('c 1', 'v 3').subscribe({ error: () => (failed = true) });
    http
      .expectOne('/api/llm/courses/c%201/rubrics/v%203/detailed-prompt')
      .flush({}, { status: 500, statusText: 'Error' });
    expect(failed).toBe(true);
  });

  it('reads the prompt of an institutional template, approved or from before approval', () => {
    const answers: (string | null)[] = [];
    service.detailedPrompt(PLATFORM_SCOPE, 't 1').subscribe(value => answers.push(value));
    const approved = http.expectOne('/api/llm/admin/rubric-templates/t%201/detailed-prompt');
    expect(approved.request.method).toBe('GET');
    approved.flush({
      rubric_version_id: 't 1',
      detailed_prompt: 'Texto aprobado',
      source: 'APPROVED',
      origin: 'EDITED',
      approved_at: '2026-11-01T10:00:00Z',
    });
    service.detailedPrompt(PLATFORM_SCOPE, 't2').subscribe(value => answers.push(value));
    http.expectOne('/api/llm/admin/rubric-templates/t2/detailed-prompt').flush({
      rubric_version_id: 't2',
      detailed_prompt: 'Texto del docente',
      source: 'USER_PROMPT',
    });
    expect(answers).toEqual(['Texto aprobado', 'Texto del docente']);
  });

  it('reads a 404 on a template as none saved, and any other failure reaches the caller', () => {
    const answers: (string | null)[] = [];
    service.detailedPrompt(PLATFORM_SCOPE, 't3').subscribe(value => answers.push(value));
    http
      .expectOne('/api/llm/admin/rubric-templates/t3/detailed-prompt')
      .flush({ code: 'LLM_RESOURCE_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    expect(answers).toEqual([null]);

    let failed = false;
    service.detailedPrompt(PLATFORM_SCOPE, 't4').subscribe({ error: () => (failed = true) });
    http
      .expectOne('/api/llm/admin/rubric-templates/t4/detailed-prompt')
      .flush({}, { status: 403, statusText: 'Forbidden' });
    expect(failed).toBe(true);
  });

  it('reads the institutional Golden Sets for the admin', () => {
    service.platformGoldenSets().subscribe();
    http.expectOne('/api/llm/admin/golden-sets').flush({ items: [] });
    service.platformGoldenSet('g 1').subscribe();
    http.expectOne('/api/llm/admin/golden-sets/g%201').flush({ id: 'g 1', cases: [] });
  });

  it('validates what was pasted without saving', () => {
    service.validateExternal('c 1', dimensions, '```json {}```').subscribe();
    const request = http.expectOne(`${base}/external-validations`);
    expect(request.request.body).toEqual({ dimensions, pasted_text: '```json {}```' });
    request.flush({ valid: false, errors: [] });
  });

  it('sends the platform jobs with their Idempotency-Key and reads them back', () => {
    const input = { user_prompt: 'p', dimensions, case_count: 3 };
    service.requestPreflight(input, 'k1').subscribe();
    const preflight = http.expectOne(`${adminBase}/preflights`);
    expect(preflight.request.headers.get('Idempotency-Key')).toBe('k1');
    expect(preflight.request.body).toEqual(input);
    preflight.flush({ id: 'p1', status: 'QUEUED', attempts: 0 });

    service.preflight('p/1').subscribe();
    expect(http.expectOne(`${adminBase}/preflights/p%2F1`).request.method).toBe('GET');

    service.requestProposal({ ...input, preflight_id: 'p1' }, 'k2').subscribe();
    const proposal = http.expectOne(`${adminBase}/proposals`);
    expect((proposal.request.body as { preflight_id: string }).preflight_id).toBe('p1');
    expect(proposal.request.headers.get('Idempotency-Key')).toBe('k2');

    service.proposal('x1').subscribe();
    http.expectOne(`${adminBase}/proposals/x1`);
    service.lock().subscribe();
    http.expectOne(`${adminBase}/lock`);
  });

  it('sends the model of the calibration with the confirmations', () => {
    service
      .confirm('c 1', { origin: 'MANUAL', rubric_name: 'TP2', bundle, deployment_id: 'd2' }, 'k6')
      .subscribe();
    expect(http.expectOne(`${base}/confirmations`).request.body).toMatchObject({
      deployment_id: 'd2',
    });
  });

  it('confirms everything in one request with the key of the review', () => {
    service
      .confirm('c 1', { origin: 'EXTERNAL_AI', rubric_name: 'TP2', user_prompt: 'p', bundle }, 'k3')
      .subscribe();
    const request = http.expectOne(`${base}/confirmations`);
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toBe('k3');
    expect(request.request.body).toEqual({
      origin: 'EXTERNAL_AI',
      rubric_name: 'TP2',
      user_prompt: 'p',
      bundle,
    });
    request.flush({});
  });
});

describe('authoring problems', () => {
  const failure = (status: number, body: Record<string, unknown>): HttpErrorResponse =>
    new HttpErrorResponse({ status, error: body });

  it('reads the stable code, the bundle errors and when to try again', () => {
    expect(authoringErrorCode(failure(409, { code: 'AUTHORING_JOB_ACTIVE' }))).toBe(
      'AUTHORING_JOB_ACTIVE',
    );
    expect(authoringErrorCode(failure(409, { code: 'OTHER' }))).toBeNull();
    expect(
      bundleErrorsOf(
        failure(422, {
          errors: [{ path: 'dimensions[0]', code: 'REQUIRED', message: 'x' }, { field: 'name' }],
        }),
      ),
    ).toEqual([{ path: 'dimensions[0]', code: 'REQUIRED', message: 'x' }]);
    expect(bundleErrorsOf(failure(500, {}))).toEqual([]);
    expect(blockedUntilOf(failure(429, { blocked_until: '2026-10-31T12:10:00Z' }), 0)).toBe(
      Date.parse('2026-10-31T12:10:00Z'),
    );
    expect(blockedUntilOf(failure(429, { retry_after: 60 }), 1_000)).toBe(61_000);
    expect(blockedUntilOf(failure(429, {}), 0)).toBeNull();
  });

  it('reads the policy codes of the authoring AI, whatever their status', () => {
    expect(authoringErrorCode(failure(409, { code: 'LLM_FUNCTION_OFF' }))).toBe('LLM_FUNCTION_OFF');
    expect(authoringErrorCode(failure(503, { code: 'LLM_TEACHER_KEY_UNAVAILABLE' }))).toBe(
      'LLM_TEACHER_KEY_UNAVAILABLE',
    );
    expect(AUTHORING_POLICY_MESSAGE_KEYS.LLM_FUNCTION_REQUIRES_TEACHER_KEY).toBe(
      'courses.aiPolicy.teacher.authoring.requiresTeacherKey',
    );
    expect(AUTHORING_POLICY_MESSAGE_KEYS.LLM_FALLBACK_CAP_REACHED).toBe(
      'courses.aiPolicy.teacher.authoring.fallbackCapReached',
    );
  });
});
