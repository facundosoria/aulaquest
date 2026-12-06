import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, Signal, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { PRACTICAL_CHALLENGE_API_PATH } from '../../data-access/practical-challenges.service';
import { CreateReviewMark, MyReviewMark, ReviewMark, ReviewState } from './review-marks.models';

/** Teacher endpoint of the review marks of an attempt. */
const reviewMarksEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${attemptId}/review-marks`;

/**
 * The student endpoint is a different route on purpose: it answers a different projection,
 * so the cited facts and the author never travel to the student's browser.
 */
const myReviewMarkEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${attemptId}/review-mark`;

/**
 * Review marks of an attempt: the professor writes and moves them, the owner reads the one
 * that was affirmed. A mark never changes the attempt score.
 */
@Injectable({ providedIn: 'root' })
export class ReviewMarksService {
  private readonly http = inject(HttpGenericService);

  /**
   * The marks of an attempt, newest first. It re-fetches when the attempt changes. Not toasted:
   * the list shows its own error state with Retry.
   * @param attemptId the attempt
   * @returns the resource of the marks
   */
  marks(attemptId: Signal<string | undefined>): HttpResourceRef<readonly ReviewMark[] | undefined> {
    return this.http.resource<readonly ReviewMark[]>(() => {
      const id = attemptId();
      return id
        ? { url: reviewMarksEndpoint(id), context: new HttpContext().set(SKIP_ERROR_TOAST, true) }
        : undefined;
    });
  }

  /**
   * The affirmed mark of the caller's own attempt. The endpoint answers 204 when there is
   * nothing to show, which the resource reports as a null body. Not toasted: the review shows
   * "could not check the teacher review" itself.
   * @param attemptId the attempt
   * @returns the resource of the mark
   */
  myMark(attemptId: Signal<string | undefined>): HttpResourceRef<MyReviewMark | null | undefined> {
    return this.http.resource<MyReviewMark | null>(() => {
      const id = attemptId();
      return id
        ? {
            url: myReviewMarkEndpoint(id),
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }

  /**
   * Writes a mark, optionally affirming it at once.
   * @param attemptId the attempt
   * @param mark the written mark
   * @param ownError whether the caller shows the failure itself, next to the form, instead of
   *   the interceptor's toast
   * @returns the stored mark
   */
  create(attemptId: string, mark: CreateReviewMark, ownError = false): Observable<ReviewMark> {
    const endpoint = reviewMarksEndpoint(attemptId);
    return ownError
      ? this.http.post<ReviewMark, CreateReviewMark>(endpoint, mark, {
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        })
      : this.http.post<ReviewMark, CreateReviewMark>(endpoint, mark);
  }

  /**
   * Moves one mark to another state. Not toasted: the marks section shows "could not save the
   * mark" itself.
   * @param attemptId the attempt
   * @param markId the mark
   * @param state the target state
   * @param note an optional explanation
   * @returns the updated mark
   */
  changeState(
    attemptId: string,
    markId: string,
    state: ReviewState,
    note?: string,
  ): Observable<ReviewMark> {
    return this.http.post<ReviewMark, { state: ReviewState; note?: string }>(
      `${reviewMarksEndpoint(attemptId)}/${markId}/state`,
      { state, note },
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }
}
