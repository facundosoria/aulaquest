import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { HttpErrorResponse } from '@angular/common/http';

import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../core/models/problem-details.model';
import {
  AUCTION_ERROR_CODES,
  isStudentExcludedError,
  isBidAttemptInProgressError,
  CHEST_ERROR_CODES,
  CHEST_ERROR_KEYS,
  CHEST_ERROR_SLUGS,
  chestErrorMessage,
  extractMarketCode,
  extractMarketSlug,
  isCourseClosedError,
  isMarketCodeError,
  isMarketForbidden,
  isMarketNotFound,
  marketErrorMessage,
  marketProblemOf,
} from './market-api-error';

/** Builds the ApiError that authInterceptor throws for a tpi-market problem+json response. */
function apiError(
  slug: string,
  status: number,
  detail: string,
  errors?: { field: string; message: string; code?: unknown }[],
  code?: string,
): ApiError {
  const problem = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: 'Error',
    status,
    detail,
    instance: '/api/market/courses/COURSE_PROG4_2026/catalog/manage',
    requestId: 'request-1',
    code,
    errors,
  } as ProblemDetails;
  return new ApiError(problem, problemTypeSlug(problem));
}

const i18n = spanishI18n();

describe('marketProblemOf', () => {
  it('reads status, detail and field errors from the ApiError thrown by authInterceptor', () => {
    const problem = marketProblemOf(
      apiError('validation-error', 400, 'La solicitud contiene campos inválidos.', [
        { field: 'configuration.multiplier', message: 'debe ser al menos 1.10' },
      ]),
    );

    expect(problem).toEqual({
      status: 400,
      detail: 'La solicitud contiene campos inválidos.',
      errors: [{ field: 'configuration.multiplier', message: 'debe ser al menos 1.10' }],
    });
  });

  it('keeps the code of a field error when tpi-market sends one', () => {
    const problem = marketProblemOf(
      apiError('validation-error', 400, 'La solicitud contiene campos inválidos.', [
        {
          field: 'closesAt',
          message: 'debe ser una fecha futura',
          code: 'VALIDATION_INVALID_VALUE',
        },
        { field: 'title', message: 'no debe estar vacío', code: 42 },
      ]),
    );

    expect(problem?.errors).toEqual([
      { field: 'closesAt', message: 'debe ser una fecha futura', code: 'VALIDATION_INVALID_VALUE' },
      { field: 'title', message: 'no debe estar vacío' },
    ]);
  });

  it('returns no field errors when the ApiError has none', () => {
    const problem = marketProblemOf(apiError('catalog-offer-not-found', 404, 'No existe'));

    expect(problem?.status).toBe(404);
    expect(problem?.errors).toEqual([]);
  });

  it('reads the status of a response that is not problem+json', () => {
    const problem = marketProblemOf(
      new HttpErrorResponse({ status: 504, error: 'Gateway Timeout' }),
    );

    expect(problem).toEqual({ status: 504, detail: undefined, errors: [] });
  });

  it('looks the problem up in the cause when the error comes wrapped', () => {
    const wrapped = Object.assign(new Error('wrapped'), {
      cause: apiError('student-not-enrolled', 403, 'No cursás la materia'),
    });

    expect(marketProblemOf(wrapped)?.status).toBe(403);
  });

  it('returns undefined for an error that carries no HTTP information', () => {
    expect(marketProblemOf(new Error('boom'))).toBeUndefined();
    expect(marketProblemOf(null)).toBeUndefined();
    expect(marketProblemOf('boom')).toBeUndefined();
  });
});

describe('isMarketForbidden', () => {
  it('is true for the Gateway access-denied and Mercado professor-not-assigned slugs', () => {
    expect(isMarketForbidden(apiError('access-denied', 403, 'No tenés permisos'))).toBe(true);
    expect(isMarketForbidden(apiError('professor-not-assigned', 403, 'No estás asignado'))).toBe(
      true,
    );
  });

  it('is false for a closed course (handled separately)', () => {
    expect(isMarketForbidden(apiError('course-closed', 403, 'El curso cerró'))).toBe(false);
  });

  it('falls back to status 403 for an error without a known slug', () => {
    const raw = new HttpErrorResponse({ status: 403 });
    expect(isMarketForbidden(raw)).toBe(true);
  });

  it('is false for non-403 statuses', () => {
    expect(isMarketForbidden(apiError('catalog-offer-not-found', 404, 'No existe'))).toBe(false);
    expect(isMarketForbidden(new HttpErrorResponse({ status: 500 }))).toBe(false);
  });

  it('is false when there is no HTTP information', () => {
    expect(isMarketForbidden(new Error('boom'))).toBe(false);
  });
});

