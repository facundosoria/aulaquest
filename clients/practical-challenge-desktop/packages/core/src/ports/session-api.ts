import type {
  ExchangeRequest,
  ExchangeResponse,
  RefreshRequest,
  RefreshResponse,
  RevocationReason,
} from '@tpi/contracts';

/**
 * Why a call to the session API failed. The app branches on `slug` (the problem+json `type`), never
 * on a message (CON-600).
 */
export type SessionApiError =
  | {
      readonly kind: 'problem';
      readonly status: number;
      /** The `<slug>` of `https://tpi.utn.frc/errors/<slug>`; absent when the body had none. */
      readonly slug?: string;
      /** From the `Retry-After` header, in seconds. */
      readonly retryAfterSec?: number;
      /** `revocation_reason` of a `session-revoked` answer, when the backend sent a known one. */
      readonly revocationReason?: RevocationReason;
    }
  | { readonly kind: 'network'; readonly timedOut: boolean }
  /** The answer did not match the expected shape. */
  | { readonly kind: 'invalid-response' };

/**
 * Outcome of a call. `serverDateMs` is the HTTP `Date` header of the response, present on success
 * AND on errors, as the adapter saw it. The header is not authenticated, so the core decides which
 * answers it may learn the time from: successes and the refusals that exist to correct the clock
 * (`signature-invalid` of a renewal or a submit, `consent-required` of an exchange), never gateway or proxy
 * errors. See `ServerClock`.
 */
export type SessionApiResult<T> = (
  { readonly ok: true; readonly value: T } | { readonly ok: false; readonly error: SessionApiError }
) & { readonly serverDateMs?: number };

export interface SessionCredentials {
  readonly sessionId: string;
  /** Bearer credential. MUST NOT be logged. */
  readonly token: string;
}

/**
 * Client of the public session routes (CON-200). Every method resolves: failures are values, an
 * adapter never rejects for an HTTP or network problem.
 *
 * Serves: DSK-003 (exchange), DSK-006 (renewal), DSK-009 (logout).
 */
export interface SessionApiPort {
  /** `POST /public/assessment/sessions`. */
  exchange(request: ExchangeRequest): Promise<SessionApiResult<ExchangeResponse>>;
  /** `POST /public/assessment/sessions/{sessionId}/token/refresh`. */
  refresh(
    credentials: SessionCredentials,
    request: RefreshRequest,
  ): Promise<SessionApiResult<RefreshResponse>>;
  /**
   * `POST /public/assessment/sessions/{sessionId}/logout`; the registered device key signs the body.
   */
  logout(sessionId: string, request: RefreshRequest): Promise<SessionApiResult<null>>;
}
