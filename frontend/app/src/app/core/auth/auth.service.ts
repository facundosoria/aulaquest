import { HttpClient, HttpContext, HttpResourceRef } from '@angular/common/http';
import { computed, effect, inject, Injectable, signal } from '@angular/core';
import { Router } from '@angular/router';

import {
  catchError,
  defaultIfEmpty,
  defer,
  finalize,
  filter,
  firstValueFrom,
  from,
  map,
  Observable,
  of,
  shareReplay,
  switchMap,
  tap,
  throwError,
} from 'rxjs';

import { AppearanceService } from '@2026-p4-fe/ui';

import { API } from '../config/api.config';
import { HttpGenericService, skipErrorToast } from '../http';
import {
  REQUEST_SESSION_NAMESPACE,
  SILENT_AUTH_CHECK,
  SKIP_ERROR_TOAST,
} from '../interceptors/auth-context.tokens';
import { BOOT_SESSION_CHECK, httpStatusOf } from '../interceptors/auth.interceptor';
import { clearDevGatewayIdentity, publishDevGatewayIdentity } from './dev-gateway-identity';
import { resetSessionState } from './session-reset';
import { SessionNoticeService } from './session-notice.service';
import {
  ActivateAccountRequest,
  AlternateCodeRequest,
  AlternateCodeResponse,
  GestorRegistrationRequest,
  isLoginChallenge,
  LoginRequest,
  LoginResponse,
  MeResponse,
  OnboardingRequest,
  PasswordChangeRequest,
  PasswordResetConfirmRequest,
  PasswordResetRequest,
  ProfessorRegistrationRequest,
  ResendActivationRequest,
  Role,
  SecondaryResetResponse,
  SessionResponse,
  StudentRegistrationRequest,
  Verify2faRequest,
} from '../models/auth.model';
import { I18nPort } from '../i18n';
import { LoggerService } from '../logger/logger.service';
import { ApiError } from '../models/problem-details.model';
import { organizationLoginTree } from '../organization/organization-route.util';
import { organizationSlugFromUrl } from '../organization/organization-slug.util';
import { OrganizationScopedStorageService } from '../organization/organization-scoped-storage.service';
import { ToastService } from '../services/toast.service';
import { TokenStoreService } from '../services/token-store.service';
import { UserCapabilitiesService } from '../services/user-capabilities.service';
import {
  isPlatformNamespace,
  sessionNamespaceFromLocation,
  type SessionNamespace,
} from './auth-navigation.util';

import { PracticalLaunchHandoff } from '../../features/challenges/practical-challenges/data-access/practical-launch-handoff';

interface CurrentUser {
  id: string;
  email: string;
  firstName: string;
  lastName: string;
  role: string;
  legajo?: string | null;
  /** Presigned photo url (valid ~1h), or null when the user has no photo. */
  avatarUrl?: string | null;
}

/** localStorage key used by the UI kit's AppearanceService. */
const APPEARANCE_STORAGE_KEY = 'generic-ui-appearance';
const NO_REFRESH_RESPONSE = Symbol('no-refresh-response');

/** The login, 2FA and Google screens tell a failed sign-in, the read of the claims included. */
const QUIET = { quiet: true };