describe('isMarketNotFound', () => {
  it('is true for a 404, with or without a problem body', () => {
    expect(isMarketNotFound(apiError('catalog-offer-not-found', 404, 'No existe'))).toBe(true);
    expect(isMarketNotFound(new HttpErrorResponse({ status: 404 }))).toBe(true);
  });

  it('is false for any other failure', () => {
    expect(isMarketNotFound(apiError('access-denied', 403, 'No tenés permisos'))).toBe(false);
    expect(isMarketNotFound(new HttpErrorResponse({ status: 500 }))).toBe(false);
    expect(isMarketNotFound(new Error('boom'))).toBe(false);
  });
});

describe('isCourseClosedError', () => {
  it('is true for the course-closed slug', () => {
    expect(isCourseClosedError(apiError('course-closed', 403, 'El curso cerró'))).toBe(true);
  });

  it('is false for other 403s', () => {
    expect(isCourseClosedError(apiError('access-denied', 403, 'No tenés permisos'))).toBe(false);
  });
});

describe('marketErrorMessage', () => {
  it('returns detail when there is one without technical IDs', () => {
    expect(
      marketErrorMessage(
        i18n,
        apiError('custom-error', 400, 'El precio debe ser un número entero positivo.'),
        'fallback',
      ),
    ).toBe('El precio debe ser un número entero positivo.');
  });

  it('replaces detail with fallback when it contains technical UUIDs or IDs', () => {
    expect(
      marketErrorMessage(
        i18n,
        apiError('error', 400, 'Error en entidad con id 12345'),
        'Mensaje amigable',
      ),
    ).toBe('Mensaje amigable');

    expect(
      marketErrorMessage(
        i18n,
        apiError('error', 400, 'Fallo en 598b00cf-d186-422b-b1c6-3cee1e1a41c2'),
        'Mensaje amigable',
      ),
    ).toBe('Mensaje amigable');
  });

  it('returns connection error message when status is 0', () => {
    expect(marketErrorMessage(i18n, new HttpErrorResponse({ status: 0 }), 'fallback')).toBe(
      i18n.t('marketplace.errors.market.connect'),
    );
  });

  it('returns status message when status is known but no detail is provided', () => {
    expect(marketErrorMessage(i18n, new HttpErrorResponse({ status: 500 }), 'fallback')).toBe(
      i18n.t('marketplace.errors.market.status', { status: 500 }),
    );
  });

  it('returns defaultMessage when error is unknown', () => {
    expect(marketErrorMessage(i18n, new Error('boom'), 'No pudimos cargar.')).toBe(
      'No pudimos cargar.',
    );
    expect(marketErrorMessage(i18n, undefined, 'No pudimos cargar.')).toBe('No pudimos cargar.');
  });
});

describe('malformed market field errors', () => {
  it('filters invalid entries rather than crashing error rendering', () => {
    const error = new HttpErrorResponse({
      status: 400,
      error: {
        detail: 'Check the form',
        errors: [
          null,
          'invalid',
          { field: 'offerId', message: 'Required' },
          { field: 12, message: 'Invalid' },
        ],
      },
    });
    expect(marketProblemOf(error)?.errors).toEqual([{ field: 'offerId', message: 'Required' }]);
  });
});

describe('extractMarketSlug and extractMarketCode', () => {
  it('extracts slug from ApiError', () => {
    const error = apiError('goal-already-funded', 400, 'Meta completada');
    expect(extractMarketSlug(error)).toBe('goal-already-funded');
  });

  it('extracts slug from HttpErrorResponse with problem json', () => {
    const error = new HttpErrorResponse({
      status: 400,
      error: {
        type: 'https://tpi.utn.frc/errors/goal-duration-exceeded',
        detail: 'Exceeded',
      },
    });
    expect(extractMarketSlug(error)).toBe('goal-duration-exceeded');
  });

  it('extracts slug from wrapped error with cause', () => {
    const wrapped = Object.assign(new Error('wrapper'), {
      cause: apiError('contribution-below-minimum', 400, 'Monto insuficiente'),
    });
    expect(extractMarketSlug(wrapped)).toBe('contribution-below-minimum');
  });

  it('extracts code from ApiError', () => {
    const error = apiError('error', 422, 'Limit', undefined, CHECH_CODES_FIXTURE.LIMIT);
    expect(extractMarketCode(error)).toBe(CHECH_CODES_FIXTURE.LIMIT);
  });

  it('extracts code from HttpErrorResponse body code or error', () => {
    const errorWithCode = new HttpErrorResponse({
      status: 409,
      error: { code: CHEST_ERROR_CODES.VERSION_CONFLICT },
    });
    expect(extractMarketCode(errorWithCode)).toBe(CHEST_ERROR_CODES.VERSION_CONFLICT);

    const errorWithError = new HttpErrorResponse({
      status: 409,
      error: { error: CHEST_ERROR_CODES.STATE_CONFLICT },
    });
    expect(extractMarketCode(errorWithError)).toBe(CHEST_ERROR_CODES.STATE_CONFLICT);
  });
});

