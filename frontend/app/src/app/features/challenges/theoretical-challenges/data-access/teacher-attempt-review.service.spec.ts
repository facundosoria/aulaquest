import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import {
  RECTIFICATION_REASON_MAX_LENGTH,
  teacherReviewEndpoint,
  teacherTotalGradeEndpoint,
} from './teacher-attempt-review';
import { TeacherAttemptReviewService } from './teacher-attempt-review.service';

const settled = (): Promise<void> => TestBed.inject(ApplicationRef).whenStable();

describe('TeacherAttemptReviewService (10.2, 10.3b)', () => {
  let service: TeacherAttemptReviewService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(TeacherAttemptReviewService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('builds the endpoints of the professor view and of the total under the attempt', () => {
    expect(teacherReviewEndpoint('att-1')).toBe(
      '/theoretical-challenge/attempts/att-1/teacher-review',
    );
    expect(teacherTotalGradeEndpoint('att-1')).toBe(
      '/theoretical-challenge/attempts/att-1/teacher-total-grade',
    );
  });

  it('reads the professor view of the attempt in camelCase, history and alerts included', async () => {
    const attemptId = signal('att-1');
    const review = TestBed.runInInjectionContext(() => service.review(() => attemptId()));
    TestBed.tick();

    http.expectOne('/api/theoretical-challenge/attempts/att-1/teacher-review').flush({
      attempt_id: 'att-1',
      status: 'GRADED',
      grade: 66.67,
      grade_scale: 10,
      answers_revealed: true,
      questions: [],
      effective_grade: 66.67,
      manually_adjusted: true,
      rectifications: [
        {
          audit_id: 'a-1',
          grade_revision: 2,
          previous_grade: 50,
          new_grade: 66.67,
          origin: 'TOTAL_ADJUSTMENT',
          reason: null,
          actor_id: 'user-42',
          rectified_at: '2026-10-20T12:00:00Z',
        },
      ],
      integrity_flags: [
        {
          flag_id: 'f-1',
          code: 'LEFT_EXAM',
          severity: 'HIGH',
          status: 'OPEN',
          created_at: '2026-10-19T10:00:00Z',
          evidence_seqs: [3, 4],
        },
      ],
      corrections: [{ item_version_id: 7, correction_id: 'c-7' }],
    });
    await settled();

    expect(review.value()?.attemptId).toBe('att-1');
    expect(review.value()?.gradeScale).toBe(10);
    expect(review.value()?.manuallyAdjusted).toBe(true);
    expect(review.value()?.rectifications[0]).toEqual(
      expect.objectContaining({ auditId: 'a-1', previousGrade: 50, actorId: 'user-42' }),
    );
    expect(review.value()?.integrityFlags[0]).toEqual(
      expect.objectContaining({ flagId: 'f-1', code: 'LEFT_EXAM', evidenceSeqs: [3, 4] }),
    );
    expect(review.value()?.corrections).toEqual([{ itemVersionId: 7, correctionId: 'c-7' }]);
  });

  it('sends the total in the scale of the questionnaire with the trimmed reason, and reads the answer', () => {
    let answer: unknown;
    service
      .setTotalGrade('att-1', 8, '  Recorrección por error de tipeo ')
      .subscribe(value => (answer = value));

    const request = http.expectOne('/api/theoretical-challenge/attempts/att-1/teacher-total-grade');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ grade: 8, reason: 'Recorrección por error de tipeo' });
    request.flush({ grade: 80, grade_revision: 3, audit_id: 'a-9', changed: true });

    expect(answer).toEqual({ grade: 80, gradeRevision: 3, auditId: 'a-9', changed: true });
  });

  it('sends the total without a reason when the reason is blank (it is optional)', () => {
    service.setTotalGrade('att-1', 75, '   ').subscribe();

    const request = http.expectOne('/api/theoretical-challenge/attempts/att-1/teacher-total-grade');
    expect(request.request.body).toEqual({ grade: 75 });
    request.flush({ grade: 75, grade_revision: 2, audit_id: null, changed: false });
  });

  it('keeps the reason limit of the back (2000 characters)', () => {
    expect(RECTIFICATION_REASON_MAX_LENGTH).toBe(2000);
  });
});
