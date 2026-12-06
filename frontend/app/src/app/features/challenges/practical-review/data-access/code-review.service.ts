import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { Observable, catchError, map, throwError } from 'rxjs';

import { HttpGenericService, errorBody } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { SKIP_CASE_CONVERSION } from '../../../../core/interceptors/case-converter.interceptor';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { snakeToCamel, transformKeys } from '../../../../core/utils/case-converter.util';
import { PRACTICAL_CHALLENGE_API_PATH } from '../../practical-challenges/data-access/practical-challenges.service';

import {
  CodeComment,
  CodeCommentEdit,
  CodeCommentInput,
  CodeReview,
  CodeReviewList,
  GradeAdjustment,
  GradeAdjustmentChange,
  GradeAdjustments,
  GradingFeedback,
  GradingFeedbackCommentInput,
  GradingFeedbackDraft,
  GradingFeedbackEdit,
  ReviewAction,
  ReviewError,
  ReviewFailureKind,
} from './code-review.models';

const encode = (value: string): string => encodeURIComponent(value);

/** Review errors are shown inline (callouts, field messages), so the global toast stays off. */
const inlineErrors = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/** Body of the textual edit, in the wire casing the case converter must not touch (map keys). */
function feedbackEditBody(edit: GradingFeedbackEdit): Readonly<Record<string, unknown>> {
  const body: Record<string, unknown> = {};
  if (edit.summary !== undefined) body['summary'] = edit.summary;
  if (edit.criterionFeedback !== undefined) body['criterion_feedback'] = edit.criterionFeedback;
  if (edit.commentBodies !== undefined) body['comment_bodies'] = edit.commentBodies;
  if (edit.removedComments !== undefined) body['removed_comments'] = edit.removedComments;
  return body;
}

/** The failure kind of an HTTP status; anything unexpected is a generic failure. */
function kindOf(status: number | null): ReviewFailureKind {
  switch (status) {
    case 400:
    case 422:
      return 'validation';
    case 403:
      return 'forbidden';
    case 404:
      return 'notFound';
    case 409:
      return 'conflict';
    case 503:
      return 'serviceDown';
    default:
      return 'failed';
  }
}

/** The 409 the back answers for an attempt the teacher grades in the Motor (grading mode MANUAL or MIXED). */
function isManualGradingProblem(type: unknown): boolean {
  return typeof type === 'string' && type.endsWith('/grade-adjustment-manual-grading');
}

const GRADE_ADJUSTMENT_KINDS: Readonly<Record<string, ReviewFailureKind>> = {
  GRADE_ADJUSTMENT_CRITERION_UNKNOWN: 'criterionUnknown',
  GRADE_ADJUSTMENT_CRITERION_NOT_EDITABLE: 'criterionNotEditable',
  GRADE_ADJUSTMENT_DIMENSION_NOT_EDITABLE: 'dimensionNotEditable',
  GRADE_ADJUSTMENT_SCORE_OUT_OF_RANGE: 'scoreOutOfRange',
  GRADE_ADJUSTMENT_SCORE_PRECISION: 'scorePrecision',
  GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE: 'criteriaUnavailable',
  GRADE_ADJUSTMENT_STALE_REVISION: 'staleRevision',
  GRADE_ADJUSTMENT_CRITERIA_DISABLED: 'criteriaDisabled',
};

interface ProblemErrorItem {
  field?: unknown;
  code?: unknown;
  params?: unknown;
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

function mergeProblemParams(
  rootParams: unknown,
  itemParams: unknown,
): Readonly<Record<string, unknown>> | undefined {
  const merged = {
    ...(asRecord(rootParams) ?? {}),
    ...(asRecord(itemParams) ?? {}),
  };
  return Object.keys(merged).length > 0 ? merged : undefined;
}

/**
 * Maps a failed review request to the error the screen explains (fields from `errors[].field`).
 * The failure is the `ApiError` the interceptor makes of a problem+json answer, or the raw
 * `HttpErrorResponse` of any other one.
 */
export function toReviewError(action: ReviewAction, error: unknown): ReviewError {
  const body = errorBody(error) as {
    type?: unknown;
    code?: unknown;
    params?: unknown;
    errors?: ProblemErrorItem[];
  } | null;
  const baseKind = kindOf(httpStatusOf(error));
  const items = Array.isArray(body?.errors) ? body.errors : [];
  const fields = items
    .map(item => item.field)
    .filter((field): field is string => typeof field === 'string');

  if (action === 'adjust') {
    const rootCode = typeof body?.code === 'string' ? body.code : undefined;
    const matchedItem = items.find(
      item => typeof item.code === 'string' && item.code in GRADE_ADJUSTMENT_KINDS,
    );
    const matchedCode =
      rootCode && rootCode in GRADE_ADJUSTMENT_KINDS
        ? rootCode
        : typeof matchedItem?.code === 'string'
          ? matchedItem.code
          : undefined;

    if (matchedCode) {
      const params = mergeProblemParams(body?.params, matchedItem?.params);
      return {
        action,
        kind: GRADE_ADJUSTMENT_KINDS[matchedCode],
        fields,
        code: matchedCode,
        ...(params ? { params } : {}),
      };
    }

    if (baseKind === 'conflict' && isManualGradingProblem(body?.type)) {
      return { action, kind: 'manualGrading', fields: [] };
    }
  }

  return { action, kind: baseKind, fields: baseKind === 'validation' ? fields : [] };
}

/**
 * Code review of a practical attempt, as the teacher writes it: the draft comments on the
 * submitted lines and their publication. Wire names are snake_case; the shared case converter
 * maps them to the camelCase used here, so no field is renamed by hand.
 *
 * Nothing is cached: the draft changes with every mutation. The screen reloads the resource
 * from `review()` after each successful call.
 */
@Injectable({ providedIn: 'root' })
export class CodeReviewService {
  private readonly http = inject(HttpGenericService);

