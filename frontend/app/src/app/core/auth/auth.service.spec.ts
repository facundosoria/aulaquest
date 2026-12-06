import { provideHttpClient, withInterceptors } from '@angular/common/http';
import type { HttpInterceptorFn } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, inject, signal } from '@angular/core';
import type { EnvironmentProviders, Provider } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, UrlTree } from '@angular/router';
import { EMPTY, firstValueFrom, Observable } from 'rxjs';

import { AppearanceService } from '@2026-p4-fe/ui';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { PracticalLaunchHandoff } from '../../features/challenges/practical-challenges/data-access/practical-launch-handoff';
import { API } from '../config/api.config';
import { provideFakeI18n } from '../i18n/i18n-testing';
import { authInterceptor } from '../interceptors/auth.interceptor';
import { REQUEST_SESSION_NAMESPACE } from '../interceptors/auth-context.tokens';
import {
  BOOT_SESSION_CHECK,
  SILENT_AUTH_CHECK,
  SKIP_ERROR_TOAST,
} from '../interceptors/auth.interceptor';
import { MeResponse, Role } from '../models/auth.model';
import { ApiError } from '../models/problem-details.model';
import { OrganizationScopedStorageService } from '../organization/organization-scoped-storage.service';
import { UserCapabilitiesService } from '../services/user-capabilities.service';
import { ToastService } from '../services/toast.service';
import { TokenStoreService } from '../services/token-store.service';
import { AuthService } from './auth.service';
import { SessionNoticeService } from './session-notice.service';

const APPEARANCE_KEY = 'generic-ui-appearance';

@Component({ standalone: true, template: '' })
class MeResourceConsumer {
  readonly enabled = signal(false);
  readonly resource = inject(AuthService).meResource(() => this.enabled());
}

function meFor(role: Role): MeResponse {
  return {
    id: '1',
    firstNames: 'Ana',
    lastNames: 'Pérez',
    email: 'ana@example.com',
    role,
  } as MeResponse;
}

describe('AuthService.meResource', () => {
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [MeResourceConsumer],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => TestBed.resetTestingModule());

  it('does not read account claims until enabled and suppresses duplicate error toasts', () => {
    const fixture = TestBed.createComponent(MeResourceConsumer);
    TestBed.tick();
    httpMock.expectNone(API.me);

    fixture.componentInstance.enabled.set(true);
    TestBed.tick();
    const request = httpMock.expectOne(API.me);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(meFor('STUDENT'));
    fixture.destroy();
  });
});

describe('AuthService role appearance', () => {
  let httpMock: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-appearance');
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: UserCapabilitiesService,
          useValue: {
            sessionEstablished: (): void => undefined,
            clearSession: (): void => undefined,
          },
        },
        {
          provide: OrganizationScopedStorageService,
          useValue: { clearCurrentAccount: (): void => undefined },
        },
      ],
    });
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    localStorage.clear();
    TestBed.resetTestingModule();
  });

  /** Loads the current user the way startup does, which stores it and applies the role default. */
  function loadUser(role: Role): void {
    TestBed.inject(AuthService)
      .restoreSession()
      .subscribe({ error: () => undefined });
    httpMock.expectOne(API.me).flush(meFor(role));
  }

  it('starts staff in the sober appearance without persisting the default', () => {
    loadUser('PROFESSOR');

    expect(TestBed.inject(AppearanceService).appearance()).toBe('sober');
    expect(document.documentElement.getAttribute('data-appearance')).toBe('sober');
    expect(localStorage.getItem(APPEARANCE_KEY)).toBeNull();
  });

  it('starts students in the arcade appearance, even after staff used the app on the same browser', () => {
    loadUser('ADMIN');
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: UserCapabilitiesService,
          useValue: {
            sessionEstablished: (): void => undefined,
            clearSession: (): void => undefined,
          },
        },
        {
          provide: OrganizationScopedStorageService,
          useValue: { clearCurrentAccount: (): void => undefined },
        },
      ],
    });
    httpMock = TestBed.inject(HttpTestingController);

    loadUser('STUDENT');

    expect(TestBed.inject(AppearanceService).appearance()).toBe('arcade');
    expect(localStorage.getItem(APPEARANCE_KEY)).toBeNull();
  });

  it('keeps an appearance the user picked explicitly', () => {
    localStorage.setItem(APPEARANCE_KEY, 'arcade');
    loadUser('GESTOR');

    expect(TestBed.inject(AppearanceService).appearance()).toBe('arcade');
    expect(localStorage.getItem(APPEARANCE_KEY)).toBe('arcade');
  });
});

