import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ApiError } from '../../../../core/models/problem-details.model';

import { problemBody } from '../../practical-challenges/data-access/problem-json.testing';
import { CodeReviewService, toReviewError } from './code-review.service';

const BASE = '/api/practical-challenge/assessment/attempts/a1/code-reviews';
const PUBLISHED = `${BASE}/published`;

/** Automatic feedback as the wire sends it: snake_case, published projection. */
const WIRE_GRADING_FEEDBACK = {
  published: {
    feedback_id: 'f1',
    grade: 85.5,
    origin: 'AUTOMATIC',
    teacher_modified: true,
    revision: 2,
    published_at: '2026-10-20T12:00:00Z',
    content: {
      summary: 'Buen trabajo en general.',
      criteria: [{ criterion_id: 'functional_correctness', feedback: 'Pasa los casos.' }],
      comments: [
        {
          comment_id: 'g1',
          criterion_id: 'code_quality',
          path: 'src/Calculator.java',
          start_line: 10,
          end_line: 12,
          body: 'Extraé la constante repetida.',
        },
      ],
    },
  },
  draft: null,
};
const GRADES = '/api/practical-challenge/assessment/attempts/a1/grade-adjustments';

/** Wire shape: snake_case, as the backend answers it. */
const WIRE_REVIEW = {
  review_id: 'r1',
  submission_sha: 'b'.repeat(40),
  reviewer_id: 'teacher-1',
  state: 'DRAFT',
  summary: null,
  created_at: '2026-10-20T10:00:00Z',
  updated_at: '2026-10-20T10:05:00Z',
  published_at: null,
  comments: [
    {
      comment_id: 'c1',
      path: 'src/Calculator.java',
      start_line: 10,
      end_line: 10,
      body: 'Falta el punto y coma.',
      suggestion: 'return total;',
      created_at: '2026-10-20T10:00:00Z',
      updated_at: '2026-10-20T10:00:00Z',
    },
  ],
};

