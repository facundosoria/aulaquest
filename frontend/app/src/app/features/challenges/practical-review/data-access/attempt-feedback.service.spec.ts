import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';

import { AttemptFeedbackService } from './attempt-feedback.service';

describe('AttemptFeedbackService', () => {
  let http: HttpTestingController;
  let service: AttemptFeedbackService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideFakeI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(AttemptFeedbackService);
  });
  afterEach(() => {
    vi.restoreAllMocks();
    http.verify({ ignoreCancelled: true });
  });

  const REVIEW = (id: string): string => `/api/engine-challenge/attempts/${id}/review`;
  const CORRECTION = (attemptId: string, correctionId: string): string =>
    `/api/practical-challenge/attempts/${attemptId}/corrections/${correctionId}`;
  const LATEST_CORRECTION = (attemptId: string): string =>
    `/api/practical-challenge/attempts/${attemptId}/correction`;
  const COUNTED = (course: string, node: string): string =>
    `/api/engine-challenge/courses/${course}/students/me/nodes/${node}/challenges/c1/counted-attempt`;

  it('reuses a review with feedback, expires it after 30 seconds and supports explicit refresh', async () => {
    const attempt = signal('a1');
    const now = Date.now();
    const clock = vi.spyOn(Date, 'now').mockReturnValue(now);
    const resource = TestBed.runInInjectionContext(() => service.review(attempt));
    TestBed.tick();
    http.expectOne(REVIEW('a1')).flush({ attempt_id: 'a1', feedback_state: 'AVAILABLE' });
    await TestBed.inject(ApplicationRef).whenStable();
    attempt.set('a2');
    TestBed.tick();
    http.expectOne(REVIEW('a2')).flush({ attempt_id: 'a2', feedback_state: 'AVAILABLE' });
    await TestBed.inject(ApplicationRef).whenStable();
    attempt.set('a1');
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.attemptId).toBe('a1');
    http.expectNone(() => true);

    clock.mockReturnValue(now + 30_001);
    attempt.set('a2');
    TestBed.tick();
    http.expectOne(REVIEW('a2')).flush({ attempt_id: 'a2', feedback_state: 'AVAILABLE' });
    await TestBed.inject(ApplicationRef).whenStable();
    service.clearCache();
    resource.reload();
    TestBed.tick();
    http.expectOne(REVIEW('a2')).flush({ attempt_id: 'a2', feedback_state: 'AVAILABLE' });
  });

  for (const state of [
    'NOT_CORRECTED',
    'WITHHELD_BY_POLICY',
    'TEMPORARILY_UNAVAILABLE',
    'NO_HISTORICAL_REFERENCE',
  ]) {
    it(`does not cache a review in state ${state}, which may still change`, async () => {
      const attempt = signal('a1');
      TestBed.runInInjectionContext(() => service.review(attempt));
      TestBed.tick();
      http.expectOne(REVIEW('a1')).flush({ attempt_id: 'a1', feedback_state: state });
      await TestBed.inject(ApplicationRef).whenStable();
      attempt.set('a2');
      TestBed.tick();
      http.expectOne(REVIEW('a2')).flush({ attempt_id: 'a2', feedback_state: 'AVAILABLE' });
      await TestBed.inject(ApplicationRef).whenStable();
      attempt.set('a1');
      TestBed.tick();
      http.expectOne(REVIEW('a1')).flush({ attempt_id: 'a1', feedback_state: 'AVAILABLE' });
    });
  }

  it('does not cache a failed review read', async () => {
    const attempt = signal('failed');
    TestBed.runInInjectionContext(() => service.review(attempt));
    TestBed.tick();
    http.expectOne(REVIEW('failed')).flush({}, { status: 503, statusText: 'Unavailable' });
    await TestBed.inject(ApplicationRef).whenStable();
    attempt.set('other');
    TestBed.tick();
    http.expectOne(REVIEW('other')).flush({ attempt_id: 'other', feedback_state: 'AVAILABLE' });
    await TestBed.inject(ApplicationRef).whenStable();
    attempt.set('failed');
    TestBed.tick();
    http.expectOne(REVIEW('failed')).flush({ attempt_id: 'failed', feedback_state: 'AVAILABLE' });
  });

  it('reads the review by attempt id alone, without the challenge', () => {
    TestBed.runInInjectionContext(() => service.review(() => 'a/1'));
    TestBed.tick();
    const request = http.expectOne(REVIEW('a%2F1'));
    expect(request.request.url).not.toContain('/challenges/');
    request.flush({});
  });

  it('sends the UI language as Accept-Language on the review and not on the submission', () => {
    const attemptId = signal<string | undefined>('a1');
    TestBed.runInInjectionContext(() => {
      service.review(attemptId);
      service.submission(attemptId);
    });
    TestBed.tick();
    const review = http.expectOne(REVIEW('a1'));
    expect(review.request.headers.get('Accept-Language')).toBe('es-AR');
    // The page explains a failed read itself: no toast.
    expect(review.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    review.flush({});
    const submission = http.expectOne('/api/practical-challenge/attempts/a1/submission');
    expect(submission.request.headers.has('Accept-Language')).toBe(false);
    expect(submission.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    submission.flush({});
  });

  it('re-requests the review with the new Accept-Language when the UI language changes', () => {
    const attemptId = signal<string | undefined>('a1');
    const i18n = TestBed.inject(I18nPort);
    TestBed.runInInjectionContext(() => {
      service.review(attemptId);
    });
    TestBed.tick();
    const first = http.expectOne(REVIEW('a1'));
    expect(first.request.headers.get('Accept-Language')).toBe('es-AR');
    first.flush({ feedbackState: 'AVAILABLE', result: {} });

    void i18n.setLang('en');
    TestBed.tick();
    const second = http.expectOne(REVIEW('a1'));
    expect(second.request.headers.get('Accept-Language')).toBe('en');
    second.flush({ feedbackState: 'AVAILABLE', result: {} });
  });

  it('no longer reads the latest correction from Practical', () => {
    TestBed.runInInjectionContext(() => service.review(() => 'a1'));
    TestBed.tick();
    http.expectOne(REVIEW('a1')).flush({});
    http.expectNone('/api/practical-challenge/attempts/a1/correction');
  });

  it('does not request anything while there is no attempt', () => {
    TestBed.runInInjectionContext(() => {
      service.review(() => undefined);
      service.countedAttempt(() => undefined);
      service.files(() => undefined);
      service.aiEvaluation(() => undefined);
    });
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('reads the counted attempt of the node for the signed-in student', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.countedAttempt(() => ({ courseId: 'k 1', nodeId: 'n/1', challengeId: 'c1' })),
    );
    TestBed.tick();
    const request = http.expectOne(COUNTED('k%201', 'n%2F1'));
    expect(request.request.method).toBe('GET');
    request.flush({
      state: 'COUNTED',
      counted_attempt_id: 'a2',
      counted_attempt_rule: 'BEST',
      attempts_used: 2,
      attempts_left: 1,
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.countedAttemptId).toBe('a2');
    expect(resource.value()?.countedAttemptRule).toBe('BEST');
    expect(resource.value()?.attemptsLeft).toBe(1);
  });

  it('reads the counted attempt of the reviewed student for a teacher, apart from the own one', async () => {
    const student = signal<string | undefined>('s 1');
    TestBed.runInInjectionContext(() =>
      service.countedAttempt(() => ({
        courseId: 'k1',
        nodeId: 'n1',
        challengeId: 'c1',
        studentId: student(),
      })),
    );
    TestBed.tick();
    http
      .expectOne(
        '/api/engine-challenge/courses/k1/students/s%201/nodes/n1/challenges/c1/counted-attempt',
      )
      .flush({ state: 'COUNTED', attempts_left: 1 });
    await TestBed.inject(ApplicationRef).whenStable();
    student.set(undefined);
    TestBed.tick();
    http.expectOne(COUNTED('k1', 'n1')).flush({ state: 'COUNTED', attempts_left: 3 });
  });

  for (const status of [403, 404]) {
    it(`does not ask again for a counted attempt answered ${status}`, async () => {
      const resource = TestBed.runInInjectionContext(() =>
        service.countedAttempt(() => ({ courseId: 'k1', nodeId: 'n1', challengeId: 'c1' })),
      );
      TestBed.tick();
      http
        .expectOne(COUNTED('k1', 'n1'))
        .flush({}, { status, statusText: status === 403 ? 'Forbidden' : 'Not Found' });
      await TestBed.inject(ApplicationRef).whenStable();

      resource.reload();
      TestBed.tick();
      await TestBed.inject(ApplicationRef).whenStable();
      http.expectNone(COUNTED('k1', 'n1'));

      service.clearCache();
      resource.reload();
      TestBed.tick();
      http.expectOne(COUNTED('k1', 'n1')).flush({ state: 'COUNTED', attempts_left: 2 });
      await TestBed.inject(ApplicationRef).whenStable();
      expect(resource.value()?.attemptsLeft).toBe(2);
    });
  }

  it('reuses the counted attempt of the same node within 30 seconds', async () => {
    const node = signal('n1');
    TestBed.runInInjectionContext(() =>
      service.countedAttempt(() => ({ courseId: 'k1', nodeId: node(), challengeId: 'c1' })),
    );
    TestBed.tick();
    http.expectOne(COUNTED('k1', 'n1')).flush({ state: 'COUNTED', attempts_left: 3 });
    await TestBed.inject(ApplicationRef).whenStable();
    node.set('n2');
    TestBed.tick();
    http.expectOne(COUNTED('k1', 'n2')).flush({ state: 'COUNTED', attempts_left: 3 });
    await TestBed.inject(ApplicationRef).whenStable();
    node.set('n1');
    TestBed.tick();
    http.expectNone(COUNTED('k1', 'n1'));
  });

  it('reads the counted attempt again when it was not counted yet', async () => {
    const node = signal('n1');
    TestBed.runInInjectionContext(() =>
      service.countedAttempt(() => ({ courseId: 'k1', nodeId: node(), challengeId: 'c1' })),
    );
    TestBed.tick();
    http.expectOne(COUNTED('k1', 'n1')).flush({ state: 'PENDING_CORRECTION', attempts_left: 2 });
    await TestBed.inject(ApplicationRef).whenStable();
    node.set('n2');
    TestBed.tick();
    http.expectOne(COUNTED('k1', 'n2')).flush({ state: 'COUNTED', attempts_left: 2 });
    await TestBed.inject(ApplicationRef).whenStable();
    node.set('n1');
    TestBed.tick();
    http.expectOne(COUNTED('k1', 'n1')).flush({ state: 'COUNTED', attempts_left: 2 });
  });

  it('reads the submission diff on demand through Practical and maps its fields', async () => {
    const attempt = signal<string | undefined>(undefined);
    const resource = TestBed.runInInjectionContext(() => service.diff(attempt));
    TestBed.tick();
    http.expectNone(() => true);
    attempt.set('a1');
    TestBed.tick();
    const diff = http.expectOne('/api/practical-challenge/attempts/a1/submission/diff');
    expect(diff.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    diff.flush({
      attempt_id: 'a1',
      base_sha: 'a'.repeat(40),
      submitted_sha: 'b'.repeat(40),
      truncated: true,
      files: [
        {
          path: 'src/New.java',
          previous_path: 'src/Old.java',
          status: 'RENAMED',
          additions: 0,
          deletions: 0,
          patch: null,
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.truncated).toBe(true);
    expect(resource.value()?.files[0]).toEqual({
      path: 'src/New.java',
      previousPath: 'src/Old.java',
      status: 'RENAMED',
      additions: 0,
      deletions: 0,
      patch: null,
    });
  });

  it('reads the AI usage feedback only through Practical, quietly, and only with an attempt', async () => {
    const attempt = signal<string | undefined>(undefined);
    const resource = TestBed.runInInjectionContext(() => service.aiUsageFeedback(attempt));
    TestBed.tick();
    http.expectNone(() => true);
    attempt.set('a1');
    TestBed.tick();
    const request = http.expectOne('/api/practical-challenge/attempts/a1/ai-usage-feedback');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      attempt_id: 'a1',
      available: true,
      summary: { prompts_total: 6, own_code_ratio: 0.4 },
      feedback: [{ code: 'GAVE_CONTEXT', kind: 'STRENGTH', params: {} }],
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.summary?.promptsTotal).toBe(6);
    expect(resource.value()?.summary?.ownCodeRatio).toBe(0.4);
  });

  it('reads AI evaluation only through Practical and cancels it when the attempt changes', async () => {
    const attempt = signal<string | undefined>(undefined);
    const resource = TestBed.runInInjectionContext(() => service.aiEvaluation(attempt));
    TestBed.tick();
    http.expectNone(() => true);
    attempt.set('a1');
    TestBed.tick();
    const first = http.expectOne('/api/practical-challenge/attempts/a1/ai-evaluation');
    expect(first.request.headers.has('X-Delegated-User')).toBe(false);
    expect(first.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    attempt.set('a2');
    TestBed.tick();
    expect(first.cancelled).toBe(true);
    http.expectOne('/api/practical-challenge/attempts/a2/ai-evaluation').flush({
      attempt_id: 'a2',
      course_cohort_id: 'course',
      score: 0,
      current_score: null,
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.attemptId).toBe('a2');
    expect(resource.value()?.score).toBe(0);
  });

  it('filters the own attempt list by challenge across pages', async () => {
    const row = (id: string, challengeId: string, courseId = 'course'): unknown => ({
      challenge_id: challengeId,
      course_id: courseId,
      title: 'T',
      type: 'PRACTICAL',
      detail: { attempt_id: id, attempt_number: 1, status: 'COMPLETED', late: false },
    });
    const resource = TestBed.runInInjectionContext(() =>
      service.challengeAttempts(() => ({ challengeId: 'c1', courseId: 'course' })),
    );
    TestBed.tick();
    http
      .expectOne(req => req.url.includes('/attempts/me?page=0'))
      .flush({ content: [row('a', 'c1')], page: 0, size: 48, total_elements: 2, total_pages: 2 });
    TestBed.tick();
    http
      .expectOne(req => req.url.includes('/attempts/me?page=1'))
      .flush({
        content: [row('b', 'c2'), row('x', 'c1', 'other')],
        page: 1,
        size: 48,
        total_elements: 2,
        total_pages: 2,
      });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.attempts.map(a => a.attemptId)).toEqual(['a']);
  });

  it('reads the history of one student for the teacher route and maps it to the attempt list', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.studentChallengeAttempts(() => ({
        challengeId: 'c1',
        courseId: 'course',
        studentId: 's1',
      })),
    );
    TestBed.tick();
    const history = http.expectOne(
      '/api/engine-challenge/challenges/c1/attempts?courseId=course&studentId=s1',
    );
    // Another professor gets a 403 on purpose: the page shows no history, without a toast.
    expect(history.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    history.flush([
      {
        attempt_id: 'a2',
        attempt_number: 2,
        status: 'COMPLETED',
        started_at: '2026-10-09T11:00:00',
        completed_at: '2026-10-09T11:30:00',
        score: 6,
        effective_score: 4.5,
        verdict: 'PASSED',
        closure_reason: null,
        late: false,
      },
      {
        attempt_id: 'a1',
        attempt_number: 1,
        status: 'COMPLETED',
        started_at: '2026-10-09T10:00:00',
        completed_at: '2026-10-09T10:30:00',
        score: 8,
        effective_score: 8,
        verdict: 'PASSED',
        closure_reason: null,
        late: null,
      },
    ]);
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.courseId).toBe('course');
    expect(resource.value()?.title).toBeNull();
    expect(resource.value()?.attempts.map(a => a.attemptId)).toEqual(['a1', 'a2']);
    expect(resource.value()?.attempts[0]).toEqual({
      attemptId: 'a1',
      attemptNumber: 1,
      status: 'COMPLETED',
      startedAt: '2026-10-09T10:00:00',
      completedAt: '2026-10-09T10:30:00',
      score: 8,
      effectiveScore: 8,
      verdict: 'PASSED',
      closureReason: null,
      late: false,
    });
    expect(resource.value()?.attempts[1]?.effectiveScore).toBe(4.5);
  });

  it('does not request the teacher history without a student', () => {
    TestBed.runInInjectionContext(() => service.studentChallengeAttempts(() => undefined));
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('reads the progress of one student through studentId, apart from the own progress', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.progress(() => ({ courseId: 'course', challengeId: 'c1', studentId: 's1' })),
    );
    TestBed.tick();
    const progress = http.expectOne(
      '/api/engine-challenge/courses/course/progress?studentId=s1&page=0&size=48',
    );
    expect(progress.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    progress.flush({
      content: [{ challenge_id: 'c1', attempts_used: 2, attempts_left: 1, counted_score: 7 }],
      page: 0,
      total_pages: 1,
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()).toEqual({ attemptsUsed: 2, attemptsLeft: 1, countedScore: 7 });
  });

  it('reads one correction by id with the UI language for the refactoring block', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.correction(() => ({ attemptId: 'a1', correctionId: 'c1' })),
    );
    TestBed.tick();
    const request = http.expectOne(CORRECTION('a1', 'c1'));
    expect(request.request.headers.get('Accept-Language')).toBe('es-AR');
    request.flush({
      attempt_id: 'a1',
      status: 'COMPLETED',
      refactoring: { behavior: { preserved: true } },
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.refactoring?.behavior?.preserved).toBe(true);
  });

  it('reads the latest correction with the UI language for the refactoring fallback', async () => {
    const resource = TestBed.runInInjectionContext(() => service.latestCorrection(() => 'a1'));
    TestBed.tick();
    const request = http.expectOne(LATEST_CORRECTION('a1'));
    expect(request.request.headers.get('Accept-Language')).toBe('es-AR');
    request.flush({
      attempt_id: 'a1',
      status: 'COMPLETED',
      refactoring: { behavior: { preserved: false } },
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.refactoring?.behavior?.preserved).toBe(false);
  });

  it('does not request the latest correction without an attempt id', () => {
    TestBed.runInInjectionContext(() => service.latestCorrection(() => undefined));
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('does not request a correction without both ids', () => {
    TestBed.runInInjectionContext(() => service.correction(() => undefined));
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('caches a completed correction and reads a pending one again', async () => {
    const target = signal({ attemptId: 'a1', correctionId: 'c1' });
    const resource = TestBed.runInInjectionContext(() => service.correction(target));
    TestBed.tick();
    http.expectOne(CORRECTION('a1', 'c1')).flush({ attempt_id: 'a1', status: 'COMPLETED' });
    await TestBed.inject(ApplicationRef).whenStable();
    resource.reload();
    TestBed.tick();
    http.expectNone(() => true);

    target.set({ attemptId: 'a2', correctionId: 'c2' });
    TestBed.tick();
    http.expectOne(CORRECTION('a2', 'c2')).flush({ attempt_id: 'a2', status: 'PARTIAL_PENDING' });
    await TestBed.inject(ApplicationRef).whenStable();
    resource.reload();
    TestBed.tick();
    http.expectOne(CORRECTION('a2', 'c2')).flush({ attempt_id: 'a2', status: 'COMPLETED' });
  });
});