describe('AuthService profile photo', () => {
  let httpMock: HttpTestingController;
  let auth: AuthService;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: UserCapabilitiesService,
          useValue: {
            sessionEstablished: (): void => undefined,
            clearSession: (): void => undefined,
          },
        },
        {
          provide: OrganizationScopedStorageService,
          useValue: { clearCurrentAccount: (): void => undefined },
        },
      ],
    });
    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    auth.restoreSession().subscribe({ error: () => undefined });
    httpMock
      .expectOne(API.me)
      .flush({ ...meFor('STUDENT'), avatarUrl: 'https://files.example/ana-1.png' });
  });

  afterEach(() => {
    localStorage.clear();
    TestBed.resetTestingModule();
  });

  it('keeps the photo url of the account in the session', () => {
    expect(auth.currentUser()?.avatarUrl).toBe('https://files.example/ana-1.png');
  });

  it('follows the photo the profile sets or removes', () => {
    auth.setAvatarUrl('https://files.example/ana-2.png');
    expect(auth.currentUser()?.avatarUrl).toBe('https://files.example/ana-2.png');

    auth.setAvatarUrl(null);
    expect(auth.currentUser()?.avatarUrl).toBeNull();
  });

  it('fetches a fresh url when the signed one expired', () => {
    auth.refreshAvatarUrl();
    httpMock
      .expectOne(API.me)
      .flush({ ...meFor('STUDENT'), avatarUrl: 'https://files.example/ana-fresh.png' });

    expect(auth.currentUser()?.avatarUrl).toBe('https://files.example/ana-fresh.png');
  });

  it('ignores a refresh that answers after the photo was removed', () => {
    auth.refreshAvatarUrl();
    auth.setAvatarUrl(null);
    httpMock
      .expectOne(API.me)
      .flush({ ...meFor('STUDENT'), avatarUrl: 'https://files.example/ana-1.png' });

    expect(auth.currentUser()?.avatarUrl).toBeNull();
  });

  it('keeps the current url when the refresh fails', () => {
    auth.refreshAvatarUrl();
    httpMock.expectOne(API.me).flush(null, { status: 500, statusText: 'Server Error' });

    expect(auth.currentUser()?.avatarUrl).toBe('https://files.example/ana-1.png');
  });

  it('refreshes the photo in the background, without an error toast', () => {
    auth.refreshAvatarUrl();
    const request = httpMock.expectOne(API.me);

    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null, { status: 500, statusText: 'Server Error' });
  });
});

describe('AuthService launch handoff isolation', () => {
  let httpMock: HttpTestingController;
  let auth: AuthService;
  let handoff: PracticalLaunchHandoff;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    handoff = TestBed.inject(PracticalLaunchHandoff);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  function adopt(id: string): void {
    auth.restoreSession().subscribe({ error: () => undefined });
    httpMock.expectOne(API.me).flush({ ...meFor('STUDENT'), id });
  }

  it('forgets the late attempts of the student who signed out', () => {
    adopt('stu-1');
    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });

    auth.logout().subscribe({ error: () => undefined });
    httpMock.expectOne(API.logout).flush(null);

    expect(handoff.lateAttempt()).toBeNull();
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
  });

  it('does not hand the late attempts of one account to the next one', () => {
    adopt('stu-1');
    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });

    adopt('stu-2');

    expect(handoff.lateAttempt()).toBeNull();
    handoff.announceLate({ attemptId: 'att-2', queryParams: { alumnoId: 'stu-2' } });
    expect(handoff.lateAttempts().map(attempt => attempt.attemptId)).toEqual(['att-2']);
  });

  it('clears the previous account handoff when a trusted device signs in', () => {
    adopt('stu-1');
    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });

    auth.login({ email: 'usuario14@example.com', password: 'secret' }).subscribe();
    httpMock.expectOne(API.login).flush({ expiresIn: 900, trustedDevice: true });
    httpMock.expectOne(API.me).flush({ ...meFor('STUDENT'), id: 'stu-2' });

    expect(auth.currentUser()?.id).toBe('stu-2');
    expect(handoff.lateAttempt()).toBeNull();
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
  });
});

