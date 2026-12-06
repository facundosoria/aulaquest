import {
  HttpContext,
  HttpContextToken,
  HttpErrorResponse,
  HttpEvent,
  HttpInterceptorFn,
  HttpRequest,
  HttpResponse,
} from '@angular/common/http';
import { DOCUMENT } from '@angular/common';
import { DestroyRef, inject, Injectable } from '@angular/core';
import { Router, UrlTree } from '@angular/router';
import { Observable, catchError, switchMap, tap, throwError, timer } from 'rxjs';

import {
  attemptedNavigationUrl,
  isPlatformNamespace,
  gateReturnUrl,
} from '../auth/auth-navigation.util';
import { I18nPort } from '../i18n';
import {
  ApiError,
  ErrorTypeSlug,
  errorStatusMessageKey,
  ProblemDetails,
  problemSlug,
  toProblemDetails,
  resolveErrorMessage,
} from '../models/problem-details.model';
import { ToastService } from '../services/toast.service';
import { TokenStoreService } from '../services/token-store.service';
import { AuthService } from '../auth/auth.service';
import { announceGate } from '../guards/gates.guard';
import {
  organizationLoginTree,
  organizationPathPrefix,
} from '../organization/organization-route.util';
import { organizationSlugFromUrl } from '../organization/organization-slug.util';
import { SKIP_ERROR_TOAST, skipErrorToast } from '../http/http-context-tokens';
import { SILENT_AUTH_CHECK } from './auth-context.tokens';

export { SILENT_AUTH_CHECK } from './auth-context.tokens';

/**
 * Types only the screen that asked can explain (a specific flow's codes). The generic ones that any
 * request can get (`validation`, `access-denied`, `too-many-attempts`) are not here: they are
 * toasted unless the request carries `skipErrorToast()`, so a screen that shows them itself says so
 * and one that does not still tells the person something.
 */
const INLINE_HANDLED: ReadonlySet<ErrorTypeSlug> = new Set([
  'whitelist-request-expired',
  'invalid-code',
  'invalid-credentials',
  'invalid-link',
  'duplicate-email',
  'already-registered',
  'already-registered-other-role',
  'last-admin',
  'invalid-transition',
  'duplicate-legajo',
  'duplicate-roster-entry',
  'invalid-invitation',
  'invitation-locked',
  'course-unavailable',
  'invalid-audience',
  'route-not-found',
  'email-not-whitelisted',
  // Git provider linking: the providers list shows its own corner toast.
  'provider-not-supported',
  'invalid-link-state',
  'link-user-mismatch',
  'github-email-mismatch',
  'provider-already-linked',
  'provider-account-taken',
  'provider-not-linked',
  'provider-unavailable',
  'provider-invalid-identity',
  'secondary-email-taken',
  'institutional-email',
  'same-as-main-email',
  'secondary-already-verified',
  'secondary-not-found',
  'pending-mismatch',
  'secondary-not-verified',
  // Trusted devices: the panel explains it and reloads its list.
  'trusted-device-not-found',
  // Google account: the screen that asked shows these (a toast, or the notice that asks first).
  'replacement-required',
  'google-unlink-required',
  'google-already-linked',
  'google-subject-taken',
  'invalid-google-credential',
  'google-not-linked',
  'google-email-unusable',
  'google-unavailable',
  // Profile photo upload: the profile explains these next to the photo.
  'invalid-avatar',
  'avatar-not-uploaded',
  'storage-unavailable',
  // Authenticator app: the profile card shows these inside its drawer or modal.
  // `invalid-password` is a 400 on purpose (not a 401), so it never closes the session.
  'invalid-password',
  'totp-already-active',
  'totp-not-active',
  'totp-setup-required',
  'totp-setup-conflict',
]);

const RETRIED_503 = new HttpContextToken<boolean>(() => false);

/** Used when the dictionary is not loaded yet; mirrors `errors.connection` of `es.json`. */
const CONNECTION_MESSAGE =
  'No pudimos comunicarnos con el servidor. Revisá tu conexión a internet y volvé a intentar en unos segundos.';

/** Least time between two connection toasts, so a flapping connection does not repeat it. */
export const CONNECTION_NOTICE_WINDOW_MS = 10_000;

