import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map, switchMap } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService, putFileToPresignedUrl } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import {
  InvitationAvatarUploadRequest,
  InvitationAvatarUploadResponse,
  InvitationPeek,
  InvitationRedeemRequest,
  InvitationRedeemResponse,
  InvitationRegisterRequest,
  InvitationRegisterResponse,
  InvitationVerifyOtpRequest,
} from './invitation.models';

/**
 * Public endpoints of the invitation flow, used before any session exists.
 *
 * Requests go through the shared `HttpGenericService` WITHOUT the
 * `SKIP_CASE_CONVERSION` bypass: users-service speaks snake_case on the wire
 * and the `caseConverterInterceptor` translates both directions.
 */
/**
 * The pages show these errors inline; the global toast would repeat them. A fresh
 * context per request: the interceptor mutates it when it retries a 503.
 */
const inlineErrors = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

@Injectable({ providedIn: 'root' })
export class InvitationService {
  private readonly http = inject(HttpGenericService);

  /** Reads the invitation without consuming it (`kind`, email and next step). */
  peek(token: string): Observable<InvitationPeek> {
    return this.http.post<InvitationPeek, { token: string }>(
      API.invitationPeek,
      { token },
      { context: inlineErrors() },
    );
  }

  /** Asks for a presigned PUT url bound to the invitation token. */
  requestAvatarUpload(
    token: string,
    contentType: string,
    size: number,
  ): Observable<InvitationAvatarUploadResponse> {
    const body: InvitationAvatarUploadRequest = { token, contentType, size };
    return this.http.post<InvitationAvatarUploadResponse, InvitationAvatarUploadRequest>(
      API.invitationAvatarUpload,
      body,
      { context: inlineErrors() },
    );
  }

  /** Uploads the picture straight to object storage (see `putFileToPresignedUrl`). */
  uploadAvatarBytes(url: string, file: File): Observable<void> {
    return putFileToPresignedUrl(url, file);
  }

  /** Full picture upload: presigned url, bytes, and the resulting storage key. */
  uploadAvatar(token: string, file: File): Observable<string> {
    return this.requestAvatarUpload(token, file.type, file.size).pipe(
      switchMap(({ url, key }) => this.uploadAvatarBytes(url, file).pipe(map(() => key))),
    );
  }

  /** Creates or resumes the invited account. */
  register(body: InvitationRegisterRequest): Observable<InvitationRegisterResponse> {
    return this.http.post<InvitationRegisterResponse, InvitationRegisterRequest>(
      API.invitationRegister,
      body,
      { context: inlineErrors() },
    );
  }

  /** Verifies the six-digit code mailed after the registration. */
  verifyOtp(token: string, code: string): Observable<void> {
    const body: InvitationVerifyOtpRequest = { token, code };
    return this.http.post<void, InvitationVerifyOtpRequest>(API.invitationVerifyOtp, body, {
      context: inlineErrors(),
    });
  }

  /** Mails a fresh six-digit code without resetting the attempt counter. */
  resendOtp(token: string): Observable<void> {
    return this.http.post<void, { token: string }>(
      API.invitationResendOtp,
      { token },
      { context: inlineErrors() },
    );
  }

  /**
   * Exchanges the cohort code for a real session. The response carries the
   * `fu_at`/`fu_rt` cookies, so the caller only has to restore the session.
   */
  redeem(token: string, invitationCode: string): Observable<InvitationRedeemResponse> {
    const body: InvitationRedeemRequest = { token, invitationCode };
    return this.http.post<InvitationRedeemResponse, InvitationRedeemRequest>(
      API.invitationRedeem,
      body,
      { context: inlineErrors() },
    );
  }
}
