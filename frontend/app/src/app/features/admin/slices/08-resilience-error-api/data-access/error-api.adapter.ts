import { HttpErrorResponse } from '@angular/common/http';

import { I18nPort } from '../../../../../core/i18n';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { backofficeErrorStatus, backofficeErrorText } from './backoffice-error-text';
import { ErrorApi } from './error-api.model';

/** Status kept for a failure that never got an answer from a server, e.g. an exception in the page. */
const CLIENT_FAILURE_STATUS = 500;

/**
 * Type guard to determine if an unknown value satisfies the `ErrorApi` structure.
 */
export function isErrorApi(value: unknown): value is ErrorApi {
  if (typeof value !== 'object' || value === null) {
    return false;
  }

  const candidate = value as Record<string, unknown>;
  return (
    typeof candidate['timestamp'] === 'string' &&
    typeof candidate['status'] === 'number' &&
    Number.isFinite(candidate['status']) &&
    typeof candidate['error'] === 'string' &&
    typeof candidate['message'] === 'string'
  );
}

/**
 * Adapts an unknown error into the `ErrorApi` the Backoffice screens show.
 *
 * `error` and `message` are always a title and a message written for the user, in the language
 * they picked (see `backofficeErrorText`): never the server's own text, its HTTP status phrase
 * ("Bad Request"), an HTML error page or Angular's diagnostics with the request URL. Only the
 * status and the moment of the failure are taken from the answer.
 *
 * @param error an `ApiError`, an `HttpErrorResponse`, an `ErrorApi` body, an `Error` or anything else
 * @param i18n the translation layer
 */
export function toErrorApi(error: unknown, i18n: I18nPort): ErrorApi {
  const { title, message } = backofficeErrorText(error, i18n);
  return {
    timestamp: timestampOf(error) ?? new Date().toISOString(),
    status: statusOf(error),
    error: title,
    message,
  };
}

function statusOf(error: unknown): number {
  if (isErrorApi(error)) {
    return error.status;
  }
  return backofficeErrorStatus(error) ?? CLIENT_FAILURE_STATUS;
}

/** When the server says the failure happened, if it says it. */
function timestampOf(error: unknown): string | null {
  const body =
    error instanceof ApiError
      ? error.problem
      : error instanceof HttpErrorResponse
        ? (error.error as unknown)
        : error;
  if (typeof body !== 'object' || body === null) {
    return null;
  }
  const timestamp = (body as Record<string, unknown>)['timestamp'];
  return typeof timestamp === 'string' && timestamp !== '' ? timestamp : null;
}
