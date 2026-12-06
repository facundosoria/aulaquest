import { TestBed } from '@angular/core/testing';
import {
  HttpClient,
  HttpContext,
  HttpContextToken,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, UrlTree } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  CONNECTION_NOTICE_WINDOW_MS,
  SILENT_AUTH_CHECK,
  SKIP_ERROR_TOAST,
  SKIP_SERVICE_UNAVAILABLE_RETRY,
  authInterceptor,
  skipErrorToast,
} from './auth.interceptor';
import { caseConverterInterceptor } from './case-converter.interceptor';
import { AuthService } from '../auth/auth.service';
import { provideFakeI18n } from '../i18n/i18n-testing';
import { ToastService } from '../services/toast.service';
import { TokenStoreService } from '../services/token-store.service';
import { ApiError, ERROR_MESSAGES, GENERIC_ERROR_MESSAGE } from '../models/problem-details.model';
import { I18nPort } from '../i18n/i18n.port';
import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';

describe('authInterceptor', () => {
  let httpClient: HttpClient;
  let httpTestingController: HttpTestingController;
  let authServiceSpy: { clearLocalSession: ReturnType<typeof vi.fn> };
  let routerSpy: {
    navigate: ReturnType<typeof vi.fn>;
    navigateByUrl: ReturnType<typeof vi.fn>;
    parseUrl: ReturnType<typeof vi.fn>;
    currentNavigation: ReturnType<typeof vi.fn>;
    createUrlTree: ReturnType<typeof vi.fn>;
    url: string;
  };
  let toastSpy: { error: ReturnType<typeof vi.fn> };
  let tokenStoreSpy: {
    patchClaims: ReturnType<typeof vi.fn>;
    claims: ReturnType<typeof vi.fn>;
    termsReacceptanceRequired: ReturnType<typeof vi.fn>;
    organizationSlug: ReturnType<typeof vi.fn>;
    rememberedOrganizationSlug: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    authServiceSpy = {
      clearLocalSession: vi.fn(),
    };
    routerSpy = {
      navigate: vi.fn().mockResolvedValue(true),
      navigateByUrl: vi.fn().mockResolvedValue(true),
      currentNavigation: vi.fn((): null => null),
      parseUrl: vi.fn((url: string) => {
        const [urlWithoutFragment, fragment] = url.split('#');
        const [path, query = ''] = (urlWithoutFragment ?? '').split('?');
        return {
          root: { children: { primary: { segments: path?.split('/').filter(Boolean) ?? [] } } },
          queryParams: Object.fromEntries(new URLSearchParams(query)),
          fragment: fragment ?? null,
        } as unknown as UrlTree;
      }),
      createUrlTree: vi.fn(
        (commands: string[], extras: Record<string, unknown> | undefined) =>
          ({ commands, extras }) as unknown as UrlTree,
      ),
      url: '/some-page',
    };
    toastSpy = {
      error: vi.fn(),
    };
    tokenStoreSpy = {
      patchClaims: vi.fn(),
      claims: vi.fn(() => ({})),
      termsReacceptanceRequired: vi.fn(() => false),
      organizationSlug: vi.fn(() => null),
      rememberedOrganizationSlug: vi.fn(() => null),
    };

    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: authServiceSpy },
        { provide: Router, useValue: routerSpy },
        { provide: ToastService, useValue: toastSpy },
        { provide: TokenStoreService, useValue: tokenStoreSpy },
        provideFakeI18n(),
      ],
    });

    httpClient = TestBed.inject(HttpClient);
    httpTestingController = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    window.history.replaceState({}, '', '/');
    httpTestingController.verify();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  describe('401 not-authenticated', () => {
    it('does NOT clear session or navigate to /login when request has SILENT_AUTH_CHECK', () => {
      let errorResponse: unknown;
      const context = new HttpContext().set(SILENT_AUTH_CHECK, true);

      httpClient.get('/api/users/me', { context }).subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      const req = httpTestingController.expectOne('/api/users/me');
      req.flush(
        {
          type: 'https://api.example.com/errors/not-authenticated',
          status: 401,
          title: 'Not Authenticated',
          detail: 'No session cookie provided',
        },
        { status: 401, statusText: 'Unauthorized' },
      );

      expect(authServiceSpy.clearLocalSession).not.toHaveBeenCalled();
      expect(routerSpy.navigate).not.toHaveBeenCalled();
      expect(errorResponse).toBeInstanceOf(ApiError);
      expect((errorResponse as ApiError).slug).toBe('not-authenticated');
    });

    it.each(['/verify-code', '/forgot-password', '/reset?token=abc', '/invitation/register'])(
      'keeps the sign-in flow on %s: no session clearing and no redirect to /login',
      flowUrl => {
        routerSpy.url = flowUrl;
        let errorResponse: unknown;

        httpClient.get('/api/notifications/chat/unread').subscribe({
          next: () => fail('should have failed'),
          error: err => {
            errorResponse = err;
          },
        });

        httpTestingController.expectOne('/api/notifications/chat/unread').flush(
          {
            type: 'https://api.example.com/errors/not-authenticated',
            status: 401,
            title: 'Not Authenticated',
          },
          { status: 401, statusText: 'Unauthorized' },
        );

        expect(authServiceSpy.clearLocalSession).not.toHaveBeenCalled();
        expect(routerSpy.navigate).not.toHaveBeenCalled();
        expect((errorResponse as ApiError).slug).toBe('not-authenticated');
      },
    );

    it('clears local session and sends an unscoped request to platform login', () => {
      let errorResponse: unknown;

      httpClient.get('/api/users/profile/123').subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      const req = httpTestingController.expectOne('/api/users/profile/123');
      req.flush(
        {
          type: 'https://api.example.com/errors/not-authenticated',
          status: 401,
          title: 'Not Authenticated',
          detail: 'Session expired',
        },
        { status: 401, statusText: 'Unauthorized' },
      );

      expect(authServiceSpy.clearLocalSession).toHaveBeenCalledTimes(1);
      expect(routerSpy.createUrlTree).toHaveBeenCalledWith(['/platform', 'login'], {
        queryParams: { reason: 'not-authenticated', returnUrl: '/some-page' },
        fragment: undefined,
      });
      expect(routerSpy.navigateByUrl).toHaveBeenCalledOnce();
      expect(errorResponse).toBeInstanceOf(ApiError);
    });

    it('sends a suspended account straight to the login, never to the account-pending screen', () => {
      httpClient.get('/api/users/profile/123').subscribe({ error: () => undefined });
      httpTestingController.expectOne('/api/users/profile/123').flush(
        {
          type: 'https://tpi.utn.frc/errors/account-suspended',
          status: 403,
          title: 'Account suspended',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(authServiceSpy.clearLocalSession).toHaveBeenCalledOnce();
      expect(routerSpy.createUrlTree).toHaveBeenCalledWith(['/platform', 'login'], {
        queryParams: { reason: 'account-suspended', returnUrl: '/some-page' },
        fragment: undefined,
      });
      expect(routerSpy.navigateByUrl).toHaveBeenCalledOnce();
      expect(routerSpy.navigateByUrl).not.toHaveBeenCalledWith(
        expect.stringContaining('account-pending'),
      );
    });

    it('sends a second 401 on an unscoped page to the organization login after the session was cleared', () => {
      // The first 401 already cleared the claims: only the remembered slug is left.
      tokenStoreSpy.organizationSlug = vi.fn(() => null);
      tokenStoreSpy.rememberedOrganizationSlug = vi.fn(() => 'tup');
      routerSpy.url = '/profile';

      httpClient.get('/api/users/profile/123').subscribe({ error: () => undefined });
      httpTestingController.expectOne('/api/users/profile/123').flush(
        {
          type: 'https://api.example.com/errors/not-authenticated',
          status: 401,
          title: 'Not Authenticated',
        },
        { status: 401, statusText: 'Unauthorized' },
      );

      expect(routerSpy.createUrlTree).toHaveBeenCalledWith(['/o', 'tup', 'login'], {
        queryParams: { reason: 'not-authenticated', returnUrl: '/profile' },
        fragment: undefined,
      });
    });

    it('keeps the incoming organization when router startup has not left root and claims are stale', () => {
      history.replaceState({}, '', '/o/tup/dashboard?tab=grades#top');
      routerSpy.url = '/';
      tokenStoreSpy.organizationSlug = vi.fn(() => 'old');

      httpClient.get('/api/users/me').subscribe({ error: () => undefined });
      httpTestingController.expectOne('/api/users/me').flush(
        {
          type: 'https://api.example.com/errors/not-authenticated',
          status: 401,
          title: 'Not Authenticated',
        },
        { status: 401, statusText: 'Unauthorized' },
      );

      expect(authServiceSpy.clearLocalSession).toHaveBeenCalledOnce();
      expect(routerSpy.createUrlTree).toHaveBeenCalledWith(['/o', 'tup', 'login'], {
        queryParams: {
          tab: 'grades',
          reason: 'not-authenticated',
          returnUrl: '/o/tup/dashboard?tab=grades#top',
        },
        fragment: 'top',
      });
      expect(routerSpy.navigateByUrl).toHaveBeenCalledOnce();
    });

    it('reads a problem body that arrived as text, as a stream does', () => {
      let errorResponse: unknown;

      httpClient
        .get('/api/llm/admin/evaluator-models/d1/chat/stream', { responseType: 'text' })
        .subscribe({
          next: () => fail('should have failed'),
          error: err => {
            errorResponse = err;
          },
        });

      httpTestingController.expectOne('/api/llm/admin/evaluator-models/d1/chat/stream').flush(
        JSON.stringify({
          type: 'https://api.example.com/errors/not-authenticated',
          status: 401,
          title: 'Not Authenticated',
          detail: 'Session expired',
        }),
        { status: 401, statusText: 'Unauthorized' },
      );

      expect(authServiceSpy.clearLocalSession).toHaveBeenCalledTimes(1);
      expect(routerSpy.createUrlTree).toHaveBeenCalledWith(['/platform', 'login'], {
        queryParams: { reason: 'not-authenticated', returnUrl: '/some-page' },
        fragment: undefined,
      });
      expect(routerSpy.navigateByUrl).toHaveBeenCalledOnce();
      expect(errorResponse).toBeInstanceOf(ApiError);
      expect((errorResponse as ApiError).slug).toBe('not-authenticated');
    });
  });

  describe('403 onboarding-pending', () => {
    it.each([
      '/vinculacion/callback',
      '/vinculacion/callback?code=test-code&state=test-state',
      '/onboarding/github/callback',
      '/onboarding/github/callback?code=test-code&state=test-state',
    ])('does not navigate from the OAuth callback %s and propagates the error', callbackUrl => {
      routerSpy.url = callbackUrl;
      let errorResponse: unknown;

      httpClient.get('/api/notifications/unread-count').subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      httpTestingController.expectOne('/api/notifications/unread-count').flush(
        {
          type: 'https://api.example.com/errors/onboarding-pending',
          status: 403,
          title: 'Onboarding Pending',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(routerSpy.navigateByUrl).not.toHaveBeenCalled();
      expect(routerSpy.navigate).not.toHaveBeenCalled();
      expect(errorResponse).toBeInstanceOf(ApiError);
      expect((errorResponse as ApiError).slug).toBe('onboarding-pending');
    });

    it('does not navigate when the browser is on the callback and the router has not resolved it yet', () => {
      routerSpy.url = '/';
      window.history.pushState({}, '', '/vinculacion/callback?code=test-code&state=test-state');
      let errorResponse: unknown;

      httpClient.get('/api/notifications/unread-count').subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      httpTestingController.expectOne('/api/notifications/unread-count').flush(
        {
          type: 'https://api.example.com/errors/onboarding-pending',
          status: 403,
          title: 'Onboarding Pending',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(routerSpy.navigateByUrl).not.toHaveBeenCalled();
      expect(routerSpy.navigate).not.toHaveBeenCalled();
      expect(errorResponse).toBeInstanceOf(ApiError);
      expect((errorResponse as ApiError).slug).toBe('onboarding-pending');
    });

    it('sends an account that also owes the terms to them, not to the onboarding', () => {
      routerSpy.url = '/dashboard';
      tokenStoreSpy.termsReacceptanceRequired.mockReturnValue(true);

      httpClient.get('/api/notifications/unread-count').subscribe({ error: () => undefined });

      httpTestingController.expectOne('/api/notifications/unread-count').flush(
        {
          type: 'https://api.example.com/errors/onboarding-pending',
          status: 403,
          title: 'Onboarding Pending',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(routerSpy.navigateByUrl).toHaveBeenCalledExactlyOnceWith('/accept-terms');
    });

    const flushOnboardingPending = (): void => {
      httpClient.get('/api/backoffice/system-settings').subscribe({ error: () => undefined });

      httpTestingController.expectOne('/api/backoffice/system-settings').flush(
        {
          type: 'https://api.example.com/errors/onboarding-pending',
          status: 403,
          title: 'Onboarding Pending',
        },
        { status: 403, statusText: 'Forbidden' },
      );
    };

    it.each([
      '/login',
      '/o/tup/login',
      '/verify-code',
      '/o/tup/verify-code',
      '/o/tup/forgot-password',
      '/platform/verify-code',
      '/forgot-password',
      '/reset',
      '/activate',
      '/invitation/abc',
      '/staff-invitation/abc',
    ])(
      'stays on %s while signing in: the claims are not loaded to pick between terms and onboarding',
      url => {
        routerSpy.url = url;

        flushOnboardingPending();

        expect(routerSpy.navigateByUrl).not.toHaveBeenCalled();
      },
    );

    it('does not take /login-foo for the sign-in screen', () => {
      routerSpy.url = '/login-foo';

      flushOnboardingPending();

      expect(routerSpy.navigateByUrl).toHaveBeenCalledExactlyOnceWith('/onboarding');
    });

    it('guesses nothing while the claims are not loaded (hard reload), so gatesGuard decides', () => {
      routerSpy.url = '/dashboard';
      tokenStoreSpy.claims.mockReturnValue(null);
      tokenStoreSpy.termsReacceptanceRequired.mockReturnValue(true);

      flushOnboardingPending();

      expect(routerSpy.navigateByUrl).not.toHaveBeenCalled();
    });

    it('does not announce the terms again on /accept-terms with a query string', () => {
      routerSpy.url = '/accept-terms?returnUrl=%2Fdashboard';
      tokenStoreSpy.termsReacceptanceRequired.mockReturnValue(true);

      flushOnboardingPending();

      expect(routerSpy.navigateByUrl).not.toHaveBeenCalled();
    });

    it('sends an account with no terms owed to the onboarding', () => {
      routerSpy.url = '/dashboard';

      httpClient.get('/api/notifications/unread-count').subscribe({ error: () => undefined });

      httpTestingController.expectOne('/api/notifications/unread-count').flush(
        {
          type: 'https://api.example.com/errors/onboarding-pending',
          status: 403,
          title: 'Onboarding Pending',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(routerSpy.navigateByUrl).toHaveBeenCalledExactlyOnceWith('/onboarding');
    });

    it('does not leave /accept-terms for /onboarding: the terms come first', () => {
      routerSpy.url = '/accept-terms';
      let errorResponse: unknown;

      httpClient.get('/api/notifications/unread-count').subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      httpTestingController.expectOne('/api/notifications/unread-count').flush(
        {
          type: 'https://api.example.com/errors/onboarding-pending',
          status: 403,
          title: 'Onboarding Pending',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(routerSpy.navigateByUrl).not.toHaveBeenCalled();
      expect(routerSpy.navigate).not.toHaveBeenCalled();
      expect((errorResponse as ApiError).slug).toBe('onboarding-pending');
    });

    it('navigates from /dashboard to /onboarding and propagates the error', () => {
      routerSpy.url = '/dashboard';
      let errorResponse: unknown;

      httpClient.get('/api/notifications/unread-count').subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      httpTestingController.expectOne('/api/notifications/unread-count').flush(
        {
          type: 'https://api.example.com/errors/onboarding-pending',
          status: 403,
          title: 'Onboarding Pending',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(routerSpy.navigateByUrl).toHaveBeenCalledExactlyOnceWith('/onboarding');
      expect(errorResponse).toBeInstanceOf(ApiError);
      expect((errorResponse as ApiError).slug).toBe('onboarding-pending');
    });
  });

  describe('403 terms-pending', () => {
    it('navigates to /accept-terms at any time (scenario 6), and propagates the error', () => {
      routerSpy.url = '/dashboard';
      let errorResponse: unknown;

      httpClient.get('/api/notifications/unread-count').subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      httpTestingController.expectOne('/api/notifications/unread-count').flush(
        {
          type: 'https://api.example.com/errors/terms-pending',
          status: 403,
          title: 'Terms Pending',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(routerSpy.navigateByUrl).toHaveBeenCalledExactlyOnceWith('/accept-terms');
      expect(errorResponse).toBeInstanceOf(ApiError);
      expect((errorResponse as ApiError).slug).toBe('terms-pending');
    });

    it('flags the claim before navigating, so gatesGuard keeps the user on /accept-terms', () => {
      routerSpy.url = '/dashboard';

      httpClient.get('/api/notifications/unread-count').subscribe({ error: () => undefined });
      httpTestingController.expectOne('/api/notifications/unread-count').flush(
        {
          type: 'https://api.example.com/errors/terms-pending',
          status: 403,
          title: 'Terms Pending',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(tokenStoreSpy.patchClaims).toHaveBeenCalledExactlyOnceWith({
        termsReacceptanceRequired: true,
      });
      expect(tokenStoreSpy.patchClaims).toHaveBeenCalledBefore(routerSpy.navigateByUrl);
    });

    it('does not navigate again when already on /accept-terms', () => {
      routerSpy.url = '/accept-terms';
      let errorResponse: unknown;

      httpClient.get('/api/users/me/terms/accept').subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      httpTestingController.expectOne('/api/users/me/terms/accept').flush(
        {
          type: 'https://api.example.com/errors/terms-pending',
          status: 403,
          title: 'Terms Pending',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(routerSpy.navigateByUrl).not.toHaveBeenCalled();
      expect(errorResponse).toBeInstanceOf(ApiError);
    });
  });

  describe('toast messages', () => {
    it('shows a generic message, not the backend detail, for a type with neither a code nor an agreed text', () => {
      httpClient.get('/api/data').subscribe({ error: () => undefined });

      httpTestingController.expectOne('/api/data').flush(
        {
          type: 'https://api.example.com/errors/brand-new-error',
          status: 500,
          title: 'Brand New',
          detail: 'Something odd happened',
        },
        { status: 500, statusText: 'Server Error' },
      );

      expect(toastSpy.error).toHaveBeenCalledWith(
        'Ocurrió un error inesperado. Volvé a intentarlo en unos segundos.',
      );
      expect(toastSpy.error).not.toHaveBeenCalledWith('Something odd happened');
    });

    it('does not toast types the component shows inline', () => {
      httpClient.get('/api/data').subscribe({ error: () => undefined });

      httpTestingController.expectOne('/api/data').flush(
        {
          type: 'https://api.example.com/errors/duplicate-email',
          status: 409,
          title: 'Conflict',
          detail: 'duplicate key',
        },
        { status: 409, statusText: 'Conflict' },
      );

      expect(toastSpy.error).not.toHaveBeenCalled();
    });

    it('does not toast a duplicate roster entry, which the page shows inline', () => {
      httpClient.get('/api/data').subscribe({ error: () => undefined });

      httpTestingController.expectOne('/api/data').flush(
        {
          type: 'https://api.example.com/errors/duplicate-roster-entry',
          status: 409,
          title: 'Conflict',
          detail: 'Email already in the roster',
        },
        { status: 409, statusText: 'Conflict' },
      );

      expect(toastSpy.error).not.toHaveBeenCalled();
    });

    it.each([
      ['validation', 400],
      ['access-denied', 403],
      ['too-many-attempts', 429],
    ])('toasts %s when the screen did not say it shows it', (slug, status) => {
      httpClient.get('/api/data').subscribe({ error: () => undefined });

      httpTestingController
        .expectOne('/api/data')
        .flush(
          { type: `https://tpi.utn.frc/errors/${slug}`, status, title: 'Rejected' },
          { status, statusText: 'Rejected' },
        );

      expect(toastSpy.error).toHaveBeenCalledTimes(1);
    });

    it.each([
      ['validation', 400],
      ['access-denied', 403],
      ['too-many-attempts', 429],
    ])('leaves %s to a screen that skips the toast', (slug, status) => {
      httpClient
        .get('/api/data', { context: skipErrorToast() })
        .subscribe({ error: () => undefined });

      httpTestingController
        .expectOne('/api/data')
        .flush(
          { type: `https://tpi.utn.frc/errors/${slug}`, status, title: 'Rejected' },
          { status, statusText: 'Rejected' },
        );

      expect(toastSpy.error).not.toHaveBeenCalled();
    });

    it.each([
      ['invalid-password', 400],
      ['invalid-code', 400],
      ['totp-already-active', 409],
      ['totp-not-active', 409],
      ['totp-setup-required', 409],
      ['totp-setup-conflict', 409],
    ])(
      'does not toast %s of the authenticator app, which the card shows inline',
      (slug, status) => {
        let failure: unknown;
        httpClient.post('/api/users/me/totp/setup', {}).subscribe({
          error: (err: unknown) => {
            failure = err;
          },
        });

        httpTestingController.expectOne('/api/users/me/totp/setup').flush(
          {
            type: `https://tpi.utn.frc/errors/${slug}`,
            status,
            title: 'Rejected',
            detail: 'The server explains it in its own words',
          },
          { status, statusText: 'Rejected' },
        );

        expect(toastSpy.error).not.toHaveBeenCalled();
        expect(failure).toBeInstanceOf(ApiError);
        expect((failure as ApiError).slug).toBe(slug);
      },
    );

    it('a wrong password at the authenticator app neither toasts nor closes the session', () => {
      httpClient
        .delete('/api/users/me/totp', { body: { password: 'x', code: '123456' } })
        .subscribe({
          error: () => undefined,
        });

      httpTestingController.expectOne('/api/users/me/totp').flush(
        {
          type: 'https://tpi.utn.frc/errors/invalid-password',
          status: 400,
          title: 'Invalid password',
          detail: 'The password is not correct.',
        },
        { status: 400, statusText: 'Bad Request' },
      );

      expect(toastSpy.error).not.toHaveBeenCalled();
      expect(authServiceSpy.clearLocalSession).not.toHaveBeenCalled();
      expect(routerSpy.navigate).not.toHaveBeenCalled();
    });

    it('does not toast an unknown error when the request sets SKIP_ERROR_TOAST, but still fails the caller', () => {
      let errorResponse: unknown;
      const context = new HttpContext().set(SKIP_ERROR_TOAST, true);

      httpClient.get('/api/users', { context }).subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      httpTestingController.expectOne('/api/users').flush(
        {
          type: 'https://api.example.com/errors/brand-new-error',
          status: 500,
          title: 'Brand New',
          detail: 'Something odd happened',
        },
        { status: 500, statusText: 'Server Error' },
      );

      expect(toastSpy.error).not.toHaveBeenCalled();
      expect(errorResponse).toBeInstanceOf(ApiError);
    });

    it('does not toast the challenge-provisioning refusal when the request skips the toast, but still fails the caller', () => {
      let failure: unknown;
      const context = new HttpContext().set(SKIP_ERROR_TOAST, true);

      httpClient.get('/api/challenges/c-1/content/status', { context }).subscribe({
        error: (err: unknown) => {
          failure = err;
        },
      });

      httpTestingController.expectOne('/api/challenges/c-1/content/status').flush(
        {
          type: 'https://tpi.utn.frc/errors/challenge-provisioning',
          status: 409,
          title: 'Conflict',
          detail: 'The template repository of challenge c-1 is still being created; try again',
          code: 'PRACTICAL_CHALLENGE_PROVISIONING',
          provisioningStatus: 'PROVISIONING',
        },
        { status: 409, statusText: 'Conflict', headers: { 'Retry-After': '3' } },
      );

      expect(toastSpy.error).not.toHaveBeenCalled();
      expect(failure).toBeInstanceOf(ApiError);
      expect((failure as ApiError).problem.status).toBe(409);
      expect((failure as ApiError).code).toBe('PRACTICAL_CHALLENGE_PROVISIONING');
    });

    it('preserves the business code and params of a problem body', () => {
      let failure: unknown;
      const context = new HttpContext().set(SKIP_ERROR_TOAST, true);

      httpClient.get('/api/data', { context }).subscribe({
        error: (err: unknown) => {
          failure = err;
        },
      });

      httpTestingController.expectOne('/api/data').flush(
        {
          type: 'https://tpi.utn.frc/errors/student-git-not-configured',
          status: 422,
          title: 'Unprocessable Entity',
          detail: 'The student has no Git account configured for the course provider.',
          code: 'PRACTICAL_STUDENT_GIT_NOT_CONFIGURED',
          params: { provider: 'github' },
        },
        { status: 422, statusText: 'Unprocessable Entity' },
      );

      expect(failure).toBeInstanceOf(ApiError);
      expect((failure as ApiError).problem.code).toBe('PRACTICAL_STUDENT_GIT_NOT_CONFIGURED');
      expect((failure as ApiError).problem.params).toEqual({ provider: 'github' });
    });
  });

  describe('common error contract (code instead of type)', () => {
    function flushError(url: string, body: object, status: number, headers = {}): unknown {
      let captured: unknown;
      httpClient.get(url).subscribe({
        next: () => fail('should have failed'),
        error: err => {
          captured = err;
        },
      });
      httpTestingController.expectOne(url).flush(body, { status, statusText: 'Error', headers });
      return captured;
    }

    it('closes the session on UNAUTHENTICATED even when the type is about:blank', () => {
      const error = flushError(
        '/api/anything',
        { type: 'about:blank', status: 401, code: 'UNAUTHENTICATED', params: {}, errors: [] },
        401,
      );

      expect(authServiceSpy.clearLocalSession).toHaveBeenCalledTimes(1);
      expect(routerSpy.createUrlTree).toHaveBeenCalledWith(['/platform', 'login'], {
        queryParams: { reason: 'not-authenticated', returnUrl: '/some-page' },
        fragment: undefined,
      });
      expect(routerSpy.navigateByUrl).toHaveBeenCalledOnce();
      expect(error).toBeInstanceOf(ApiError);
      expect((error as ApiError).code).toBe('UNAUTHENTICATED');
    });

    it('recognises a body with no type at all', () => {
      const error = flushError(
        '/api/anything',
        { status: 403, code: 'USERS_PENDING_ACCOUNT', params: { accountStatus: 'PENDING' } },
        403,
      );

      expect(routerSpy.navigateByUrl).toHaveBeenCalledWith('/account-pending');
      expect((error as ApiError).slug).toBe('pending-account');
      expect((error as ApiError).params).toEqual({ accountStatus: 'PENDING' });
    });

    it('routes the password gate by code', () => {
      flushError(
        '/api/a',
        { type: 'about:blank', status: 403, code: 'USERS_PASSWORD_CHANGE_REQUIRED', params: {} },
        403,
      );
      expect(routerSpy.navigateByUrl).toHaveBeenCalledWith('/change-password');
    });

    it('never toasts the backend detail of a code it has no text for while no dictionary is loaded', () => {
      const error = flushError(
        '/api/orders',
        {
          type: 'about:blank',
          status: 409,
          code: 'MARKET_OFFER_OUT_OF_STOCK',
          params: { offerId: 34 },
          detail: 'La oferta no tiene stock disponible.',
        },
        409,
      );

      expect(toastSpy.error).toHaveBeenCalledWith(GENERIC_ERROR_MESSAGE);
      expect((error as ApiError).code).toBe('MARKET_OFFER_OUT_OF_STOCK');
      expect((error as ApiError).slug).toBeNull();
    });

    it('keeps the type authoritative while the service still sends one', () => {
      const error = flushError(
        '/api/users/me',
        {
          type: 'https://tpi.utn.frc/errors/session-closed',
          status: 401,
          code: 'FORBIDDEN',
          params: {},
        },
        401,
      );

      expect((error as ApiError).slug).toBe('session-closed');
    });

    it('leaves a legacy body with status and code (no params) untouched', () => {
      const error = flushError(
        '/api/courses/1/professors',
        { status: 409, code: 'CONFLICT', message: 'Professor assignment is already active' },
        409,
      );

      expect(error).not.toBeInstanceOf(ApiError);
      expect(toastSpy.error).not.toHaveBeenCalled();
      expect(routerSpy.navigate).not.toHaveBeenCalled();
    });

    it('retries a 503 once when it is identified by SERVICE_UNAVAILABLE', async () => {
      let result: unknown;
      httpClient.get('/api/data').subscribe(res => (result = res));

      httpTestingController.expectOne('/api/data').flush(
        {
          type: 'about:blank',
          status: 503,
          code: 'SERVICE_UNAVAILABLE',
          params: { dependency: 'courses', retryAfterSeconds: 0 },
        },
        { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '0' } },
      );
      await new Promise(resolve => setTimeout(resolve, 10));
      httpTestingController.expectOne('/api/data').flush({ ok: true });

      expect(result).toEqual({ ok: true });
    });
  });

  describe('a failure without ProblemDetails', () => {
    const CONNECTION =
      'No pudimos comunicarnos con el servidor. Revisá tu conexión a internet y volvé a intentar en unos segundos.';

    it('tells the user the server could not be reached when there is no response', () => {
      let received: unknown;
      httpClient.get('/api/data').subscribe({ error: (error: unknown) => (received = error) });

      httpTestingController.expectOne('/api/data').error(new ProgressEvent('error'));

      expect(toastSpy.error).toHaveBeenCalledWith(CONNECTION);
      expect(received).toBeInstanceOf(HttpErrorResponse);
    });

    it('also tells it for an HTML error page of the gateway', () => {
      httpClient.get('/api/data').subscribe({ error: () => undefined });

      httpTestingController
        .expectOne('/api/data')
        .flush('<html>502 Bad Gateway</html>', { status: 502, statusText: 'Bad Gateway' });

      expect(toastSpy.error).toHaveBeenCalledTimes(1);
    });

    it('shows a single toast for a burst of failed requests', () => {
      httpClient.get('/api/a').subscribe({ error: () => undefined });
      httpClient.get('/api/b').subscribe({ error: () => undefined });

      httpTestingController.expectOne('/api/a').error(new ProgressEvent('error'));
      httpTestingController.expectOne('/api/b').error(new ProgressEvent('error'));

      expect(toastSpy.error).toHaveBeenCalledTimes(1);
    });

    it('stays silent for the requests that ask for it and leaves other bare errors to the screen', () => {
      httpClient
        .get('/api/a', { context: new HttpContext().set(SKIP_ERROR_TOAST, true) })
        .subscribe({ error: () => undefined });
      httpClient
        .get('/api/b', { context: new HttpContext().set(SILENT_AUTH_CHECK, true) })
        .subscribe({ error: () => undefined });
      httpClient.get('/api/c').subscribe({ error: () => undefined });
      httpClient.get('/api/d').subscribe({ error: () => undefined });

      httpTestingController.expectOne('/api/a').error(new ProgressEvent('error'));
      httpTestingController.expectOne('/api/b').error(new ProgressEvent('error'));
      httpTestingController
        .expectOne('/api/c')
        .flush('not found', { status: 404, statusText: 'Not Found' });
      httpTestingController
        .expectOne('/api/d')
        .flush(null, { status: 500, statusText: 'Server Error' });

      expect(toastSpy.error).not.toHaveBeenCalled();
    });

    describe('over time', () => {
      beforeEach(() => {
        // Only the clock: the requests and the 503 retry keep their real timers.
        vi.useFakeTimers({ toFake: ['Date'] });
        vi.setSystemTime(new Date('2026-10-24T10:00:00Z'));
      });

      afterEach(() => {
        vi.useRealTimers();
      });

      function failOffline(url: string): void {
        httpClient.get(url).subscribe({ error: () => undefined });
        httpTestingController.expectOne(url).error(new ProgressEvent('error'));
      }

      function succeed(url: string): void {
        httpClient.get(url).subscribe();
        httpTestingController.expectOne(url).flush({ ok: true });
      }

      it('does not repeat the toast while the connection stays down, however long it lasts', () => {
        failOffline('/api/poll');
        vi.advanceTimersByTime(30_000);
        failOffline('/api/poll');
        vi.advanceTimersByTime(30_000);
        failOffline('/api/poll');

        expect(toastSpy.error).toHaveBeenCalledTimes(1);
      });

      it('warns again for a new outage once the server answered and 10 s have passed', () => {
        failOffline('/api/a');
        succeed('/api/b');
        vi.advanceTimersByTime(CONNECTION_NOTICE_WINDOW_MS - 1);
        failOffline('/api/c');
        expect(toastSpy.error).toHaveBeenCalledTimes(1);

        vi.advanceTimersByTime(1);
        failOffline('/api/d');
        expect(toastSpy.error).toHaveBeenCalledTimes(2);
      });

      it('counts an error answered by the server as the connection being back', () => {
        failOffline('/api/a');
        httpClient.get('/api/b').subscribe({ error: () => undefined });
        httpTestingController.expectOne('/api/b').flush(null, { status: 404, statusText: 'Nope' });
        vi.advanceTimersByTime(CONNECTION_NOTICE_WINDOW_MS);
        failOffline('/api/c');

        expect(toastSpy.error).toHaveBeenCalledTimes(2);
      });
    });

    it('shows no toast when a 503 retry succeeds, and keeps the notice for a real outage', async () => {
      let result: unknown;
      httpClient.get('/api/data').subscribe(res => (result = res));
      httpTestingController
        .expectOne('/api/data')
        .flush(
          { type: 'https://api.example.com/errors/service-unavailable', status: 503 },
          { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '0' } },
        );
      await new Promise(resolve => setTimeout(resolve, 10));
      httpTestingController.expectOne('/api/data').flush({ success: true });

      expect(result).toEqual({ success: true });
      expect(toastSpy.error).not.toHaveBeenCalled();

      httpClient.get('/api/other').subscribe({ error: () => undefined });
      httpTestingController.expectOne('/api/other').error(new ProgressEvent('error'));
      expect(toastSpy.error).toHaveBeenCalledTimes(1);
    });

    it('shows a single toast when the 503 retry gets no answer', async () => {
      httpClient.get('/api/data').subscribe({ error: () => undefined });
      httpTestingController
        .expectOne('/api/data')
        .flush(
          { type: 'https://api.example.com/errors/service-unavailable', status: 503 },
          { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '0' } },
        );
      await new Promise(resolve => setTimeout(resolve, 10));
      httpTestingController.expectOne('/api/data').error(new ProgressEvent('error'));

      expect(toastSpy.error).toHaveBeenCalledExactlyOnceWith(CONNECTION);
    });

    it('stays silent for a request cancelled by leaving the screen', () => {
      const subscription = httpClient.get('/api/data').subscribe({ error: () => undefined });
      const request = httpTestingController.expectOne('/api/data');

      // What a route change does to the requests of the screen it destroys.
      subscription.unsubscribe();

      expect(request.cancelled).toBe(true);
      expect(toastSpy.error).not.toHaveBeenCalled();
    });

    it('stays silent for the requests the browser cuts while the page is reloaded or closed', () => {
      // The app has been talking to the server before the person leaves.
      httpClient.get('/api/boot').subscribe();
      httpTestingController.expectOne('/api/boot').flush({ ok: true });

      window.dispatchEvent(new Event('pagehide'));
      httpClient.get('/api/a').subscribe({ error: () => undefined });
      httpTestingController.expectOne('/api/a').error(new ProgressEvent('abort'));
      expect(toastSpy.error).not.toHaveBeenCalled();

      // Restored from the back/forward cache: the page is in use again.
      window.dispatchEvent(new Event('pageshow'));
      httpClient.get('/api/b').subscribe({ error: () => undefined });
      httpTestingController.expectOne('/api/b').error(new ProgressEvent('error'));
      expect(toastSpy.error).toHaveBeenCalledTimes(1);
    });
  });

  describe('503 service-unavailable retry', () => {
    it.each(['sequential', 'concurrent'] as const)(
      'retries each request with shared options independently (%s)',
      async scheduling => {
        const customToken = new HttpContextToken<string>(() => 'default');
        const context = skipErrorToast().set(customToken, 'wire-options');
        const options = { context };
        const results: string[] = [];
        const errors: unknown[] = [];
        const send = (id: string): void => {
          httpClient.get<string>(`/api/data/${id}`, options).subscribe({
            next: result => results.push(result),
            error: error => errors.push(error),
          });
        };
        const unavailable = (id: string): void => {
          httpTestingController
            .expectOne(`/api/data/${id}`)
            .flush(
              { type: 'https://api.example.com/errors/service-unavailable', status: 503 },
              { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '0' } },
            );
        };
        const completeRetry = (id: string): void => {
          const retry = httpTestingController.expectOne(`/api/data/${id}`);
          expect(retry.request.context).not.toBe(context);
          expect(retry.request.context.get(customToken)).toBe('wire-options');
          expect(retry.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
          retry.flush(id);
        };

        send('first');
        if (scheduling === 'concurrent') send('second');
        unavailable('first');
        if (scheduling === 'concurrent') unavailable('second');
        await new Promise(resolve => setTimeout(resolve, 10));
        completeRetry('first');
        if (scheduling === 'sequential') {
          send('second');
          unavailable('second');
          await new Promise(resolve => setTimeout(resolve, 10));
        }
        completeRetry('second');

        expect(results).toEqual(['first', 'second']);
        expect(errors).toEqual([]);
        expect(context.get(customToken)).toBe('wire-options');
        expect(context.get(SKIP_ERROR_TOAST)).toBe(true);
        expect(toastSpy.error).not.toHaveBeenCalled();
      },
    );

    it('waits the seconds the body asks for when there is no Retry-After header', async () => {
      vi.useFakeTimers();
      try {
        httpClient.get('/api/data').subscribe();

        const req1 = httpTestingController.expectOne('/api/data');
        req1.flush(
          {
            type: 'https://api.example.com/errors/service-unavailable',
            status: 503,
            code: 'SERVICE_UNAVAILABLE',
            title: 'Service Unavailable',
            detail: 'The service is not responding',
            params: { retryAfterSeconds: 10 },
          },
          { status: 503, statusText: 'Service Unavailable' },
        );

        // Nothing is retried before the wait the contract states.
        await vi.advanceTimersByTimeAsync(9_000);
        httpTestingController.expectNone('/api/data');

        await vi.advanceTimersByTimeAsync(1_500);
        httpTestingController.expectOne('/api/data').flush({ success: true });
      } finally {
        vi.useRealTimers();
      }
    });

    it('caps the wait at 30 seconds when the service asks for an hour', async () => {
      vi.useFakeTimers();
      try {
        httpClient.get('/api/data').subscribe();

        httpTestingController.expectOne('/api/data').flush(
          {
            type: 'https://api.example.com/errors/service-unavailable',
            status: 503,
            code: 'SERVICE_UNAVAILABLE',
            title: 'Service Unavailable',
            params: { retryAfterSeconds: 3600 },
          },
          { status: 503, statusText: 'Service Unavailable' },
        );

        // The cap: an hour-long wait is honoured as 30 s, not left hanging for an hour.
        await vi.advanceTimersByTimeAsync(29_000);
        httpTestingController.expectNone('/api/data');

        await vi.advanceTimersByTimeAsync(1_500);
        httpTestingController.expectOne('/api/data').flush({ success: true });
      } finally {
        vi.useRealTimers();
      }
    });

    it('retries and succeeds when the retry request succeeds', async () => {
      let result: unknown;

      httpClient.get('/api/data').subscribe(res => (result = res));

      const req1 = httpTestingController.expectOne('/api/data');
      req1.flush(
        {
          type: 'https://api.example.com/errors/service-unavailable',
          status: 503,
          title: 'Service Unavailable',
          detail: 'Database warming up',
        },
        { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '0' } },
      );

      // Await next tick so timer(0) fires switchMap
      await new Promise(resolve => setTimeout(resolve, 10));

      const req2 = httpTestingController.expectOne('/api/data');
      req2.flush({ success: true });

      expect(result).toEqual({ success: true });
      expect(toastSpy.error).not.toHaveBeenCalled();
    });

    it('handles failed 503 retry (503 again) by showing toast and throwing ApiError', async () => {
      let errorResponse: unknown;

      httpClient.get('/api/data').subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      const req1 = httpTestingController.expectOne('/api/data');
      req1.flush(
        {
          type: 'https://api.example.com/errors/service-unavailable',
          status: 503,
          title: 'Service Unavailable',
          detail: 'Down for maintenance',
        },
        { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '0' } },
      );

      await new Promise(resolve => setTimeout(resolve, 10));

      const req2 = httpTestingController.expectOne('/api/data');
      req2.flush(
        {
          type: 'https://api.example.com/errors/service-unavailable',
          status: 503,
          title: 'Service Unavailable',
          detail: 'Still down',
        },
        { status: 503, statusText: 'Service Unavailable' },
      );

      expect(toastSpy.error).toHaveBeenCalledWith(ERROR_MESSAGES['service-unavailable']);
      expect(errorResponse).toBeInstanceOf(ApiError);
      expect((errorResponse as ApiError).slug).toBe('service-unavailable');
      httpTestingController.expectNone('/api/data');
    });

    it('never resends a write on a 503: it may have been applied behind the timeout', async () => {
      let errorResponse: unknown;

      httpClient.patch('/api/course/course-cohorts/c-1/activate', {}).subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      httpTestingController.expectOne('/api/course/course-cohorts/c-1/activate').flush(
        {
          type: 'https://api.example.com/errors/service-unavailable',
          status: 503,
          title: 'Service Unavailable',
        },
        { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '0' } },
      );

      await new Promise(resolve => setTimeout(resolve, 10));

      httpTestingController.expectNone('/api/course/course-cohorts/c-1/activate');
      expect(errorResponse).toBeInstanceOf(ApiError);
      expect((errorResponse as ApiError).slug).toBe('service-unavailable');
      expect(toastSpy.error).toHaveBeenCalledWith(ERROR_MESSAGES['service-unavailable']);
    });

    it('routes failed 503 retry returning 401 through handleHttpError', async () => {
      let errorResponse: unknown;

      httpClient.get('/api/data').subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      const req1 = httpTestingController.expectOne('/api/data');
      req1.flush(
        {
          type: 'https://api.example.com/errors/service-unavailable',
          status: 503,
          title: 'Service Unavailable',
        },
        { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '0' } },
      );

      await new Promise(resolve => setTimeout(resolve, 10));

      const req2 = httpTestingController.expectOne('/api/data');
      req2.flush(
        {
          type: 'https://api.example.com/errors/not-authenticated',
          status: 401,
          title: 'Not Authenticated',
        },
        { status: 401, statusText: 'Unauthorized' },
      );

      expect(authServiceSpy.clearLocalSession).toHaveBeenCalledTimes(1);
      expect(routerSpy.createUrlTree).toHaveBeenCalledWith(['/platform', 'login'], {
        queryParams: { reason: 'not-authenticated', returnUrl: '/some-page' },
        fragment: undefined,
      });
      expect(routerSpy.navigateByUrl).toHaveBeenCalledOnce();
      expect(errorResponse).toBeInstanceOf(ApiError);
    });

    it('does not resend a request that opts out of the automatic retry', async () => {
      vi.useFakeTimers();
      try {
        const url =
          '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1/decision';
        const context = new HttpContext().set(SKIP_SERVICE_UNAVAILABLE_RETRY, true);
        let errorResponse: unknown;

        httpClient.post(url, { decision: 'ACCEPT' }, { context }).subscribe({
          next: () => fail('should have failed'),
          error: err => {
            errorResponse = err;
          },
        });

        httpTestingController.expectOne(url).flush(
          {
            type: 'https://api.example.com/errors/service-unavailable',
            status: 503,
            title: 'Service Unavailable',
          },
          { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '30' } },
        );

        await vi.advanceTimersByTimeAsync(31_000);

        httpTestingController.expectNone(url);
        expect(errorResponse).toBeInstanceOf(ApiError);
        expect((errorResponse as ApiError).slug).toBe('service-unavailable');
        expect((errorResponse as ApiError).problem.retryAfterSeconds).toBe(30);
      } finally {
        vi.useRealTimers();
      }
    });

    it('preserves Retry-After on a silent authoring read', () => {
      const url =
        '/api/practical-challenge/challenges/challenge-1/authoring/operations/operation-1';
      const context = new HttpContext().set(SKIP_ERROR_TOAST, true);
      let errorResponse: unknown;

      httpClient.get(url, { context }).subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      httpTestingController.expectOne(url).flush(
        {
          type: 'https://api.example.com/errors/too-many-attempts',
          status: 429,
          title: 'Too Many Requests',
        },
        { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '7' } },
      );

      expect(errorResponse).toBeInstanceOf(ApiError);
      expect((errorResponse as ApiError).problem.retryAfterSeconds).toBe(7);
    });

    it('routes failed 503 retry returning pending-account through handleHttpError', async () => {
      let errorResponse: unknown;

      httpClient.get('/api/data').subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      const req1 = httpTestingController.expectOne('/api/data');
      req1.flush(
        {
          type: 'https://api.example.com/errors/service-unavailable',
          status: 503,
          title: 'Service Unavailable',
        },
        { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '0' } },
      );

      await new Promise(resolve => setTimeout(resolve, 10));

      const req2 = httpTestingController.expectOne('/api/data');
      req2.flush(
        {
          type: 'https://api.example.com/errors/pending-account',
          status: 403,
          title: 'Pending Account',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(routerSpy.navigateByUrl).toHaveBeenCalledWith('/account-pending');
      expect(errorResponse).toBeInstanceOf(ApiError);
    });
  });
});

describe('authInterceptor in the language the user picked', () => {
  const toastSpy = { error: vi.fn() };

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        {
          provide: Router,
          useValue: {
            navigate: vi.fn(),
            navigateByUrl: vi.fn(),
            currentNavigation: (): null => null,
            url: '/x',
          },
        },
        { provide: ToastService, useValue: toastSpy },
        provideFakeI18n({ 'errors.byType.edit-conflict': en.errors.byType['edit-conflict'] }),
      ],
    });
    await TestBed.inject(I18nPort).setLang('en');
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    toastSpy.error.mockReset();
  });

  it('toasts and propagates the agreed message translated', () => {
    let caught: unknown;
    TestBed.inject(HttpClient)
      .get('/api/data')
      .subscribe({ error: (err: unknown) => (caught = err) });

    TestBed.inject(HttpTestingController).expectOne('/api/data').flush(
      {
        type: 'https://api.example.com/errors/edit-conflict',
        status: 409,
        title: 'Conflict',
        detail: 'version mismatch',
      },
      { status: 409, statusText: 'Conflict' },
    );

    expect(toastSpy.error).toHaveBeenCalledWith(en.errors.byType['edit-conflict']);
    expect((caught as ApiError).message).toBe(en.errors.byType['edit-conflict']);
  });

  it.each([
    ['en', en.errors.byCode.NOTIFICATIONS_CHAT_NOT_A_MEMBER],
    ['es', es.errors.byCode.NOTIFICATIONS_CHAT_NOT_A_MEMBER],
  ] as const)('shows the %s text of a chat error code, not the backend detail', (lang, text) => {
    const errors = (lang === 'en' ? en : es).errors;
    const dictionary: Record<string, string> = { 'errors.unexpected': errors.unexpected };
    for (const [code, message] of Object.entries(errors.byCode)) {
      if (typeof message === 'string') {
        dictionary[`errors.byCode.${code}`] = message;
      }
    }
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        {
          provide: Router,
          useValue: {
            navigate: vi.fn(),
            navigateByUrl: vi.fn(),
            currentNavigation: (): null => null,
            url: '/x',
          },
        },
        { provide: ToastService, useValue: toastSpy },
        provideFakeI18n(dictionary),
      ],
    });
    let caught: unknown;
    TestBed.inject(HttpClient)
      .get('/api/chat/channels/1/read')
      .subscribe({ error: (err: unknown) => (caught = err) });

    TestBed.inject(HttpTestingController).expectOne('/api/chat/channels/1/read').flush(
      {
        status: 403,
        code: 'NOTIFICATIONS_CHAT_NOT_A_MEMBER',
        params: {},
        detail: 'The caller is not a member of the channel.',
      },
      { status: 403, statusText: 'Forbidden' },
    );

    expect(toastSpy.error).toHaveBeenCalledWith(text);
    expect((caught as ApiError).message).toBe(text);
  });
});

describe('authInterceptor gate notices', () => {
  const gates = [
    ['pending-account', '/account-pending', 'auth.gates.accountPending'],
    ['password-change-required', '/change-password', 'auth.gates.passwordChange'],
    ['onboarding-pending', '/onboarding', 'auth.gates.onboardingPending'],
    ['terms-pending', '/accept-terms', 'auth.gates.termsPending'],
  ] as const;
  let router: {
    navigate: ReturnType<typeof vi.fn>;
    navigateByUrl: ReturnType<typeof vi.fn>;
    currentNavigation: () => null;
    url: string;
  };

  beforeEach(() => {
    router = {
      navigate: vi.fn(),
      navigateByUrl: vi.fn(),
      currentNavigation: (): null => null,
      url: '/dashboard',
    };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: Router, useValue: router },
        {
          provide: TokenStoreService,
          useValue: {
            patchClaims: vi.fn(),
            claims: vi.fn(() => ({})),
            termsReacceptanceRequired: vi.fn(() => false),
            organizationSlug: vi.fn(() => null),
            rememberedOrganizationSlug: vi.fn(() => null),
          },
        },
        provideFakeI18n(Object.fromEntries(gates.map(([, , key]) => [key, `notice ${key}`]))),
      ],
    });
  });

  afterEach(() => TestBed.resetTestingModule());

  function failWith(slug: string, times = 1): void {
    for (let i = 0; i < times; i++) {
      TestBed.inject(HttpClient)
        .get('/api/data')
        .subscribe({ error: () => undefined });
    }
    for (const req of TestBed.inject(HttpTestingController).match('/api/data')) {
      req.flush(
        { type: `https://api.example.com/errors/${slug}`, status: 403, title: 'Forbidden' },
        { status: 403, statusText: 'Forbidden' },
      );
    }
  }

  it.each(gates)('explains the %s redirect to %s', (slug, path, key) => {
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');
    failWith(slug);
    expect(info).toHaveBeenCalledExactlyOnceWith(`notice ${key}`);
    expect(info).toHaveBeenCalledBefore(router.navigateByUrl);
    expect(router.navigateByUrl).toHaveBeenCalledWith(path);
  });

  it('shows the notice once when several requests hit the same gate at the same time', () => {
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');
    failWith('terms-pending', 3);
    expect(info).toHaveBeenCalledTimes(1);
  });

  it('stays quiet when the person is already on the gate screen', () => {
    router.url = '/accept-terms';
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');
    failWith('terms-pending');
    expect(info).not.toHaveBeenCalled();
  });
});

