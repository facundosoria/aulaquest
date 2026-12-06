import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { HttpErrorResponse } from '@angular/common/http';

import { TimeoutError } from 'rxjs';

import { describe, expect, it } from 'vitest';

import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../core/models/problem-details.model';

import { ENROLLMENT_NOTICE_KEYS } from './enrollment-notice.models';
import {
  CANCEL_ERROR_KEYS,
  PURCHASE_ERROR_KEYS,
  cancelOrderErrorMessage,
  isOrderNotCancellableError,
  purchaseErrorMessage,
  purchaseFailureDetails,
  shouldReuseIdempotencyKey,
} from './orders.errors';

/** Builds the ApiError that authInterceptor throws for a tpi-market problem+json response. */
function apiError(
  slug: string,
  status: number,
  detail = '',
  extra?: { code?: string; params?: Record<string, unknown> },
): ApiError {
  const problem: ProblemDetails & { code?: string; params?: Record<string, unknown> } = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: 'Error',
    status,
    detail,
    instance: '/api/market/courses/course-1/orders',
    requestId: 'request-1',
    ...extra,
  };
  return new ApiError(problem, problemTypeSlug(problem));
}

/** Real tpi-market details: they name internal ids and must never reach the student. */
const INACTIVE_DETAIL = "La oferta con id '7' no está publicada actualmente.";
const OUT_OF_STOCK_DETAIL = "La oferta con id '7' no tiene stock disponible.";
const NOT_FOUND_DETAIL = "La oferta con id '7' no existe en el curso 'course-1'.";

/** A failure that never became an ApiError (no response, or a body that is not problem+json). */
function httpError(status: number): HttpErrorResponse {
  return new HttpErrorResponse({ status, statusText: 'Error' });
}

const i18n = spanishI18n();

