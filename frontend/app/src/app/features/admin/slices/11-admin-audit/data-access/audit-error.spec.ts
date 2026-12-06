import { HttpErrorResponse } from '@angular/common/http';

import { ApiError } from '../../../../../core/models/problem-details.model';
import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { describeAuditError as describe_, describeUsersAuditError } from './audit-error';

const describeAuditError = (error: unknown): ReturnType<typeof describe_> =>
  describe_(error, spanishI18n());

function backendError(status: number, message: string): HttpErrorResponse {
  return new HttpErrorResponse({
    status,
    error: { timestamp: '2026-09-27T20:00:00Z', status, error: 'Error', message },
  });
}

/** The same failure as the auth interceptor hands it to the screen. */
function problemError(status: number, detail: string): ApiError {
  return new ApiError(
    {
      type: 'about:blank',
      title: 'Bad Request',
      status,
      detail,
      instance: '/api/backoffice/audit',
      requestId: '',
      code: 'VALIDATION_ERROR',
      params: {},
      errors: [{ field: 'limit', code: 'VALIDATION_OUT_OF_RANGE', params: { min: 1, max: 100 } }],
    },
    'validation',
  );
}

describe('describeAuditError', () => {
  it('describeAuditError_400_asksToReviewFiltersWithoutTheBackendText', () => {
    // GIVEN
    const error = backendError(400, 'limit must be between 1 and 100');

    // WHEN
    const view = describeAuditError(error);

    // THEN
    expect(view).toEqual({
      message:
        'Algún filtro de la búsqueda no es válido. Revisá las fechas y los demás filtros, y volvé a buscar.',
      retryable: false,
    });
  });

  it('describeAuditError_400FromTheAuthInterceptor_readsItsStatusAndHidesItsDetail', () => {
    // GIVEN: what the screen really receives, an ApiError over the problem body
    const error = problemError(400, 'limit must be between 1 and 100');

    // WHEN
    const view = describeAuditError(error);

    // THEN
    expect(view.message).toContain('Algún filtro de la búsqueda no es válido');
    expect(JSON.stringify(view)).not.toContain('limit must be');
  });

  it('describeAuditError_401_reportsInvalidSessionWithoutRetry', () => {
    // GIVEN
    const error = backendError(401, 'Missing or invalid credentials');

    // WHEN
    const view = describeAuditError(error);

    // THEN
    expect(view.message).toBe('Tu sesión no es válida. Volvé a iniciar sesión.');
    expect(view.retryable).toBe(false);
  });

  it('describeAuditError_403_reportsMissingPermissionWithoutRetry', () => {
    // GIVEN
    const error = backendError(403, 'Access denied: insufficient permissions');

    // WHEN
    const view = describeAuditError(error);

    // THEN
    expect(view).toEqual({
      message: 'No tenés permisos para ver la auditoría administrativa.',
      retryable: false,
    });
  });

  it('describeAuditError_404_saysAuditIsNotAvailableHereWithoutRetry', () => {
    // GIVEN the Backoffice answers 404 when the request carries no organization
    const error = backendError(404, 'Organization not found');

    // WHEN
    const view = describeAuditError(error);

    // THEN the text comes from the dictionary, never from the backend
    expect(view).toEqual({
      message: 'La auditoría no está disponible en este contexto. Abrila desde una organización.',
      retryable: false,
    });
    expect(view.message).not.toContain('Organization not found');
  });

  it('describeAuditError_502_explainsBackofficeFailureWithRetryAndNoGatewayText', () => {
    // GIVEN
    const error = backendError(502, 'Bad Gateway');

    // WHEN
    const view = describeAuditError(error);

    // THEN
    expect(view).toEqual({
      message:
        'El Backoffice no pudo devolver el historial de auditoría a tiempo. Reintentá en unos instantes.',
      retryable: true,
    });
  });

  it('describeAuditError_503_reportsUnavailableBackofficeWithRetry', () => {
    // GIVEN
    const error = backendError(503, 'Service Unavailable');

    // WHEN
    const view = describeAuditError(error);

    // THEN
    expect(view.message).toBe('El Backoffice no está disponible. Reintentá en unos minutos.');
    expect(view.retryable).toBe(true);
  });

  it('describeAuditError_networkFailure_asksToCheckTheConnection', () => {
    // GIVEN
    const error = new HttpErrorResponse({ status: 0, statusText: 'Unknown Error' });

    // WHEN
    const view = describeAuditError(error);

    // THEN
    expect(view).toEqual({
      message:
        'No pudimos conectarnos con el Backoffice. Revisá tu conexión a internet y reintentá.',
      retryable: true,
    });
  });

  it('describeAuditError_unexpectedStatus_showsAGenericMessageAndNeverTheBackendText', () => {
    // GIVEN
    const error = backendError(500, 'An internal server error occurred');

    // WHEN
    const view = describeAuditError(error);

    // THEN
    expect(view).toEqual({
      message:
        'No se pudo cargar la auditoría administrativa. Reintentá en unos instantes; si sigue pasando, avisá al equipo de Backoffice.',
      retryable: true,
    });
  });

  it('describeAuditError_exceptionInThePage_showsTheGenericMessageAndNeverItsText', () => {
    // GIVEN
    const error = new TypeError('Cannot read properties of undefined');

    // WHEN
    const view = describeAuditError(error);

    // THEN
    expect(view.message).toContain('No se pudo cargar la auditoría administrativa');
    expect(JSON.stringify(view)).not.toContain('Cannot read');
  });
});