describe('authInterceptor with the case converter', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let toast: { error: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    toast = { error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        {
          provide: Router,
          useValue: {
            navigate: vi.fn(),
            navigateByUrl: vi.fn(),
            currentNavigation: (): null => null,
            url: '/x',
          },
        },
        { provide: ToastService, useValue: toast },
        {
          provide: TokenStoreService,
          useValue: {
            patchClaims: vi.fn(),
            claims: vi.fn(() => ({})),
            termsReacceptanceRequired: vi.fn(() => false),
            organizationSlug: vi.fn(() => null),
            rememberedOrganizationSlug: vi.fn(() => null),
          },
        },
        provideFakeI18n(),
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    controller.verify();
    TestBed.resetTestingModule();
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it.each([
    { decision: 'ACCEPT', acceptedPaths: ['src/main/a_B.java'] },
    { decision: 'REJECT', acceptedPaths: [] },
  ])(
    'does not retry or toast a $decision decision 503 and preserves Retry-After',
    async ({ decision, acceptedPaths }) => {
      vi.useFakeTimers();
      const url =
        '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1/decision';
      const context = new HttpContext()
        .set(SKIP_ERROR_TOAST, true)
        .set(SKIP_SERVICE_UNAVAILABLE_RETRY, true);
      let errorResponse: unknown;

      http.post(url, { decision, accepted_paths: acceptedPaths }, { context }).subscribe({
        next: () => fail('should have failed'),
        error: err => {
          errorResponse = err;
        },
      });

      controller.expectOne(url).flush(
        {
          type: 'https://api.example.com/errors/service-unavailable',
          status: 503,
          title: 'Service Unavailable',
        },
        { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '30' } },
      );

      await vi.advanceTimersByTimeAsync(31_000);

      controller.expectNone(url);
      expect(errorResponse).toBeInstanceOf(ApiError);
      expect((errorResponse as ApiError).problem.retryAfterSeconds).toBe(30);
      expect(toast.error).not.toHaveBeenCalled();
    },
  );

  it('keeps Retry-After on a silent polling GET', () => {
    const url = '/api/practical-challenge/challenges/challenge-1/authoring/operations/operation-1';
    const context = new HttpContext().set(SKIP_ERROR_TOAST, true);
    let errorResponse: unknown;

    http.get(url, { context }).subscribe({
      next: () => fail('should have failed'),
      error: err => {
        errorResponse = err;
      },
    });

    controller.expectOne(url).flush(
      {
        type: 'https://api.example.com/errors/too-many-attempts',
        status: 429,
        title: 'Too Many Requests',
      },
      { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '7' } },
    );

    expect(errorResponse).toBeInstanceOf(ApiError);
    expect((errorResponse as ApiError).problem.retryAfterSeconds).toBe(7);
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('converts an HTTP-date Retry-After without lowering the delay', () => {
    vi.useFakeTimers();
    // The header has second precision: from .500, +7.5 s is 00:00:08, so the
    // remaining delay is 7.5 s and must round up to 8, never down to 7.
    vi.setSystemTime(new Date('2026-10-23T00:00:00.500Z'));
    const url = '/api/practical-challenge/challenges/challenge-1/authoring/operations/operation-1';
    const context = new HttpContext().set(SKIP_ERROR_TOAST, true);
    let errorResponse: unknown;

    http.get(url, { context }).subscribe({
      next: () => fail('should have failed'),
      error: err => {
        errorResponse = err;
      },
    });

    controller.expectOne(url).flush(
      {
        type: 'https://api.example.com/errors/too-many-attempts',
        status: 429,
        title: 'Too Many Requests',
      },
      {
        status: 429,
        statusText: 'Too Many Requests',
        headers: { 'Retry-After': new Date(Date.now() + 7_500).toUTCString() },
      },
    );

    expect(errorResponse).toBeInstanceOf(ApiError);
    expect((errorResponse as ApiError).problem.retryAfterSeconds).toBe(8);
  });
});
