import { HttpErrorResponse } from '@angular/common/http';

import { ApiError } from '../../../core/models/problem-details.model';

/**
 * True for the 400 users-service answers when the asked page no longer exists (`page > 0` and
 * `page >= totalPages`, e.g. the history shrank after the retention purge). In the app the auth
 * interceptor has already wrapped it in an `ApiError`; a bare `HttpErrorResponse` is also accepted.
 */
export function isRejectedPage(error: unknown): boolean {
  if (error instanceof ApiError) {
    return error.problem?.status === 400;
  }
  return error instanceof HttpErrorResponse && error.status === 400;
}
