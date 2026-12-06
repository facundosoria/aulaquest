import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ReviewSubmissionService } from './review-submission.service';
import { VpcrReviewSubmissionRequest } from './review-challenge.models';

const submission: VpcrReviewSubmissionRequest = {
  summary: 'Looks good',
  decision: 'COMMENT_ONLY',
  comments: [
    {
      targetType: 'FILE',
      filePath: 'src/Main.java',
      startLine: 2,
      endLine: 2,
      side: 'NEW',
      prPart: null,
      branchRole: null,
      severity: 'SUGGESTION',
      body: 'Nit',
      suggestedFix: null,
    },
  ],
};

describe('ReviewSubmissionService', () => {
  let service: ReviewSubmissionService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(ReviewSubmissionService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the pinned student content from the attempt URL', () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.getReviewChallenge(() => 'attempt-1'),
    );
    resource.value();
    TestBed.tick();
    const req = http.expectOne('/api/practical-challenge/attempts/attempt-1/review-challenge');
    req.flush({
      content_version_id: 'v-1',
      title: 'Review',
      statement: 'Statement',
      language: 'JAVA',
      pull_request: { number: 1, title: 'PR' },
      conventions: [],
      severity_scale: ['MAJOR'],
      limits: {
        max_comments: 10,
        max_body_chars: 100,
        max_suggested_fix_chars: 100,
        max_summary_chars: 100,
      },
      diff: { files: [] },
    });

    expect(req.request.method).toBe('GET');
  });

  it('reads the student submission from its own URL', () => {
    const resource = TestBed.runInInjectionContext(() => service.getSubmission(() => 'attempt-1'));
    resource.value();
    TestBed.tick();
    const req = http.expectOne('/api/practical-challenge/attempts/attempt-1/review-submission');
    req.flush({ submission_id: 's-1', status: 'SUBMITTED', comments: [] });

    expect(req.request.method).toBe('GET');
  });

  it('parses the automatic grade from the student submission', async () => {
    const resource = TestBed.runInInjectionContext(() => service.getSubmission(() => 'attempt-1'));
    resource.value();
    TestBed.tick();
    const req = http.expectOne('/api/practical-challenge/attempts/attempt-1/review-submission');
    req.flush({
      submission_id: 's-1',
      status: 'SUBMITTED',
      comments: [],
      grade: { quality: 50, source: 'AUTOMATIC', graded_at: '2026-01-02T00:00:00Z' },
    });
    await new Promise(resolve => setTimeout(resolve, 0));
    TestBed.tick();

    expect(resource.value()?.grade).toEqual({
      quality: 50,
      source: 'AUTOMATIC',
      gradedAt: '2026-01-02T00:00:00Z',
    });
  });

  it('reads the teacher submission projection, never the student one', () => {
    const resource = TestBed.runInInjectionContext(() => service.getTeacherSubmission('attempt-1'));
    resource.value();
    TestBed.tick();
    const req = http.expectOne(
      '/api/practical-challenge/attempts/attempt-1/review-submission/review',
    );
    req.flush({
      submission_id: 's-1',
      attempt_id: 'attempt-1',
      status: 'SUBMITTED',
      submitted_at: '2026-01-01T00:00:00Z',
      decision: 'COMMENT_ONLY',
      summary: 'ok',
      comments: [],
    });

    expect(req.request.method).toBe('GET');
  });

  it('submits with the idempotency key and converts the body to snake_case', () => {
    service.submitReview('attempt-1', submission, 'key-1').subscribe();

    const req = http.expectOne('/api/practical-challenge/attempts/attempt-1/review-submission');
    expect(req.request.method).toBe('POST');
    expect(req.request.headers.get('Idempotency-Key')).toBe('key-1');
    expect(req.request.body).toMatchObject({
      decision: 'COMMENT_ONLY',
      comments: [
        {
          target_type: 'FILE',
          file_path: 'src/Main.java',
          start_line: 2,
          end_line: 2,
          side: 'NEW',
        },
      ],
    });
    req.flush({
      submission_id: 's-1',
      attempt_id: 'attempt-1',
      status: 'SUBMITTED',
      decision: 'COMMENT_ONLY',
      comments: [],
    });
  });
});