  /**
   * Published rounds and the caller's draft of the attempt. `undefined` while there is no id. Not
   * toasted: the review shows "could not load the breakdown" itself.
   */
  review(attemptId: () => string | undefined): HttpResourceRef<CodeReviewList | undefined> {
    return this.http.resource<CodeReviewList>(() => {
      const id = attemptId();
      return id ? { url: this.base(id), context: inlineErrors() } : undefined;
    });
  }

  /**
   * Published rounds and the published automatic feedback of the student's own attempt (read
   * only). It is the published projection: a draft is never queried or serialized. The failure is
   * not toasted: the code stays readable without the comments, and a foreign attempt answers 404
   * on purpose.
   */
  studentReview(attemptId: () => string | undefined): ResourceRef<CodeReviewList | undefined> {
    return rxResource({
      params: attemptId,
      stream: ({ params }) =>
        this.http.get<CodeReviewList>(
          `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${encode(params)}/code-reviews/published`,
          { context: inlineErrors() },
        ),
    });
  }

  /**
   * Asks Practical to grade the pending AI criteria of the attempt now, instead of waiting for the
   * next background attempt (teacher only). The back answers 202. Not toasted: the screen tells
   * the failure itself.
   */
  retryAi(attemptId: string): Observable<void> {
    return this.http
      .post<void, null>(
        `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encode(attemptId)}/ai-grading/retry`,
        null,
        { context: inlineErrors() },
      )
      .pipe(catchError(error => throwError(() => toReviewError('retryAi', error))));
  }

  /**
   * Confirmed grade revisions of the attempt (teacher only). Not toasted: the screen explains a
   * failed read itself.
   */
  gradeAdjustments(attemptId: () => string | undefined): ResourceRef<GradeAdjustments | undefined> {
    return rxResource({
      params: attemptId,
      stream: ({ params }) =>
        this.http.get<GradeAdjustments>(this.adjustmentsBase(params), {
          context: inlineErrors(),
        }),
    });
  }

  /**
   * Confirms a grade for the attempt. It is NOT idempotent: every call appends a revision, so the
   * caller must never retry it on its own; after a failure it reads the revisions first.
   */
  adjustGrade(
    attemptId: string,
    change: GradeAdjustmentChange & { readonly codeReviewId: string | null },
  ): Observable<GradeAdjustment> {
    return this.http
      .post<GradeAdjustment, GradeAdjustmentChange & { readonly codeReviewId: string | null }>(
        this.adjustmentsBase(attemptId),
        change,
        { context: inlineErrors() },
      )
      .pipe(catchError(error => throwError(() => toReviewError('adjust', error))));
  }

  /** Adds a comment to the caller's draft; the first comment creates the draft. */
  addComment(attemptId: string, input: CodeCommentInput): Observable<CodeComment> {
    return this.http
      .post<CodeComment, CodeCommentInput>(`${this.base(attemptId)}/draft/comments`, input, {
        context: inlineErrors(),
      })
      .pipe(catchError(error => throwError(() => toReviewError('save', error))));
  }

  /** Changes the range, body or suggestion of a draft comment. */
  editComment(
    attemptId: string,
    commentId: string,
    edit: CodeCommentEdit,
  ): Observable<CodeComment> {
    return this.http
      .patch<CodeComment, CodeCommentEdit>(
        `${this.base(attemptId)}/draft/comments/${encode(commentId)}`,
        edit,
        { context: inlineErrors() },
      )
      .pipe(catchError(error => throwError(() => toReviewError('save', error))));
  }

  /** Removes a draft comment. */
  deleteComment(attemptId: string, commentId: string): Observable<void> {
    return this.http
      .delete<void>(`${this.base(attemptId)}/draft/comments/${encode(commentId)}`, {
        context: inlineErrors(),
      })
      .pipe(catchError(error => throwError(() => toReviewError('delete', error))));
  }

