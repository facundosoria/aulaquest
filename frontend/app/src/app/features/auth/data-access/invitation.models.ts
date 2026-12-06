/**
 * Wire contract of the public cohort invitation flow (`users-service`,
 * `/api/users/public/invitations/*`).
 *
 * Everything here is camelCase TypeScript: the `caseConverterInterceptor`
 * turns request bodies into snake_case and responses back into camelCase, so
 * these services must never set `SKIP_CASE_CONVERSION`.
 */

/** How `users-service` classified the account behind the invited email. */
export type InvitationKind = 'NEW' | 'EXISTING' | 'RESUME';

/** Screen the student must be sent to next, decided by `peek`. */
export type InvitationNextStep = 'REGISTER' | 'OTP' | 'REDEEM';

/** Answer of `POST /invitations/peek`: read-only, it never consumes the token. */
export interface InvitationPeek {
  kind: InvitationKind;
  email: string;
  courseName: string;
  courseCohortId?: string | null;
  nextStep: InvitationNextStep;
}

/** Body of `POST /invitations/avatar-upload`. */
export interface InvitationAvatarUploadRequest {
  token: string;
  contentType: string;
  size: number;
}

/** Presigned PUT url for the invited student's future profile picture. */
export interface InvitationAvatarUploadResponse {
  url: string;
  key: string;
  expiresAt: string;
}

/** Body of `POST /invitations/register`. */
export interface InvitationRegisterRequest {
  token: string;
  firstNames: string;
  lastNames: string;
  legajo: string;
  password: string;
  termsVersion: string;
  avatarKey?: string;
}

/** `OTP_SENT` means the six-digit code was mailed; `READY_FOR_CODE` skips it. */
export type InvitationRegisterStatus = 'OTP_SENT' | 'READY_FOR_CODE';

/** Answer of `POST /invitations/register`. */
export interface InvitationRegisterResponse {
  status: InvitationRegisterStatus;
}

/** Body of `POST /invitations/verify-otp`. */
export interface InvitationVerifyOtpRequest {
  token: string;
  code: string;
}

/** Body of `POST /invitations/resend-otp`. */
export interface InvitationResendOtpRequest {
  token: string;
}

/** Body of `POST /invitations/redeem`. */
export interface InvitationRedeemRequest {
  token: string;
  invitationCode: string;
}

/** Answer of `POST /invitations/redeem`: the magic link emits a real session. */
export interface InvitationRedeemResponse {
  expiresIn: number;
}

/** Route that resolves each `next_step` returned by `peek`. */
export const INVITATION_ROUTE_BY_NEXT_STEP: Readonly<Record<InvitationNextStep, string>> = {
  REGISTER: '/invitation/register',
  OTP: '/invitation/verify',
  REDEEM: '/invitation/redeem',
};

/** Route the acceptance screen sends the student to, given a `peek` answer. */
export function invitationRouteForNextStep(nextStep: InvitationNextStep): string {
  return INVITATION_ROUTE_BY_NEXT_STEP[nextStep] ?? '/invitation';
}