describe('AuthService.me', () => {
  let httpMock: HttpTestingController;
  let auth: AuthService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('shows errors as usual by default', () => {
    auth.me().subscribe({ error: () => undefined });

    expect(httpMock.expectOne(API.me).request.context.get(SKIP_ERROR_TOAST)).toBe(false);
  });

  it('asks the interceptor for no error toast on a silent background read', () => {
    auth.me({ silent: true }).subscribe({ error: () => undefined });

    expect(httpMock.expectOne(API.me).request.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});

describe('AuthService.restoreSessionOnBoot', () => {
  const PLATFORM_HINT_KEY = 'fu-session-hint:platform';
  const ORGANIZATION_HINT_KEY = 'fu-session-hint:organization';
  const LEGACY_HINT_KEY = 'fu-session-hint';
  let httpMock: HttpTestingController;
  let auth: AuthService;

  beforeEach(() => {
    localStorage.clear();
    history.replaceState({}, '', '/');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
  });

  afterEach(() => {
    localStorage.clear();
    history.replaceState({}, '', '/');
    TestBed.resetTestingModule();
  });

  const unauthorized = { status: 401, statusText: 'Unauthorized' };

  it('does not ask the server when it already said there is no session here', () => {
    localStorage.setItem(PLATFORM_HINT_KEY, '0');
    let completed = false;

    auth.restoreSessionOnBoot().subscribe({ complete: () => (completed = true) });

    httpMock.expectNone(API.me);
    httpMock.expectNone(API.refresh);
    expect(completed).toBe(true);
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('asks the server when the browser has no recorded answer (sessions from before the hint)', () => {
    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });

    httpMock.expectOne(API.me).flush(meFor('STUDENT'));
    httpMock.expectOne(API.platformRefresh);
    expect(auth.isAuthenticated()).toBe(true);
  });

  it('records the sign-in once the session is restored from an empty storage', () => {
    expect(localStorage.getItem(PLATFORM_HINT_KEY)).toBeNull();

    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });
    httpMock.expectOne(API.me).flush(meFor('STUDENT'));

    expect(localStorage.getItem(PLATFORM_HINT_KEY)).toBe('1');
  });

  it('asks the server when this browser signed in before', () => {
    localStorage.setItem(PLATFORM_HINT_KEY, '1');

    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });

    httpMock.expectOne(API.me).flush(meFor('STUDENT'));
    expect(auth.isAuthenticated()).toBe(true);
  });

  it('records "no session" when the server answers 401 to both /me and refresh', () => {
    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });
    httpMock.expectOne(API.me).flush({}, unauthorized);
    httpMock.expectOne(API.platformRefresh).flush({}, unauthorized);

    expect(localStorage.getItem(PLATFORM_HINT_KEY)).toBe('0');
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('keeps the hint when the backend is down at boot, so the next load tries again', () => {
    localStorage.setItem(PLATFORM_HINT_KEY, '1');

    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });
    httpMock.expectOne(API.me).flush({}, { status: 503, statusText: 'Unavailable' });
    httpMock.expectOne(API.platformRefresh).flush({}, { status: 503, statusText: 'Unavailable' });

    expect(localStorage.getItem(PLATFORM_HINT_KEY)).toBe('1');
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('flags the boot requests so only their expected 401 is downgraded in the log', () => {
    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });
    const me = httpMock.expectOne(API.me);
    expect(me.request.context.get(BOOT_SESSION_CHECK)).toBe(true);
    me.flush({}, unauthorized);
    const refresh = httpMock.expectOne(API.platformRefresh);
    expect(refresh.request.context.get(BOOT_SESSION_CHECK)).toBe(true);
    refresh.flush({}, unauthorized);
  });

  it('keeps the boot and the scheduled checks off the error toast: they explain their failure', () => {
    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });
    const me = httpMock.expectOne(API.me);
    expect(me.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    me.flush({}, { status: 503, statusText: 'Unavailable' });
    const refresh = httpMock.expectOne(API.platformRefresh);
    expect(refresh.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    refresh.flush({}, { status: 503, statusText: 'Unavailable' });

    auth.refresh({ silent: true }).subscribe({ error: () => undefined });
    const scheduled = httpMock.expectOne(API.refresh);
    expect(scheduled.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    scheduled.flush({}, unauthorized);
  });

  it('skips only the error toast of a quiet refresh, never the session check', () => {
    auth.refresh({ quiet: true }).subscribe({ error: () => undefined });

    const req = httpMock.expectOne(API.refresh);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.request.context.get(SILENT_AUTH_CHECK)).toBe(false);
    req.flush({}, { status: 503, statusText: 'Unavailable' });
  });

  it('reads the claims as quietly as the request that opened the session', () => {
    const claimsRead = (): boolean => {
      const me = httpMock.expectOne(API.me);
      const quiet = me.request.context.get(SKIP_ERROR_TOAST);
      me.flush(meFor('STUDENT'));
      return quiet;
    };

    // The login screen tells a failed sign-in, the claims read included.
    auth.login({ email: 'a@b.c', password: 'x' }).subscribe({ error: () => undefined });
    httpMock.expectOne(API.login).flush({ expiresIn: 900, trustedDevice: true });
    expect(claimsRead()).toBe(true);

    // A quiet refresh: its caller tells the failure.
    auth.refresh({ quiet: true }).subscribe({ error: () => undefined });
    httpMock.expectOne(API.refresh).flush({ expiresIn: 900 });
    expect(claimsRead()).toBe(true);

    // A session adopted by a caller that does not say it tells the failure: the toast does.
    auth.adoptSession({ expiresIn: 900 }).subscribe({ error: () => undefined });
    expect(claimsRead()).toBe(false);
  });

  it('confirms the onboarding without the error toast: the page explains a failure', () => {
    auth.patchOnboarding({ tourOk: true }).subscribe({ error: () => undefined });

    const req = httpMock.expectOne(API.onboarding);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null);
  });

  it('does not flag the scheduled background refresh as a boot check', () => {
    auth.refresh({ silent: true }).subscribe({ error: () => undefined });

    const req = httpMock.expectOne(API.refresh);
    expect(req.request.context.get(BOOT_SESSION_CHECK)).toBe(false);
    req.flush({}, unauthorized);
  });

  it('keeps restoreSession() asking the server even when the hint says signed-out (cookies set by a link)', () => {
    localStorage.setItem(PLATFORM_HINT_KEY, '0');

    auth.restoreSession().subscribe({ error: () => undefined });

    httpMock.expectOne(API.me).flush(meFor('STUDENT'));
    expect(auth.isAuthenticated()).toBe(true);
  });

  it('does not let a platform sign-out skip the organization boot', () => {
    history.replaceState({}, '', '/o/tup/dashboard');
    localStorage.setItem(PLATFORM_HINT_KEY, '0');

    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });

    const me = httpMock.expectOne(API.me);
    me.flush({ ...meFor('STUDENT'), organizationId: 'org-tup', organizationSlug: 'tup' });
    expect(auth.isAuthenticated()).toBe(true);
    expect(TestBed.inject(TokenStoreService).organizationSlug()).toBe('tup');
    expect(httpMock.expectOne(API.refresh).request.body).toEqual({ organizationSlug: 'tup' });
  });

  it('does not let an organization sign-out skip the platform boot', () => {
    history.replaceState({}, '', '/platform/organizations');
    localStorage.setItem(ORGANIZATION_HINT_KEY, '0');

    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });

    httpMock.expectOne(API.me).flush(meFor('ADMIN'));
    expect(auth.isAuthenticated()).toBe(true);
    expect(TestBed.inject(TokenStoreService).organizationId()).toBeUndefined();
    httpMock.expectOne(API.platformRefresh);
  });

  it('skips the boot when the platform namespace already said there is no session', () => {
    history.replaceState({}, '', '/platform/organizations');
    localStorage.setItem(PLATFORM_HINT_KEY, '0');

    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });

    httpMock.expectNone(API.me);
  });

  it('skips the boot when the organization namespace already said there is no session', () => {
    history.replaceState({}, '', '/o/tup/dashboard');
    localStorage.setItem(ORGANIZATION_HINT_KEY, '0');

    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });

    httpMock.expectNone(API.me);
  });

  it('asks the server when only the legacy shared hint says signed-out', () => {
    history.replaceState({}, '', '/platform/organizations');
    localStorage.setItem(LEGACY_HINT_KEY, '0');

    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });

    httpMock.expectOne(API.me).flush(meFor('ADMIN'));
    expect(auth.isAuthenticated()).toBe(true);
  });

  it('decides the namespace from the browser URL, not from the router url that has not resolved', () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        { provide: Router, useValue: { url: '/o/tup/dashboard' } },
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    history.replaceState({}, '', '/platform/organizations');
    localStorage.setItem(PLATFORM_HINT_KEY, '0');

    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });

    httpMock.expectNone(API.me);
  });

  it('completes cleanly when a scope change cancels refresh while the browser lock is held', async () => {
    const cancelRefreshOnScopeChange: HttpInterceptorFn = (request, next) =>
      request.url === API.platformRefresh ? EMPTY : next(request);
    const originalLocks = Object.getOwnPropertyDescriptor(navigator, 'locks');
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      value: {
        request: (_name: string, callback: () => Promise<unknown>): Promise<unknown> => callback(),
      },
    });

    try {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(withInterceptors([cancelRefreshOnScopeChange])),
          provideHttpClientTesting(),
        ],
      });
      httpMock = TestBed.inject(HttpTestingController);
      auth = TestBed.inject(AuthService);
      const restored = firstValueFrom(auth.restoreSessionOnBoot());

      httpMock.expectOne(API.me).flush({}, unauthorized);

      await expect(restored).resolves.toBeUndefined();
      httpMock.expectNone(API.refresh);
      httpMock.expectNone(API.platformRefresh);
      httpMock.verify();
    } finally {
      if (originalLocks) {
        Object.defineProperty(navigator, 'locks', originalLocks);
      } else {
        Reflect.deleteProperty(navigator, 'locks');
      }
    }
  });
});

