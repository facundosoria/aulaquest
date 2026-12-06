import { HttpErrorResponse } from '@angular/common/http';

import { TimeoutError } from 'rxjs';

import { I18nPort } from '../../../core/i18n';
import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';

import { parseEnrollmentError } from './enrollment-notice.models';
import { COURSE_CLOSED_SLUG as COURSE_CLOSED } from './market-api-error';

/**
 * Dictionary keys of the student-facing messages for a purchase request that tpi-market
 * did not accept. The backend `detail` is never shown: tpi-market writes it for developers
 * and it names internal offer and course ids.
 */
export const PURCHASE_ERROR_KEYS = {
  CONNECTION: 'marketplace.errors.purchase.CONNECTION',
  GENERIC: 'marketplace.errors.purchase.GENERIC',
  ROLE_NOT_ALLOWED: 'marketplace.errors.purchase.ROLE_NOT_ALLOWED',
  OFFER_GONE: 'marketplace.errors.purchase.OFFER_GONE',
  OFFER_INACTIVE: 'marketplace.errors.purchase.OFFER_INACTIVE',
  OUT_OF_STOCK: 'marketplace.errors.purchase.OUT_OF_STOCK',
  COURSE_CLOSED: 'marketplace.errors.purchase.COURSE_CLOSED',
  OFFER_EXPIRED: 'marketplace.errors.purchase.OFFER_EXPIRED',
  IDEMPOTENCY_CONFLICT: 'marketplace.errors.purchase.IDEMPOTENCY_CONFLICT',
  LIFE_CAP_REACHED: 'marketplace.errors.purchase.LIFE_CAP_REACHED',
  LIFE_CAP_REACHED_MAX: 'marketplace.errors.purchase.LIFE_CAP_REACHED_MAX',
  INSUFFICIENT_FUNDS: 'marketplace.errors.purchase.INSUFFICIENT_FUNDS',
  ALREADY_OWNED: 'marketplace.errors.purchase.ALREADY_OWNED',
} as const;

/**
 * Stable error codes returned by tpi-market in problem+json payloads (`code` or `error`).
 */
export const MARKET_PURCHASE_CODES = {
  LIFE_CAP_REACHED: 'MARKET_LIFE_CAP_REACHED',
  INSUFFICIENT_FUNDS: 'MARKET_INSUFFICIENT_FUNDS',
  OFFER_OUT_OF_STOCK: 'MARKET_OFFER_OUT_OF_STOCK',
  OFFER_INACTIVE: 'MARKET_OFFER_INACTIVE',
  OFFER_EXPIRED: 'MARKET_OFFER_EXPIRED',
  OFFER_NOT_FOUND: 'MARKET_OFFER_NOT_FOUND',
  OFFER_NOT_AVAILABLE: 'MARKET_OFFER_NOT_AVAILABLE',
  IDEMPOTENCY_CONFLICT: 'MARKET_IDEMPOTENCY_KEY_CONFLICT',
  COURSE_DISABLED: 'MARKET_COURSE_DISABLED',
  ORDER_ACCESS_DENIED: 'MARKET_ORDER_ACCESS_DENIED',
  ROBOT_SKIN_ALREADY_OWNED: 'MARKET_ROBOT_SKIN_ALREADY_OWNED',
} as const;

/**
 * Problem type slugs that tpi-market's `GlobalExceptionHandler` returns for
 * `POST /api/market/courses/{courseId}/orders` and that need their own message.
 * The enrollment ones (`student-not-enrolled`, `course-service-unavailable`)
 * are resolved by `parseEnrollmentError`.
 */
const MARKET_SLUGS = {
  LIFE_CAP_REACHED: 'life-cap-reached',
  INSUFFICIENT_FUNDS: 'insufficient-funds',
  OFFER_NOT_FOUND: 'catalog-offer-not-found',
  OFFER_INACTIVE: 'catalog-offer-inactive',
  OFFER_OUT_OF_STOCK: 'catalog-offer-out-of-stock',
  OFFER_EXPIRED: 'catalog-offer-expired',
  IDEMPOTENCY_CONFLICT: 'idempotency-key-conflict',
  ROBOT_SKIN_ALREADY_OWNED: 'robot-skin-already-owned',
  COURSE_CLOSED,
} as const;

/**
 * True when the request may not have reached tpi-market or was not processed by it:
 * no response at all (status 0), no response in time (`TimeoutError`, see
 * `PURCHASE_REQUEST_TIMEOUT_MS`) or a server-side failure (5xx, including the
 * Gateway's `service-unavailable` and Mercado's `course-service-unavailable`).
 */
function isTransientFailure(error: unknown): boolean {
  if (error instanceof TimeoutError) {
    return true;
  }
  if (error instanceof ApiError) {
    return error.problem.status >= 500;
  }
  return error instanceof HttpErrorResponse && (error.status === 0 || error.status >= 500);
}

interface MarketProblemPayload {
  readonly code?: string;
  readonly slug?: string | null;
  readonly params?: Record<string, unknown>;
}