/** Coordinates authentication commands and the cookie-backed user session. */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private static readonly REFRESH_LOCK = 'fu-auth-refresh';

  private readonly http = inject(HttpClient);
  private readonly router = inject(Router, { optional: true });
  private readonly genericHttp = inject(HttpGenericService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly userCapabilities = inject(UserCapabilitiesService);
  private readonly organizationStorage = inject(OrganizationScopedStorageService);
  private readonly appearanceService = inject(AppearanceService);
  private readonly launchHandoff = inject(PracticalLaunchHandoff);
  private readonly toast = inject(ToastService);
  private readonly logger = inject(LoggerService);
  private readonly sessionNotice = inject(SessionNoticeService);
  // Optional: without the i18n layer the session warnings are skipped, never shown as raw keys.
  private readonly i18n = inject(I18nPort, { optional: true });

  /** Compatibility signals consumed by monolith features pending migration. */
  readonly isAuthenticated = this.tokenStore.isAuthenticated;
  readonly currentUser = signal<CurrentUser | null>(null);
  readonly roles = computed(() => this.currentUser()?.role);

  private refreshInFlight$: Observable<SessionResponse> | null = null;
  private silentRefreshTimer: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    this.tokenStore.registerRemoteSessionCleanup(() =>
      this.clearLocalSession({ broadcast: false }),
    );
    // Follows the session subject, including a logout broadcast from another tab, so no
    // student-scoped hand-over state survives an auth boundary.
    effect(() => this.launchHandoff.bindSession(this.tokenStore.userId()));
  }

  /**
   * Password step. Answers with a second-factor challenge, or with a session when a trusted-device
   * cookie skipped it; in that case the claims are loaded like after a verified code. Every caller
   * (the login and the re-authentication before deleting a user) explains its own failure.
   */
  login(body: LoginRequest): Observable<LoginResponse> {
    const isPlatformLogin = isPlatformNamespace(this.router);
    return this.http
      .post<LoginResponse>(
        isPlatformLogin ? API.platformLogin : API.login,
        isPlatformLogin ? body : this.withOrganizationSlug(body),
        { context: skipErrorToast() },
      )
      .pipe(
        switchMap(response =>
          isLoginChallenge(response) ? of(response) : this.adoptSession(response, QUIET),
        ),
      );
  }

  /**
   * Completes the second login step and loads the claims represented by the
   * HttpOnly session cookies. The code screen explains its failure.
   */
  verify2fa(body: Verify2faRequest): Observable<SessionResponse> {
    return this.http
      .post<SessionResponse>(
        isPlatformNamespace(this.router) ? API.platformVerify2fa : API.verify2fa,
        isPlatformNamespace(this.router) ? body : this.withOrganizationSlug(body),
        { context: skipErrorToast() },
      )
      .pipe(switchMap(session => this.adoptSession(session, QUIET)));
  }

  /**
   * Loads the claims of a session the server just issued in the HttpOnly cookies.
   * Used when a flow other than the login code opens that same session.
   *
   * @param options `quiet` when the caller tells a failed read of the claims itself; otherwise the
   *   global toast tells it
   */
  adoptSession(
    session: SessionResponse,
    options: { quiet?: boolean } = {},
  ): Observable<SessionResponse> {
    this.scheduleSilentRefresh(session.expiresIn);
    return this.populateClaims(session, options);
  }

  /**
   * Signs in with a Google account that is already linked. Google replaces the password, not the
   * second factor: like the password step, it answers with a challenge, or with a session when a
   * trusted-device cookie skipped it (the claims are loaded then). The button explains its failure.
   */
  loginWithGoogle(credential: string): Observable<LoginResponse> {
    const url = isPlatformNamespace(this.router) ? API.platformGoogleLogin : API.googleLogin;
    return this.http
      .post<LoginResponse>(url, { credential }, { context: skipErrorToast() })
      .pipe(
        switchMap(response =>
          isLoginChallenge(response) ? of(response) : this.adoptSession(response, QUIET),
        ),
      );
  }

  /**
   * Shares one refresh request between concurrent callers in this tab. `quiet` only skips the
   * error toast, for a screen that shows the failure or goes on without it; `silent` also keeps a
   * 401 from ending the session.
   *
   * Note: concurrent callers share the in-flight request and therefore receive the HttpContext
   * (e.g. quiet/silent flags) configured by the first caller that initiated the request.
   */
  refresh(
    options: {
      silent?: boolean;
      boot?: boolean;
      quiet?: boolean;
      namespace?: SessionNamespace;
      organizationSlug?: string;
    } = {},
  ): Observable<SessionResponse> {
    if (this.refreshInFlight$) {
      return this.refreshInFlight$;
    }

    // A silent refresh (at boot, or scheduled) explains its own failure: a banner on /login, or the
    // session warning toast. The interceptor must not add its error toast on top.
    const context = new HttpContext()
      .set(SILENT_AUTH_CHECK, options.silent ?? false)
      .set(SKIP_ERROR_TOAST, (options.silent ?? false) || (options.quiet ?? false))
      .set(BOOT_SESSION_CHECK, options.boot ?? false)
      .set(REQUEST_SESSION_NAMESPACE, options.namespace ?? null);
    this.refreshInFlight$ = this.postRefresh(
      context,
      options.namespace ?? this.sessionNamespace(),
      options.organizationSlug,
    ).pipe(
      tap(session => this.scheduleSilentRefresh(session.expiresIn)),
      // The claims read that ends the refresh is as quiet as the refresh itself.
      switchMap(session =>
        this.populateClaims(session, {
          quiet: (options.silent ?? false) || (options.quiet ?? false),
          namespace: options.namespace,
        }),
      ),
      finalize(() => {
        this.refreshInFlight$ = null;
      }),
      shareReplay(1),
    );
    return this.refreshInFlight$;
  }

  /**
   * Serializes refresh-token rotation across browser tabs to avoid presenting
   * the same rotating cookie twice.
   */
  private postRefresh(
    context: HttpContext,
    namespace?: SessionNamespace,
    organizationSlug?: string,
  ): Observable<SessionResponse> {
    const platform = namespace === 'platform';
    const url = platform ? API.platformRefresh : API.refresh;
    const body = platform ? {} : organizationSlug ? { organizationSlug } : this.refreshBody();
    const request = (): Observable<SessionResponse> =>
      this.http.post<SessionResponse>(url, body, { context });
    if (typeof navigator === 'undefined' || !navigator.locks) {
      return request();
    }

    return defer(() =>
      from(
        navigator.locks.request(AuthService.REFRESH_LOCK, () =>
          firstValueFrom(request().pipe(defaultIfEmpty(NO_REFRESH_RESPONSE))),
        ),
      ).pipe(filter((session): session is SessionResponse => session !== NO_REFRESH_RESPONSE)),
    );
  }

  /**
   * Loads account claims after a session is established.
   *
   * @param options `quiet` when the request that opened the session was quiet: its caller tells a
   *   failed sign-in, the read of the claims that ends it included
   */
  private populateClaims(
    session: SessionResponse,
    options: { quiet?: boolean; namespace?: SessionNamespace } = {},
  ): Observable<SessionResponse> {
    this.tokenStore.markSessionEstablished(options.namespace);
    this.sessionNotice.lossReason.set(null);
    return this.me({ silent: options.quiet ?? false, namespace: options.namespace }).pipe(
      switchMap(me => {
        // The backend refuses tokens to a suspended account, but `GET /me` skips the account gate:
        // a suspension landing right after the token is never stored as a session.
        if (me.accountStatus === 'SUSPENDED') {
          this.clearLocalSession({ namespace: options.namespace });
          return throwError(
            () =>
              new ApiError(
                {
                  type: 'https://tpi.utn.frc/errors/account-suspended',
                  title: 'Account suspended',
                  status: 403,
                  detail: '',
                  instance: '',
                  requestId: '',
                },
                'account-suspended',
              ),
          );
        }
        this.storeCurrentUser(me);
        return of(session);
      }),
    );
  }

  private scheduleSilentRefresh(expiresInSeconds: number): void {
    if (this.silentRefreshTimer) {
      clearTimeout(this.silentRefreshTimer);
    }
    const fireInMilliseconds = Math.max((expiresInSeconds - 60) * 1000, 5000);
    this.silentRefreshTimer = setTimeout(() => {
      // Public platform recovery pages can be visited while the organization session stays open.
      const namespace = this.tokenStore.userId()
        ? this.tokenStore.organizationId() === null
          ? 'platform'
          : 'organization'
        : undefined;
      this.refresh({
        silent: true,
        namespace,
        organizationSlug: this.tokenStore.organizationSlug() ?? undefined,
      }).subscribe({
        // The timer fires about a minute before the session ends, so a failure here is the last
        // chance to tell the person before they are signed out. A 401 means the server rejected
        // the session (expired, or replaced from another device), which is not a connection problem.
        error: (error: unknown) => {
          const status = httpStatusOf(error);
          this.logger.warn('Scheduled session refresh failed', { status });
          if (status === 401) {
            this.endRejectedSession();
            return;
          }
          this.warnUser('auth.session.renewFailed');
        },
      });
    }, fireInMilliseconds);
  }

  /**
   * The server rejected the refresh token (expired, rotated or replaced): the session is gone, so
   * the person goes to the login of the organization they were in, with the page they were on as
   * `returnUrl` and the expiry banner, instead of staying on screens whose calls all fail.
   */
  private endRejectedSession(): void {
    const router = this.router;
    const slug =
      this.organizationSlugFromPath() ??
      this.tokenStore.organizationSlug() ??
      this.tokenStore.rememberedOrganizationSlug();
    const url = this.currentUrl();
    this.clearLocalSession();
    if (!router || url.split(/[?#]/, 1)[0]?.split('/').includes('login')) return;
    const tree = organizationLoginTree(router, url, slug, 'session-expired');
    void router.navigateByUrl(tree);
  }

  /**
   * Shows a translated warning toast. Nothing when the i18n layer is missing or the dictionary is
   * still loading, because t() would answer with the raw key.
   */
  private warnUser(key: string): void {
    if (!this.i18n?.has(key)) return;
    this.toast.warning(this.i18n.t(key));
  }

  logout(): Observable<void> {
    // The warning below replaces the generic error toast, so the interceptor stays quiet.
    const context = skipErrorToast();
    return this.http.post<void>(API.logout, {}, { context }).pipe(
      catchError((error: unknown) => {
        // A 401 means the session was already gone: there is nothing left to revoke.
        if (httpStatusOf(error) !== 401) this.warnUser('auth.session.logoutNotConfirmed');
        return of(undefined);
      }),
      finalize(() => this.clearLocalSession()),
    );
  }

  clearLocalSession(
    options: { broadcast?: boolean; keepHint?: boolean; namespace?: SessionNamespace } = {},
  ): void {
    if (this.silentRefreshTimer) {
      clearTimeout(this.silentRefreshTimer);
      this.silentRefreshTimer = null;
    }
    this.organizationStorage.clearCurrentAccount();
    this.userCapabilities.clearSession();
    this.tokenStore.clear(options);
    this.currentUser.set(null);
    resetSessionState();
    this.launchHandoff.bindSession(null);
    clearDevGatewayIdentity();
  }

  /**
   * App boot: restores the session unless the server already answered "no session" for the
   * namespace this URL belongs to, which would only produce two 401s (`/me`, refresh) in every
   * cold load. The namespace comes from the real browser URL: the router has not resolved its own
   * `url` yet. A browser with no recorded answer for that namespace (first visit, a session that
   * predates the hint, or a hint written before the namespaces were separated) asks once and
   * records the result. Flows that receive cookies the server just set (magic links, invitations)
   * call restoreSession() directly instead. Any future flow that returns to the app by redirect
   * with freshly set cookies (redirect SSO, a magic link landing on a page that does not call
   * restoreSession()) must do the same, or mark the session established, before the next boot.
   */
  restoreSessionOnBoot(): Observable<void> {
    const namespace = sessionNamespaceFromLocation();
    return this.tokenStore.sessionHint(namespace) === 'signed-out'
      ? of(undefined)
      : this.restoreSession({ reportLoss: true, namespace });
  }

  /**
   * Restores the cookie-backed session without failing application startup. Only a 401 from the
   * server counts as "no session": a network error or 5xx leaves the hint alone, so the next load
   * tries again once the backend is back.
   */
  restoreSession(
    options: { reportLoss?: boolean; namespace?: SessionNamespace; organizationSlug?: string } = {},
  ): Observable<void> {
    const context = new HttpContext()
      .set(SILENT_AUTH_CHECK, true)
      .set(SKIP_ERROR_TOAST, true)
      .set(BOOT_SESSION_CHECK, true)
      .set(REQUEST_SESSION_NAMESPACE, options.namespace ?? null);
    // Only a person who had a session earns an explanation; a first visit is not an expiry. Only the
    // app boot reports it: other callers (invitations) handle their own failure.
    const hadSession =
      this.tokenStore.sessionHint(options.namespace ?? sessionNamespaceFromLocation()) ===
      'signed-in';
    // A suspended account is not a gate to wait on: its session ends and the login explains why.
    // `GET /me` skips the account gate, so it can still answer during the gateway's session cache.
    const endSuspendedSession = (): Observable<void> => {
      this.clearLocalSession({ broadcast: false, namespace: options.namespace });
      if (hadSession && options.reportLoss) this.sessionNotice.lossReason.set('account-suspended');
      return of(undefined);
    };
    return this.http.get<MeResponse>(API.me, { context }).pipe(
      switchMap(me => {
        if (me.accountStatus === 'SUSPENDED') return endSuspendedSession();
        this.storeCurrentUser(me);
        return this.silentRefresh(options);
      }),
      catchError((error: unknown) => {
        const isGate =
          error instanceof ApiError &&
          ['pending-account', 'password-change-required', 'onboarding-pending'].includes(
            error.slug ?? '',
          );
        if (isGate) {
          this.tokenStore.markSessionEstablished(options.namespace);
          return this.silentRefresh(options);
        }

        return this.refresh({ ...options, silent: true, boot: true }).pipe(
          map(() => undefined),
          catchError((refreshError: unknown) => {
            if (refreshError instanceof ApiError && refreshError.slug === 'account-suspended') {
              return endSuspendedSession();
            }
            const status = httpStatusOf(refreshError);
            this.clearLocalSession({
              broadcast: false,
              keepHint: status !== 401,
              namespace: options.namespace,
            });
            if (hadSession && options.reportLoss) {
              this.sessionNotice.lossReason.set(
                status === 401 ? 'session-expired' : 'session-restore-failed',
              );
            }
            return of(undefined);
          }),
        );
      }),
      defaultIfEmpty(undefined),
    );
  }

  /** Re-establishes the in-memory refresh timer after a page reload. */
  private silentRefresh(
    options: { namespace?: SessionNamespace; organizationSlug?: string } = {},
  ): Observable<void> {
    return this.refresh({ ...options, silent: true }).pipe(
      map(() => undefined),
      catchError((error: unknown) => {
        this.logger.warn('Session refresh after reload failed', { status: httpStatusOf(error) });
        return of(undefined);
      }),
    );
  }

  registerStudent(body: StudentRegistrationRequest): Observable<void> {
    return this.http.post<void>(API.registerStudent, body);
  }

  registerProfessor(body: ProfessorRegistrationRequest): Observable<void> {
    return this.http.post<void>(API.registerProfessor, body);
  }

  registerGestor(body: GestorRegistrationRequest): Observable<void> {
    return this.http.post<void>(API.registerGestor, body);
  }

  /** The activation screen explains its failure. */
  activate(body: ActivateAccountRequest): Observable<void> {
    return this.http.post<void>(API.activate, this.withOrganizationSlug(body), {
      context: skipErrorToast(),
    });
  }

  /** The resend screen explains its failure. */
  resendActivation(body: ResendActivationRequest): Observable<void> {
    return this.http.post<void>(API.resendActivation, this.withOrganizationSlug(body), {
      context: skipErrorToast(),
    });
  }

  /** Both password recovery requests: the recovery screen explains their failures. */
  requestPasswordReset(body: PasswordResetRequest): Observable<void> {
    const url = isPlatformNamespace(this.router) ? API.platformPasswordReset : API.passwordReset;
    return this.http.post<void>(url, this.withOrganizationSlug(body), {
      context: skipErrorToast(),
    });
  }

  requestSecondaryPasswordReset(body: PasswordResetRequest): Observable<SecondaryResetResponse> {
    return this.http.post<SecondaryResetResponse>(
      isPlatformNamespace(this.router)
        ? API.platformPasswordResetSecondary
        : API.passwordResetSecondary,
      this.withOrganizationSlug(body),
      { context: skipErrorToast() },
    );
  }

  /** Sends the live login code to another mailbox; the code screen explains its failure. */
  sendAlternateCode(body: AlternateCodeRequest): Observable<AlternateCodeResponse> {
    return this.http.post<AlternateCodeResponse>(
      isPlatformNamespace(this.router) ? API.platformAlternateCode : API.alternateCode,
      this.withOrganizationSlug(body),
      { context: skipErrorToast() },
    );
  }

  /** The confirmation page explains its failure. */
  confirmSecondaryEmailLink(body: { token: string; organizationSlug?: string }): Observable<void> {
    return this.http.post<void>(API.secondaryEmailConfirm, this.withOrganizationSlug(body), {
      context: skipErrorToast(),
    });
  }

  /** The reset screen explains its failure. */
  confirmPasswordReset(body: PasswordResetConfirmRequest): Observable<void> {
    const url = isPlatformNamespace(this.router)
      ? API.platformPasswordResetConfirm
      : API.passwordResetConfirm;
    return this.http.post<void>(url, this.withOrganizationSlug(body), {
      context: skipErrorToast(),
    });
  }

  /** The change-password form (gate page and profile drawer) explains its failure. */
  changePassword(body: PasswordChangeRequest): Observable<void> {
    return this.http.post<void>(API.passwordChange, body, { context: skipErrorToast() });
  }

  /** Refreshes a platform session through its dedicated Users contract. */
  private sessionNamespace(): 'platform' | undefined {
    // The entry URL carries the active organization before stale session claims are replaced.
    if (this.organizationSlugFromPath()) return undefined;
    if (isPlatformNamespace(this.router)) return 'platform';
    if (this.tokenStore.userId()) {
      return this.tokenStore.organizationId() === null ? 'platform' : undefined;
    }
    return undefined;
  }

  private currentUrl(): string {
    const routerUrl = this.router?.url ?? '';
    if (routerUrl && routerUrl !== '/') return routerUrl;
    if (typeof location === 'undefined') return routerUrl || '/';
    return `${location.pathname}${location.search}${location.hash}`;
  }

  private organizationSlugFromPath(): string | null {
    return organizationSlugFromUrl(this.currentUrl());
  }

  private refreshBody(): { organizationSlug?: string } {
    const organizationSlug =
      this.organizationSlugFromPath() ?? this.tokenStore.organizationSlug() ?? undefined;
    return organizationSlug ? { organizationSlug } : {};
  }

  private withOrganizationSlug<T extends { organizationSlug?: string }>(body: T): T {
    const organizationSlug = this.organizationSlugFromPath() ?? this.tokenStore.organizationSlug();
    return organizationSlug && !isPlatformNamespace(this.router)
      ? { ...body, organizationSlug }
      : body;
  }

  /** The onboarding page explains a failed step itself. */
  patchOnboarding(body: OnboardingRequest): Observable<void> {
    return this.http.patch<void>(API.onboarding, body, {
      context: skipErrorToast(),
    });
  }

  /** Updates onboarding claims locally after the server closes the gate. */
  patchOnboardingClaims(): void {
    this.tokenStore.patchClaims({ onb: false });
  }

  /**
   * The signed-in account. A `silent` read is a background one that fails without an error toast.
   */
  me(options: { silent?: boolean; namespace?: SessionNamespace } = {}): Observable<MeResponse> {
    if (!options.silent && !options.namespace) return this.http.get<MeResponse>(API.me);
    const context = new HttpContext().set(REQUEST_SESSION_NAMESPACE, options.namespace ?? null);
    if (options.silent) context.set(SKIP_ERROR_TOAST, true);
    return this.http.get<MeResponse>(API.me, {
      context,
    });
  }

  /** Declarative, optionally enabled read of the signed-in account claims. */
  meResource(enabled: () => boolean): HttpResourceRef<MeResponse | undefined> {
    return this.genericHttp.resource<MeResponse>(() =>
      enabled()
        ? {
            url: API.me,
            context: skipErrorToast(),
          }
        : undefined,
    );
  }

  /** Keeps the photo shown in the shell in sync when the profile changes or removes it. */
  setAvatarUrl(avatarUrl: string | null): void {
    this.currentUser.update(user => (user ? { ...user, avatarUrl } : user));
  }

  /**
   * Asks for a fresh photo url: the presigned one expires after about an hour. A background read
   * the person did not ask for: a failure keeps the current url and shows nothing.
   */
  refreshAvatarUrl(): void {
    const requested = this.currentUser()?.avatarUrl;
    this.me({ silent: true }).subscribe({
      // A photo changed or removed meanwhile wins over this older answer.
      next: me => {
        if (this.currentUser()?.avatarUrl === requested) this.setAvatarUrl(me.avatarUrl ?? null);
      },
      error: () => undefined,
    });
  }

  private storeCurrentUser(me: MeResponse): void {
    this.tokenStore.setFromMe(me);
    this.userCapabilities.sessionEstablished();
    publishDevGatewayIdentity(me.id, [me.role]);
    const legacyRole =
      me.role === 'PROFESSOR'
        ? 'teacher'
        : me.role === 'STUDENT'
          ? 'student'
          : me.role.toLowerCase();
    this.currentUser.set({
      id: me.id,
      email: me.email,
      firstName: me.firstNames,
      lastName: me.lastNames,
      role: legacyRole,
      legajo: me.legajo ?? null,
      avatarUrl: me.avatarUrl ?? null,
    });
    this.launchHandoff.bindSession(me.id);
    this.applyRoleAppearance(me.role);
  }

  /**
   * Staff start in the sober appearance unless the user already picked one. The default is applied
   * without persisting it: `AppearanceService.set` writes to localStorage, which would make it the
   * stored style for the next user of a shared machine.
   */
  private applyRoleAppearance(role: Role): void {
    if (typeof localStorage === 'undefined' || localStorage.getItem(APPEARANCE_STORAGE_KEY)) return;
    const appearance = role === 'STUDENT' ? 'arcade' : 'sober';
    this.appearanceService.appearance.set(appearance);
    document.documentElement.setAttribute('data-appearance', appearance);
  }
}
