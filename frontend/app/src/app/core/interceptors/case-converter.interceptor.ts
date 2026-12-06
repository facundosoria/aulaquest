import {
  HttpContext,
  HttpContextToken,
  HttpErrorResponse,
  HttpInterceptorFn,
  HttpResponse,
} from '@angular/common/http';
import { catchError, map, throwError } from 'rxjs';
import { camelToSnake, snakeToCamel, transformKeys } from '../utils/case-converter.util';

/**
 * Dynamic map keys defined by the backend that must keep their literal identifier:
 * cohort parameters (e.g. PAR-03) and the PAR-01 difficulty map (`very_hard` must not
 * become `veryHard`, since the backend stores and validates the opaque key), and the course
 * import maps keyed by the document's own refs (`section_ids`, `material_ids`), where `a_b` and
 * `aB` are different refs.
 */
const preserveCohortParameterKeys = {
  preserveChildKeysFor: [
    'parameters',
    'difficulty_options',
    'difficultyOptions',
    'section_ids',
    'sectionIds',
    'material_ids',
    'materialIds',
  ],
} as const;

/**
 * Binary payloads (multipart/form-data, file blobs, raw byte buffers) must not
 * be traversed: key conversion would flatten them into an empty object.
 */
const isBinaryPayload = (body: unknown): boolean =>
  body instanceof FormData || body instanceof Blob || body instanceof ArrayBuffer;

const isPlainObject = (body: unknown): body is Record<string, unknown> =>
  typeof body === 'object' && body !== null && Object.getPrototypeOf(body) === Object.prototype;

const isConvertibleErrorPayload = (body: unknown): boolean =>
  Array.isArray(body) || isPlainObject(body);

/**
 * Per-request escape hatch for backends that are already camelCase end-to-end
 * (e.g. the chat service), or whose payload carries free JSON that must keep its
 * keys. Set it on a request's `context` to skip this interceptor instead of
 * hardcoding a URL prefix here:
 *
 * ```ts
 * this.http.get(url, { context: skipCaseConversion() });
 * ```
 */
export const SKIP_CASE_CONVERSION = new HttpContextToken<boolean>(() => false);

/** A fresh request context that skips this interceptor (see `SKIP_CASE_CONVERSION`). */
export function skipCaseConversion(): HttpContext {
  return new HttpContext().set(SKIP_CASE_CONVERSION, true);
}

/**
 * Interceptor that converts request bodies to snake_case, and response and error
 * bodies to camelCase.
 * Requests that set `SKIP_CASE_CONVERSION` in their `HttpContext` bypass the conversion,
 * because converting a camelCase-native backend's payload would break it
 * (e.g. `customName`/`coinPrice` arriving as `custom_name`/`coin_price`).
 * Binary payloads (FormData uploads, Blob downloads, raw buffers) are left untouched.
 */
export const caseConverterInterceptor: HttpInterceptorFn = (req, next) => {
  if (req.context.get(SKIP_CASE_CONVERSION)) {
    return next(req);
  }

  let modifiedReq = req;

  // Convert request body keys to snake_case
  if (req.body && typeof req.body === 'object' && !isBinaryPayload(req.body)) {
    modifiedReq = req.clone({
      body: transformKeys(req.body, camelToSnake, preserveCohortParameterKeys),
    });
  }

  return next(modifiedReq).pipe(
    map(event => {
      // Convert response body keys to camelCase
      if (
        event instanceof HttpResponse &&
        event.body &&
        typeof event.body === 'object' &&
        !isBinaryPayload(event.body)
      ) {
        return event.clone({
          body: transformKeys(event.body, snakeToCamel, preserveCohortParameterKeys),
        });
      }
      return event;
    }),
    // Error bodies (problem+json) travel in snake_case too: convert them so
    // callers keep working with camelCase everywhere.
    catchError((error: unknown) => {
      if (
        error instanceof HttpErrorResponse &&
        isConvertibleErrorPayload(error.error) &&
        !isBinaryPayload(error.error)
      ) {
        return throwError(
          () =>
            new HttpErrorResponse({
              error: transformKeys(error.error, snakeToCamel, preserveCohortParameterKeys),
              headers: error.headers,
              status: error.status,
              statusText: error.statusText,
              url: error.url ?? undefined,
            }),
        );
      }
      return throwError(() => error);
    }),
  );
};