describe('purchaseErrorMessage', () => {
  it('reports a connection problem when the request never reached the server (status 0)', () => {
    expect(purchaseErrorMessage(i18n, httpError(0))).toBe(i18n.t(PURCHASE_ERROR_KEYS.CONNECTION));
  });

  it('reports a connection problem when tpi-market did not answer in time', () => {
    expect(purchaseErrorMessage(i18n, new TimeoutError())).toBe(
      i18n.t(PURCHASE_ERROR_KEYS.CONNECTION),
    );
  });

  it('reports a connection problem for a server error without problem details', () => {
    expect(purchaseErrorMessage(i18n, httpError(502))).toBe(i18n.t(PURCHASE_ERROR_KEYS.CONNECTION));
  });

  it('reports a connection problem when Mercado is unavailable or fails unexpectedly', () => {
    expect(purchaseErrorMessage(i18n, apiError('service-unavailable', 503))).toBe(
      i18n.t(PURCHASE_ERROR_KEYS.CONNECTION),
    );
    expect(purchaseErrorMessage(i18n, apiError('unexpected-error', 500))).toBe(
      i18n.t(PURCHASE_ERROR_KEYS.CONNECTION),
    );
  });

  it('reuses the enrollment notice copy when the student is not enrolled', () => {
    expect(purchaseErrorMessage(i18n, apiError('student-not-enrolled', 403))).toBe(
      i18n.t(ENROLLMENT_NOTICE_KEYS.NOT_ENROLLED_DESCRIPTION),
    );
  });

  it('reuses the enrollment notice copy when the enrollment could not be verified', () => {
    expect(purchaseErrorMessage(i18n, apiError('course-service-unavailable', 503))).toBe(
      i18n.t(ENROLLMENT_NOTICE_KEYS.UNAVAILABLE_DESCRIPTION),
    );
  });

  it('does not mistake a role-based access-denied 403 for a missing enrollment', () => {
    expect(purchaseErrorMessage(i18n, apiError('access-denied', 403))).toBe(
      i18n.t(PURCHASE_ERROR_KEYS.ROLE_NOT_ALLOWED),
    );
  });

  it('explains that the offer is gone without echoing the backend detail and its ids', () => {
    const error = apiError('catalog-offer-not-found', 404, NOT_FOUND_DETAIL);

    expect(purchaseErrorMessage(i18n, error)).toBe(i18n.t(PURCHASE_ERROR_KEYS.OFFER_GONE));
    expect(purchaseErrorMessage(i18n, error)).not.toContain("'7'");
  });

  it('explains that the offer is no longer published without echoing the backend detail', () => {
    const message = purchaseErrorMessage(
      i18n,
      apiError('catalog-offer-inactive', 409, INACTIVE_DETAIL),
    );

    expect(message).toBe(i18n.t(PURCHASE_ERROR_KEYS.OFFER_INACTIVE));
    expect(message).not.toContain("'7'");
  });

  it('explains that the offer ran out of stock without echoing the backend detail', () => {
    const message = purchaseErrorMessage(
      i18n,
      apiError('catalog-offer-out-of-stock', 409, OUT_OF_STOCK_DETAIL),
    );

    expect(message).toBe(i18n.t(PURCHASE_ERROR_KEYS.OUT_OF_STOCK));
    expect(message).not.toContain("'7'");
  });

  it('explains that the course is over without echoing the backend detail', () => {
    const message = purchaseErrorMessage(
      i18n,
      apiError('course-closed', 403, "El curso 'course-1' está cerrado: no admite compras."),
    );

    expect(message).toBe(i18n.t(PURCHASE_ERROR_KEYS.COURSE_CLOSED));
    expect(message).not.toContain('course-1');
  });

  it('explains that the offer expired when tpi-market answers catalog-offer-expired', () => {
    const message = purchaseErrorMessage(
      i18n,
      apiError('catalog-offer-expired', 409, 'La oferta ha expirado.'),
    );

    expect(message).toBe(i18n.t(PURCHASE_ERROR_KEYS.OFFER_EXPIRED));
  });

  it('explains an idempotency key conflict with its own specific message', () => {
    expect(
      purchaseErrorMessage(i18n, apiError('idempotency-key-conflict', 409, 'Clave usada.')),
    ).toBe(i18n.t(PURCHASE_ERROR_KEYS.IDEMPOTENCY_CONFLICT));
  });

  it('explains the life cap with maximum lives when MARKET_LIFE_CAP_REACHED carries maxLives param', () => {
    const error = apiError('life-cap-reached', 422, 'Cap reached', {
      code: 'MARKET_LIFE_CAP_REACHED',
      params: { maxLives: 5, requestedLives: 1, purchasableLives: 0 },
    });

    expect(purchaseErrorMessage(i18n, error)).toBe(
      i18n.t(PURCHASE_ERROR_KEYS.LIFE_CAP_REACHED_MAX, { maxLives: 5 }),
    );
  });

  it('explains the life cap without maximum lives when params are missing', () => {
    const error = apiError('life-cap-reached', 422, 'Cap reached', {
      code: 'MARKET_LIFE_CAP_REACHED',
    });

    expect(purchaseErrorMessage(i18n, error)).toBe(i18n.t(PURCHASE_ERROR_KEYS.LIFE_CAP_REACHED));
  });

  it('falls back to the slug life-cap-reached when code is absent', () => {
    const error = apiError('life-cap-reached', 422, 'Cap reached', {
      params: { maxLives: 3 },
    });

    expect(purchaseErrorMessage(i18n, error)).toBe(
      i18n.t(PURCHASE_ERROR_KEYS.LIFE_CAP_REACHED_MAX, { maxLives: 3 }),
    );
  });

  it('explains a skin the student already owns, by code and by slug', () => {
    const i18n = spanishI18n();
    const expected = i18n.t(PURCHASE_ERROR_KEYS.ALREADY_OWNED);
    const byCode = apiError('other', 409, '', { code: 'MARKET_ROBOT_SKIN_ALREADY_OWNED' });
    const bySlug = apiError('robot-skin-already-owned', 409);

    expect(purchaseErrorMessage(i18n, byCode)).toBe(expected);
    expect(purchaseErrorMessage(i18n, bySlug)).toBe(expected);
    expect(expected).toContain('Ya ten');
  });

  it('explains insufficient funds by code MARKET_INSUFFICIENT_FUNDS', () => {
    const error = apiError('generic-error', 422, 'No coins', {
      code: 'MARKET_INSUFFICIENT_FUNDS',
    });

    expect(purchaseErrorMessage(i18n, error)).toBe(i18n.t(PURCHASE_ERROR_KEYS.INSUFFICIENT_FUNDS));
  });

  it('explains insufficient funds by slug insufficient-funds when code is missing', () => {
    const error = apiError('insufficient-funds', 422, 'No coins');

    expect(purchaseErrorMessage(i18n, error)).toBe(i18n.t(PURCHASE_ERROR_KEYS.INSUFFICIENT_FUNDS));
  });

  it('maps codes emitted by tpi-market by code before falling back to slug', () => {
    expect(
      purchaseErrorMessage(i18n, apiError('error', 409, '', { code: 'MARKET_OFFER_OUT_OF_STOCK' })),
    ).toBe(i18n.t(PURCHASE_ERROR_KEYS.OUT_OF_STOCK));

    expect(
      purchaseErrorMessage(i18n, apiError('error', 409, '', { code: 'MARKET_OFFER_INACTIVE' })),
    ).toBe(i18n.t(PURCHASE_ERROR_KEYS.OFFER_INACTIVE));

    expect(
      purchaseErrorMessage(i18n, apiError('error', 409, '', { code: 'MARKET_OFFER_EXPIRED' })),
    ).toBe(i18n.t(PURCHASE_ERROR_KEYS.OFFER_EXPIRED));

    expect(
      purchaseErrorMessage(i18n, apiError('error', 404, '', { code: 'MARKET_OFFER_NOT_FOUND' })),
    ).toBe(i18n.t(PURCHASE_ERROR_KEYS.OFFER_GONE));

    expect(
      purchaseErrorMessage(
        i18n,
        apiError('error', 409, '', { code: 'MARKET_IDEMPOTENCY_KEY_CONFLICT' }),
      ),
    ).toBe(i18n.t(PURCHASE_ERROR_KEYS.IDEMPOTENCY_CONFLICT));

    expect(
      purchaseErrorMessage(i18n, apiError('error', 403, '', { code: 'MARKET_COURSE_DISABLED' })),
    ).toBe(i18n.t(PURCHASE_ERROR_KEYS.COURSE_CLOSED));

    expect(
      purchaseErrorMessage(
        i18n,
        apiError('error', 403, '', { code: 'MARKET_ORDER_ACCESS_DENIED' }),
      ),
    ).toBe(i18n.t(PURCHASE_ERROR_KEYS.ROLE_NOT_ALLOWED));
  });

  it('uses the generic message for validation errors', () => {
    expect(purchaseErrorMessage(i18n, apiError('validation-error', 400, 'Campos inválidos.'))).toBe(
      i18n.t(PURCHASE_ERROR_KEYS.GENERIC),
    );
  });

  it('never branches on the HTTP status alone', () => {
    expect(purchaseErrorMessage(i18n, httpError(403))).toBe(i18n.t(PURCHASE_ERROR_KEYS.GENERIC));
    expect(purchaseErrorMessage(i18n, httpError(404))).toBe(i18n.t(PURCHASE_ERROR_KEYS.GENERIC));
    expect(purchaseErrorMessage(i18n, httpError(409))).toBe(i18n.t(PURCHASE_ERROR_KEYS.GENERIC));
  });

  it('uses the generic message for non-HTTP errors', () => {
    expect(purchaseErrorMessage(i18n, new Error('boom'))).toBe(i18n.t(PURCHASE_ERROR_KEYS.GENERIC));
    expect(purchaseErrorMessage(i18n, undefined)).toBe(i18n.t(PURCHASE_ERROR_KEYS.GENERIC));
  });
});

