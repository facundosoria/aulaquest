import type { MascotKind } from '../mascot/mascot.models';
import type { SpringPage } from '../pagination';

export type Role = 'STUDENT' | 'PROFESSOR' | 'GESTOR' | 'ADMIN';
export type AccountStatus =
  'PENDING_EMAIL' | 'PENDING_COURSE' | 'ACTIVE' | 'SUSPENDED' | 'DEACTIVATED' | (string & {});

/**
 * Estado de sesión derivado de GET /api/users/me, no de un JWT decodificado.
 * Con el access token en una cookie HttpOnly (fu_at) ya no hay nada que el
 * JS pueda leer ni decodificar — esto reemplaza a los claims del token como
 * la fuente de roles/gates en memoria.
 */
export interface SessionClaims {
  sub: string;
  roles: Role[];
  est: AccountStatus;
  pwd: boolean;
  onb: boolean;
  organizationId?: string | null;
  organizationSlug?: string | null;
  /** A terms version blocks this account right now (never accepted, or past its enforcementDate). */
  termsReacceptanceRequired: boolean;
  /** A newer terms version exists that this account hasn't accepted or dismissed yet. */
  newerTermsAvailable: boolean;
  /** `enforcementDate` of the currently active terms version, or null if it never blocks. */
  termsEnforcementDate: string | null;
  /** This account must link a git provider to finish onboarding (always false outside students). */
  gitLinkRequired: boolean;
  /** Mascot this account sees; `NONE` outside an organization or when its group has none. */
  mascot: MascotKind;
}

export interface LoginRequest {
  email: string;
  password: string;
  organizationSlug?: string;
  /** Step-up flows set it so a trusted-device cookie never skips the second factor. */
  forceChallenge?: boolean;
}

/** How the second step of the login is answered. */
export type SecondFactorMethod = 'EMAIL' | 'TOTP';

export interface LoginChallengeResponse {
  challengeId: string;
  message: string;
  /** Where the code was mailed, masked. Null with an authenticator app: nothing is mailed. */
  maskedEmail: string | null;
  channel: 'INSTITUTIONAL' | 'SECONDARY' | null;
  alternateAvailable: boolean;
  organizationId?: string | null;
  organizationSlug?: string | null;
  /** Absent in answers from a backend that predates TOTP, which means e-mail. */
  secondFactor?: SecondFactorMethod;
  /** True when the administrator allows remembering the device after the code. Absent means off. */
  rememberDeviceAllowed?: boolean;
}

export interface AlternateCodeRequest {
  challengeId: string;
  channel: 'INSTITUTIONAL' | 'SECONDARY';
  organizationSlug?: string;
}

export interface AlternateCodeResponse {
  maskedEmail: string;
  channel: 'INSTITUTIONAL' | 'SECONDARY';
  alternateAvailable: boolean;
}

export interface SecondaryResetResponse {
  sent: boolean;
  maskedEmail?: string | null;
}

export interface Verify2faRequest {
  challengeId: string;
  code: string;
  organizationSlug?: string;
  /** Asks the server to trust this browser so the next login skips the second factor. */
  rememberDevice?: boolean;
}

/**
 * Lo que recibe el cliente tras login/refresh. Nunca los tokens: viajan en
 * las cookies HttpOnly fu_at/fu_rt, que el navegador adjunta solo.
 */
export interface SessionResponse {
  expiresIn: number;
  organizationId?: string | null;
  organizationSlug?: string | null;
  /**
   * Login: true when a trusted-device cookie skipped the second factor.
   * Code verification: true only when the device was actually remembered.
   */
  trustedDevice?: boolean;
}

/** Password step answer: a second-factor challenge, or a session when a trusted device skips it. */
export type LoginResponse = LoginChallengeResponse | SessionResponse;

/** Narrows a login answer to the second-factor challenge. */
export function isLoginChallenge(response: LoginResponse): response is LoginChallengeResponse {
  return 'challengeId' in response && typeof response.challengeId === 'string';
}

