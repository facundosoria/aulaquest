import { HttpErrorResponse } from '@angular/common/http';

import { I18nParams, I18nPort } from '../i18n';
import {
  ApiError,
  ProblemDetails,
  errorCodeMessageKey,
  errorStatusMessageKey,
  hasAgreedMessage,
  problemSlug,
  resolveErrorMessage,
  translatedAgreedMessage,
} from '../models/problem-details.model';

/**
 * Body of a failed request. The auth interceptor turns every `problem+json` answer into an
 * `ApiError`; anything else still arrives as the raw `HttpErrorResponse`.
 */
export function errorBody(error: unknown): Record<string, unknown> | null {
  const body: unknown =
    error instanceof ApiError
      ? error.problem
      : error instanceof HttpErrorResponse
        ? error.error
        : null;
  return typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : null;
}

/** HTTP status of a failed request, or 0 when unknown (network error). */
export function errorStatus(error: unknown): number {
  if (error instanceof HttpErrorResponse) return error.status;
  const status = errorBody(error)?.['status'];
  return typeof status === 'number' ? status : 0;
}

/** Stable `code` of the error contract, or `null` when the body has none. */
export function errorCode(error: unknown): string | null {
  const code = errorBody(error)?.['code'];
  return typeof code === 'string' ? code : null;
}

/** Every `reason` the backend sends with the `LLM_STUDENT_KEY` problem code. */
export const STUDENT_KEY_REASONS = [
  'STUDENT_KEY_REQUIRED',
  'STUDENT_KEY_CONSENT_REQUIRED',
  'STUDENT_KEY_INVALID',
  'STUDENT_KEY_QUOTA',
  'STUDENT_KEY_FAILED',
  'STUDENT_KEY_CHANGED',
  'STUDENT_KEY_SUSPENDED',
  'STUDENT_KEY_RETENTION_NOT_ALLOWED',
] as const;

/** Whether the value is one of the {@link STUDENT_KEY_REASONS}. */
export function isStudentKeyReason(reason: string): boolean {
  return (STUDENT_KEY_REASONS as readonly string[]).includes(reason);
}

/** Known BYOK problem codes and their independent reason values. */
const BYOK_ERROR_MESSAGES: Readonly<Record<string, readonly string[]>> = {
  LLM_STUDENT_KEY: STUDENT_KEY_REASONS,
};

/** Stable reason of a problem, independent of its code. */
export function errorReason(error: unknown): string | null {
  const reason = errorBody(error)?.['reason'];
  return typeof reason === 'string' ? reason : null;
}

/** Specific reason message for a recognized BYOK problem. */
export function errorReasonMessage(error: unknown, i18n: I18nPort): string | null {
  const code = errorCode(error);
  const reason = errorReason(error);
  const known = code && reason ? BYOK_ERROR_MESSAGES[code]?.includes(reason) : false;
  const key = known ? `errors.byReason.${reason}` : '';
  return key && i18n.has(key) ? i18n.t(key, paramsOf(errorBody(error))) : null;
}

/**
 * Backend `detail` (or `message`) of a failed request, trimmed; `null` when it has none. It is
 * untranslated plain text: show it only as secondary context, never as HTML and never instead of
 * the localized message.
 */
export function errorDetail(error: unknown): string | null {
  const body = errorBody(error);
  for (const field of ['detail', 'message']) {
    const value = body?.[field];
    if (typeof value === 'string' && value.trim()) return value.trim();
  }
  return null;
}

/** Scalar `params` the backend sent with its `code`, ready to interpolate. */
function paramsOf(body: Record<string, unknown> | null): I18nParams {
  const params = body?.['params'];
  if (typeof params !== 'object' || params === null) return {};
  return Object.fromEntries(
    Object.entries(params).filter(
      (entry): entry is [string, string | number] =>
        typeof entry[1] === 'string' || typeof entry[1] === 'number',
    ),
  );
}

/**
 * Text of the backend `code` in the shared dictionary (`errors.byCode.<CODE>`, with its params),
 * or `null` when it has none. Lets a screen prefer the specific reason over its status texts.
 */
export function errorCodeMessage(error: unknown, i18n: I18nPort): string | null {
  const code = errorCode(error);
  const key = code ? errorCodeMessageKey(code) : '';
  return key && i18n.has(key) ? i18n.t(key, paramsOf(errorBody(error))) : null;
}

/**
 * Message safe to show the user: the text of the backend `code`, the agreed text of the error
 * type, or the screen's fallback. Never the backend `detail`/`message` nor `Error.message`,
 * which can carry URLs and technical ids.
 *
 * A screen with texts per status (for example a 409 that explains a refusal) checks
 * `errorCodeMessage` first and its status next, and calls this last: generic agreed types such as
 * `conflict` would otherwise replace its more specific text.
 *
 * `fallback` is optional: a screen with nothing better to say omits it and gets the agreed text of
 * the status (`errors.byStatus.*`, `5xx` for 500+) or `errors.unexpected`. An `ApiError` without a
 * fallback resolves like the interceptor does, so a field-validation answer keeps its own sentence.
 */
export function userErrorMessage(error: unknown, i18n: I18nPort, fallback?: string): string {
  const reasonMessage = errorReasonMessage(error, i18n);
  if (reasonMessage) return reasonMessage;
  if (fallback === undefined && error instanceof ApiError)
    return resolveErrorMessage(i18n, error.problem, error.slug) ?? error.message;

  const body = errorBody(error);
  const slug = body ? problemSlug(body as unknown as ProblemDetails) : null;
  const agreed =
    (error instanceof ApiError && hasAgreedMessage(error.slug) ? error.message : undefined) ??
    (slug ? translatedAgreedMessage(i18n, slug) : undefined);

  const statusKey = errorStatusMessageKey(errorStatus(error));
  return (
    errorCodeMessage(error, i18n) ??
    agreed ??
    fallback ??
    i18n.t(i18n.has(statusKey) ? statusKey : 'errors.unexpected')
  );
}
