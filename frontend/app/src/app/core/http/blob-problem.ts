import { HttpErrorResponse } from '@angular/common/http';

import { catchError, from, map, Observable, of, switchMap, throwError } from 'rxjs';

import type { I18nPort } from '../i18n/i18n.port';
import {
  ApiError,
  problemSlug,
  ProblemDetails,
  resolveErrorMessage,
  toProblemDetails,
} from '../models/problem-details.model';

/**
 * Blob downloads receive error bodies as a Blob, so the interceptor cannot read
 * the problem+json. Reads it here and rethrows an `ApiError` whose message is resolved like the
 * interceptor's (`resolveErrorMessage`, in the language of `i18n`); any other failure is rethrown
 * untouched.
 */
export function mapBlobProblem<T>(
  source: Observable<T>,
  i18n: I18nPort | null = null,
): Observable<T> {
  return source.pipe(
    catchError((error: unknown) => {
      if (!(error instanceof HttpErrorResponse) || !(error.error instanceof Blob)) {
        return throwError(() => error);
      }
      return from(readText(error.error)).pipe(
        map(text => parseProblem(text)),
        catchError(() => of(null)),
        switchMap(problem => {
          if (!problem) return throwError(() => error);
          const slug = problemSlug(problem);
          return throwError(
            () => new ApiError(problem, slug, resolveErrorMessage(i18n, problem, slug)),
          );
        }),
      );
    }),
  );
}

function parseProblem(text: string): ProblemDetails | null {
  const body: unknown = JSON.parse(text);
  if (typeof body !== 'object' || body === null) return null;
  const raw = body as Record<string, unknown>;
  const problem = toProblemDetails(raw);
  if (!problem) return null;
  // Blob bodies skip the case converter, so the snake_case keys are read by hand.
  return {
    ...problem,
    title: typeof raw['title'] === 'string' ? raw['title'] : '',
    detail: typeof raw['detail'] === 'string' ? raw['detail'] : '',
    instance: typeof raw['instance'] === 'string' ? raw['instance'] : '',
    requestId: typeof raw['request_id'] === 'string' ? raw['request_id'] : '',
    retryAfterSeconds:
      typeof raw['retry_after_seconds'] === 'number' ? raw['retry_after_seconds'] : undefined,
    code: typeof raw['code'] === 'string' ? raw['code'] : undefined,
    params:
      typeof raw['params'] === 'object' && raw['params'] !== null && !Array.isArray(raw['params'])
        ? (raw['params'] as Record<string, unknown>)
        : undefined,
  };
}

/** `Blob.text()` is missing in some runtimes (jsdom), so fall back to FileReader. */
function readText(blob: Blob): Promise<string> {
  if (typeof blob.text === 'function') return blob.text();
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = (): void => resolve(typeof reader.result === 'string' ? reader.result : '');
    reader.onerror = (): void =>
      reject(reader.error ?? new Error('Could not read the response body'));
    reader.readAsText(blob);
  });
}