  /**
   * Edits a published comment of the caller. `expectedRevision` is the revision the caller saw:
   * the back answers 409 when it changed, when the comment was retracted or the course is closed.
   */
  editPublishedComment(
    attemptId: string,
    commentId: string,
    edit: CodeCommentEdit,
    expectedRevision: number,
  ): Observable<CodeComment> {
    return this.http
      .patch<CodeComment, CodeCommentEdit & { readonly expectedRevision: number }>(
        this.publishedCommentUrl(attemptId, commentId),
        { ...edit, expectedRevision },
        { context: inlineErrors() },
      )
      .pipe(catchError(error => throwError(() => toReviewError('editPublished', error))));
  }

  /**
   * Retracts a published comment of the caller: a logical removal, the student stops seeing it.
   * The back answers 204, or 409 on a stale revision or an already retracted comment.
   */
  retractPublishedComment(
    attemptId: string,
    commentId: string,
    expectedRevision: number,
  ): Observable<void> {
    return this.http
      .delete<void>(this.publishedCommentUrl(attemptId, commentId), {
        params: { expected_revision: expectedRevision },
        context: inlineErrors(),
      })
      .pipe(catchError(error => throwError(() => toReviewError('retractPublished', error))));
  }

  /** Publishes the draft as a round; the backend refuses a draft without comments (409). */
  publish(attemptId: string, summary: string | null): Observable<CodeReview> {
    return this.http
      .post<CodeReview, { summary: string | null }>(
        `${this.base(attemptId)}/draft/publish`,
        { summary },
        { context: inlineErrors() },
      )
      .pipe(catchError(error => throwError(() => toReviewError('publish', error))));
  }

  /**
   * Opens the caller's private copy of the currently published automatic feedback.
   * @param attemptId the attempt
   * @returns the working copy
   */
  openGradingFeedbackDraft(attemptId: string): Observable<GradingFeedbackDraft> {
    return this.http
      .post<GradingFeedbackDraft, null>(`${this.base(attemptId)}/grading-feedback/draft`, null, {
        context: inlineErrors(),
      })
      .pipe(catchError(error => throwError(() => toReviewError('feedbackSave', error))));
  }

  /**
   * Saves private textual edits. The published feedback stays untouched until it is published.
   *
   * The body is sent already in snake_case with the case converter skipped: the keys of
   * `criterion_feedback` and `comment_bodies` are ids that must keep their spelling. The skip also
   * covers the answer, so it is camel-cased here, as the converter would have done.
   * @param attemptId the attempt
   * @param edit replacement summary, criterion texts, comment bodies and removed comments
   * @returns the updated working copy
   */
  saveGradingFeedbackDraft(
    attemptId: string,
    edit: GradingFeedbackEdit,
  ): Observable<GradingFeedbackDraft> {
    return this.http
      .patch<unknown, Readonly<Record<string, unknown>>>(
        `${this.base(attemptId)}/grading-feedback/draft`,
        feedbackEditBody(edit),
        { context: new HttpContext().set(SKIP_ERROR_TOAST, true).set(SKIP_CASE_CONVERSION, true) },
      )
      .pipe(
        map(draft => transformKeys(draft, snakeToCamel) as GradingFeedbackDraft),
        catchError(error => throwError(() => toReviewError('feedbackSave', error))),
      );
  }

  /**
   * Adds an observation to the caller's draft, opening it first when needed. The backend validates
   * the path and the line range against the frozen submission.
   * @param attemptId the attempt
   * @param input criterion, file range and text
   * @returns the updated working copy
   */
  addGradingFeedbackComment(
    attemptId: string,
    input: GradingFeedbackCommentInput,
  ): Observable<GradingFeedbackDraft> {
    return this.http
      .post<GradingFeedbackDraft, GradingFeedbackCommentInput>(
        `${this.base(attemptId)}/grading-feedback/draft/comments`,
        input,
        { context: inlineErrors() },
      )
      .pipe(catchError(error => throwError(() => toReviewError('feedbackComment', error))));
  }

  /**
   * Publishes the stored draft into the same logical feedback and restarts its retention.
   * @param attemptId the attempt
   * @returns the effective publication
   */
  publishGradingFeedbackDraft(attemptId: string): Observable<GradingFeedback> {
    return this.http
      .post<GradingFeedback, null>(`${this.base(attemptId)}/grading-feedback/draft/publish`, null, {
        context: inlineErrors(),
      })
      .pipe(catchError(error => throwError(() => toReviewError('feedbackPublish', error))));
  }

  /**
   * Discards only the caller's private changes; the publication is kept.
   * @param attemptId the attempt
   */
  discardGradingFeedbackDraft(attemptId: string): Observable<void> {
    return this.http
      .delete<void>(`${this.base(attemptId)}/grading-feedback/draft`, {
        context: inlineErrors(),
      })
      .pipe(catchError(error => throwError(() => toReviewError('feedbackDiscard', error))));
  }

  private adjustmentsBase(attemptId: string): string {
    return `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${encode(attemptId)}/grade-adjustments`;
  }

  private publishedCommentUrl(attemptId: string, commentId: string): string {
    return `${this.base(attemptId)}/published/comments/${encode(commentId)}`;
  }

  private base(attemptId: string): string {
    return `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${encode(attemptId)}/code-reviews`;
  }
}
