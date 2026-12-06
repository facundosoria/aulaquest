import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';

import { catchError, throwError } from 'rxjs';

import {
  ApiError,
  ProblemDetails,
  problemSlug,
} from '../../../../core/models/problem-details.model';

/**
 * A problem+json body as the backend sends it. The detail is deliberately unrelated, so a spec
 * proves the screen never reads the wording.
 */
export function problemBody(
  status: number,
  slug: string,
  patch: Partial<ProblemDetails> = {},
): ProblemDetails {
  return {
    type: `/problems/${slug}`,
    title: 'Problem',
    status,
    detail: 'Any wording the backend chooses',
    instance: '/api/practical-challenge',
    requestId: 'request-1',
    ...patch,
  };
}

/**
 * Like the auth interceptor, without its toasts and redirects: a failed answer whose body is a
 * problem (it has a `type`) reaches the screen as an `ApiError`; any other failure stays the raw
 * `HttpErrorResponse`.
 */
export const problemJsonInterceptor: HttpInterceptorFn = (req, next) =>
  next(req).pipe(
    catchError((error: unknown) => {
      const body = error instanceof HttpErrorResponse ? (error.error as unknown) : null;
      const problem =
        typeof body === 'object' && body !== null && 'type' in body
          ? (body as ProblemDetails)
          : null;
      return throwError(() => (problem ? new ApiError(problem, problemSlug(problem)) : error));
    }),
  );
