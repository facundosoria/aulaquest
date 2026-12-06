import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map, switchMap } from 'rxjs';

import { HttpGenericService } from '../../../core/http/http-generic.service';
import { API } from '../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { InvitationAvatarUploadRequest, InvitationAvatarUploadResponse } from './invitation.models';
import { InvitationService } from './invitation.service';

/**
 * The page shows these errors inline; the global toast would repeat them. A fresh
 * context per request: the interceptor mutates it when it retries a 503.
 */
const inlineErrors = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

export interface StaffInvitationPeek {
  role: 'ADMIN' | 'GESTOR' | 'PROFESSOR';
  nextStep: 'register' | 'sign_in';
  expiresAt: string;
  email?: string;
}

export interface StaffInvitationRegistration {
  token: string;
  firstNames: string;
  lastNames: string;
  password: string;
  passwordConfirmation: string;
  termsVersion: string;
  /** Key returned by `uploadAvatar`; the photo is optional. */
  avatarKey?: string;
}

export interface StaffInvitationStep {
  nextStep: 'verify_email' | 'login' | 'sign_in' | 'portal';
  /** Present only when {@code nextStep} is {@code portal}: the access-token lifetime in seconds. */
  expiresIn?: number;
}

@Injectable({ providedIn: 'root' })
export class StaffInvitationService {
  private readonly http = inject(HttpGenericService);
  private readonly invitations = inject(InvitationService);

  /** Full picture upload: presigned url bound to the token, the bytes, and the resulting key. */
  uploadAvatar(token: string, file: File): Observable<string> {
    const body: InvitationAvatarUploadRequest = {
      token,
      contentType: file.type,
      size: file.size,
    };
    return this.http
      .post<InvitationAvatarUploadResponse, InvitationAvatarUploadRequest>(
        API.staffInvitationAvatarUpload,
        body,
        { context: inlineErrors() },
      )
      .pipe(
        switchMap(({ url, key }) =>
          this.invitations.uploadAvatarBytes(url, file).pipe(map(() => key)),
        ),
      );
  }

  peek(token: string): Observable<StaffInvitationPeek> {
    return this.http.post<StaffInvitationPeek>(
      API.staffInvitationPeek,
      { token },
      { context: inlineErrors() },
    );
  }

  register(body: StaffInvitationRegistration): Observable<StaffInvitationStep> {
    return this.http.post<StaffInvitationStep>(API.staffInvitationRegister, body, {
      context: inlineErrors(),
    });
  }

  verifyOtp(token: string, code: string): Observable<StaffInvitationStep> {
    return this.http.post<StaffInvitationStep>(
      API.staffInvitationVerifyOtp,
      { token, code },
      { context: inlineErrors() },
    );
  }

  resendOtp(token: string): Observable<unknown> {
    return this.http.post<unknown>(
      API.staffInvitationResendOtp,
      { token },
      { context: inlineErrors() },
    );
  }
}