const CHECH_CODES_FIXTURE = {
  LIMIT: CHEST_ERROR_CODES.LIMIT_REACHED,
};

describe('chest error mapping (US-12002, US-12003, US-12004)', () => {
  it('translates chest errors by code in chestErrorMessage only', () => {
    const limitError = apiError('any-slug', 422, '', undefined, CHEST_ERROR_CODES.LIMIT_REACHED);
    expect(chestErrorMessage(i18n, limitError)).toBe(i18n.t(CHEST_ERROR_KEYS.LIMIT_REACHED));
    expect(marketErrorMessage(i18n, limitError, 'fallback')).not.toBe(
      i18n.t(CHEST_ERROR_KEYS.LIMIT_REACHED),
    );

    const versionError = apiError('any', 409, '', undefined, CHEST_ERROR_CODES.VERSION_CONFLICT);
    expect(chestErrorMessage(i18n, versionError)).toBe(i18n.t(CHEST_ERROR_KEYS.VERSION_CONFLICT));

    const stateError = apiError('any', 409, '', undefined, CHEST_ERROR_CODES.STATE_CONFLICT);
    expect(chestErrorMessage(i18n, stateError)).toBe(i18n.t(CHEST_ERROR_KEYS.STATE_CONFLICT));

    const notFoundError = apiError('any', 404, '', undefined, CHEST_ERROR_CODES.NOT_FOUND);
    expect(chestErrorMessage(i18n, notFoundError)).toBe(i18n.t(CHEST_ERROR_KEYS.NOT_FOUND));

    const fundsError = apiError('any', 422, '', undefined, CHEST_ERROR_CODES.INSUFFICIENT_FUNDS);
    expect(chestErrorMessage(i18n, fundsError)).toBe(i18n.t(CHEST_ERROR_KEYS.INSUFFICIENT_FUNDS));
  });

  it('translates chest errors by slug in chestErrorMessage only', () => {
    const limitSlug = apiError(CHEST_ERROR_SLUGS.LIMIT_REACHED, 422, '');
    expect(chestErrorMessage(i18n, limitSlug)).toBe(i18n.t(CHEST_ERROR_KEYS.LIMIT_REACHED));
    // The shared market message stays generic: other market screens also see insufficient-funds
    expect(
      marketErrorMessage(i18n, apiError(CHEST_ERROR_SLUGS.INSUFFICIENT_FUNDS, 422, ''), 'fallback'),
    ).not.toBe(i18n.t(CHEST_ERROR_KEYS.INSUFFICIENT_FUNDS));

    const versionSlug = apiError(CHEST_ERROR_SLUGS.VERSION_CONFLICT, 409, '');
    expect(chestErrorMessage(i18n, versionSlug)).toBe(i18n.t(CHEST_ERROR_KEYS.VERSION_CONFLICT));

    const stateSlug = apiError(CHEST_ERROR_SLUGS.STATE_CONFLICT, 409, '');
    expect(chestErrorMessage(i18n, stateSlug)).toBe(i18n.t(CHEST_ERROR_KEYS.STATE_CONFLICT));

    const notFoundSlug = apiError(CHEST_ERROR_SLUGS.NOT_FOUND, 404, '');
    expect(chestErrorMessage(i18n, notFoundSlug)).toBe(i18n.t(CHEST_ERROR_KEYS.NOT_FOUND));

    const fundsSlug = apiError(CHEST_ERROR_SLUGS.INSUFFICIENT_FUNDS, 422, '');
    expect(chestErrorMessage(i18n, fundsSlug)).toBe(i18n.t(CHEST_ERROR_KEYS.INSUFFICIENT_FUNDS));
  });
});

