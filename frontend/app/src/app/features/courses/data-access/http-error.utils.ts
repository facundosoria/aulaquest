import { HttpErrorResponse } from '@angular/common/http';

import { I18nPort } from '../../../core/i18n';
import {
  errorBody,
  errorCodeMessage,
  errorStatus,
  userErrorMessage,
} from '../../../core/http/user-error-message';
import {
  ApiError,
  ProblemDetails,
  errorStatusMessageKey,
  hasAgreedMessage,
  problemSlug,
  resolveErrorMessage,
  toProblemDetails,
} from '../../../core/models/problem-details.model';
import { snakeToCamel } from '../../../core/utils/case-converter.util';

/**
 * The generic helpers live in core (`core/http/user-error-message.ts`) so every feature uses the
 * same rule; they are re-exported here for the course screens that already import them.
 */
export {
  errorBody,
  errorCode,
  errorCodeMessage as courseCodeMessage,
  errorStatus,
  userErrorMessage,
} from '../../../core/http/user-error-message';

/** Whether the request never got an answer: offline, timeout or blocked (status 0). */
export function isConnectionFailure(error: unknown): boolean {
  if (error instanceof HttpErrorResponse) return error.status === 0;
  if (error instanceof ApiError) return error.problem.status === 0;
  return false;
}

/** Texts a course screen gives to {@link courseErrorMessage}. */
export interface CourseErrorTexts {
  /** i18n key used when nothing more specific is known. */
  readonly fallbackKey: string;
  /** i18n keys of the statuses the screen explains better than the shared contract (403, 409...). */
  readonly byStatus?: Readonly<Partial<Record<number, string>>>;
}

/**
 * Problem Details of a failed request: the one the auth interceptor parsed into an `ApiError`, or
 * the raw `problem+json` body of an `HttpErrorResponse` that skipped it. Null for anything else.
 */
function problemOf(error: unknown): ProblemDetails | null {
  if (error instanceof ApiError) return error.problem;
  return error instanceof HttpErrorResponse ? toProblemDetails(error.error) : null;
}

/**
 * The single parser of a failed course request. Whatever shape the failure arrived in (`ApiError`,
 * raw `HttpErrorResponse`, network drop), the message is resolved in the same order:
 *
 * 1. the text of the backend `code` (`errors.byCode.<CODE>`, with its params);
 * 2. `errors.connection` when the request never got an answer;
 * 3. the screen's own text for the status (`texts.byStatus`);
 * 4. the shared contract of a Problem Details body with a `code` or an agreed type;
 * 5. the shared text of the status of an answer that is not Problem Details;
 * 6. the screen's fallback.
 *
 * The backend `detail`/`message` and the HTTP status line are never shown. A Problem Details body
 * with neither a `code` nor an agreed type only has a generic status text, so the screen's
 * fallback, which says more, wins over it.
 */
export function courseErrorMessage(
  error: unknown,
  i18n: I18nPort,
  texts: CourseErrorTexts,
): string {
  const specific = errorCodeMessage(error, i18n);
  if (specific) return specific;
  if (isConnectionFailure(error)) return i18n.t('errors.connection');

  const status = errorStatus(error);
  const screenKey = texts.byStatus?.[status];
  if (screenKey) return i18n.t(screenKey);

  const problem = problemOf(error);
  if (problem) {
    const slug = error instanceof ApiError ? error.slug : problemSlug(problem);
    const agreed =
      problem.code || hasAgreedMessage(slug) ? resolveErrorMessage(i18n, problem, slug) : undefined;
    return agreed ?? i18n.t(texts.fallbackKey);
  }

  const statusKey = status > 0 ? errorStatusMessageKey(status) : '';
  return statusKey && i18n.has(statusKey) ? i18n.t(statusKey) : i18n.t(texts.fallbackKey);
}

/**
 * Fields the backend rejected in `errors[]`, camelCased. The case converter only renames keys, so
 * the `field` values still arrive as the backend wrote them (`student_ids`); camelCasing them here
 * lets a form compare them with its own camelCase model.
 */
export function invalidFieldsOf(error: unknown): ReadonlySet<string> {
  const items: unknown = error instanceof ApiError ? error.errors : errorBody(error)?.['errors'];
  if (!Array.isArray(items)) return new Set();
  return new Set(
    items.flatMap((item: unknown) =>
      typeof item === 'object' && item !== null && 'field' in item && typeof item.field === 'string'
        ? [snakeToCamel(item.field)]
        : [],
    ),
  );
}

/**
 * Message of a one-off action whose request skips the global toast, so the screen toasts it. A
 * dropped connection says so, like the global toast would; anything else reads its code or status.
 */
export function actionErrorMessage(error: unknown, i18n: I18nPort): string {
  return isConnectionFailure(error) ? i18n.t('errors.connection') : userErrorMessage(error, i18n);
}

/** Reasons the backend answers in `code` (and as the `type` slug) when a name is taken (409). */
export type NameConflict =
  'COURSE_BASE_NAME_TAKEN' | 'COURSE_BASE_SHORT_NAME_TAKEN' | 'COURSE_COHORT_NAME_TAKEN';

const NAME_CONFLICTS: readonly NameConflict[] = [
  'COURSE_BASE_NAME_TAKEN',
  'COURSE_BASE_SHORT_NAME_TAKEN',
  'COURSE_COHORT_NAME_TAKEN',
];

/**
 * Detail sent by the backend, or the fallback. Only for matching services that do not send a
 * specific `code` yet: never show it, it can carry technical ids.
 */
export function errorDetail(error: unknown, fallback: string): string {
  const body = errorBody(error);
  const detail = body?.['detail'] ?? body?.['message'];
  return typeof detail === 'string' && detail.trim() ? detail : fallback;
}

/**
 * Which name the backend reported as taken. Reads the stable reason (the `type` slug or `code`),
 * never the detail text, so a change of wording on the backend does not break it.
 */
export function nameConflictOf(error: unknown): NameConflict | null {
  const body = errorBody(error);
  const type = body?.['type'];
  const fromType =
    typeof type === 'string' ? type.split('/').pop()?.toUpperCase().replace(/-/g, '_') : undefined;
  const code = body?.['code'];
  return NAME_CONFLICTS.find(conflict => conflict === fromType || conflict === code) ?? null;
}