describe('shouldReuseIdempotencyKey', () => {
  it('reuses the key when the request may not have reached the server', () => {
    expect(shouldReuseIdempotencyKey(httpError(0))).toBe(true);
    expect(shouldReuseIdempotencyKey(httpError(502))).toBe(true);
  });

  it('reuses the key when the request timed out, since it may still be processed', () => {
    expect(shouldReuseIdempotencyKey(new TimeoutError())).toBe(true);
  });

  it('reuses the key when the server failed before answering the purchase (5xx)', () => {
    expect(shouldReuseIdempotencyKey(apiError('service-unavailable', 503))).toBe(true);
    expect(shouldReuseIdempotencyKey(apiError('course-service-unavailable', 503))).toBe(true);
    expect(shouldReuseIdempotencyKey(apiError('unexpected-error', 500))).toBe(true);
  });

  it('requires a fresh key for every 4xx answer', () => {
    const answers = [
      apiError('validation-error', 400),
      apiError('student-not-enrolled', 403),
      apiError('catalog-offer-not-found', 404),
      apiError('catalog-offer-inactive', 409),
      apiError('idempotency-key-conflict', 409),
      httpError(400),
      httpError(409),
    ];
    for (const answer of answers) {
      expect(shouldReuseIdempotencyKey(answer)).toBe(false);
    }
  });

  it('requires a fresh key for non-HTTP errors', () => {
    expect(shouldReuseIdempotencyKey(new Error('boom'))).toBe(false);
    expect(shouldReuseIdempotencyKey(undefined)).toBe(false);
  });
});

