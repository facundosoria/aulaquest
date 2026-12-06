import { ErrorApi } from './error-api.model';

/**
 * Fixed timestamp so fixture payloads stay deterministic across test runs.
 */
export const FIXTURE_ERROR_TIMESTAMP = '2026-01-01T00:00:00Z';

const HTTP_STATUS_TEXT: Readonly<Record<number, string>> = {
  400: 'Bad Request',
  403: 'Forbidden',
  404: 'Not Found',
  409: 'Conflict',
  422: 'Unprocessable Entity',
  500: 'Internal Server Error',
  503: 'Service Unavailable',
};

/**
 * Returns the standard HTTP reason phrase the Backoffice sends as `ErrorApi.error`.
 */
export function statusTextFor(status: number): string {
  return HTTP_STATUS_TEXT[status] ?? 'Unknown Status';
}

/**
 * Builds a Backoffice `ErrorApi` payload for the given HTTP status.
 */
export function createErrorApiFixture(status: number, message: string): ErrorApi {
  return {
    timestamp: FIXTURE_ERROR_TIMESTAMP,
    status,
    error: statusTextFor(status),
    message,
  };
}

/**
 * Test-only Backoffice error payloads. Not exported from the slice barrel.
 */
export const ERROR_API_FIXTURES = {
  badRequest: createErrorApiFixture(400, 'Parameter value is outside the allowed range.'),
  forbidden: createErrorApiFixture(403, 'You do not have permission to perform this action.'),
  notFound: createErrorApiFixture(404, 'The requested parameter does not exist.'),
  conflict: createErrorApiFixture(
    409,
    'The parameter was modified by another administrator. Reload it and try again.',
  ),
  unprocessableEntity: createErrorApiFixture(422, 'The request payload failed validation.'),
  internalServerError: createErrorApiFixture(
    500,
    'Unexpected error while processing the administration request.',
  ),
  serviceUnavailable: createErrorApiFixture(
    503,
    'The administration service is temporarily unavailable.',
  ),
} as const satisfies Record<string, ErrorApi>;