function extractProblemPayload(error: unknown): MarketProblemPayload | null {
  if (error instanceof ApiError) {
    const raw = error.problem as ProblemDetails & {
      readonly code?: string;
      readonly error?: string;
      readonly params?: Record<string, unknown>;
    };
    return {
      code: raw.code ?? raw.error,
      slug: error.slug,
      params: raw.params,
    };
  }
  if (
    error instanceof HttpErrorResponse &&
    typeof error.error === 'object' &&
    error.error !== null
  ) {
    const body = error.error as Record<string, unknown>;
    const code =
      typeof body['code'] === 'string'
        ? body['code']
        : typeof body['error'] === 'string'
          ? body['error']
          : undefined;
    const typeStr = typeof body['type'] === 'string' ? body['type'] : undefined;
    const slug = typeStr ? (typeStr.split('/').pop() ?? null) : null;
    const params =
      typeof body['params'] === 'object' && body['params'] !== null
        ? (body['params'] as Record<string, unknown>)
        : undefined;
    return { code, slug, params };
  }
  return null;
}

/**
 * Maps extracted problem payload fields (code falling back to slug) to a translated message.
 */
function mapPayloadToMessage(i18n: I18nPort, payload: MarketProblemPayload): string | null {
  const { code, slug, params } = payload;

  if (code === MARKET_PURCHASE_CODES.LIFE_CAP_REACHED || slug === MARKET_SLUGS.LIFE_CAP_REACHED) {
    const rawMaxLives = params?.['maxLives'];
    const maxLives =
      typeof rawMaxLives === 'number' || typeof rawMaxLives === 'string' ? rawMaxLives : undefined;
    return maxLives !== undefined && maxLives !== ''
      ? i18n.t(PURCHASE_ERROR_KEYS.LIFE_CAP_REACHED_MAX, { maxLives })
      : i18n.t(PURCHASE_ERROR_KEYS.LIFE_CAP_REACHED);
  }

  if (
    code === MARKET_PURCHASE_CODES.INSUFFICIENT_FUNDS ||
    slug === MARKET_SLUGS.INSUFFICIENT_FUNDS
  ) {
    return i18n.t(PURCHASE_ERROR_KEYS.INSUFFICIENT_FUNDS);
  }

  if (
    code === MARKET_PURCHASE_CODES.OFFER_NOT_FOUND ||
    code === MARKET_PURCHASE_CODES.OFFER_NOT_AVAILABLE ||
    slug === MARKET_SLUGS.OFFER_NOT_FOUND
  ) {
    return i18n.t(PURCHASE_ERROR_KEYS.OFFER_GONE);
  }

  if (code === MARKET_PURCHASE_CODES.OFFER_INACTIVE || slug === MARKET_SLUGS.OFFER_INACTIVE) {
    return i18n.t(PURCHASE_ERROR_KEYS.OFFER_INACTIVE);
  }

  if (
    code === MARKET_PURCHASE_CODES.OFFER_OUT_OF_STOCK ||
    slug === MARKET_SLUGS.OFFER_OUT_OF_STOCK
  ) {
    return i18n.t(PURCHASE_ERROR_KEYS.OUT_OF_STOCK);
  }

  if (code === MARKET_PURCHASE_CODES.OFFER_EXPIRED || slug === MARKET_SLUGS.OFFER_EXPIRED) {
    return i18n.t(PURCHASE_ERROR_KEYS.OFFER_EXPIRED);
  }

  if (
    code === MARKET_PURCHASE_CODES.IDEMPOTENCY_CONFLICT ||
    slug === MARKET_SLUGS.IDEMPOTENCY_CONFLICT
  ) {
    return i18n.t(PURCHASE_ERROR_KEYS.IDEMPOTENCY_CONFLICT);
  }

  if (
    code === MARKET_PURCHASE_CODES.ROBOT_SKIN_ALREADY_OWNED ||
    slug === MARKET_SLUGS.ROBOT_SKIN_ALREADY_OWNED
  ) {
    return i18n.t(PURCHASE_ERROR_KEYS.ALREADY_OWNED);
  }

  if (
    code === MARKET_PURCHASE_CODES.COURSE_DISABLED ||
    slug === MARKET_SLUGS.COURSE_CLOSED ||
    slug === 'course-market-disabled'
  ) {
    return i18n.t(PURCHASE_ERROR_KEYS.COURSE_CLOSED);
  }

  if (code === MARKET_PURCHASE_CODES.ORDER_ACCESS_DENIED || slug === 'access-denied') {
    return i18n.t(PURCHASE_ERROR_KEYS.ROLE_NOT_ALLOWED);
  }

  return null;
}

/** Message for a problem+json rejection; branches on code falling back to slug, never on status alone. */
function apiErrorMessage(i18n: I18nPort, error: ApiError): string {
  const enrollmentNotice = parseEnrollmentError(i18n, error);
  if (enrollmentNotice) {
    return enrollmentNotice.message;
  }

  const payload = extractProblemPayload(error);
  if (payload) {
    const mapped = mapPayloadToMessage(i18n, payload);
    if (mapped) {
      return mapped;
    }
  }

  return i18n.t(
    isTransientFailure(error) ? PURCHASE_ERROR_KEYS.CONNECTION : PURCHASE_ERROR_KEYS.GENERIC,
  );
}

