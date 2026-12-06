import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import {
  VpcrReviewContentStudentResponse,
  VpcrReviewSubmissionRequest,
  VpcrReviewSubmissionResponse,
} from './review-challenge.models';

const VPCR_API_PATH = '/practical-challenge';

const inlineErrors = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/** Reads a student's pinned VPCR attempt and submits or reads the single review. */
@Injectable({ providedIn: 'root' })
export class ReviewSubmissionService {
  private readonly http = inject(HttpGenericService);

  /** Reads the content pinned to the attempt, visible only to its owner. */
  getReviewChallenge(
    attemptId: () => string,
  ): HttpResourceRef<VpcrReviewContentStudentResponse | undefined> {
    return this.http.resource<VpcrReviewContentStudentResponse>(() => {
      const id = attemptId();
      if (!id) return undefined;
      return {
        url: `${VPCR_API_PATH}/attempts/${id}/review-challenge`,
        context: inlineErrors(),
      };
    });
  }

  /** Reads the student's own submission, if it exists. */
  getSubmission(
    attemptId: () => string,
  ): HttpResourceRef<VpcrReviewSubmissionResponse | undefined> {
    return this.http.resource<VpcrReviewSubmissionResponse>(() => {
      const id = attemptId();
      if (!id) return undefined;
      return {
        url: `${VPCR_API_PATH}/attempts/${id}/review-submission`,
        context: inlineErrors(),
      };
    });
  }

  /** Reads a student's submission through the teacher projection. */
  getTeacherSubmission(
    attemptId: string,
  ): HttpResourceRef<VpcrReviewSubmissionResponse | undefined> {
    return this.teacherSubmission(() => attemptId);
  }

  /** Reads the teacher projection from a lazily resolved attempt id. */
  teacherSubmission(
    attemptId: () => string,
  ): HttpResourceRef<VpcrReviewSubmissionResponse | undefined> {
    return this.http.resource<VpcrReviewSubmissionResponse>(() => {
      const id = attemptId();
      if (!id) return undefined;
      return {
        url: `${VPCR_API_PATH}/attempts/${id}/review-submission/review`,
        context: inlineErrors(),
      };
    });
  }

  /** Submits the one-shot review. The caller owns the idempotency key across retries. */
  submitReview(
    attemptId: string,
    request: VpcrReviewSubmissionRequest,
    idempotencyKey: string,
  ): Observable<VpcrReviewSubmissionResponse> {
    return this.http.post<VpcrReviewSubmissionResponse, VpcrReviewSubmissionRequest>(
      `${VPCR_API_PATH}/attempts/${attemptId}/review-submission`,
      request,
      {
        context: inlineErrors(),
        headers: { 'Idempotency-Key': idempotencyKey },
      },
    );
  }
}
