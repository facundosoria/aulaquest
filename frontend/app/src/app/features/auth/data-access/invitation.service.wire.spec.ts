import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { ProblemDetails } from '../../../core/models/problem-details.model';
import { InvitationAvatarUploadResponse, InvitationPeek } from './invitation.models';
import { InvitationService } from './invitation.service';

/**
 * Pins the users-service invitation wire contract with the real
 * `caseConverterInterceptor`: request bodies leave as snake_case (the names
 * declared by the backend DTOs) and the camelCase models are read from the
 * snake_case responses and problem+json bodies.
 */
describe('InvitationService (users-service wire contract)', () => {
  let service: InvitationService;
  let http: HttpTestingController;
  let fetchMock: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(InvitationService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.unstubAllGlobals();
  });

  it('peeks the invitation and reads course_name/course_cohort_id/next_step as camelCase', () => {
    let peek: InvitationPeek | undefined;
    service.peek('invite-1').subscribe(value => (peek = value));

    const req = http.expectOne('/api/users/public/invitations/peek');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ token: 'invite-1' });
    req.flush({
      kind: 'NEW',
      email: 'usuario14@example.com',
      course_name: 'Programación IV',
      course_cohort_id: 'cohort-1',
      next_step: 'REGISTER',
    });

    expect(peek).toEqual({
      kind: 'NEW',
      email: 'usuario14@example.com',
      courseName: 'Programación IV',
      courseCohortId: 'cohort-1',
      nextStep: 'REGISTER',
    });
  });

  it('leaves a failed peek to the page, which explains it inline', () => {
    service.peek('invite-1').subscribe({ error: () => undefined });

    const req = http.expectOne('/api/users/public/invitations/peek');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null, { status: 500, statusText: 'Server Error' });
  });

  it('leaves a failed registration or photo request to the page, which explains it inline', () => {
    service
      .requestAvatarUpload('invite-1', 'image/png', 1024)
      .subscribe({ error: () => undefined });
    service
      .register({
        token: 'invite-1',
        firstNames: 'Ana',
        lastNames: 'Pérez',
        legajo: '12345',
        password: 'Secret123!',
        termsVersion: 'v1',
      })
      .subscribe({ error: () => undefined });

    for (const url of [
      '/api/users/public/invitations/avatar-upload',
      '/api/users/public/invitations/register',
    ]) {
      const req = http.expectOne(url);
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      req.flush(null, { status: 500, statusText: 'Server Error' });
    }
  });

  it('accepts older peek responses without course_cohort_id', () => {
    let peek: InvitationPeek | undefined;
    service.peek('invite-1').subscribe(value => (peek = value));

    http.expectOne('/api/users/public/invitations/peek').flush({
      kind: 'EXISTING',
      email: 'usuario14@example.com',
      course_name: 'Programación IV',
      next_step: 'REDEEM',
    });

    expect(peek?.courseName).toBe('Programación IV');
    expect(peek?.courseCohortId).toBeUndefined();
  });

  it('requests the avatar upload in snake_case and reads expires_at as camelCase', () => {
    let upload: InvitationAvatarUploadResponse | undefined;
    service.requestAvatarUpload('invite-1', 'image/png', 2048).subscribe(value => (upload = value));

    const req = http.expectOne('/api/users/public/invitations/avatar-upload');
    expect(req.request.body).toEqual({ token: 'invite-1', content_type: 'image/png', size: 2048 });
    req.flush({
      url: 'https://storage.test/put',
      key: 'pending/x.png',
      expires_at: '2026-10-07T12:00:00Z',
    });

    expect(upload?.expiresAt).toBe('2026-10-07T12:00:00Z');
  });

  it('uploads the avatar: presign through the interceptor, then raw bytes with fetch', async () => {
    fetchMock.mockResolvedValue({ ok: true, status: 200 });
    const file = new File(['png-bytes'], 'avatar.png', { type: 'image/png' });
    const uploaded = new Promise<string>(resolve =>
      service.uploadAvatar('invite-1', file).subscribe(resolve),
    );

    const req = http.expectOne('/api/users/public/invitations/avatar-upload');
    expect(req.request.body).toEqual({
      token: 'invite-1',
      content_type: 'image/png',
      size: file.size,
    });
    req.flush({
      url: 'https://storage.test/put',
      key: 'pending/x.png',
      expires_at: '2026-10-07T12:00:00Z',
    });

    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('https://storage.test/put');
    expect(init.method).toBe('PUT');
    expect(init.body).toBe(file);
    expect(init.headers).toEqual({ 'Content-Type': 'image/png' });
    expect(init.credentials).toBe('omit');

    expect(await uploaded).toBe('pending/x.png');
  });

  it('registers the invited student in snake_case', () => {
    let status: string | undefined;
    service
      .register({
        token: 'invite-1',
        firstNames: 'Ana',
        lastNames: 'Paz',
        legajo: '12345',
        password: 'secret',
        termsVersion: '2026.1',
        avatarKey: 'pending/x.png',
      })
      .subscribe(value => (status = value.status));

    const req = http.expectOne('/api/users/public/invitations/register');
    expect(req.request.body).toEqual({
      token: 'invite-1',
      first_names: 'Ana',
      last_names: 'Paz',
      legajo: '12345',
      password: 'secret',
      terms_version: '2026.1',
      avatar_key: 'pending/x.png',
    });
    req.flush({ status: 'OTP_SENT' });

    expect(status).toBe('OTP_SENT');
  });

  it('verifies the OTP in snake_case', () => {
    service.verifyOtp('invite-1', '123456').subscribe();

    const req = http.expectOne('/api/users/public/invitations/verify-otp');
    expect(req.request.body).toEqual({ token: 'invite-1', code: '123456' });
    req.flush({ status: 'READY_FOR_CODE' });
  });

  it('resends the OTP in snake_case', () => {
    service.resendOtp('invite-1').subscribe();

    const req = http.expectOne('/api/users/public/invitations/resend-otp');
    expect(req.request.body).toEqual({ token: 'invite-1' });
    req.flush({ status: 'OTP_SENT' });
  });

  it('leaves a failed resend to the page, which explains it inline', () => {
    service.resendOtp('invite-1').subscribe({ error: () => undefined });

    const req = http.expectOne('/api/users/public/invitations/resend-otp');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null, { status: 500, statusText: 'Server Error' });
  });

  it('redeems the cohort code in snake_case and reads expires_in as camelCase', () => {
    let expiresIn: number | undefined;
    service.redeem('invite-1', 'PIV-2026').subscribe(value => (expiresIn = value.expiresIn));

    const req = http.expectOne('/api/users/public/invitations/redeem');
    expect(req.request.body).toEqual({ token: 'invite-1', invitation_code: 'PIV-2026' });
    req.flush({ expires_in: 3600 });

    expect(expiresIn).toBe(3600);
  });

  it('converts the problem+json error body to camelCase', () => {
    let problem: ProblemDetails | undefined;
    service.peek('invite-1').subscribe({
      error: (error: HttpErrorResponse) => (problem = error.error as ProblemDetails),
    });

    http.expectOne('/api/users/public/invitations/peek').flush(
      {
        type: 'https://tpi.utn.edu.ar/errors/invalid-invitation',
        title: 'invalid-invitation',
        status: 404,
        detail: 'La invitación no es válida o ya venció.',
        instance: '/api/users/public/invitations/peek',
        request_id: 'r-1',
      },
      { status: 404, statusText: 'Not Found' },
    );

    expect(problem?.requestId).toBe('r-1');
  });
});