export interface StudentRegistrationRequest {
  firstNames: string;
  lastNames: string;
  legajo: string;
  email: string;
  password: string;
  invitationCode: string;
  termsVersion: string;
}

export interface ProfessorRegistrationRequest {
  firstNames: string;
  lastNames: string;
  email: string;
  password: string;
  termsVersion: string;
}

export interface GestorRegistrationRequest {
  firstNames: string;
  lastNames: string;
  email: string;
  password: string;
  termsVersion: string;
}

export interface ActivateAccountRequest {
  token: string;
  organizationSlug?: string;
}

export interface ResendActivationRequest {
  email: string;
  organizationSlug?: string;
}

export interface PasswordResetRequest {
  email: string;
  organizationSlug?: string;
}

export interface PasswordResetConfirmRequest {
  token: string;
  newPassword: string;
  organizationSlug?: string;
}

export interface PasswordChangeRequest {
  currentPassword: string;
  newPassword: string;
}

/** DEC-GL-11: the tour flag only. Usernames/avatars are never typed by hand. */
export interface OnboardingRequest {
  tourOk: boolean;
}

/** One terms version as the public/persona endpoints resolve it for a single locale (DEC-T16). */
export interface TermsVersionSummary {
  versionCode: string;
  /** ISO instant (UTC) the version became/becomes ACTIVE. */
  effectiveFrom: string;
  /** ISO instant (UTC) acceptance becomes mandatory, or null if this version never blocks. */
  enforcementDate: string | null;
  /** Short (2-3 line) summary of what changed, shown before the full text (DEC-T09). */
  changeSummary: string;
  /** Full legal text, one entry per role, already resolved to the requested locale. */
  sections: Record<Role, string>;
}

/** `GET /legal/terms` and `GET /legal/terms/{versionCode}` response (DEC-T01/T02/T16). */
export interface TermsOfServiceDocument extends TermsVersionSummary {
  /** The next SCHEDULED version, if any (DEC-T11). */
  upcoming: TermsVersionSummary | null;
}

/** One row of `GET /legal/terms/history` — lightweight, never includes the full text (DEC-T14). */
export interface TermsVersionHistoryEntry {
  versionCode: string;
  status: 'ACTIVE' | 'SCHEDULED' | 'RETIRED' | (string & {});
  effectiveFrom: string;
  retiredAt: string | null;
  changeSummary: string;
}

/**
 * `GET /legal/terms/history` response page. Like every other `*PageResponse` in this backend
 * (`WhitelistPageResponse`, `UserDirectoryPageResponse`, ...), it is `content`/`totalElements`,
 * NOT the unrelated `data`/`pagination.totalItems` envelope `ApiResponse`/`PaginatedResponse`
 * describe - those don't apply here, and using them silently broke this screen (`.data` was
 * `undefined`, so the list rendered as if the history were always empty).
 */
export type TermsHistoryPageResponse = SpringPage<TermsVersionHistoryEntry>;

/** `CANCELLED`: the launch the person had accepted early was cancelled, so that acceptance no longer counts. */
export type TermsAcceptanceEventType = 'ACCEPTED' | 'REVOKED' | 'CANCELLED';

/** One row of `GET /me/terms/history` — the caller's own acceptance log (DEC-T13/T14). */
export interface TermsHistoryEvent {
  versionCode: string;
  eventType: TermsAcceptanceEventType;
  occurredAt: string;
}

/** `GET /me/terms/history` response page - same `content`/`totalElements` shape as above. */
export type MyTermsHistoryPageResponse = SpringPage<TermsHistoryEvent>;

export interface AcceptTermsRequest {
  termsVersion: string;
}

/** Body of `POST /me/terms/dismiss-notice` - omit/undefined means the current ACTIVE version. */
export interface DismissTermsNoticeRequest {
  versionCode?: string;
}

