import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { HttpGenericService, fetchAllPages } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { skipCaseConversion } from '../../../core/interceptors/case-converter.interceptor';
import {
  AiAttemptEvaluation,
  AiCorrectionRequest,
  AiCorrectionResult,
  AiEvaluationSummary,
  AiEvaluationSummaryPage,
} from './ai-grade-review.models';
import { notebookTraceHeaders } from './notebook.service';

/** Evaluations asked per page when the whole list of doubts is read. */
const DOUBTS_PAGE_SIZE = 100;

/**
 * Wire casing, because the dimension keys that name the maps must not be rewritten, and without the
 * global error toast: the screens explain their own failures.
 */
const wire = (): HttpContext => skipCaseConversion().set(SKIP_ERROR_TOAST, true);

const coursePath = (courseId: string): string => `/llm/courses/${encodeURIComponent(courseId)}`;

const attemptPath = (courseId: string, attemptId: string): string =>
  `${coursePath(courseId)}/attempts/${encodeURIComponent(attemptId)}/evaluation`;

/**
 * The review of the grades the AI doubted (llm-service), for the teacher of a course: the list of the
 * held ones, the evaluation of one attempt and the answer that confirms or corrects it. Every call
 * carries `traceparent` and `X-Request-Id`; the answer also an `Idempotency-Key`, so a retry after a
 * lost reply does not register a second correction.
 */
@Injectable({ providedIn: 'root' })
export class AiGradeReviewService {
  private readonly http = inject(HttpGenericService);

  /** One page of the evaluations of the course that are held under review. */
  doubtsPage(courseId: string, page: number, size: number): Observable<AiEvaluationSummaryPage> {
    return this.http.get<AiEvaluationSummaryPage>(`${coursePath(courseId)}/evaluations`, {
      params: { doubt: 'UNDER_REVIEW', page, size },
      context: wire(),
      headers: notebookTraceHeaders(),
    });
  }

  /** Every evaluation of the course that is held under review, page after page. */
  doubts(courseId: string): Observable<AiEvaluationSummary[]> {
    return fetchAllPages<AiEvaluationSummary>(page =>
      this.doubtsPage(courseId, page, DOUBTS_PAGE_SIZE).pipe(
        map(answer => ({
          items: answer.items,
          totalPages: Math.ceil(answer.total / (answer.size || DOUBTS_PAGE_SIZE)),
        })),
      ),
    );
  }

  /** The evaluation of an attempt as its teacher reads it, with the doubt and the team's verdicts. */
  evaluation(courseId: string, attemptId: string): Observable<AiAttemptEvaluation> {
    return this.http.get<AiAttemptEvaluation>(attemptPath(courseId, attemptId), {
      // The transcript is not read here: one item is enough for the call to be valid.
      params: { page: 0, size: 1 },
      context: wire(),
      headers: notebookTraceHeaders(),
    });
  }

  /** Confirms (`UPHELD`) or corrects (`CORRECTED`) a held grade. The same key on a retry replays the first answer. */
  correct(
    courseId: string,
    attemptId: string,
    request: AiCorrectionRequest,
    idempotencyKey: string,
  ): Observable<AiCorrectionResult> {
    return this.http.post<AiCorrectionResult, AiCorrectionRequest>(
      `${attemptPath(courseId, attemptId)}/corrections`,
      request,
      { context: wire(), headers: notebookTraceHeaders({ 'Idempotency-Key': idempotencyKey }) },
    );
  }
}
