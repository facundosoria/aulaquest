import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { EMPTY, of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AttemptReviewService } from './attempt-review.service';
import { AttemptResult, StudentContent } from './student-attempt.models';
import { StudentAttemptService } from './student-attempt.service';

describe('AttemptReviewService', () => {
  const view: StudentContent = {
    contentId: 'content-1',
    questions: [
      { itemVersionId: 7, statement: 'A question', type: 'TRUE_FALSE', points: 100, payload: {} },
    ],
    draft: {
      answers: [{ itemVersionId: 7, response: { value: false } }],
      savedAt: '2026-10-20T10:00:00Z',
    },
  };
  const result: AttemptResult = {
    attemptId: 'attempt-1',
    status: 'GRADED',
    submitted: true,
    correction: 'IMMEDIATE',
    grade: 100,
    submittedAt: '2026-10-20T10:01:00Z',
    items: [{ itemVersionId: 7, pointsObtained: 100, pointsPossible: 100 }],
    manuallyAdjusted: false,
  };
  let views: Subject<StudentContent>;
  let results: Subject<AttemptResult>;
  const feedback = { questions: [{ itemVersionId: 7, teacherFeedback: 'Bien', aiAssisted: true }] };
  let attempts: {
    view: ReturnType<typeof vi.fn>;
    result: ReturnType<typeof vi.fn>;
    review: ReturnType<typeof vi.fn>;
  };
  let service: AttemptReviewService;

  beforeEach(() => {
    views = new Subject<StudentContent>();
    results = new Subject<AttemptResult>();
    attempts = {
      view: vi.fn(() => views),
      result: vi.fn(() => results),
      review: vi.fn(() => of(feedback)),
    };
    TestBed.configureTestingModule({
      providers: [{ provide: StudentAttemptService, useValue: attempts }],
    });
    service = TestBed.inject(AttemptReviewService);
  });

  it('requests the student view and result for the same attempt', () => {
    const next = vi.fn();
    service.load('attempt-1').subscribe(next);
    expect(attempts.view).toHaveBeenCalledExactlyOnceWith('attempt-1');
    expect(attempts.result).toHaveBeenCalledExactlyOnceWith('attempt-1');
    expect(attempts.review).toHaveBeenCalledExactlyOnceWith('attempt-1');
    expect(next).not.toHaveBeenCalled();
  });

  it('opens the review without the professor feedback when reading it fails (HU121)', () => {
    attempts.review.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    const next = vi.fn();
    const error = vi.fn();
    service.load('attempt-1').subscribe({ next, error });
    views.next(view);
    views.complete();
    results.next(result);
    results.complete();
    expect(error).not.toHaveBeenCalled();
    expect(next).toHaveBeenCalledExactlyOnceWith({ view, result, feedback: null });
  });

  it('waits for both completed responses before publishing the review', () => {
    const next = vi.fn();
    const complete = vi.fn();
    service.load('attempt-1').subscribe({ next, complete });
    views.next(view);
    views.complete();
    expect(next).not.toHaveBeenCalled();
    results.next(result);
    expect(next).not.toHaveBeenCalled();
    results.complete();
    expect(next).toHaveBeenCalledExactlyOnceWith({ view, result, feedback });
    expect(complete).toHaveBeenCalledOnce();
  });

  it('also combines responses when the result arrives first', () => {
    const next = vi.fn();
    service.load('attempt-1').subscribe(next);
    results.next(result);
    results.complete();
    expect(next).not.toHaveBeenCalled();
    views.next(view);
    views.complete();
    expect(next).toHaveBeenCalledExactlyOnceWith({ view, result, feedback });
  });

  it('preserves a hidden grade and the saved answers without synthesizing a grade', () => {
    const pending: AttemptResult = { ...result, status: 'UNDER_REVIEW', grade: null, items: [] };
    attempts.view.mockReturnValue(of(view));
    attempts.result.mockReturnValue(of(pending));
    const next = vi.fn();
    service.load('attempt-1').subscribe(next);
    expect(next).toHaveBeenCalledExactlyOnceWith({ view, result: pending, feedback });
    expect(view.draft?.answers[0].response).toEqual({ value: false });
  });

  it.each([403, 404])('propagates a %i from the view and cancels the pending result', status => {
    const failure = new HttpErrorResponse({ status });
    const error = vi.fn();
    const next = vi.fn();
    service.load('attempt-1').subscribe({ error, next });
    views.error(failure);
    expect(error).toHaveBeenCalledExactlyOnceWith(failure);
    expect(next).not.toHaveBeenCalled();
    expect(results.observed).toBe(false);
  });

  it('propagates a result failure even after the student view completed', () => {
    const failure = new HttpErrorResponse({ status: 503 });
    const error = vi.fn();
    const next = vi.fn();
    service.load('attempt-1').subscribe({ error, next });
    views.next(view);
    views.complete();
    results.error(failure);
    expect(error).toHaveBeenCalledExactlyOnceWith(failure);
    expect(next).not.toHaveBeenCalled();
  });

  it('unsubscribes both pending requests when the consumer leaves', () => {
    const subscription = service.load('attempt-1').subscribe();
    expect(views.observed).toBe(true);
    expect(results.observed).toBe(true);
    subscription.unsubscribe();
    expect(views.observed).toBe(false);
    expect(results.observed).toBe(false);
  });

  it('does not publish a partial review when a source completes without a value', () => {
    attempts.view.mockReturnValue(EMPTY);
    const next = vi.fn();
    const complete = vi.fn();
    service.load('attempt-1').subscribe({ next, complete });
    expect(next).not.toHaveBeenCalled();
    expect(complete).toHaveBeenCalledOnce();
    expect(results.observed).toBe(false);
  });
});
