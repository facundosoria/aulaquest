import { Injectable, inject } from '@angular/core';
import { HttpContext } from '@angular/common/http';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import { AppealRequest, StudentAppeal } from './appeal.models';
import { ATTEMPTS_PATH } from './student-attempt.service';

/**
 * Builds the endpoint that appeals the grade of one question (HU122).
 * @param attemptId the attempt
 * @param itemVersionId the question being appealed
 * @returns the `POST /attempts/{id}/questions/{itemVersionId}/appeal` endpoint
 */
export const appealEndpoint = (attemptId: string, itemVersionId: number): string =>
  `${ATTEMPTS_PATH}/${attemptId}/questions/${itemVersionId}/appeal`;

/**
 * Builds the endpoint that lists the appeals of one attempt (HU122).
 * @param attemptId the attempt
 * @returns the `GET /attempts/{id}/appeals` endpoint
 */
export const attemptAppealsEndpoint = (attemptId: string): string =>
  `${ATTEMPTS_PATH}/${attemptId}/appeals`;

/**
 * The student's side of the appeals (HU122): appealing the grade of an open question and reading
 * how it went. Every call is authorized by the attempt itself. The screen shows the failure of
 * each call in its own place, so none of them raises the global error toast.
 */
@Injectable({ providedIn: 'root' })
export class StudentAppealService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * The appeals the student made in one attempt.
   * @param attemptId the attempt
   * @returns the appeals, at most one per question
   */
  list(attemptId: string): Observable<StudentAppeal[]> {
    return this.httpService.get<StudentAppeal[]>(attemptAppealsEndpoint(attemptId), {
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    });
  }

  /**
   * Appeals the grade of one question.
   * @param attemptId the attempt
   * @param itemVersionId the question
   * @param reason why the student disagrees, up to 1000 characters
   * @returns the appeal created, `PENDING`
   */
  appeal(attemptId: string, itemVersionId: number, reason: string): Observable<StudentAppeal> {
    return this.httpService.post<StudentAppeal, AppealRequest>(
      appealEndpoint(attemptId, itemVersionId),
      { reason: reason.trim() },
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }
}
