import type { LaunchUriRejection, RevocationReason } from '@tpi/contracts';
import type { SessionApiError } from './ports/session-api';
import { pairingFailure, type PairingFailure, type SessionLostReason } from './session-state';
import { m } from './messages/index';

/** Pairing code lifetime told to the student in the guidance (CON-204: 5 minutes). */
const CODE_GUIDANCE = (): string => m('sessionErrors.los-codigos-de-vinculacion-vencen');

/** "Too many attempts", with the wait when the server told it. */
const waitMessage = (retryAfterSec: number | undefined) => (): string =>
  retryAfterSec === undefined
    ? m('sessionErrors.demasiados-intentos-espera-un-momento')
    : m('sessionErrors.demasiados-intentos-espera-retryaftersec-seg', { retryAfterSec });

const failure = (
  type: string,
  message: () => string,
  action: PairingFailure['action'],
  retryable: boolean,
  retryAfterSec?: number,
): PairingFailure =>
  pairingFailure(
    { type, action, retryable, ...(retryAfterSec === undefined ? {} : { retryAfterSec }) },
    message,
  );

/**
 * Failures the API gateway answers ITSELF, before the request reaches the backend. They are told
 * apart by HTTP status and, when the body is `application/problem+json`, by `type`. Bodies from
 * nginx (413) or a proxy (502/504) are HTML or empty: those have no slug and are classified by
 * status alone.
 *
 * - `throttled`: 429, any slug (`too-many-attempts`, `rate-limited`). Retryable, `Retry-After`.
 * - `unavailable`: 503, any slug (`service-unavailable`: circuit breaker or timeout). Retryable.
 * - `upstream`: 502/504 without a problem body. Retryable.
 * - `route-missing`: `route-not-found` (404) / `method-not-allowed` (405): the backend route is not
 *   deployed. NOT retryable now, and never a reason to drop a session.
 * - `payload-too-large`: 413 from nginx (2 MB body limit). NOT retryable as is.
 * - `unexpected-auth`: `not-authenticated` / `access-denied` / `session-closed` /
 *   `session-superseded` from the gateway. The session routes are anonymous at the gateway and the
 *   last two are for WEB person sessions, so seeing them here is an infrastructure problem and
 *   NEVER a lost session: only `session-revoked`, `session-expired` and `session-token-invalid` end it.
 */
export type GatewayFailure =
  | 'throttled'
  | 'unavailable'
  | 'upstream'
  | 'route-missing'
  | 'payload-too-large'
  | 'unexpected-auth';

const GATEWAY_AUTH_SLUGS: readonly string[] = [
  'not-authenticated',
  'unauthenticated',
  'access-denied',
  'session-closed',
  'session-superseded',
];
const ROUTE_MISSING_SLUGS: readonly string[] = ['route-not-found', 'method-not-allowed'];

/** Classifies a problem answered by the gateway or a proxy, or `undefined` when it is not one. */
export function classifyGatewayFailure(error: SessionApiError): GatewayFailure | undefined {
  if (error.kind !== 'problem') {
    return undefined;
  }
  const { status, slug } = error;
  if (status === 429) {
    return 'throttled';
  }
  if (status === 503) {
    return 'unavailable';
  }
  if (status === 502 || status === 504) {
    return 'upstream';
  }
  if (status === 413) {
    return 'payload-too-large';
  }
  if (
    slug !== undefined &&
    ROUTE_MISSING_SLUGS.includes(slug) &&
    (status === 404 || status === 405)
  ) {
    return 'route-missing';
  }
  if (slug !== undefined && GATEWAY_AUTH_SLUGS.includes(slug)) {
    return 'unexpected-auth';
  }
  return undefined;
}

/** Student text when the backend route is not deployed behind the gateway. */
export const SERVICE_NOT_AVAILABLE_MESSAGE = (): string =>
  m('sessionErrors.el-servicio-de-la-evaluacion');

/**
 * Turns a failed exchange into student-friendly text. Branches ONLY on the problem `type` and the
 * HTTP status for the cases that have no slug (CON-600); server messages are never shown.
 */