describe('marketErrorMessage for goals', () => {
  it('translates goal-specific error slugs', () => {
    expect(marketErrorMessage(i18n, apiError('goal-already-funded', 400, ''), 'fallback')).toBe(
      'La meta colectiva ya alcanzó su objetivo de recaudación.',
    );

    expect(marketErrorMessage(i18n, apiError('goal-duration-exceeded', 400, ''), 'fallback')).toBe(
      'La fecha límite supera la duración máxima permitida (2 meses).',
    );

    expect(
      marketErrorMessage(i18n, apiError('reward-item-type-not-allowed', 400, ''), 'fallback'),
    ).toBe('Solo se permiten ítems tipo escudo o potenciador por intentos.');
  });
});

describe('isStudentExcludedError', () => {
  it('returns true for ApiError with MARKET_AUCTION_BID_STUDENT_EXCLUDED and 403', () => {
    const error = apiError(
      'access-denied',
      403,
      'No podés ofertar en esta subasta.',
      [],
      AUCTION_ERROR_CODES.STUDENT_EXCLUDED,
    );
    expect(isStudentExcludedError(error)).toBe(true);
  });

  it('returns true for HttpErrorResponse with 403 and code in body', () => {
    const error = new HttpErrorResponse({
      status: 403,
      error: { code: 'MARKET_AUCTION_BID_STUDENT_EXCLUDED' },
    });
    expect(isStudentExcludedError(error)).toBe(true);
  });

  it('returns true for raw error object with excluded code', () => {
    expect(isStudentExcludedError({ code: 'MARKET_AUCTION_BID_STUDENT_EXCLUDED' })).toBe(true);
  });

  it('returns false for 403 with different code or without code', () => {
    const otherCode = new HttpErrorResponse({
      status: 403,
      error: { code: 'NOT_ENROLLED' },
    });
    expect(isStudentExcludedError(otherCode)).toBe(false);

    const noCode = new HttpErrorResponse({ status: 403 });
    expect(isStudentExcludedError(noCode)).toBe(false);
  });

  it('returns false for non-403 status even with matching code', () => {
    const error500 = new HttpErrorResponse({
      status: 500,
      error: { code: 'MARKET_AUCTION_BID_STUDENT_EXCLUDED' },
    });
    expect(isStudentExcludedError(error500)).toBe(false);
  });

  it('returns false for non-error or null', () => {
    expect(isStudentExcludedError(null)).toBe(false);
    expect(isStudentExcludedError(undefined)).toBe(false);
  });
});

describe('isBidAttemptInProgressError', () => {
  it('returns true for an ApiError with the attempt-in-progress code and 409', () => {
    const error = apiError(
      'conflict',
      409,
      'Another attempt is running.',
      [],
      AUCTION_ERROR_CODES.ATTEMPT_IN_PROGRESS,
    );
    expect(isBidAttemptInProgressError(error)).toBe(true);
  });

  it('returns true for an HttpErrorResponse with 409 and the code in the body', () => {
    const error = new HttpErrorResponse({
      status: 409,
      error: { code: 'MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS' },
    });
    expect(isBidAttemptInProgressError(error)).toBe(true);
  });

  it('returns true for a raw error object with the code and no status', () => {
    expect(isBidAttemptInProgressError({ code: 'MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS' })).toBe(
      true,
    );
  });

  it('returns false for another code, another status or no error', () => {
    expect(
      isBidAttemptInProgressError(
        new HttpErrorResponse({ status: 409, error: { code: 'MARKET_AUCTION_VERSION_CONFLICT' } }),
      ),
    ).toBe(false);
    expect(
      isBidAttemptInProgressError(
        new HttpErrorResponse({
          status: 403,
          error: { code: 'MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS' },
        }),
      ),
    ).toBe(false);
    expect(isBidAttemptInProgressError({ code: 'OTHER' })).toBe(false);
    expect(isBidAttemptInProgressError(null)).toBe(false);
  });
});

describe('isMarketCodeError', () => {
  it('matches the code under the expected status, or with no status at all', () => {
    const conflict = new HttpErrorResponse({ status: 409, error: { code: 'MARKET_X' } });
    expect(isMarketCodeError(conflict, 'MARKET_X', 409)).toBe(true);
    expect(isMarketCodeError({ code: 'MARKET_X' }, 'MARKET_X', 409)).toBe(true);
  });

  it('rejects another code, another status or no error', () => {
    const conflict = new HttpErrorResponse({ status: 409, error: { code: 'MARKET_X' } });
    expect(isMarketCodeError(conflict, 'MARKET_Y', 409)).toBe(false);
    expect(isMarketCodeError(conflict, 'MARKET_X', 403)).toBe(false);
    expect(isMarketCodeError(null, 'MARKET_X', 409)).toBe(false);
  });
});