describe('purchaseFailureDetails', () => {
  it('extracts the status, slug and request id of a problem+json rejection', () => {
    expect(
      purchaseFailureDetails(apiError('catalog-offer-inactive', 409, 'No publicada.')),
    ).toEqual({
      status: 409,
      slug: 'catalog-offer-inactive',
      requestId: 'request-1',
      message: 'No publicada.',
    });
  });

  it('extracts the status of an HTTP failure without problem details', () => {
    const failure = httpError(0);

    expect(purchaseFailureDetails(failure)).toEqual({ status: 0, message: failure.message });
  });

  it('keeps the message of a timeout or any other Error, which the logger would drop', () => {
    expect(purchaseFailureDetails(new TimeoutError())).toEqual({ message: 'Timeout has occurred' });
    expect(purchaseFailureDetails(new Error('boom'))).toEqual({ message: 'boom' });
  });

  it('returns no details for a non-Error value', () => {
    expect(purchaseFailureDetails('boom')).toEqual({});
  });

  it('extracts the code when present in problem details or http response', () => {
    const error = apiError('life-cap-reached', 422, 'Cap reached', {
      code: 'MARKET_LIFE_CAP_REACHED',
    });
    expect(purchaseFailureDetails(error).code).toBe('MARKET_LIFE_CAP_REACHED');

    const httpResponse = new HttpErrorResponse({
      status: 422,
      error: { code: 'MARKET_LIFE_CAP_REACHED' },
    });
    expect(purchaseFailureDetails(httpResponse).code).toBe('MARKET_LIFE_CAP_REACHED');
  });
});

describe('isOrderNotCancellableError', () => {
  it('returns true when ApiError has slug order-not-cancellable', () => {
    expect(isOrderNotCancellableError(apiError('order-not-cancellable', 409))).toBe(true);
  });

  it('returns true when ApiError problem has error ORDER_NOT_CANCELLABLE', () => {
    const problem: ProblemDetails & { error: string } = {
      type: 'https://tpi.utn.frc/errors/edit-conflict',
      title: 'Conflict',
      status: 409,
      detail: '',
      instance: '/api/market/orders/42/cancel',
      requestId: 'request-1',
      error: 'ORDER_NOT_CANCELLABLE',
    };
    const error = new ApiError(problem, problemTypeSlug(problem));
    expect(isOrderNotCancellableError(error)).toBe(true);
  });

  it('returns true for 409 HttpErrorResponse with error ORDER_NOT_CANCELLABLE in body', () => {
    const error = new HttpErrorResponse({
      status: 409,
      error: { error: 'ORDER_NOT_CANCELLABLE' },
    });
    expect(isOrderNotCancellableError(error)).toBe(true);
  });

  it('returns false for other errors, slugs, or guessed code fields', () => {
    expect(isOrderNotCancellableError(apiError('catalog-offer-inactive', 409))).toBe(false);
    expect(
      isOrderNotCancellableError(
        new HttpErrorResponse({ status: 409, error: { code: 'ORDER_NOT_CANCELLABLE' } }),
      ),
    ).toBe(false);
    expect(isOrderNotCancellableError(httpError(500))).toBe(false);
    expect(isOrderNotCancellableError(new Error('boom'))).toBe(false);
    expect(isOrderNotCancellableError(null)).toBe(false);
  });
});

describe('cancelOrderErrorMessage', () => {
  it('returns NOT_CANCELLABLE message when order is not cancellable', () => {
    const error = apiError('order-not-cancellable', 409);
    expect(cancelOrderErrorMessage(i18n, error)).toBe(i18n.t(CANCEL_ERROR_KEYS.NOT_CANCELLABLE));
  });

  it('returns GENERIC error message for unexpected failures', () => {
    expect(cancelOrderErrorMessage(i18n, httpError(500))).toBe(i18n.t(CANCEL_ERROR_KEYS.GENERIC));
  });
});