export function describePairingFailure(error: SessionApiError): PairingFailure {
  if (error.kind === 'network') {
    return error.timedOut
      ? failure('timeout', () => m('sessionErrors.el-servidor-no-respondio-a'), 'retry', true)
      : failure('network', () => m('sessionErrors.no-hay-conexion-con-el'), 'retry', true);
  }
  if (error.kind === 'invalid-response') {
    return failure(
      'invalid-response',
      () => m('sessionErrors.el-servidor-respondio-algo-que'),
      'retry',
      true,
    );
  }

  const gateway = classifyGatewayFailure(error);
  if (gateway !== undefined && !isBackendUnavailableSlug(error.slug)) {
    return describeGatewayFailure(gateway, error.retryAfterSec);
  }

  switch (error.slug) {
    case 'pairing-code-invalid':
      return failure(
        'pairing-code-invalid',
        () => m('sessionErrors.este-codigo-de-vinculacion-ya', { guidance: CODE_GUIDANCE() }),
        'request-new-code',
        false,
      );
    case 'consent-required':
      return failure(
        'consent-required',
        () => m('sessionErrors.el-servidor-no-acepto-el'),
        'retry',
        true,
      );
    case 'attempt-not-active':
      return failure(
        'attempt-not-active',
        () => m('sessionErrors.este-intento-ya-no-esta'),
        'open-web',
        false,
      );
    case 'environment-not-eligible':
      return failure(
        'environment-not-eligible',
        () => m('sessionErrors.este-desafio-no-se-puede'),
        'open-web',
        false,
      );
    case 'session-not-active':
      return failure(
        'session-not-active',
        () => m('sessionErrors.este-intento-ya-tiene-una'),
        'retry',
        true,
      );
    case 'rate-limited':
      return failure(
        'rate-limited',
        waitMessage(error.retryAfterSec),
        'retry',
        true,
        error.retryAfterSec,
      );
    case 'unsupported-contract-version':
    case 'app-version-unsupported':
      return failure(
        error.slug,
        () => m('sessionErrors.esta-version-de-la-app'),
        'update-app',
        false,
      );
    case 'assessment-disabled':
    case 'assessment-not-configured':
    case 'service-overloaded':
      return failure(
        error.slug,
        () => m('sessionErrors.el-servicio-de-la-evaluacion-2'),
        'retry',
        true,
        error.retryAfterSec,
      );
    case 'validation-error':
    case 'malformed-request-body':
      return failure(
        error.slug,
        () => m('sessionErrors.el-servidor-rechazo-el-pedido'),
        'request-new-code',
        false,
      );
    default:
      return error.status >= 500
        ? failure(
            'unexpected',
            () => m('sessionErrors.el-servidor-tuvo-un-problema', { status: error.status }),
            'retry',
            true,
            error.retryAfterSec,
          )
        : failure(
            'unexpected',
            () =>
              m('sessionErrors.respuesta-inesperada-del-servidor-http', { status: error.status }),
            'request-new-code',
            false,
          );
  }
}

const isBackendUnavailableSlug = (slug: string | undefined): boolean =>
  slug === 'assessment-disabled' ||
  slug === 'assessment-not-configured' ||
  slug === 'service-overloaded';

function describeGatewayFailure(kind: GatewayFailure, retryAfterSec?: number): PairingFailure {
  switch (kind) {
    case 'throttled':
      return failure('rate-limited', waitMessage(retryAfterSec), 'retry', true, retryAfterSec);
    case 'unavailable':
    case 'upstream':
      return failure(
        'service-unavailable',
        () => m('sessionErrors.la-plataforma-no-esta-disponible'),
        'retry',
        true,
        retryAfterSec,
      );
    case 'route-missing':
      return failure('service-not-available', SERVICE_NOT_AVAILABLE_MESSAGE, 'none', false);
    case 'payload-too-large':
      return failure(
        'request-too-large',
        () => m('sessionErrors.el-servidor-rechazo-el-pedido-2'),
        'none',
        false,
      );
    case 'unexpected-auth':
      // The pairing routes are anonymous: nothing the student did is wrong, and the code was not used.
      return failure(
        'gateway-unexpected',
        () => m('sessionErrors.la-plataforma-rechazo-el-pedido'),
        'retry',
        true,
        retryAfterSec,
      );
  }
}

