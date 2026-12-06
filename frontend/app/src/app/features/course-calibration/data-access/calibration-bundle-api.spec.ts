import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CourseCalibrationBundleService } from './calibration-bundle-api';
import { bundleIssuesOf } from './calibration-bundle.models';
import { llmProblem } from './calibration-error.testing';

describe('calibration bundle (wire contract)', () => {
  let http: HttpTestingController;
  let service: CourseCalibrationBundleService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CourseCalibrationBundleService);
  });

  afterEach(() => http.verify());

  it('validates the bundle as the agent wrote it, without converting its keys', () => {
    const bundle = { schema_version: 2, golden_cases: [{ reference_scores: { claridad: 70 } }] };
    let result: unknown;
    service.validate('c1', bundle).subscribe(value => (result = value));

    const request = http.expectOne('/api/llm/courses/c1/calibration-bundles:validate');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual(bundle);
    request.flush({
      valid: false,
      errors: [{ path: '/dimensions/0/weight', message: 'falta el peso' }],
      warnings: [],
    });
    expect(result).toEqual({
      valid: false,
      errors: [{ path: '/dimensions/0/weight', message: 'falta el peso' }],
      warnings: [],
    });
  });

  it('creates the draft with the idempotency key and a request id', () => {
    service.create('c1', { schema_version: 2 }, 'key-9').subscribe();

    const request = http.expectOne('/api/llm/courses/c1/calibration-bundles');
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toBe('key-9');
    expect(request.request.headers.get('X-Request-Id')).toEqual(expect.any(String));
    request.flush({});
  });

  it('downloads the package as a blob, scoped to a challenge when given', () => {
    service.downloadPackage('c1', 'ch-2').subscribe();

    const request = http.expectOne(req => req.url === '/api/llm/courses/c1/calibration-package');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('challenge_id')).toBe('ch-2');
    expect(request.request.params.has('challengeId')).toBe(false);
    expect(request.request.responseType).toBe('blob');
    request.flush(new Blob(['zip']));
  });

  it('sends the real names of the course and the challenge with the package', () => {
    service
      .downloadPackage('c1', 'ch-2', { courseName: 'Programación I', challengeTitle: 'Recursión' })
      .subscribe();
    const request = http.expectOne(req => req.url === '/api/llm/courses/c1/calibration-package');
    expect(request.request.params.get('course_name')).toBe('Programación I');
    expect(request.request.params.get('challenge_title')).toBe('Recursión');
    request.flush(new Blob(['zip']));

    service
      .downloadPackage('c1', undefined, { courseName: 'Programación I', challengeTitle: 'x' })
      .subscribe();
    const course = http.expectOne(req => req.url === '/api/llm/courses/c1/calibration-package');
    expect(course.request.params.get('course_name')).toBe('Programación I');
    expect(course.request.params.has('challenge_title')).toBe(false);
    course.flush(new Blob(['zip']));
  });

  it('sends the chosen challenge when validating and when creating', () => {
    service.validate('c1', { schema_version: 2 }, { challengeId: 'ch-2' }).subscribe();
    const check = http.expectOne(
      req => req.url === '/api/llm/courses/c1/calibration-bundles:validate',
    );
    expect(check.request.params.get('challenge_id')).toBe('ch-2');
    expect(check.request.params.has('kind')).toBe(false);
    check.flush({ valid: true, errors: [], warnings: [] });

    service.create('c1', { schema_version: 2 }, 'key-1', { challengeId: 'ch-2' }).subscribe();
    const create = http.expectOne(req => req.url === '/api/llm/courses/c1/calibration-bundles');
    expect(create.request.params.get('challenge_id')).toBe('ch-2');
    create.flush({});
  });

  it('says the whole course was chosen with kind COURSE and sends nothing when nothing was chosen', () => {
    service.validate('c1', {}, 'COURSE').subscribe();
    const whole = http.expectOne(
      req => req.url === '/api/llm/courses/c1/calibration-bundles:validate',
    );
    expect(whole.request.params.get('kind')).toBe('COURSE');
    expect(whole.request.params.has('challenge_id')).toBe(false);
    whole.flush({ valid: true, errors: [], warnings: [] });

    service.validate('c1', {}).subscribe();
    const none = http.expectOne(
      req => req.url === '/api/llm/courses/c1/calibration-bundles:validate',
    );
    expect(none.request.params.keys()).toEqual([]);
    none.flush({ valid: true, errors: [], warnings: [] });
  });

  it('reads the errors of a 422 with their paths and ignores anything else', () => {
    expect(
      bundleIssuesOf({
        error: { errors: [{ path: '/golden_cases/2', message: 'rol faltante' }, { nope: 1 }] },
      }),
    ).toEqual([{ path: '/golden_cases/2', message: 'rol faltante' }]);
    expect(bundleIssuesOf({ error: { detail: 'x' } })).toEqual([]);
    expect(bundleIssuesOf(null)).toEqual([]);
  });

  it('reads the errors of an ApiError too (a problem+json answer)', () => {
    const failure = llmProblem(422, { errors: [{ path: '/dimensions/0', message: 'falta' }] });
    expect(bundleIssuesOf(failure)).toEqual([{ path: '/dimensions/0', message: 'falta' }]);
  });

  it('reads the field errors of the create answer, with the two destinations of a file for another target', () => {
    const failure = llmProblem(422, {
      errors: [
        {
          field: '/challenge_id',
          code: 'BUNDLE_TARGET_MISMATCH',
          params: { message: 'otro destino', file_kind: 'CHALLENGE', file_challenge_id: 'ch-1' },
        },
        { field: '/dimensions/0', code: 'REQUIRED', params: { message: 'falta' } },
      ],
    });

    expect(bundleIssuesOf(failure)).toEqual([
      {
        path: '/challenge_id',
        message: 'otro destino',
        code: 'BUNDLE_TARGET_MISMATCH',
        params: { file_kind: 'CHALLENGE', file_challenge_id: 'ch-1' },
      },
      { path: '/dimensions/0', message: 'falta', code: 'REQUIRED' },
    ]);
  });

  it('reads what the draft selected, quietly', () => {
    TestBed.runInInjectionContext(() =>
      service.resourcesResource(() => ({ courseId: 'c1', draftId: 'd1' })),
    );
    TestBed.tick();
    const request = http.expectOne('/api/llm/courses/c1/calibration-drafts/d1/resources');
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ rubric_version_id: 'r1', golden_set_version_id: 'g1', skill_version_ids: [] });
  });

  it('attaches a skill file as multipart with its own key', () => {
    const file = new File(['# skill'], 'skill.md', { type: 'text/markdown' });
    service.attachSkill('c1', 'd1', file, 'key-skill').subscribe();
    const request = http.expectOne('/api/llm/courses/c1/calibration-drafts/d1/skills');
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toBe('key-skill');
    expect((request.request.body as FormData).get('file')).toBeInstanceOf(File);
    request.flush({ skill_version_id: 's1', revision: 1 });
  });

  it('starts the run from the draft with the key of that press and a request id', () => {
    let result: unknown;
    service.startRun('c1', 'd1', 'key-run', 'deployment-1').subscribe(value => (result = value));
    const request = http.expectOne('/api/llm/courses/c1/calibration-drafts/d1/runs');
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toBe('key-run');
    expect(request.request.body).toEqual({ deployment_id: 'deployment-1' });
    expect(request.request.headers.get('X-Request-Id')).toEqual(expect.any(String));
    request.flush({ id: 'run-1', state: 'QUEUED' }, { status: 202, statusText: 'Accepted' });
    expect(result).toEqual({ id: 'run-1', state: 'QUEUED' });
  });
});