describe('AuthService session warnings', () => {
  const HINT_KEY = 'fu-session-hint:platform';
  const unauthorized = { status: 401, statusText: 'Unauthorized' };
  const unavailable = { status: 503, statusText: 'Unavailable' };
  const dictionary = {
    'auth.session.expired': 'expired',
    'auth.session.renewFailed': 'renewFailed',
    'auth.session.logoutNotConfirmed': 'logoutNotConfirmed',
  };
  let httpMock: HttpTestingController;
  let auth: AuthService;
  let warning: ReturnType<typeof vi.spyOn>;

  function setup(
    i18nProvider = provideFakeI18n(dictionary),
    httpProviders: (Provider | EnvironmentProviders)[] = [provideHttpClient()],
  ): void {
    TestBed.configureTestingModule({
      providers: [...httpProviders, provideHttpClientTesting(), i18nProvider],
    });
    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    warning = vi.spyOn(TestBed.inject(ToastService), 'warning');
  }

  beforeEach(() => {
    localStorage.clear();
    history.replaceState({}, '', '/');
  });

  afterEach(() => {
    vi.useRealTimers();
    localStorage.clear();
    history.replaceState({}, '', '/');
    TestBed.resetTestingModule();
  });

  function failBootRestore(status: { status: number; statusText: string }): void {
    auth.restoreSessionOnBoot().subscribe({ error: () => undefined });
    httpMock.expectOne(API.me).flush({}, status);
    httpMock.expectOne(API.platformRefresh).flush({}, status);
  }

  /** Signs in through a refresh and leaves the background refresh timer armed. */
  function armSilentRefresh(me: MeResponse = meFor('STUDENT')): void {
    auth.refresh({ silent: true }).subscribe({ error: () => undefined });
    httpMock.expectOne(API.refresh).flush({ expiresIn: 61 });
    httpMock.expectOne(API.me).flush(me);
  }

  describe('session lost at boot', () => {
    beforeEach(() => setup());

    it('records an expired session for a person who had one, without a toast', () => {
      localStorage.setItem(HINT_KEY, '1');

      failBootRestore(unauthorized);

      expect(TestBed.inject(SessionNoticeService).lossReason()).toBe('session-expired');
      expect(warning).not.toHaveBeenCalled();
    });

    it('records a failed restore when the backend was unreachable', () => {
      localStorage.setItem(HINT_KEY, '1');

      failBootRestore(unavailable);

      expect(TestBed.inject(SessionNoticeService).lossReason()).toBe('session-restore-failed');
    });

    it('records nothing for a first visit with no earlier session', () => {
      failBootRestore(unauthorized);

      expect(TestBed.inject(SessionNoticeService).lossReason()).toBeNull();
    });

    it('records nothing when another flow restores the session (invitations handle their own failure)', () => {
      localStorage.setItem(HINT_KEY, '1');

      auth.restoreSession().subscribe({ error: () => undefined });
      httpMock.expectOne(API.me).flush({}, unauthorized);
      httpMock.expectOne(API.refresh).flush({}, unauthorized);

      expect(TestBed.inject(SessionNoticeService).lossReason()).toBeNull();
    });

    it('ends the session of an account /me reports as suspended instead of keeping it', () => {
      localStorage.setItem(HINT_KEY, '1');

      auth.restoreSessionOnBoot().subscribe({ error: () => undefined });
      httpMock.expectOne(API.me).flush({ ...meFor('STUDENT'), accountStatus: 'SUSPENDED' });
      httpMock.expectNone(API.refresh);

      expect(auth.currentUser()).toBeNull();
      expect(localStorage.getItem(HINT_KEY)).toBe('0');
      expect(TestBed.inject(SessionNoticeService).lossReason()).toBe('account-suspended');
    });

    it('forgets the loss once a session is established again', () => {
      localStorage.setItem(HINT_KEY, '1');
      failBootRestore(unauthorized);

      armSilentRefresh();

      expect(TestBed.inject(SessionNoticeService).lossReason()).toBeNull();
    });
  });

  describe('suspended account answered by the refresh at boot', () => {
    beforeEach(() =>
      setup(provideFakeI18n(dictionary), [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
      ]),
    );

    it('ends the session and explains the suspension, never "could not restore"', () => {
      localStorage.setItem(HINT_KEY, '1');

      auth.restoreSessionOnBoot().subscribe({ error: () => undefined });
      httpMock.expectOne(API.me).flush({}, unauthorized);
      httpMock.expectOne(API.platformRefresh).flush(
        {
          type: 'https://tpi.utn.frc/errors/account-suspended',
          status: 403,
          title: 'Account suspended',
        },
        { status: 403, statusText: 'Forbidden' },
      );

      expect(localStorage.getItem(HINT_KEY)).toBe('0');
      expect(TestBed.inject(SessionNoticeService).lossReason()).toBe('account-suspended');
    });

    it('never stores a session whose /me reports a suspension right after the token', () => {
      let failure: unknown;
      auth.refresh({ silent: true }).subscribe({
        error: (error: unknown) => {
          failure = error;
        },
      });
      httpMock.expectOne(API.refresh).flush({ expiresIn: 600 });
      httpMock.expectOne(API.me).flush({ ...meFor('STUDENT'), accountStatus: 'SUSPENDED' });

      expect((failure as ApiError).slug).toBe('account-suspended');
      expect(auth.isAuthenticated()).toBe(false);
      expect(auth.currentUser()).toBeNull();
    });
  });

  describe('logout', () => {
    beforeEach(() => setup());

    it('warns that the server did not confirm it, and still clears the local session', () => {
      auth.logout().subscribe({ error: () => undefined });
      const req = httpMock.expectOne(API.logout);
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      req.flush({}, unavailable);

      expect(warning).toHaveBeenCalledWith('logoutNotConfirmed');
      expect(auth.isAuthenticated()).toBe(false);
    });

    it('does not warn when the session was already gone', () => {
      auth.logout().subscribe({ error: () => undefined });
      httpMock.expectOne(API.logout).flush({}, unauthorized);

      expect(warning).not.toHaveBeenCalled();
    });
  });

  describe('scheduled renewal', () => {
    beforeEach(() => {
      setup();
      vi.useFakeTimers();
    });

    it('clears the session and redirects to the organization login keeping the page when the server rejects the renewal', () => {
      const router = TestBed.inject(Router);
      vi.spyOn(router, 'url', 'get').mockReturnValue('/o/tup/courses/c1?tab=nodes');
      const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      armSilentRefresh();
      expect(auth.isAuthenticated()).toBe(true);

      vi.advanceTimersByTime(5000);
      httpMock.expectOne(API.refresh).flush({}, unauthorized);

      expect(auth.isAuthenticated()).toBe(false);
      expect(navigate).toHaveBeenCalledTimes(1);
      const target = router.serializeUrl(navigate.mock.calls[0][0] as UrlTree);
      expect(target).toContain('/o/tup/login');
      expect(target).toContain('reason=session-expired');
      expect(target).toContain('returnUrl=');
      expect(decodeURIComponent(target)).toContain('/o/tup/courses/c1?tab=nodes');
    });

    it('does not redirect again when the person is already on the login', () => {
      const router = TestBed.inject(Router);
      vi.spyOn(router, 'url', 'get').mockReturnValue('/o/tup/login');
      const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      armSilentRefresh();

      vi.advanceTimersByTime(5000);
      httpMock.expectOne(API.refresh).flush({}, unauthorized);

      expect(navigate).not.toHaveBeenCalled();
    });

    it('renews the organization session while a public platform recovery page is open', () => {
      const router = TestBed.inject(Router);
      const url = vi.spyOn(router, 'url', 'get').mockReturnValue('/o/academy/dashboard');
      armSilentRefresh({
        ...meFor('STUDENT'),
        organizationId: 'org-a',
        organizationSlug: 'academy',
      });
      url.mockReturnValue('/platform/forgot-password');
      vi.advanceTimersByTime(5000);
      const refresh = httpMock.expectOne(API.refresh);
      expect(refresh.request.context.get(REQUEST_SESSION_NAMESPACE)).toBe('organization');
      expect(refresh.request.body).toEqual({ organizationSlug: 'academy' });
      refresh.flush({ expiresIn: 900 });
      const me = httpMock.expectOne(API.me);
      expect(me.request.context.get(REQUEST_SESSION_NAMESPACE)).toBe('organization');
      me.flush({ ...meFor('STUDENT'), organizationId: 'org-a', organizationSlug: 'academy' });
      expect(auth.isAuthenticated()).toBe(true);
    });

    it('keeps the organization login when another 401 already cleared the session', () => {
      const router = TestBed.inject(Router);
      vi.spyOn(router, 'url', 'get').mockReturnValue('/profile');
      const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      armSilentRefresh({
        ...meFor('STUDENT'),
        organizationId: 'org-tup',
        organizationSlug: 'tup',
      });
      TestBed.inject(TokenStoreService).clear();

      vi.advanceTimersByTime(5000);
      httpMock.expectOne(API.refresh).flush({}, unauthorized);

      expect(navigate).toHaveBeenCalledTimes(1);
      const target = router.serializeUrl(navigate.mock.calls[0][0] as UrlTree);
      expect(target).toContain('/o/tup/login');
      expect(decodeURIComponent(target)).toContain('returnUrl=/profile');
    });

    it('asks to check the connection when the renewal fails for another reason', () => {
      armSilentRefresh();

      vi.advanceTimersByTime(5000);
      httpMock.expectOne(API.refresh).flush({}, unavailable);

      expect(warning).toHaveBeenCalledWith('renewFailed');
    });
  });

  describe('dictionary still loading', () => {
    it('shows no toast instead of a raw key', () => {
      setup(provideFakeI18n());

      auth.logout().subscribe({ error: () => undefined });
      httpMock.expectOne(API.logout).flush({}, unavailable);

      expect(warning).not.toHaveBeenCalled();
    });
  });
});