describe('describeAuditError in English', () => {
  it('words the not-found failure in English from the dictionary', () => {
    const view = describe_(backendError(404, 'Not Found'), englishI18n());

    expect(view.message).toBe(
      'Audit is not available in this context. Open it from inside an organization.',
    );
  });

  it('words the failure in English and keeps hiding the backend text', () => {
    const view = describe_(backendError(403, 'Access denied for user 42'), englishI18n());

    expect(view.message).toBe('You do not have permission to see the administrative audit.');
    expect(view.message).not.toContain('42');
  });
});

describe('describeUsersAuditError', () => {
  const describeUsers = (error: unknown): ReturnType<typeof describeUsersAuditError> =>
    describeUsersAuditError(error, spanishI18n());

  it('describeUsersAuditError_eachStatus_wordsItForTheUsersServiceAndSaysIfItCanRetry', () => {
    // GIVEN every failure the users history can have, with the text the service would send
    const cases: [HttpErrorResponse, string, boolean][] = [
      [
        backendError(400, 'invalid entity'),
        'Algún filtro del historial de usuarios y accesos no es válido. Revisá las fechas y los demás filtros, y volvé a buscar.',
        false,
      ],
      [backendError(401, 'Unauthorized'), 'Tu sesión no es válida. Volvé a iniciar sesión.', false],
      [
        backendError(403, 'Forbidden'),
        'No tenés permisos para ver el historial de usuarios y accesos de tu organización.',
        false,
      ],
      [
        backendError(404, 'Not Found'),
        'El historial de usuarios y accesos no está disponible en este contexto. Abrilo desde una organización.',
        false,
      ],
      [
        new HttpErrorResponse({ status: 0, statusText: 'Unknown Error' }),
        'No pudimos conectarnos con el servicio de usuarios. Revisá tu conexión a internet y reintentá.',
        true,
      ],
      [
        backendError(503, 'Service Unavailable'),
        'El servicio de usuarios no está disponible. Reintentá en unos minutos.',
        true,
      ],
      [
        backendError(502, 'Bad Gateway'),
        'El servicio de usuarios no pudo devolver el historial a tiempo. Reintentá en unos instantes.',
        true,
      ],
      [
        backendError(500, 'An internal server error occurred'),
        'No se pudo cargar el historial de usuarios y accesos. Reintentá en unos instantes; si sigue pasando, avisá al equipo de usuarios.',
        true,
      ],
    ];

    // WHEN / THEN
    for (const [error, message, retryable] of cases) {
      expect(describeUsers(error)).toEqual({ message, retryable });
    }
  });

  it('describeUsersAuditError_anyStatus_neverMentionsTheBackofficeNorTheBackendText', () => {
    // GIVEN
    const error = backendError(503, 'users-service pool exhausted');

    // WHEN
    const view = describeUsers(error);

    // THEN
    expect(view.message).not.toContain('Backoffice');
    expect(view.message).not.toContain('pool exhausted');
  });

  it('describeUsersAuditError_inEnglish_wordsItForTheUsersService', () => {
    const view = describeUsersAuditError(backendError(503, 'Unavailable'), englishI18n());

    expect(view.message).toBe('The users service is not available. Try again in a few minutes.');
    expect(view.retryable).toBe(true);
  });

  it('describeAuditError_stillSpeaksOfTheBackoffice', () => {
    // GIVEN the same failure for the two screens
    const error = backendError(503, 'Service Unavailable');

    // WHEN / THEN the parameters tab keeps its wording
    expect(describeAuditError(error).message).toBe(
      'El Backoffice no está disponible. Reintentá en unos minutos.',
    );
    expect(describeUsers(error).message).not.toBe(describeAuditError(error).message);
  });
});