/**
 * Translates a failed purchase request into a student-facing message.
 *
 * `authInterceptor` turns every problem+json response into an {@link ApiError};
 * anything else (no response, a non-problem body, a non-HTTP error) only tells
 * whether the request may have been lost on the way.
 * @param i18n translation port, read in the active language
 * @param error the failed request
 * @returns the message for the student
 */
export function purchaseErrorMessage(i18n: I18nPort, error: unknown): string {
  if (error instanceof ApiError) {
    return apiErrorMessage(i18n, error);
  }
  const payload = extractProblemPayload(error);
  if (payload) {
    const mapped = mapPayloadToMessage(i18n, payload);
    if (mapped) {
      return mapped;
    }
  }
  return i18n.t(
    isTransientFailure(error) ? PURCHASE_ERROR_KEYS.CONNECTION : PURCHASE_ERROR_KEYS.GENERIC,
  );
}

/**
 * Decides whether a retry must keep the previous idempotency key.
 *
 * tpi-market replays the original `202` when it receives the same key with the
 * same content, so the key is reused only when the request may not have reached
 * (status 0), been answered in time by (timeout) or been processed by (5xx) the
 * server: retrying with it can never create a second order. Any 4xx is a terminal
 * answer for that attempt (a 409 may even mean the key is already bound to a
 * different purchase), so the next attempt needs a fresh key; so does any error
 * whose cause is unknown.
 */
export function shouldReuseIdempotencyKey(error: unknown): boolean {
  return isTransientFailure(error);
}

/** Loggable fields of a failed purchase request. */
export interface PurchaseFailureDetails {
  readonly status?: number;
  readonly slug?: string;
  readonly code?: string;
  /** Gateway/Mercado request id, to find the request in the backend logs. */
  readonly requestId?: string;
  readonly message?: string;
}

/**
 * Pulls the fields worth logging out of a purchase failure. `LoggerService`
 * serializes only enumerable properties, so an `Error`'s `message` would be
 * lost if the error were logged on its own.
 */
export function purchaseFailureDetails(error: unknown): PurchaseFailureDetails {
  if (error instanceof ApiError) {
    const raw = error.problem as ProblemDetails & {
      readonly code?: string;
      readonly error?: string;
    };
    return {
      status: error.problem.status,
      slug: error.slug ?? undefined,
      code: raw.code ?? raw.error,
      requestId: error.problem.requestId,
      // Only logged: the backend text helps to trace the purchase, but it never reaches the screen.
      message: error.problem.detail || error.message,
    };
  }
  if (error instanceof HttpErrorResponse) {
    const body =
      typeof error.error === 'object' && error.error !== null
        ? (error.error as Record<string, unknown>)
        : undefined;
    const code =
      typeof body?.['code'] === 'string'
        ? body['code']
        : typeof body?.['error'] === 'string'
          ? body['error']
          : undefined;
    return { status: error.status, code, message: error.message };
  }
  if (error instanceof Error) {
    return { message: error.message };
  }
  return {};
}

/**
 * Dictionary keys of messages when canceling an in-progress purchase (US-9734).
 */
export const CANCEL_ERROR_KEYS = {
  NOT_CANCELLABLE: 'marketplace.errors.cancel.NOT_CANCELLABLE',
  GENERIC: 'marketplace.errors.cancel.GENERIC',
} as const;

export const ORDER_NOT_CANCELLABLE_SLUG = 'order-not-cancellable';
export const ORDER_NOT_CANCELLABLE_ERROR = 'ORDER_NOT_CANCELLABLE';

/** problem+json body fields read here; `error` is tpi-market's `ErrorApi.error` extension to `ProblemDetails`. */
interface MarketCancelProblemBody {
  status?: number;
  error?: string;
}

/**
 * True when the order cancellation was rejected because the order is past the cancellation window.
 * tpi-market answers 409 with type slug `order-not-cancellable` and `ErrorApi.error = 'ORDER_NOT_CANCELLABLE'`.
 */
export function isOrderNotCancellableError(error: unknown): boolean {
  if (error instanceof ApiError) {
    const slug: string | null = error.slug;
    const problem: MarketCancelProblemBody = error.problem;
    return slug === ORDER_NOT_CANCELLABLE_SLUG || problem.error === ORDER_NOT_CANCELLABLE_ERROR;
  }
  if (error instanceof HttpErrorResponse) {
    const body =
      typeof error.error === 'object' && error.error !== null
        ? (error.error as MarketCancelProblemBody)
        : undefined;
    return body?.error === ORDER_NOT_CANCELLABLE_ERROR;
  }
  return false;
}

/**
 * Translates a failed order cancellation into a student-facing message (US-9734).
 */
export function cancelOrderErrorMessage(i18n: I18nPort, error: unknown): string {
  if (isOrderNotCancellableError(error)) {
    return i18n.t(CANCEL_ERROR_KEYS.NOT_CANCELLABLE);
  }
  return i18n.t(CANCEL_ERROR_KEYS.GENERIC);
}