/** Commands whose screen explains every failure itself: the interceptor must not toast them too. */
describe('AuthService commands with their own error message', () => {
  let httpMock: HttpTestingController;
  let auth: AuthService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
  });

  afterEach(() => {
    httpMock.verify();
    TestBed.resetTestingModule();
  });

  type Command = (service: AuthService) => Observable<unknown>;
  const commands: [string, string, Command][] = [
    [
      'login',
      API.login,
      (service): Observable<unknown> => service.login({ email: 'a@b.c', password: 'x' }),
    ],
    [
      'loginWithGoogle',
      API.googleLogin,
      (service): Observable<unknown> => service.loginWithGoogle('google-credential'),
    ],
    [
      'verify2fa',
      API.verify2fa,
      (service): Observable<unknown> => service.verify2fa({ challengeId: 'c-1', code: '123456' }),
    ],
    [
      'sendAlternateCode',
      API.alternateCode,
      (service): Observable<unknown> =>
        service.sendAlternateCode({ challengeId: 'c-1', channel: 'SECONDARY' }),
    ],
    [
      'requestPasswordReset',
      API.passwordReset,
      (service): Observable<unknown> => service.requestPasswordReset({ email: 'a@b.c' }),
    ],
    [
      'requestSecondaryPasswordReset',
      API.passwordResetSecondary,
      (service): Observable<unknown> => service.requestSecondaryPasswordReset({ email: 'a@b.c' }),
    ],
    [
      'resendActivation',
      API.resendActivation,
      (service): Observable<unknown> => service.resendActivation({ email: 'a@b.c' }),
    ],
    [
      'activate',
      API.activate,
      (service): Observable<unknown> => service.activate({ token: 'link-token' }),
    ],
    [
      'confirmPasswordReset',
      API.passwordResetConfirm,
      (service): Observable<unknown> =>
        service.confirmPasswordReset({ token: 'link-token', newPassword: 'N3w-Secret!' }),
    ],
    [
      'changePassword',
      API.passwordChange,
      (service): Observable<unknown> =>
        service.changePassword({ currentPassword: 'Old-Secret1', newPassword: 'N3w-Secret!' }),
    ],
    [
      'confirmSecondaryEmailLink',
      API.secondaryEmailConfirm,
      (service): Observable<unknown> => service.confirmSecondaryEmailLink({ token: 'link-token' }),
    ],
  ];

  it.each(commands)('%s skips the error toast', (_name, url, call) => {
    call(auth).subscribe({ error: () => undefined });

    const request = httpMock.expectOne(url);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null, { status: 500, statusText: 'Server Error' });
  });
});