/** What the renewal loop does with a failed renewal. */
export type RefreshDecision =
  /** Temporary: keep the token, back off, try again (`assessment-disabled` is always here). */
  | { readonly kind: 'retry'; readonly retryAfterSec?: number }
  /** The clock was probably off: retry soon, the answer already corrected the estimate. */
  | { readonly kind: 'retry-after-clock-sync' }
  /**
   * The gateway says the backend route is not deployed (`route-not-found`): keep the token, do not
   * hammer it, probe again slowly. Reported to the caller as "service not available".
   */
  | { readonly kind: 'service-not-available' }
  /** The backend ended the session: stop, report, wipe. */
  | { readonly kind: 'lost'; readonly reason: SessionLostReason }
  /** This app version or contract is refused: stop renewing and block. */
  | { readonly kind: 'blocked' };

/**
 * Classifies a failed renewal by problem `type` (CON-600). Anything unknown is retried and never
 * wipes the token: only `session-revoked`, `session-expired`, `session-token-invalid` (and the
 * backend's `attempt-not-active`) may do that. Gateway answers (`too-many-attempts`,
 * `service-unavailable`, 502/504, `not-authenticated`, `access-denied`, ...) are infrastructure
 * problems: retry honoring `Retry-After`, except a missing route which is reported separately.
 */
export function classifyRefreshError(error: SessionApiError): RefreshDecision {
  if (error.kind !== 'problem') {
    return { kind: 'retry' };
  }
  switch (error.slug) {
    case 'session-revoked':
      return { kind: 'lost', reason: revokedReason(error.revocationReason) };
    case 'session-expired':
      return { kind: 'lost', reason: 'expired' };
    case 'session-token-invalid':
      return { kind: 'lost', reason: 'token-invalid' };
    case 'attempt-not-active':
      return { kind: 'lost', reason: 'attempt-not-active' };
    case 'signature-invalid':
      return { kind: 'retry-after-clock-sync' };
    case 'app-version-unsupported':
    case 'unsupported-contract-version':
      return { kind: 'blocked' };
    default:
      if (classifyGatewayFailure(error) === 'route-missing') {
        return { kind: 'service-not-available' };
      }
      return {
        kind: 'retry',
        ...(error.retryAfterSec === undefined ? {} : { retryAfterSec: error.retryAfterSec }),
      };
  }
}

/** The lost reason of a `session-revoked`, from its `revocation_reason` when the backend sent one. */
function revokedReason(reason: RevocationReason | undefined): SessionLostReason {
  switch (reason) {
    case 'SUPERSEDED':
      return 'superseded';
    case 'ADMIN':
      return 'revoked-by-admin';
    default:
      return 'revoked';
  }
}

/** Student text for a lost session (decision B: message plus an "Open in web" button). */
export function describeLostReason(reason: SessionLostReason): string {
  switch (reason) {
    case 'revoked':
      return m('sessionErrors.se-cerro-tu-sesion-puede');
    case 'superseded':
      return m('sessionErrors.este-intento-se-vinculo-de');
    case 'revoked-by-admin':
      return m('sessionErrors.un-administrador-del-curso-cerro');
    case 'expired':
      return m('sessionErrors.tu-sesion-vencio-tu-espacio');
    case 'token-invalid':
      return m('sessionErrors.el-servidor-ya-no-reconoce');
    case 'attempt-not-active':
      return m('sessionErrors.este-intento-ya-no-esta-2');
  }
}

/** Why a launch link was ignored, in words for the student. */
export function describeLinkRejection(
  reason:
    LaunchUriRejection | 'session-active' | 'busy' | 'blocked' | 'pairing-pending' | 'invalid-code',
): string {
  switch (reason) {
    case 'invalid-code':
      return m('sessionErrors.ese-no-es-un-codigo');
    case 'session-active':
      return m('sessionErrors.se-ignoro-un-enlace-de');
    case 'busy':
      return m('sessionErrors.se-ignoro-un-enlace-de-2');
    case 'pairing-pending':
      return m('sessionErrors.se-ignoro-un-enlace-de-3');
    case 'blocked':
      return m('sessionErrors.se-ignoro-un-enlace-de-4');
    case 'too-long':
    case 'not-a-pairing-link':
      return m('sessionErrors.el-enlace-que-abrio-la');
  }
}