describe('CodeReviewService', () => {
  let http: HttpTestingController;
  let service: CodeReviewService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideFakeI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CodeReviewService);
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('reads the published rounds and the draft in camelCase, and reads again on reload', async () => {
    const resource = TestBed.runInInjectionContext(() => service.review(() => 'a1'));
    TestBed.tick();
    const read = http.expectOne(BASE);
    // The review shows "could not load the breakdown" itself: no toast.
    expect(read.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    read.flush({ published: [], draft: WIRE_REVIEW });
    await TestBed.inject(ApplicationRef).whenStable();

    const draft = resource.value()?.draft;
    expect(draft).toMatchObject({ reviewId: 'r1', submissionSha: 'b'.repeat(40) });
    expect(draft?.comments[0]).toMatchObject({
      commentId: 'c1',
      startLine: 10,
      endLine: 10,
      suggestion: 'return total;',
    });

    resource.reload();
    TestBed.tick();
    http.expectOne(BASE).flush({ published: [WIRE_REVIEW], draft: null });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.draft).toBeNull();
    expect(resource.value()?.published[0]?.reviewId).toBe('r1');
  });

  it('reads the student projection from the published route, without the toast', async () => {
    const resource = TestBed.runInInjectionContext(() => service.studentReview(() => 'a1'));
    TestBed.tick();

    const request = http.expectOne(PUBLISHED);
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      published: [WIRE_REVIEW],
      draft: null,
      grading_feedback: WIRE_GRADING_FEEDBACK,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.published[0]?.publishedAt).toBeNull();
    expect(resource.value()?.published[0]?.comments[0]?.startLine).toBe(10);
    expect(resource.value()?.draft).toBeNull();
  });

  it('maps the published automatic feedback to camelCase for the student', async () => {
    const resource = TestBed.runInInjectionContext(() => service.studentReview(() => 'a1'));
    TestBed.tick();

    http.expectOne(PUBLISHED).flush({
      published: [],
      draft: null,
      grading_feedback: WIRE_GRADING_FEEDBACK,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    const feedback = resource.value()?.gradingFeedback?.published;
    expect(feedback?.feedbackId).toBe('f1');
    expect(feedback?.grade).toBe(85.5);
    expect(feedback?.teacherModified).toBe(true);
    expect(feedback?.revision).toBe(2);
    expect(feedback?.content.criteria[0]).toEqual({
      criterionId: 'functional_correctness',
      feedback: 'Pasa los casos.',
    });
    expect(feedback?.content.comments[0]).toEqual({
      commentId: 'g1',
      criterionId: 'code_quality',
      path: 'src/Calculator.java',
      startLine: 10,
      endLine: 12,
      body: 'Extraé la constante repetida.',
    });
  });

  it('keeps the student without comments when the read fails', async () => {
    const resource = TestBed.runInInjectionContext(() => service.studentReview(() => 'a1'));
    TestBed.tick();

    http.expectOne(PUBLISHED).flush(null, { status: 404, statusText: 'Not Found' });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.hasValue()).toBe(false);
    expect(resource.error()).toBeTruthy();
  });

  it('does not read the student route without an attempt', () => {
    TestBed.runInInjectionContext(() => service.studentReview(() => undefined));
    TestBed.tick();

    http.expectNone(PUBLISHED);
  });

  it('calls the retry endpoint and confirms it', () => {
    let confirmed = false;
    service.retryAi('a1').subscribe({ complete: () => (confirmed = true) });

    const request = http.expectOne('/api/practical-challenge/attempts/a1/ai-grading/retry');
    expect(request.request.method).toBe('POST');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null, { status: 202, statusText: 'Accepted' });

    expect(confirmed).toBe(true);
  });

  it('maps the refusal of the AI retry to an error of that action', () => {
    let error: unknown;
    service.retryAi('a1').subscribe({ error: (value: unknown) => (error = value) });

    http
      .expectOne('/api/practical-challenge/attempts/a1/ai-grading/retry')
      .flush(null, { status: 404, statusText: 'Not Found' });

    expect(error).toEqual({ action: 'retryAi', kind: 'notFound', fields: [] });
  });

  it('reads the grade revisions in camelCase, without the toast', async () => {
    const resource = TestBed.runInInjectionContext(() => service.gradeAdjustments(() => 'a1'));
    TestBed.tick();

    const request = http.expectOne(GRADES);
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      attempt_id: 'a1',
      current_revision: 2,
      current_quality: 80,
      adjustments: [
        {
          adjustment_id: 'j1',
          grade_revision: 2,
          previous_quality: null,
          quality: 80,
          confirmed_at: '2026-10-23T15:10:00Z',
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.currentRevision).toBe(2);
    expect(resource.value()?.adjustments[0]?.confirmedAt).toBe('2026-10-23T15:10:00Z');
  });

  it('confirms a grade once, with snake_case, the round and no toast', () => {
    let adjustment: unknown;
    service
      .adjustGrade('a1', { quality: 80, reason: 'Compila.', codeReviewId: 'r1' })
      .subscribe(value => (adjustment = value));

    const request = http.expectOne(GRADES);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ quality: 80, reason: 'Compila.', code_review_id: 'r1' });
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(
      { adjustment_id: 'j1', grade_revision: 2 },
      { status: 201, statusText: 'Created' },
    );

    expect(adjustment).toMatchObject({ adjustmentId: 'j1', gradeRevision: 2 });
    http.expectNone(GRADES);
  });

  it('sends the waiver of the minimums in snake_case', () => {
    service
      .adjustGrade('a1', {
        quality: 80,
        reason: 'Compila.',
        minimumsWaived: true,
        codeReviewId: null,
      })
      .subscribe();

    const request = http.expectOne(GRADES);
    expect(request.request.body).toEqual({
      quality: 80,
      reason: 'Compila.',
      minimums_waived: true,
      code_review_id: null,
    });
    request.flush({ adjustment_id: 'j1' }, { status: 201, statusText: 'Created' });
  });

  it('does not repeat a grade that failed: it reports the failure of that action once', () => {
    let error: unknown;
    service
      .adjustGrade('a1', { quality: 80, reason: 'Compila.', codeReviewId: null })
      .subscribe({ error: (value: unknown) => (error = value) });

    http.expectOne(GRADES).flush(null, { status: 0, statusText: 'Unknown Error' });

    expect(error).toEqual({ action: 'adjust', kind: 'failed', fields: [] });
    http.expectNone(GRADES);
  });

  it('lists the invalid fields of a refused grade', () => {
    let error: unknown;
    service
      .adjustGrade('a1', { quality: 80, reason: '', codeReviewId: null })
      .subscribe({ error: (value: unknown) => (error = value) });

    http
      .expectOne(GRADES)
      .flush(
        { errors: [{ field: 'reason', code: 'VALIDATION_REQUIRED' }] },
        { status: 400, statusText: 'Bad Request' },
      );

    expect(error).toEqual({ action: 'adjust', kind: 'validation', fields: ['reason'] });
  });

  it('tells a refusal for an attempt graded in the Motor from any other conflict', () => {
    const errors: unknown[] = [];
    const adjust = (): void => {
      service
        .adjustGrade('a1', { quality: 80, reason: 'Compila.', codeReviewId: null })
        .subscribe({ error: (value: unknown) => errors.push(value) });
    };

    adjust();
    http
      .expectOne(GRADES)
      .flush(
        { type: 'https://tpi.utn.frc/errors/grade-adjustment-manual-grading' },
        { status: 409, statusText: 'Conflict' },
      );
    adjust();
    http
      .expectOne(GRADES)
      .flush(
        { type: 'https://tpi.utn.frc/errors/grade-adjustment-conflict' },
        { status: 409, statusText: 'Conflict' },
      );

    expect(errors).toEqual([
      { action: 'adjust', kind: 'manualGrading', fields: [] },
      { action: 'adjust', kind: 'conflict', fields: [] },
    ]);
  });

  it('does not read anything without an attempt', () => {
    TestBed.runInInjectionContext(() => service.review(() => undefined));
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('adds a comment to the draft with snake_case fields, without the toast', () => {
    let saved: unknown = null;
    service
      .addComment('a1', {
        path: 'src/Calculator.java',
        startLine: 10,
        endLine: 10,
        body: 'Falta el punto y coma.',
        suggestion: 'return total;',
      })
      .subscribe(value => (saved = value));
    const request = http.expectOne(`${BASE}/draft/comments`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      path: 'src/Calculator.java',
      start_line: 10,
      end_line: 10,
      body: 'Falta el punto y coma.',
      suggestion: 'return total;',
    });
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      comment_id: 'c1',
      path: 'src/Calculator.java',
      start_line: 10,
      end_line: 10,
      body: 'Falta el punto y coma.',
      suggestion: 'return total;',
      created_at: '2026-10-20T10:00:00Z',
      updated_at: '2026-10-20T10:00:00Z',
    });
    expect(saved).toMatchObject({ commentId: 'c1', startLine: 10 });
  });

  it('edits a draft comment without sending the path', () => {
    service
      .editComment('a1', 'c1', { startLine: 9, endLine: 10, body: 'Nuevo', suggestion: null })
      .subscribe();
    const request = http.expectOne(`${BASE}/draft/comments/c1`);
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({
      start_line: 9,
      end_line: 10,
      body: 'Nuevo',
      suggestion: null,
    });
    request.flush({});
  });

  it('deletes a draft comment', () => {
    let done = false;
    service.deleteComment('a1', 'c1').subscribe(() => (done = true));
    const request = http.expectOne(`${BASE}/draft/comments/c1`);
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
    expect(done).toBe(true);
  });

  it('edits a published comment sending the revision it saw', () => {
    service
      .editPublishedComment(
        'a1',
        'c1',
        { startLine: 2, endLine: 3, body: 'Ok', suggestion: null },
        4,
      )
      .subscribe();
    const request = http.expectOne(`${BASE}/published/comments/c1`);
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({
      start_line: 2,
      end_line: 3,
      body: 'Ok',
      suggestion: null,
      expected_revision: 4,
    });
    request.flush({});
  });

  it('retracts a published comment with the expected revision as a query param', () => {
    let done = false;
    service.retractPublishedComment('a1', 'c1', 4).subscribe(() => (done = true));
    const request = http.expectOne(`${BASE}/published/comments/c1?expected_revision=4`);
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
    expect(done).toBe(true);
  });

  it('maps a 409 on a published comment to a conflict of its action', () => {
    const errors: unknown[] = [];
    service.retractPublishedComment('a1', 'c1', 4).subscribe({ error: e => errors.push(e) });
    http
      .expectOne(`${BASE}/published/comments/c1?expected_revision=4`)
      .flush({}, { status: 409, statusText: 'conflict' });
    expect(errors).toEqual([{ action: 'retractPublished', kind: 'conflict', fields: [] }]);
  });

  it('publishes the draft with its optional summary', () => {
    let published: unknown = null;
    service.publish('a1', 'Buen trabajo').subscribe(value => (published = value));
    const request = http.expectOne(`${BASE}/draft/publish`);
    expect(request.request.body).toEqual({ summary: 'Buen trabajo' });
    request.flush({ ...WIRE_REVIEW, state: 'PUBLISHED', published_at: '2026-10-21T09:00:00Z' });
    expect(published).toMatchObject({ reviewId: 'r1', state: 'PUBLISHED' });
  });

  describe('automatic grading feedback of the teacher', () => {
    const DRAFT_WIRE = {
      feedback_id: 'f1',
      base_revision: 1,
      content: {
        summary: 'Texto privado',
        criteria: [{ criterion_id: 'code_quality', feedback: 'Ajustar nombres.' }],
        comments: [],
      },
    };

    it('opens the private draft of the published feedback', () => {
      let draft: unknown = null;
      service.openGradingFeedbackDraft('a1').subscribe(value => (draft = value));

      const request = http.expectOne(`${BASE}/grading-feedback/draft`);
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toBeNull();
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush(DRAFT_WIRE);

      expect(draft).toMatchObject({
        feedbackId: 'f1',
        baseRevision: 1,
        content: { summary: 'Texto privado' },
      });
    });

    it('saves the textual edit in snake_case without camel-casing the criterion keys', () => {
      let saved: unknown = null;
      service
        .saveGradingFeedbackDraft('a1', {
          summary: 'Nuevo resumen',
          criterionFeedback: { functional_correctness: 'Bien resuelto.' },
          commentBodies: { '4f0d1a66-7a5b-4b0e-9d1f-6f7c1b2a3d4e': 'Otro texto.' },
          removedComments: ['0d0f7e2a-1b2c-4d5e-8f90-123456789abc'],
        })
        .subscribe(value => (saved = value));

      const request = http.expectOne(`${BASE}/grading-feedback/draft`);
      expect(request.request.method).toBe('PATCH');
      expect(request.request.body).toEqual({
        summary: 'Nuevo resumen',
        criterion_feedback: { functional_correctness: 'Bien resuelto.' },
        comment_bodies: { '4f0d1a66-7a5b-4b0e-9d1f-6f7c1b2a3d4e': 'Otro texto.' },
        removed_comments: ['0d0f7e2a-1b2c-4d5e-8f90-123456789abc'],
      });
      request.flush(DRAFT_WIRE);

      // The skipped converter does not touch the answer, so the service camel-cases it.
      expect(saved).toMatchObject({
        feedbackId: 'f1',
        baseRevision: 1,
        content: { criteria: [{ criterionId: 'code_quality' }] },
      });
    });

    it('only sends the fields the edit carries', () => {
      service.saveGradingFeedbackDraft('a1', { summary: null }).subscribe();

      const request = http.expectOne(`${BASE}/grading-feedback/draft`);
      expect(request.request.body).toEqual({ summary: null });
      request.flush(DRAFT_WIRE);
    });

    it('adds an observation with its file range in snake_case', () => {
      let draft: unknown = null;
      service
        .addGradingFeedbackComment('a1', {
          criterionId: 'code_quality',
          path: 'src/Calculator.java',
          startLine: 10,
          endLine: 12,
          body: 'Extraé la constante.',
        })
        .subscribe(value => (draft = value));

      const request = http.expectOne(`${BASE}/grading-feedback/draft/comments`);
      expect(request.request.method).toBe('POST');
      expect(request.request.body).toEqual({
        criterion_id: 'code_quality',
        path: 'src/Calculator.java',
        start_line: 10,
        end_line: 12,
        body: 'Extraé la constante.',
      });
      request.flush({ ...DRAFT_WIRE, content: { ...DRAFT_WIRE.content, summary: null } });

      expect(draft).toMatchObject({ feedbackId: 'f1' });
    });

    it('publishes the stored draft and returns the effective publication', () => {
      let published: unknown = null;
      service.publishGradingFeedbackDraft('a1').subscribe(value => (published = value));

      const request = http.expectOne(`${BASE}/grading-feedback/draft/publish`);
      expect(request.request.method).toBe('POST');
      request.flush(WIRE_GRADING_FEEDBACK.published);

      expect(published).toMatchObject({ feedbackId: 'f1', revision: 2 });
    });

    it('discards the private draft without touching the publication', () => {
      let done = false;
      service.discardGradingFeedbackDraft('a1').subscribe(() => (done = true));

      const request = http.expectOne(`${BASE}/grading-feedback/draft`);
      expect(request.request.method).toBe('DELETE');
      request.flush(null, { status: 204, statusText: 'No Content' });
      expect(done).toBe(true);
    });

    it('keeps the action of a failed feedback write, for its message', () => {
      const errors: unknown[] = [];
      service
        .saveGradingFeedbackDraft('a1', { summary: 'x' })
        .subscribe({ error: value => errors.push(value) });
      http
        .expectOne(`${BASE}/grading-feedback/draft`)
        .flush({ errors: [{ field: 'summary' }] }, { status: 400, statusText: 'Bad Request' });

      expect(errors).toEqual([{ action: 'feedbackSave', kind: 'validation', fields: ['summary'] }]);
    });
  });

  describe('failures', () => {
    it('maps a 409 on publication to a conflict of that action', () => {
      const errors: unknown[] = [];
      service.publish('a1', null).subscribe({ error: value => errors.push(value) });
      http
        .expectOne(`${BASE}/draft/publish`)
        .flush({ code: 'NOTHING_TO_PUBLISH' }, { status: 409, statusText: 'Conflict' });
      expect(errors).toEqual([{ action: 'publish', kind: 'conflict', fields: [] }]);
    });

    it('lists the invalid fields of a 400 on the comment', () => {
      const errors: unknown[] = [];
      service
        .addComment('a1', {
          path: 'src/Calculator.java',
          startLine: 0,
          endLine: 0,
          body: '',
          suggestion: null,
        })
        .subscribe({ error: value => errors.push(value) });
      http.expectOne(`${BASE}/draft/comments`).flush(
        {
          errors: [
            { field: 'start_line', code: 'x' },
            { field: 'body', code: 'y' },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
      expect(errors).toEqual([
        { action: 'save', kind: 'validation', fields: ['start_line', 'body'] },
      ]);
    });

    it.each([
      [403, 'forbidden'],
      [404, 'notFound'],
      [503, 'serviceDown'],
      [500, 'failed'],
    ] as const)('maps HTTP %i to %s, with no fields', (status, kind) => {
      const errors: unknown[] = [];
      service.deleteComment('a1', 'c1').subscribe({ error: value => errors.push(value) });
      http.expectOne(`${BASE}/draft/comments/c1`).flush({}, { status, statusText: 'error' });
      expect(errors).toEqual([{ action: 'delete', kind, fields: [] }]);
    });

    it('reads the ApiError the interceptor makes of a problem+json answer', () => {
      const failure = (status: number, slug: string, patch = {}): ApiError =>
        new ApiError(problemBody(status, slug, patch), null);
      const required = { field: 'reason', code: 'VALIDATION_REQUIRED', params: {} };

      expect(toReviewError('adjust', failure(400, 'validation', { errors: [required] }))).toEqual({
        action: 'adjust',
        kind: 'validation',
        fields: ['reason'],
      });
      expect(toReviewError('adjust', failure(409, 'grade-adjustment-manual-grading'))).toEqual({
        action: 'adjust',
        kind: 'manualGrading',
        fields: [],
      });
      expect(toReviewError('delete', failure(404, 'resource-not-found'))).toEqual({
        action: 'delete',
        kind: 'notFound',
        fields: [],
      });
      expect(toReviewError('publish', failure(503, 'service-unavailable'))).toEqual({
        action: 'publish',
        kind: 'serviceDown',
        fields: [],
      });
    });
  });

  describe('criterion and dimension grade rectifications', () => {
    it('sends criterion rectification in snake_case without quality or dimensions, and stays silent', () => {
      let adjustment: unknown;
      service
        .adjustGrade('a1', {
          reason: 'Edge cases covered.',
          expectedRevision: 1,
          criteria: [{ criterionId: 'crit_a', score: 85 }],
          codeReviewId: null,
        })
        .subscribe(value => (adjustment = value));

      const request = http.expectOne(GRADES);
      expect(request.request.method).toBe('POST');
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(request.request.body).toEqual({
        reason: 'Edge cases covered.',
        expected_revision: 1,
        criteria: [{ criterion_id: 'crit_a', score: 85 }],
        code_review_id: null,
      });
      expect('quality' in request.request.body).toBe(false);
      expect('dimensions' in request.request.body).toBe(false);

      request.flush(
        {
          adjustment_id: 'j2',
          grade_revision: 2,
          criteria_revision: true,
          required_minimums_met: true,
        },
        { status: 201, statusText: 'Created' },
      );

      expect(adjustment).toMatchObject({
        adjustmentId: 'j2',
        gradeRevision: 2,
        criteriaRevision: true,
        requiredMinimumsMet: true,
      });
    });

    it('sends dimension rectification in snake_case without quality or criteria', () => {
      service
        .adjustGrade('a1', {
          reason: 'Correctness below threshold.',
          expectedRevision: 2,
          minimumsWaived: true,
          dimensions: [{ dimension: 'CORRECTNESS', score: 49 }],
          codeReviewId: 'r1',
        })
        .subscribe();

      const request = http.expectOne(GRADES);
      expect(request.request.body).toEqual({
        reason: 'Correctness below threshold.',
        expected_revision: 2,
        minimums_waived: true,
        dimensions: [{ dimension: 'CORRECTNESS', score: 49 }],
        code_review_id: 'r1',
      });
      expect('quality' in request.request.body).toBe(false);
      expect('criteria' in request.request.body).toBe(false);

      request.flush(
        { adjustment_id: 'j3', grade_revision: 3 },
        { status: 201, statusText: 'Created' },
      );
    });

    it('reads criterion and dimension snapshots from grade adjustment history in camelCase', async () => {
      const resource = TestBed.runInInjectionContext(() => service.gradeAdjustments(() => 'a1'));
      TestBed.tick();

      http.expectOne(GRADES).flush({
        attempt_id: 'a1',
        current_revision: 3,
        current_quality: 39.2,
        required_minimums_met: false,
        adjustments: [
          {
            adjustment_id: 'j3',
            attempt_id: 'a1',
            grade_revision: 3,
            previous_quality: 68,
            quality: 39.2,
            reason: 'Capped style.',
            performed_by_user_id: 'prof-1',
            confirmed_at: '2026-11-18T12:00:00Z',
            correction_id: 'corr-1',
            code_review_id: null,
            minimums_waived: false,
            origin: 'MANUAL',
            required_minimums_met: null,
            criteria_revision: true,
            criteria: [
              {
                kind: 'DIMENSION',
                criterion_id: 'CORRECTNESS',
                label: 'Correctness',
                weight: 80,
                effective_weight: 80,
                score: 49,
                contribution: 39.2,
                not_applicable: false,
                edited: true,
                source: 'DETERMINISTIC',
                capped: false,
              },
              {
                kind: 'DIMENSION',
                criterion_id: 'STYLE',
                label: 'Style',
                weight: 20,
                effective_weight: 20,
                score: 100,
                contribution: 0,
                not_applicable: false,
                edited: false,
                source: 'DETERMINISTIC',
                capped: true,
              },
            ],
          },
        ],
      });
      await TestBed.inject(ApplicationRef).whenStable();

      const adj = resource.value()?.adjustments[0];
      expect(adj?.criteriaRevision).toBe(true);
      expect(adj?.criteria).toEqual([
        {
          kind: 'DIMENSION',
          criterionId: 'CORRECTNESS',
          label: 'Correctness',
          weight: 80,
          effectiveWeight: 80,
          score: 49,
          contribution: 39.2,
          notApplicable: false,
          edited: true,
          source: 'DETERMINISTIC',
          capped: false,
        },
        {
          kind: 'DIMENSION',
          criterionId: 'STYLE',
          label: 'Style',
          weight: 20,
          effectiveWeight: 20,
          score: 100,
          contribution: 0,
          notApplicable: false,
          edited: false,
          source: 'DETERMINISTIC',
          capped: true,
        },
      ]);
    });

    it.each([
      ['GRADE_ADJUSTMENT_CRITERION_UNKNOWN', 'criterionUnknown', 'criteria[0].criterion_id'],
      [
        'GRADE_ADJUSTMENT_CRITERION_NOT_EDITABLE',
        'criterionNotEditable',
        'criteria[0].criterion_id',
      ],
      [
        'GRADE_ADJUSTMENT_DIMENSION_NOT_EDITABLE',
        'dimensionNotEditable',
        'dimensions[0].dimension',
      ],
      ['GRADE_ADJUSTMENT_SCORE_OUT_OF_RANGE', 'scoreOutOfRange', 'criteria[0].score'],
      ['GRADE_ADJUSTMENT_SCORE_PRECISION', 'scorePrecision', 'dimensions[0].score'],
    ] as const)(
      'maps 400 nested field code %s to %s while preserving fields and item params',
      (code, expectedKind, field) => {
        let error: unknown;
        service
          .adjustGrade('a1', {
            reason: 'Fix',
            expectedRevision: 1,
            criteria: [{ criterionId: 'x', score: 120 }],
            codeReviewId: null,
          })
          .subscribe({ error: (value: unknown) => (error = value) });

        http.expectOne(GRADES).flush(
          {
            type: 'https://api.practical.local/errors/grade-adjustment-invalid',
            status: 400,
            code: 'VALIDATION_ERROR',
            errors: [{ field, code, params: { max: 100 } }],
          },
          { status: 400, statusText: 'Bad Request' },
        );

        expect(error).toEqual({
          action: 'adjust',
          kind: expectedKind,
          fields: [field],
          code,
          params: { max: 100 },
        });
      },
    );

    it('maps 409 GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE and preserves fields', () => {
      const failure = new ApiError(
        problemBody(409, 'grade-adjustment-criteria-unavailable', {
          code: 'GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE',
          errors: [
            { field: 'criteria', code: 'GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE', params: {} },
          ],
        }),
        null,
      );

      expect(toReviewError('adjust', failure)).toEqual({
        action: 'adjust',
        kind: 'criteriaUnavailable',
        fields: ['criteria'],
        code: 'GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE',
      });
    });

    it('maps 409 GRADE_ADJUSTMENT_STALE_REVISION and preserves current_revision or currentRevision', () => {
      const snakeFailure = new ApiError(
        problemBody(409, 'grade-adjustment-stale-revision', {
          code: 'GRADE_ADJUSTMENT_STALE_REVISION',
          params: { current_revision: 4 },
          errors: [
            {
              field: 'expected_revision',
              code: 'GRADE_ADJUSTMENT_STALE_REVISION',
              params: { current_revision: 4 },
            },
          ],
        }),
        null,
      );
      const camelFailure = new ApiError(
        problemBody(409, 'grade-adjustment-stale-revision', {
          code: 'GRADE_ADJUSTMENT_STALE_REVISION',
          params: { currentRevision: 5 },
        }),
        null,
      );

      expect(toReviewError('adjust', snakeFailure)).toEqual({
        action: 'adjust',
        kind: 'staleRevision',
        fields: ['expected_revision'],
        code: 'GRADE_ADJUSTMENT_STALE_REVISION',
        params: { current_revision: 4 },
      });
      expect(toReviewError('adjust', camelFailure)).toEqual({
        action: 'adjust',
        kind: 'staleRevision',
        fields: [],
        code: 'GRADE_ADJUSTMENT_STALE_REVISION',
        params: { currentRevision: 5 },
      });
    });

    it('maps 503 GRADE_ADJUSTMENT_CRITERIA_DISABLED to criteriaDisabled', () => {
      let error: unknown;
      service
        .adjustGrade('a1', {
          reason: 'Fix',
          expectedRevision: 1,
          criteria: [{ criterionId: 'c1', score: 80 }],
          codeReviewId: null,
        })
        .subscribe({ error: (value: unknown) => (error = value) });

      http.expectOne(GRADES).flush(
        {
          type: 'https://api.practical.local/errors/grade-adjustment-criteria-disabled',
          status: 503,
          code: 'GRADE_ADJUSTMENT_CRITERIA_DISABLED',
        },
        { status: 503, statusText: 'Service Unavailable' },
      );

      expect(error).toEqual({
        action: 'adjust',
        kind: 'criteriaDisabled',
        fields: [],
        code: 'GRADE_ADJUSTMENT_CRITERIA_DISABLED',
      });
    });
  });
});
