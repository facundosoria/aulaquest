import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { API } from '../config/api.config';
import { caseConverterInterceptor } from '../interceptors/case-converter.interceptor';
import { isLoginChallenge, MeResponse } from '../models/auth.model';
import { OrganizationScopedStorageService } from '../organization/organization-scoped-storage.service';
import { UserCapabilitiesService } from '../services/user-capabilities.service';
import { AuthService } from './auth.service';

describe('AuthService (users-service wire contract)', () => {
  let service: AuthService;
  let http: HttpTestingController;
  let router: { url: string };

  beforeEach(() => {
    router = { url: '/' };
    TestBed.configureTestingModule({
      providers: [
        { provide: Router, useValue: router },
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
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    history.replaceState({}, '', '/');
  });

  it('uses the platform contract from root login before router navigation', () => {
    history.replaceState({}, '', '/login');
    router.url = '/';
    let challengeId: string | undefined;
    service.login({ email: 'usuario14@example.com', password: 'secret' }).subscribe(value => {
      if (isLoginChallenge(value)) challengeId = value.challengeId;
    });

    const req = http.expectOne(API.platformLogin);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ email: 'usuario14@example.com', password: 'secret' });
    req.flush({ challenge_id: 'ch-1', message: 'Enter the code', remember_device_allowed: true });

    expect(challengeId).toBe('ch-1');
  });

  it('sends the organization slug with an organization-scoped login', () => {
    router.url = '/o/tup/login';
    service.login({ email: 'usuario14@example.com', password: 'secret' }).subscribe();

    const req = http.expectOne(API.login);
    expect(req.request.body).toEqual({
      email: 'usuario14@example.com',
      password: 'secret',
      organization_slug: 'tup',
    });
    req.flush({ challenge_id: 'ch-1', message: 'Enter the code' });
  });

  it('uses the platform login endpoint without adding an organization slug', () => {
    router.url = '/platform/login';
    service.login({ email: 'admin@example.com', password: 'secret' }).subscribe();

    const req = http.expectOne(API.platformLogin);
    expect(req.request.body).toEqual({ email: 'admin@example.com', password: 'secret' });
    req.flush({ challenge_id: 'platform-challenge', message: 'Enter the code' });
  });

  it('uses the platform verification endpoint and retains trusted-device choices', () => {
    router.url = '/platform/verify-code';
    service
      .verify2fa({ challengeId: 'platform-challenge', code: '123456', rememberDevice: true })
      .subscribe({ error: () => undefined });

    const req = http.expectOne(API.platformVerify2fa);
    expect(req.request.body).toEqual({
      challenge_id: 'platform-challenge',
      code: '123456',
      remember_device: true,
    });
    req.flush({}, { status: 500, statusText: 'Server Error' });
  });

  it('sends organization verification to the organization named by the route', () => {
    router.url = '/o/tup/verify-code';
    service.verify2fa({ challengeId: 'organization-challenge', code: '123456' }).subscribe({
      error: () => undefined,
    });

    const req = http.expectOne(API.verify2fa);
    expect(req.request.body).toEqual({
      challenge_id: 'organization-challenge',
      code: '123456',
      organization_slug: 'tup',
    });
    req.flush({}, { status: 500, statusText: 'Server Error' });
  });

  it('sends startup refresh to the organization in the initial URL before router startup', () => {
    history.replaceState({}, '', '/o/tup/dashboard?source=welcome');
    router.url = '/';
    service.refresh({ silent: true }).subscribe({ error: () => undefined });

    const req = http.expectOne(API.refresh);
    expect(req.request.body).toEqual({ organization_slug: 'tup' });
    req.flush({}, { status: 500, statusText: 'Server Error' });
  });

  it('uses the platform refresh for the root login before router startup', () => {
    history.replaceState({}, '', '/login');
    router.url = '/';
    service.refresh({ silent: true }).subscribe({ error: () => undefined });

    const req = http.expectOne(API.platformRefresh);
    expect(req.request.body).toEqual({});
    req.flush({}, { status: 500, statusText: 'Server Error' });
  });

  it('keeps platform refresh when the return URL points to an organization', () => {
    history.replaceState({}, '', '/platform/login?returnUrl=%2Fo%2Ftup%2Fdashboard');
    router.url = '/';
    service.refresh({ silent: true }).subscribe({ error: () => undefined });

    const req = http.expectOne(API.platformRefresh);
    expect(req.request.body).toEqual({});
    req.flush({}, { status: 500, statusText: 'Server Error' });
  });

  it('alternates between the platform and organization refresh without crossing endpoints', () => {
    router.url = '/platform/organizations';
    service.refresh({ silent: true }).subscribe({ error: () => undefined });
    const platform = http.expectOne(API.platformRefresh);
    expect(platform.request.body).toEqual({});
    platform.flush({}, { status: 500, statusText: 'Server Error' });

    router.url = '/o/tup/dashboard';
    service.refresh({ silent: true }).subscribe({ error: () => undefined });
    const organization = http.expectOne(API.refresh);
    expect(organization.request.body).toEqual({ organization_slug: 'tup' });
    organization.flush({}, { status: 500, statusText: 'Server Error' });

    router.url = '/platform/organizations';
    service.refresh({ silent: true }).subscribe({ error: () => undefined });
    http.expectOne(API.platformRefresh).flush({}, { status: 500, statusText: 'Server Error' });
  });

  it('sends force_challenge and reads remember_device_allowed', () => {
    let allowed: boolean | undefined;
    service
      .login({ email: 'usuario14@example.com', password: 'secret', forceChallenge: true })
      .subscribe(value => {
        if (isLoginChallenge(value)) allowed = value.rememberDeviceAllowed;
      });

    const req = http.expectOne('/api/users/public/auth/login');
    expect(req.request.body).toEqual({
      email: 'usuario14@example.com',
      password: 'secret',
      force_challenge: true,
    });
    req.flush({ challenge_id: 'ch-1', message: 'm', remember_device_allowed: true });

    expect(allowed).toBe(true);
  });

  it('adopts the session when a trusted device skips the second factor', () => {
    let result: unknown;
    service.login({ email: 'usuario14@example.com', password: 'secret' }).subscribe(v => (result = v));

    http.expectOne('/api/users/public/auth/login').flush({ expires_in: 900, trusted_device: true });
    http.expectOne('/api/users/me').flush({
      id: 'u-1',
      first_names: 'Ana',
      last_names: 'Paz',
      email: 'usuario14@example.com',
      role: 'STUDENT',
      account_status: 'ACTIVE',
      must_change_password: false,
      first_login: false,
      guided_tour_completed: true,
      email_verified: true,
      organization_id: 'org-tup',
      organization_slug: 'tup',
    });

    expect(result).toEqual({ expiresIn: 900, trustedDevice: true });
    expect(service.currentUser()).not.toBeNull();
  });

  it('sends remember_device with the code', () => {
    service
      .verify2fa({ challengeId: 'ch-1', code: '123456', rememberDevice: true })
      .subscribe({ error: () => undefined });

    const req = http.expectOne('/api/users/public/auth/2fa/verify');
    expect(req.request.body).toEqual({
      challenge_id: 'ch-1',
      code: '123456',
      remember_device: true,
    });
    req.flush({}, { status: 500, statusText: 'Server Error' });
  });

  it('sends the 2FA challenge in snake_case', () => {
    service
      .verify2fa({ challengeId: 'ch-1', code: '123456' })
      .subscribe({ error: () => undefined });

    const req = http.expectOne('/api/users/public/auth/2fa/verify');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ challenge_id: 'ch-1', code: '123456' });
    req.flush({}, { status: 500, statusText: 'Server Error' });
  });

  it('sends the student registration in snake_case', () => {
    service
      .registerStudent({
        firstNames: 'Ana',
        lastNames: 'Paz',
        legajo: '12345',
        email: 'usuario14@example.com',
        password: 'secret',
        invitationCode: 'INV-1',
        termsVersion: 'v1',
      })
      .subscribe();

    const req = http.expectOne('/api/users/public/registration/student');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      first_names: 'Ana',
      last_names: 'Paz',
      legajo: '12345',
      email: 'usuario14@example.com',
      password: 'secret',
      invitation_code: 'INV-1',
      terms_version: 'v1',
    });
    req.flush(null);
  });

  it('sends the professor registration in snake_case', () => {
    service
      .registerProfessor({
        firstNames: 'Grace',
        lastNames: 'Hopper',
        email: 'usuario15@example.com',
        password: 'secret',
        termsVersion: 'v1',
      })
      .subscribe();

    const req = http.expectOne('/api/users/public/registration/professor');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      first_names: 'Grace',
      last_names: 'Hopper',
      email: 'usuario15@example.com',
      password: 'secret',
      terms_version: 'v1',
    });
    req.flush(null);
  });

  it('sends the gestor registration in snake_case', () => {
    service
      .registerGestor({
        firstNames: 'Ada',
        lastNames: 'Lovelace',
        email: 'usuario16@example.com',
        password: 'secret',
        termsVersion: 'v1',
      })
      .subscribe();

    const req = http.expectOne('/api/users/public/registration/gestor');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      first_names: 'Ada',
      last_names: 'Lovelace',
      email: 'usuario16@example.com',
      password: 'secret',
      terms_version: 'v1',
    });
    req.flush(null);
  });

  it('sends the activation token unchanged', () => {
    service.activate({ token: 'activation-token' }).subscribe();

    const req = http.expectOne('/api/users/public/registration/activate');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ token: 'activation-token' });
    req.flush(null);
  });

  it('resends the activation email unchanged', () => {
    service.resendActivation({ email: 'usuario14@example.com' }).subscribe();

    const req = http.expectOne('/api/users/public/registration/resend-activation');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ email: 'usuario14@example.com' });
    req.flush(null);
  });

  it('requests the password reset email unchanged', () => {
    service.requestPasswordReset({ email: 'usuario14@example.com' }).subscribe();

    const req = http.expectOne('/api/users/public/auth/password/reset');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ email: 'usuario14@example.com' });
    req.flush(null);
  });

  it('sends the password reset confirmation in snake_case', () => {
    service.confirmPasswordReset({ token: 'reset-token', newPassword: 'new' }).subscribe();

    const req = http.expectOne('/api/users/public/auth/password/reset/confirm');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ token: 'reset-token', new_password: 'new' });
    req.flush(null);
  });

  it('uses the platform recovery endpoints in the platform namespace', () => {
    router.url = '/platform/forgot-password';
    service.requestPasswordReset({ email: 'admin@example.com' }).subscribe();
    service.requestSecondaryPasswordReset({ email: 'admin@example.com' }).subscribe();
    service.confirmPasswordReset({ token: 'reset-token', newPassword: 'new' }).subscribe();

    const reset = http.expectOne(API.platformPasswordReset);
    expect(reset.request.body).toEqual({ email: 'admin@example.com' });
    reset.flush(null);
    http.expectOne(API.platformPasswordResetSecondary).flush({});
    const confirm = http.expectOne(API.platformPasswordResetConfirm);
    expect(confirm.request.body).toEqual({ token: 'reset-token', new_password: 'new' });
    confirm.flush(null);
  });

  it('uses the platform second-factor and Google endpoints in the platform namespace', () => {
    router.url = '/platform/verify-code';
    service
      .sendAlternateCode({ challengeId: 'platform-challenge', channel: 'SECONDARY' })
      .subscribe();
    http.expectOne(API.platformAlternateCode).flush({});

    router.url = '/platform/login';
    service.loginWithGoogle('google-credential').subscribe({ error: () => undefined });
    const google = http.expectOne(API.platformGoogleLogin);
    expect(google.request.body).toEqual({ credential: 'google-credential' });
    google.flush('', { status: 401, statusText: 'Unauthorized' });
  });

  it('sends the password change in snake_case', () => {
    service.changePassword({ currentPassword: 'old', newPassword: 'new' }).subscribe();

    const req = http.expectOne('/api/users/auth/password/change');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ current_password: 'old', new_password: 'new' });
    req.flush(null);
  });

  it('sends the onboarding tour flag as tour_ok', () => {
    service.patchOnboarding({ tourOk: true }).subscribe();

    const req = http.expectOne('/api/users/me/onboarding');
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ tour_ok: true });
    req.flush(null);
  });

  it('reads the session profile from snake_case', () => {
    let me: MeResponse | undefined;
    service.me().subscribe(value => (me = value));

    const req = http.expectOne('/api/users/me');
    expect(req.request.method).toBe('GET');
    req.flush({
      id: 'u-1',
      first_names: 'Ana',
      last_names: 'Paz',
      email: 'usuario14@example.com',
      role: 'STUDENT',
      account_status: 'ACTIVE',
      must_change_password: false,
      first_login: false,
      guided_tour_completed: true,
      email_verified: true,
      organization_id: 'org-tup',
      organization_slug: 'tup',
    });

    expect(me?.firstNames).toBe('Ana');
    expect(me?.lastNames).toBe('Paz');
    expect(me?.accountStatus).toBe('ACTIVE');
    expect(me?.mustChangePassword).toBe(false);
    expect(me?.guidedTourCompleted).toBe(true);
    expect(me?.organizationId).toBe('org-tup');
    expect(me?.organizationSlug).toBe('tup');
  });
});
