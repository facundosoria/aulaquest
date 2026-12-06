import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../interceptors/case-converter.interceptor';
import { isLoginChallenge, LoginResponse } from '../models/auth.model';
import { OrganizationScopedStorageService } from '../organization/organization-scoped-storage.service';
import { UserCapabilitiesService } from '../services/user-capabilities.service';
import { AuthService } from './auth.service';

describe('AuthService with Google (users-service wire contract)', () => {
  let service: AuthService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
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
    service = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sends only the Google credential to the public sign-in route', () => {
    service.loginWithGoogle('google-token').subscribe({ error: () => undefined });

    const req = http.expectOne('/api/users/public/auth/google');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ credential: 'google-token' });
    req.flush({}, { status: 401, statusText: 'Unauthorized' });
  });

  it('loads the account claims when a trusted browser skips the code and the session opens', () => {
    let done = false;
    service.loginWithGoogle('google-token').subscribe(() => (done = true));

    http
      .expectOne('/api/users/public/auth/google')
      .flush({ expires_in: 600, trusted_device: true });
    const me = http.expectOne('/api/users/me');
    expect(me.request.method).toBe('GET');
    me.flush({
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
    });

    expect(done).toBe(true);
    expect(service.currentUser()?.email).toBe('usuario14@example.com');
  });

  it('hands the code challenge to the caller, without claims, when the browser is not trusted', () => {
    let answer: LoginResponse | undefined;
    service.loginWithGoogle('google-token').subscribe(response => (answer = response));

    http.expectOne('/api/users/public/auth/google').flush({
      challenge_id: 'c-1',
      masked_email: 'a***@utn.edu.ar',
      channel: 'INSTITUTIONAL',
      alternate_available: false,
      second_factor: 'EMAIL',
      remember_device_allowed: true,
    });

    http.expectNone('/api/users/me');
    expect(answer && isLoginChallenge(answer)).toBe(true);
    expect(answer).toMatchObject({ challengeId: 'c-1', secondFactor: 'EMAIL' });
    expect(service.currentUser()).toBeNull();
  });

  it('only calls the Google route and leaves the code step to the verification screen', () => {
    service.loginWithGoogle('google-token').subscribe({ error: () => undefined });
    http.expectNone('/api/users/public/auth/2fa/verify');
    http.expectNone('/api/users/public/auth/login');
    http.expectOne('/api/users/public/auth/google').flush({}, { status: 400, statusText: 'x' });
  });
});
