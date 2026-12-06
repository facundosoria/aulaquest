import { HttpContext } from '@angular/common/http';

import { skipErrorToast } from '../../../core/http';
import { ApiError, httpStatusOf } from '../../../core/models/problem-details.model';

/** Fixed engine placeholders: they hide the real cause, so they never reach the user. */
const GENERIC_DETAILS = new Set([
  'The request is invalid.',
  'The request conflicts with the current resource state.',
  'You do not have permission for this operation.',
]);

/** Whether a problem detail is one of the fixed engine placeholders that hide the real cause. */
export function isGenericProblemDetail(detail: string): boolean {
  return GENERIC_DETAILS.has(detail);
}

/**
 * Message to show inline for a failed challenge request (UUID-011).
 *
 * The HTTP interceptor replaces problem responses with `ApiError`, so its
 * slug-based message wins, unless it stands in for a backend text that was left
 * out (then the fallback is used); a raw response body is still read for failures
 * that never reached the interceptor.
 */
export function challengeErrorMessage(error: unknown, fallback: string): string {
  if (
    error instanceof ApiError &&
    !error.hidesServerDetail &&
    error.message &&
    !GENERIC_DETAILS.has(error.message)
  ) {
    return error.message;
  }
  return fallback;
}

/**
 * HTTP status of a failed challenge request, or `0` when there is none.
 *
 * Problem responses reach the caller as `ApiError` (the interceptor replaces the
 * `HttpErrorResponse`), so checking only `HttpErrorResponse` misses every engine refusal.
 */
export function challengeErrorStatus(error: unknown): number {
  return httpStatusOf(error) ?? 0;
}

/**
 * Request context for calls whose page shows the failure in place: the global toast stays
 * quiet, so it neither repeats the engine's English detail nor fires on every retry. The
 * name the challenges give to `skipErrorToast()`, which builds it.
 */
export function inlineErrors(): HttpContext {
  return skipErrorToast();
}
