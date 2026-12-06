import { Injectable, ResourceRef, inject } from '@angular/core';
import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { rxResource } from '@angular/core/rxjs-interop';

import { Observable, map, of } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { skipCaseConversion } from '../../../../core/interceptors/case-converter.interceptor';

import {
  InlineAnswer,
  InlineAnswerSaved,
  InlineAnswerSavedWire,
  InlineAttemptView,
  InlineAttemptViewWire,
  InlineResult,
  InlineResultWire,
  InlineReviewWire,
  toInlineAnswerWire,
  toInlineAttemptView,
  toInlineResult,
} from './inline-attempt.models';
import { PRACTICAL_CHALLENGE_API_PATH } from './practical-challenges.service';

/**
 * HTTP access to the inline attempts of the practical-challenge service:
 * read the attempt, autosave the answer, submit it and read the grade. The
 * requests skip the case-converter interceptor (see `inline-attempt.models`).
 */
@Injectable({ providedIn: 'root' })
export class InlineAttemptService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Builds the resource of an inline attempt. Call it in an injection context.
   *
   * The read doubles as the inline/desktop discriminator of the attempt: a
   * workspace attempt answers 409 `not-inline-attempt`, which is expected
   * control flow and leads to the desktop launch screen. The page also shows
   * its own notice for any other failure, so this request keeps the global
   * error toast quiet instead of reporting an error the student must act on.
   * @param attemptId attempt to read, undefined to keep the resource idle
   * @returns the attempt resource, in its wire form
   */
  viewResource(
    attemptId: () => string | undefined,
  ): HttpResourceRef<InlineAttemptViewWire | undefined> {
    return this.httpService.resource<InlineAttemptViewWire>(() => {
      const id = attemptId();
      return id
        ? {
            url: `${this.attemptPath(id)}/inline`,
            // SKIP_CASE_CONVERSION: blank ids are data written by the professor, not field names
            context: skipCaseConversion().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }

  /**
   * Reads the owner's stored answer for submission review using the existing inline contract.
   * The consumer must check the attempt identity and SUBMITTED status before displaying it.
   * Keep params defined even while idle: Angular 22 only aborts an old load when the next
   * loader runs (or on destroy), so an undefined id must actively replace it with an empty stream.
   * @param attemptId closed attempt to read, undefined when the panel has no authorized target
   * @returns the shared, cancellable read of the inline view
   */
  submittedAnswerResource(
    attemptId: () => string | undefined,
  ): ResourceRef<InlineAttemptViewWire | undefined> {
    return rxResource({
      params: () => ({ id: attemptId() }),
      stream: ({ params }) =>
        params.id
          ? this.httpService.get<InlineAttemptViewWire>(`${this.attemptPath(params.id)}/inline`, {
              // SKIP_CASE_CONVERSION: blank ids are data written by the professor, not field names
              context: skipCaseConversion().set(SKIP_ERROR_TOAST, true),
            })
          : of(undefined),
    });
  }

  /**
   * Maps the wire form a view resource holds.
   * @param wire the attempt as it travels
   * @returns the attempt
   */
  toView(wire: InlineAttemptViewWire): InlineAttemptView {
    return toInlineAttemptView(wire);
  }

  /**
   * Autosaves the whole answer.
   * @param attemptId the attempt
   * @param revision the revision the answer was edited from
   * @param answer the answer
   * @param quiet true when the screen explains the failure itself, so no global toast repeats it
   * @returns the new revision
   */
  saveAnswer(
    attemptId: string,
    revision: number,
    answer: InlineAnswer,
    quiet = false,
  ): Observable<InlineAnswerSaved> {
    return this.httpService
      .put<InlineAnswerSavedWire>(
        `${this.attemptPath(attemptId)}/answer`,
        { revision, ...toInlineAnswerWire(answer) },
        { context: this.writeContext(quiet) },
      )
      .pipe(map(saved => ({ revision: saved.revision, savedAt: saved.saved_at })));
  }

  /**
   * Submits the attempt with its stored answer.
   * @param attemptId the attempt
   * @param quiet true when the screen explains the failure itself, so no global toast repeats it
   * @returns the grade
   */
  submit(attemptId: string, quiet = false): Observable<InlineResult> {
    return this.httpService
      .post<InlineResultWire>(`${this.attemptPath(attemptId)}/answer/submit`, null, {
        context: this.writeContext(quiet),
      })
      .pipe(map(toInlineResult));
  }

  /**
   * Builds the result resource; an undefined id keeps it idle.
   * @param attemptId attempt whose result is needed
   * @param quiet true when the screen explains the failure itself, so no global toast repeats it
   * @returns the result resource in its wire form
   */
  resultResource(
    attemptId: () => string | undefined,
    quiet = false,
  ): HttpResourceRef<InlineResultWire | undefined> {
    return this.httpService.resource<InlineResultWire>(() => {
      const id = attemptId();
      return id
        ? {
            url: `${this.attemptPath(id)}/inline/result`, // SKIP_CASE_CONVERSION: result wire keys are snake_case and mapped by toInlineResult
            context: this.writeContext(quiet),
          }
        : undefined;
    });
  }

  /**
   * Builds the resource of the teacher review: the answer of the student next to the answer key.
   * Not toasted: the review screen explains a failed read itself, and a workspace attempt answers
   * 409 `not-inline-attempt`, which only means the delivery is read from Git instead.
   * @param attemptId attempt to review, undefined to keep the resource idle
   * @returns the review resource, in its wire form
   */
  reviewResource(
    attemptId: () => string | undefined,
  ): HttpResourceRef<InlineReviewWire | undefined> {
    return this.httpService.resource<InlineReviewWire>(() => {
      const id = attemptId();
      return id
        ? {
            url: `${this.attemptPath(id)}/inline/review`,
            context: this.writeContext(true),
          }
        : undefined;
    });
  }

  /** Context of a request: no case conversion, and no global toast when `quiet`. */
  private writeContext(quiet: boolean): HttpContext {
    // SKIP_CASE_CONVERSION: blank ids are data written by the professor, not field names
    const context = skipCaseConversion();
    return quiet ? context.set(SKIP_ERROR_TOAST, true) : context;
  }

  private attemptPath(attemptId: string): string {
    return `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encodeURIComponent(attemptId)}`;
  }
}
