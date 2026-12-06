import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { llmProblem } from './calibration-error.testing';
import {
  CourseCalibrationDraftsService,
  CourseCalibrationVerificationService,
  verificationErrorCode,
} from './calibration-verification-api';
import { isFinalVerification } from './calibration-verification.models';

describe('calibration drafts, verification and reactivation (wire contract)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('creates a draft with the baseline as text holding a JSON object and the selection', () => {
    TestBed.inject(CourseCalibrationDraftsService)
      .create('c1', { rubric_version_id: 'r1', golden_set_version_id: 'g1' }, 'key-1')
      .subscribe();

    const request = http.expectOne('/api/llm/courses/c1/calibration-drafts');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      baseline: '{}',
      selection: { rubric_version_id: 'r1', golden_set_version_id: 'g1' },
    });
    expect(request.request.headers.get('Idempotency-Key')).toBe('key-1');
    expect(request.request.headers.get('X-Request-Id')).toEqual(expect.any(String));
    request.flush({});
  });

  it('replaces the resources with the revision as the optimistic lock', () => {
    TestBed.inject(CourseCalibrationDraftsService)
      .updateResources('c1', 'd1', 3, { rubric_version_id: 'r2' }, 'key-2')
      .subscribe();

    const request = http.expectOne('/api/llm/courses/c1/calibration-drafts/d1/resources');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({
      revision: 3,
      baseline: '{}',
      selection: { rubric_version_id: 'r2' },
    });
    request.flush({});
  });

  it('attaches a skill as a multipart file with the revision', () => {
    const file = new File(['# Skill'], 'skill.md', { type: 'text/markdown' });
    TestBed.inject(CourseCalibrationDraftsService)
      .attachSkill('c1', 'd1', 4, file, 'key-3')
      .subscribe();

    const request = http.expectOne('/api/llm/courses/c1/calibration-drafts/d1/skills');
    const body = request.request.body as FormData;
    expect(body.get('revision')).toBe('4');
    expect((body.get('file') as File).name).toBe('skill.md');
    request.flush({ skill_version_id: 's1', revision: 5 });
  });

  it('starts the run of a draft with its own key', () => {
    TestBed.inject(CourseCalibrationDraftsService).startRun('c1', 'd1', 'key-4').subscribe();

    const request = http.expectOne('/api/llm/courses/c1/calibration-drafts/d1/runs');
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toBe('key-4');
    request.flush({ id: 'run-1', state: 'QUEUED' });
  });

  it('verifies the active calibration and reactivates an earlier one, each with its reason', () => {
    const service = TestBed.inject(CourseCalibrationVerificationService);
    service.trigger('c1', 'Chequeo semanal', 'key-5').subscribe();
    service.reactivate('c1', 'run-9', 'Volver atrás', 'key-6').subscribe();

    const verify = http.expectOne('/api/llm/courses/c1/calibration-verifications');
    const reactivate = http.expectOne('/api/llm/courses/c1/calibrations/run-9/reactivate');
    expect(verify.request.body).toEqual({ reason: 'Chequeo semanal' });
    expect(reactivate.request.body).toEqual({ reason: 'Volver atrás' });
    expect(reactivate.request.headers.get('Idempotency-Key')).toBe('key-6');
    verify.flush({});
    reactivate.flush({});
  });

  it('reads the stable codes it explains and ignores the rest', () => {
    expect(verificationErrorCode(llmProblem(409, { code: 'VERIFICATION_ALREADY_OPEN' }))).toBe(
      'VERIFICATION_ALREADY_OPEN',
    );
    expect(verificationErrorCode(llmProblem(409, { code: 'SOMETHING_ELSE' }))).toBeNull();
    expect(verificationErrorCode(new Error('down'))).toBeNull();
  });

  it('a verification is final once it is no longer queued nor running', () => {
    expect(isFinalVerification('QUEUED')).toBe(false);
    expect(isFinalVerification('RUNNING')).toBe(false);
    expect(isFinalVerification('PASSED')).toBe(true);
    expect(isFinalVerification('FAILED_TOLERANCE')).toBe(true);
  });
});