/**
 * Decides when the connection toast is shown: once per outage, not once per failed request. A
 * dropped connection fails every request (and every poll keeps failing), so after the toast the
 * next one waits until the server answers again and the window has passed. While the page is
 * being left (reload, closing the tab) the requests the browser cuts are not an outage.
 * One per app, reset with the root injector.
 */
@Injectable({ providedIn: 'root' })
class ConnectionNoticeThrottle {
  private lastShownAt = Number.NEGATIVE_INFINITY;
  /** The outage was already told and no request has been answered since. */
  private told = false;
  private leaving = false;

  constructor() {
    const view = inject(DOCUMENT).defaultView;
    const onPageHide = (): void => {
      this.leaving = true;
    };
    // Back from the back/forward cache: the same page is in use again.
    const onPageShow = (): void => {
      this.leaving = false;
    };
    view?.addEventListener('pagehide', onPageHide);
    view?.addEventListener('pageshow', onPageShow);
    inject(DestroyRef).onDestroy(() => {
      view?.removeEventListener('pagehide', onPageHide);
      view?.removeEventListener('pageshow', onPageShow);
    });
  }

  /** True, and marks the outage as told, when the toast should be shown now. */
  take(): boolean {
    const now = Date.now();
    if (this.leaving || this.told || now - this.lastShownAt < CONNECTION_NOTICE_WINDOW_MS) {
      return false;
    }
    this.told = true;
    this.lastShownAt = now;
    return true;
  }

  /** The server answered (with data or with an error of its own): a later outage is a new one. */
  answered(): void {
    this.told = false;
  }
}

/**
 * Screens a person reaches before having a session, other than `/login` itself (which keeps its
 * own handling): the 2FA step, password recovery, activation and invitations.
 */
const SIGN_IN_FLOW_PATHS: readonly string[] = [
  '/verify-code',
  '/forgot-password',
  '/reset',
  '/resend-activation',
  '/activate',
  '/staff-invitation',
  '/invitation',
];

