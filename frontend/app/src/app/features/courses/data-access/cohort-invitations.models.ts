import { Tone } from '@2026-p4-fe/ui';

/**
 * Wire contract of the professor's invitation panel, owned by the Courses
 * service (`/api/course/course-cohorts/{id}/invitations/*` and the roster
 * `students` list with its `invitationStatus` filter).
 *
 * Everything is camelCase in TypeScript; the `caseConverterInterceptor`
 * translates the snake_case DTOs of the service on the wire.
 */

/** Where the invitation of a roster entry stands (Courses is the owner). */
export type InvitationStatus =
  | 'NOT_INVITED'
  | 'PENDING_SEND'
  | 'QUEUED'
  | 'SENT'
  | 'FAILED'
  | 'BOUNCED'
  | 'REGISTERED'
  | 'ENROLLED'
  | 'LOCKED'
  | 'SKIPPED';

/** How users-service classified the account behind the invited email. */
export type InvitationKind = 'EXISTING' | 'NEW' | 'RESUME';

/** Roster row with its invitation state, as returned by the students list. */
export interface InvitationRosterEntry {
  id: string;
  studentNumber?: string | null;
  institutionalEmail: string;
  firstName?: string | null;
  lastName?: string | null;
  invitationStatus?: InvitationStatus | null;
  invitationKind?: InvitationKind | null;
  skipReason?: string | null;
  invitedAt?: string | null;
  lastSentAt?: string | null;
  linkExpiresAt?: string | null;
  linkExpired?: boolean | null;
  registeredAt?: string | null;
  bouncedAt?: string | null;
  bounceReason?: string | null;
  sendAttempts?: number | null;
}

/** Spring Page shape of the invitation-annotated roster. */
export interface InvitationRosterPageResponse {
  content: InvitationRosterEntry[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** Counters of the panel (`GET .../invitations/summary`). */
export interface InvitationSummary {
  total: number;
  counts: Record<string, number>;
  expiredCount: number;
  registrationAlertDays: number | null;
  unfinishedAfterAlertDays: number;
}

/** Entry of `POST .../invitations/resend` that could not be invited again. */
export interface RejectedInvitation {
  rosterEntryId: string;
  invitationStatus?: InvitationStatus | null;
  reason?: string | null;
}

/** Answer of `POST .../invitations/resend`. */
export interface ResendInvitationsResponse {
  resent: number;
  rejected: RejectedInvitation[];
}

/** Answer of `POST .../invitations/send`. */
export interface SendInvitationsResponse {
  invited: number;
}

/** Translation key for each invitation status label. */
export const INVITATION_STATUS_LABEL_KEYS: Readonly<Record<InvitationStatus, string>> = {
  NOT_INVITED: 'cohort.invitations.status.notInvited',
  PENDING_SEND: 'cohort.invitations.status.pendingSend',
  QUEUED: 'cohort.invitations.status.queued',
  SENT: 'cohort.invitations.status.sent',
  FAILED: 'cohort.invitations.status.notDelivered',
  BOUNCED: 'cohort.invitations.status.notDelivered',
  REGISTERED: 'cohort.invitations.status.registered',
  ENROLLED: 'cohort.invitations.status.enrolled',
  LOCKED: 'cohort.invitations.status.locked',
  SKIPPED: 'cohort.invitations.status.skipped',
};

/** Badge tone used for each invitation status. */
export const INVITATION_STATUS_TONES: Readonly<Record<InvitationStatus, Tone>> = {
  NOT_INVITED: 'neutral',
  PENDING_SEND: 'gold',
  QUEUED: 'gold',
  SENT: 'primary',
  FAILED: 'danger',
  BOUNCED: 'danger',
  REGISTERED: 'success',
  ENROLLED: 'success',
  LOCKED: 'secondary',
  SKIPPED: 'neutral',
};

/** Translation key for each account classification answered by users-service. */
export const INVITATION_KIND_LABEL_KEYS: Readonly<Record<InvitationKind, string>> = {
  NEW: 'cohort.invitations.kind.new',
  EXISTING: 'cohort.invitations.kind.existing',
  RESUME: 'cohort.invitations.kind.resume',
};

/** Statuses accepted by `resend`; anything else is rejected by the backend. */
export const RESENDABLE_INVITATION_STATUSES: readonly InvitationStatus[] = [
  'SENT',
  'FAILED',
  'BOUNCED',
  'QUEUED',
  'LOCKED',
];

/** Minutes a queued row may wait before the panel calls it unconfirmed. */
export const STALE_QUEUE_MINUTES = 15;

/** Ordered statuses shown in the filter, with `ALL` added by the view. */
export const INVITATION_STATUS_FILTER_VALUES: readonly InvitationStatus[] = [
  'NOT_INVITED',
  'PENDING_SEND',
  'QUEUED',
  'SENT',
  'FAILED',
  'BOUNCED',
  'REGISTERED',
  'ENROLLED',
  'LOCKED',
  'SKIPPED',
];

/** Localized relative time for an ISO instant, or an empty string. */
export function timeAgo(
  value: string | null | undefined,
  now: number = Date.now(),
  locale = 'es-AR',
): string {
  if (!value) return '';
  const time = Date.parse(value);
  if (Number.isNaN(time)) return '';
  const relativeTime = new Intl.RelativeTimeFormat(locale, { numeric: 'auto' });
  const seconds = Math.round((time - now) / 1000);
  const absolute = Math.abs(seconds);
  if (absolute < 60) return relativeTime.format(Math.round(seconds), 'second');
  if (absolute < 3600) return relativeTime.format(Math.round(seconds / 60), 'minute');
  if (absolute < 86_400) return relativeTime.format(Math.round(seconds / 3600), 'hour');
  return relativeTime.format(Math.round(seconds / 86_400), 'day');
}

/** Whether the entry may be invited again, per the backend rule. */
export function canResendInvitation(entry: InvitationRosterEntry): boolean {
  return RESENDABLE_INVITATION_STATUSES.includes(entry.invitationStatus ?? 'NOT_INVITED');
}

/**
 * Sent-time column. A queued row older than {@link STALE_QUEUE_MINUTES} is
 * shown with the localized unconfirmed label until Notifications reports a result.
 */
export function invitationSentLabel(
  entry: InvitationRosterEntry,
  now: number,
  locale: string,
  unconfirmedLabel: string,
): string {
  const status = entry.invitationStatus;
  const queuedAt = entry.invitedAt ?? entry.lastSentAt;
  if (status === 'QUEUED' || status === 'PENDING_SEND') {
    const queuedTime = queuedAt ? Date.parse(queuedAt) : Number.NaN;
    if (Number.isNaN(queuedTime) || now - queuedTime > STALE_QUEUE_MINUTES * 60_000) {
      return unconfirmedLabel;
    }
  }
  return timeAgo(entry.lastSentAt ?? entry.invitedAt, now, locale) || '—';
}

/** Full name of the entry, or a placeholder when the roster carried no names. */
export function invitationEntryName(entry: InvitationRosterEntry): string {
  const name = `${entry.firstName ?? ''} ${entry.lastName ?? ''}`.trim();
  return name || '—';
}

/** Number of rows in a status, defaulting to zero for missing counters. */
export function statusCount(
  summary: InvitationSummary | undefined,
  status: InvitationStatus,
): number {
  return summary?.counts?.[status] ?? 0;
}