/** Body of `POST /me/terms/dismiss-cancelled-notice` (DEC-T24) - required, unlike the above. */
export interface DismissCancelledTermsNoticeRequest {
  versionCode: string;
}

export interface MeResponse {
  id: string;
  firstNames: string;
  lastNames: string;
  legajo?: string;
  email: string;
  role: Role;
  organizationId?: string | null;
  organizationSlug?: string | null;
  accountStatus: AccountStatus;
  mustChangePassword: boolean;
  firstLogin: boolean;
  guidedTourCompleted: boolean;
  /** Absent in answers from a backend that predates the switch, which means required. */
  gitLinkRequired?: boolean;
  /** Absent in answers from a backend that predates the mascot, which means none. */
  mascot?: MascotKind;
  githubUsername?: string;
  avatarRef?: string | null;
  /** Presigned GET url (valid ~1h), or null when the user has no photo. */
  avatarUrl?: string | null;
  bannerRef?: string | null;
  /** Presigned GET url (valid ~1h), or null when the user has no banner. */
  bannerUrl?: string | null;
  emailVerified: boolean;
  secondaryEmail?: string | null;
  secondaryEmailVerified?: boolean;
  /** True while a Google account is linked. The Google account id is never returned. */
  googleLinked?: boolean;
  /** The address Google reported. While linked it is also the backup address. */
  googleEmail?: string | null;
  createdAt?: string;
  /** This account's own accepted version/date, null/absent when it never accepted one. */
  termsAcceptedAt?: string;
  termsVersion?: string | null;
  /** versionCode of the platform's currently ACTIVE terms version. */
  currentTermsVersion?: string;
  /** `enforcementDate` of `currentTermsVersion`, or null if it never blocks. */
  currentTermsEnforcementDate?: string | null;
  /** True when `gatesGuard`/the gate interceptor must send this account to `/accept-terms`. */
  termsReacceptanceRequired?: boolean;
  /** True when `currentTermsVersion` differs from what this account accepted/dismissed. */
  newerTermsAvailable?: boolean;
  /** versionCode accepted early while still SCHEDULED, pending its own activation; null/absent otherwise. */
  preAcceptedTermsVersion?: string | null;
  /** versionCode of the SCHEDULED version announced right now; null/absent when none. */
  scheduledTermsVersion?: string | null;
  /** Moves every time that version is (re)scheduled, so an edited relaunch of the same code shows. */
  scheduledTermsRevision?: string | null;
  /** Newest versionCode whose non-blocking notice this account dismissed ("Entendido"); null/absent if none. */
  termsLastSeenVersion?: string | null;
  /**
   * versionCode of the most recently cancelled SCHEDULED launch this account hasn't
   * acknowledged yet (DEC-T24), or null/absent if none is pending. `currentTermsVersion`
   * is what continues in its place.
   */
  cancelledTermsVersion?: string | null;
}

/**
 * Another user's profile, from GET /api/users/profile/{id}.
 *
 * `email`, `legajo` and `accountStatus` are populated only when the caller
 * is ADMIN — `null` for anyone else, never omitted (Task #3485).
 */
export interface PublicProfile {
  id: string;
  /** Opaque reference for public URLs, so that they do not carry the internal id. */
  publicRef?: string | null;
  firstNames: string;
  lastNames: string;
  githubUsername?: string;
  avatarRef?: string | null;
  avatarUrl?: string | null;
  /** Presigned GET url (valid ~1h), or null when the user has no banner. */
  bannerUrl?: string | null;
  email: string | null;
  legajo: string | null;
  accountStatus: AccountStatus | null;
  role?: Role | null;
  emailVerified?: boolean | null;
  description?: string | null;
  createdAt?: string | null;
  country?: string | null;
  city?: string | null;
  timeZone?: string | null;
  emailVisibleToCourse?: boolean | null;
  firstAccessAt?: string | null;
  lastAccessAt?: string | null;
}