function onSignInFlowPage(url: string): boolean {
  const fullPath = url.split(/[?#]/)[0] ?? '';
  // The same screens live under `/o/<slug>` and `/platform`: compare them without that prefix.
  const prefix =
    organizationPathPrefix(fullPath) || (fullPath.startsWith('/platform/') ? '/platform' : '');
  const path = fullPath.slice(prefix.length);
  return SIGN_IN_FLOW_PATHS.some(base => path === base || path.startsWith(`${base}/`));
}

/** What the gateway answers, with its own HTML page, when the service behind it is down. */
const GATEWAY_FAILURES: ReadonlySet<number> = new Set([502, 503, 504]);

/**
 * A failure that brings no ProblemDetails and is not the user's doing: no response at all
 * (offline, timeout, CORS: status 0) or an HTML error page of the gateway (502, 503, 504).
 * Any other bare error is left to the screen, which already says what failed.
 */
function isUnreachable(error: HttpErrorResponse): boolean {
  return error.status === 0 || GATEWAY_FAILURES.has(error.status);
}

/**
 * Methods a 503 may resend on its own. A write (POST, PATCH, DELETE, PUT) may already have been
 * applied behind a Gateway timeout, so resending it could repeat it: its caller decides instead.
 */
const RETRYABLE_METHODS: ReadonlySet<string> = new Set(['GET', 'HEAD', 'OPTIONS']);

/**
 * Marks the requests of the session check made at app boot (AuthService.restoreSession). A 401
 * there is the expected answer for a visitor with no session, so the logging interceptor keeps it
 * out of the error stream. Narrower than SILENT_AUTH_CHECK on purpose: the scheduled background
 * refresh is also silent, but a 401 there means a session was lost and must stay an error.
 */
export const BOOT_SESSION_CHECK = new HttpContextToken<boolean>(() => false);

/** Kept here for the callers that already import it; new code imports it from the model. */
export { httpStatusOf } from '../models/problem-details.model';

/** Context helpers remain re-exported here for existing callers. */
export { SKIP_ERROR_TOAST, skipErrorToast };

/**
 * A text response (`responseType: 'text'`, e.g. the SSE chat) carries its problem+json as a raw
 * string, so the contract reader cannot see its fields: parse it before deciding what failed.
 *
 * @param body the error body as the transport delivered it
 * @returns the body as an object when it is a JSON string, otherwise the same value
 */
function readProblemBody(body: unknown): unknown {
  if (typeof body !== 'string' || !body.trimStart().startsWith('{')) {
    return body;
  }
  try {
    return JSON.parse(body);
  } catch {
    return body;
  }
}

/**
 * Opts one request out of the automatic `service-unavailable` retry. The retry
 * re-sends the same request after `Retry-After`, which is safe for reads and
 * idempotent writes but not for a non-idempotent decision: a lost response is an
 * uncertain state the caller must present, never a silent second POST.
 */
export const SKIP_SERVICE_UNAVAILABLE_RETRY = new HttpContextToken<boolean>(() => false);

/** Longest wait the automatic 503 retry will honour, in seconds. */
export const MAX_RETRY_AFTER_SECONDS = 30;

/**
 * Keeps `Retry-After` available to the authoring flows that read it (the silent
 * polling GET and the opted-out decision) even though the interceptor replaces
 * the raw `HttpErrorResponse` with an `ApiError`. Scoped to those contexts so the
 * global error shape and retry policy stay unchanged.
 */
function withRetryAfterHeader(
  problem: ProblemDetails,
  rawRetryAfter: string | null,
  request: HttpRequest<unknown>,
): ProblemDetails {
  if (
    rawRetryAfter === null ||
    (!request.context.get(SKIP_ERROR_TOAST) && !request.context.get(SKIP_SERVICE_UNAVAILABLE_RETRY))
  ) {
    return problem;
  }
  const numeric = Number(rawRetryAfter);
  // Retry-After may be delta-seconds or an HTTP-date; round the date up so a
  // valid server delay is never shortened by the caller's backoff.
  const delayMs = Number.isFinite(numeric)
    ? numeric * 1000
    : Date.parse(rawRetryAfter) - Date.now();
  if (!Number.isFinite(delayMs) || delayMs < 0) return problem;
  const headerSeconds = Math.ceil(delayMs / 1000);
  return {
    ...problem,
    // A shorter body extension must not cut a valid header delay.
    retryAfterSeconds:
      problem.retryAfterSeconds === undefined
        ? headerSeconds
        : Math.max(problem.retryAfterSeconds, headerSeconds),
  };
}

/**
 * Branches on the ProblemDetails slug (its `type`, or its `code` when the body has no usable
 * `type`; see `problemSlug`), never on the HTTP status alone —
 * see HANDOFF-frontend.md §0/§1. A 401 always means "go to /login"; a 403
 * means one of three independent gates (account/password/onboarding).
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const authService = inject(AuthService);
  const tokenStore = inject(TokenStoreService);
  const router = inject(Router);
  const toast = inject(ToastService);
  // Optional: without the i18n layer the agreed messages stay in Spanish.
  const i18n = inject(I18nPort, { optional: true });
  const connectionNotice = inject(ConnectionNoticeThrottle);

  /** The toast of a request that got no answer the app can read; the error still reaches the caller. */
  const noticeUnreachable = (error: HttpErrorResponse, currentReq: HttpRequest<unknown>): void => {
    if (
      !isUnreachable(error) ||
      currentReq.context.get(SKIP_ERROR_TOAST) ||
      currentReq.context.get(SILENT_AUTH_CHECK) ||
      !connectionNotice.take()
    ) {
      return;
    }
    // `errors.connection`, not `errors.byStatus.0`: some screens read a missing status as 0.
    const key = error.status === 0 ? 'errors.connection' : errorStatusMessageKey(error.status);
    toast.error(i18n?.has(key) ? i18n.t(key) : CONNECTION_MESSAGE);
  };

  const currentUrl = (): string => {
    // While a navigation is in progress `router.url` is still the previous page (or '/' at boot).
    // A failure that ends the session must send the person back to where they were GOING: the
    // login keeps the attempted URL as its returnUrl, exactly like authGuard does with state.url.
    const attempted = attemptedNavigationUrl(router);
    if (attempted) return attempted.toString();
    const routerUrl = router.url;
    if (routerUrl && routerUrl !== '/') return routerUrl;
    if (typeof location === 'undefined') return routerUrl || '/';
    return `${location.pathname}${location.search}${location.hash}`;
  };

  const activeOrganizationSlug = (): string | null => {
    const routeSlug = organizationSlugFromUrl(currentUrl());
    if (routeSlug) return routeSlug;
    const sessionSlug = tokenStore.organizationSlug();
    if (sessionSlug) return sessionSlug;
    // A 401 that arrives after another one already cleared the session.
    return tokenStore.rememberedOrganizationSlug();
  };

  const gateTree = (segment: string): UrlTree => {
    const url = currentUrl();
    const parsed = router.parseUrl(url);
    const slug = activeOrganizationSlug();
    const base = isPlatformNamespace(router)
      ? ['/platform', segment]
      : slug
        ? ['/o', slug, segment]
        : [segment];
    const returnUrl = gateReturnUrl(url);
    return router.createUrlTree(base, {
      queryParams: { ...parsed.queryParams, ...(returnUrl ? { returnUrl } : {}) },
      fragment: parsed.fragment ?? undefined,
    });
  };

  const handleHttpError = (
    error: unknown,
    currentReq: HttpRequest<unknown>,
  ): Observable<HttpEvent<unknown>> => {
    if (!(error instanceof HttpErrorResponse)) {
      return throwError(() => error);
    }
    if (!isUnreachable(error)) connectionNotice.answered();
    const problem = toProblemDetails(readProblemBody(error.error));
    if (!problem) {
      noticeUnreachable(error, currentReq);
      return throwError(() => error);
    }
    const slug = problemSlug(problem);
    const apiError = new ApiError(
      withRetryAfterHeader(problem, error.headers.get('Retry-After'), currentReq),
      slug,
      resolveErrorMessage(i18n, problem, slug),
    );

    switch (slug) {
      case 'session-closed':
      case 'session-superseded':
      case 'not-authenticated':
      case 'account-suspended': {
        // A suspension ends the session like a closed one: straight to the login with its own
        // notice, never through the account-pending screen. On the login page itself the screen
        // shows the refusal inline.
        const url = currentUrl();
        const organizationSlug = activeOrganizationSlug();
        const loginTree = organizationLoginTree(router, url, organizationSlug, slug);
        // clearLocalSession and NOT tokenStore.clear(): the silent-refresh
        // timer lives in AuthService and would keep firing POST /refresh
        // with dead tokens. Each of its 401s re-emits SESSION_CLEARED over
        // BroadcastChannel and knocks down the other tabs — even the one
        // holding the live session — until cookies are wiped by hand.
        // When SILENT_AUTH_CHECK is set (e.g. restoreSession on startup),
        // skip clearing and broadcast so we don't kick other tabs to /login.
        // A 401 on a screen of the sign-in flow (2FA, password recovery, invitations) is a
        // leftover call of a session that is already gone: it must not tear the flow down.
        if (!currentReq.context.get(SILENT_AUTH_CHECK) && !onSignInFlowPage(router.url)) {
          authService.clearLocalSession();
          if (!isLoginPath(url)) void router.navigateByUrl(loginTree);
        }
        return throwError(() => apiError);
      }

      case 'pending-account':
        if (!router.url.endsWith('/account-pending')) {
          announceGate('/account-pending', toast, i18n);
          void router.navigateByUrl(
            activeOrganizationSlug() || isPlatformNamespace(router)
              ? gateTree('account-pending')
              : '/account-pending',
          );
        }
        return throwError(() => apiError);

      case 'password-change-required':
        if (!router.url.endsWith('/change-password')) {
          announceGate('/change-password', toast, i18n);
          void router.navigateByUrl(
            activeOrganizationSlug() || isPlatformNamespace(router)
              ? gateTree('change-password')
              : '/change-password',
          );
        }
        return throwError(() => apiError);

      case 'onboarding-pending': {
        // The OAuth callback finishes linking and decides where to navigate itself. At boot the
        // router may not have resolved the URL, so include the browser path from currentUrl().
        // Platform sessions and all scoped onboarding/terms paths keep their current namespace.
        const currentPath = currentUrl().split(/[?#]/, 1)[0] ?? '';
        const onLinkCallback =
          currentPath.endsWith('/vinculacion/callback') ||
          currentPath.endsWith('/onboarding/github/callback');
        if (
          !isPlatformNamespace(router) &&
          !currentPath.includes('/onboarding') &&
          !currentPath.endsWith('/accept-terms') &&
          // The session is not loaded yet (a hard reload fires the shell's first calls before
          // /me answers) or the person is still signing in: whether the terms or the onboarding
          // come first is not known, so nothing is guessed here. gatesGuard decides once the
          // claims are in hand.
          tokenStore.claims() !== null &&
          !isLoginPath(currentPath) &&
          !onSignInFlowPage(currentPath) &&
          !onLinkCallback
        ) {
          // The gateway refuses everything while the onboarding is open, terms included, so the
          // first refused call of an account that also owes the terms lands here: send it to the
          // terms, which come first, not to the onboarding.
          const screen = tokenStore.termsReacceptanceRequired() ? 'accept-terms' : 'onboarding';
          const gate = `/${screen}` as const;
          announceGate(gate, toast, i18n);
          void router.navigateByUrl(
            activeOrganizationSlug() || isPlatformNamespace(router) ? gateTree(screen) : gate,
          );
        }
        return throwError(() => apiError);
      }

      case 'terms-pending':
        // Scenario 6: the active version's enforcementDate crosses while the session is
        // already open — the next request just starts failing, with no event to wait for.
        // The claim is still `false` from the last /me, so gatesGuard would let Back or any
        // link leave /accept-terms and the next request would bounce the user right back.
        tokenStore.patchClaims({ termsReacceptanceRequired: true });
        if (!router.url.endsWith('/accept-terms')) {
          announceGate('/accept-terms', toast, i18n);
          void router.navigateByUrl(
            activeOrganizationSlug() || isPlatformNamespace(router)
              ? gateTree('accept-terms')
              : '/accept-terms',
          );
        }
        return throwError(() => apiError);

      case 'service-unavailable': {
        if (
          currentReq.context.get(SKIP_SERVICE_UNAVAILABLE_RETRY) ||
          currentReq.context.get(RETRIED_503) ||
          !RETRYABLE_METHODS.has(currentReq.method)
        ) {
          if (!currentReq.context.get(SKIP_ERROR_TOAST)) {
            toast.error(apiError.message);
          }
          return throwError(() => apiError);
        }
        // The contract puts the wait in the body (`params.retryAfterSeconds`); the header is the
        // fallback. The wait is capped: a service asking for an hour is retried after the cap
        // instead of leaving the request hanging for an hour.
        const bodyParam = apiError.params['retryAfterSeconds'];
        const headerRaw = error.headers.get('Retry-After');
        const bodyRetry = bodyParam === undefined ? Number.NaN : Number(bodyParam);
        const headerRetry = headerRaw === null ? Number.NaN : Number(headerRaw);
        const asked = Number.isFinite(bodyRetry)
          ? Math.max(0, bodyRetry)
          : Number.isFinite(headerRetry)
            ? Math.max(0, headerRetry)
            : 1;
        const retryAfterSeconds = Math.min(asked, MAX_RETRY_AFTER_SECONDS);
        // Options may share a context across calls. Keep the retry marker on this retry only.
        const retryContext = new HttpContext();
        for (const token of currentReq.context.keys()) {
          retryContext.set(token, currentReq.context.get(token));
        }
        retryContext.set(RETRIED_503, true);
        const retryReq = currentReq.clone({ context: retryContext });
        return timer(retryAfterSeconds * 1000).pipe(
          switchMap(() =>
            next(retryReq).pipe(
              catchError((retryErr: unknown) => handleHttpError(retryErr, retryReq)),
            ),
          ),
        );
      }

      default:
        if (!(slug && INLINE_HANDLED.has(slug)) && !currentReq.context.get(SKIP_ERROR_TOAST)) {
          toast.error(apiError.message);
        }
        return throwError(() => apiError);
    }
  };

  return next(req).pipe(
    tap(event => {
      if (event instanceof HttpResponse) connectionNotice.answered();
    }),
    catchError((error: unknown) => handleHttpError(error, req)),
  );
};

function isLoginPath(url: string): boolean {
  const path = url.split(/[?#]/, 1)[0] ?? '';
  return path.split('/').includes('login');
}
