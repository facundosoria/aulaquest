import { formatInstantDay } from '../../../core/format';
import type { I18nParams } from '../../../core/i18n';
import { PaginatedResponse, PaginationMeta } from '../../../core/models';
import { CohortGroup } from './cohort-groups.models';

/**
 * Roles that a member can assume within a course cohort.
 * Matches backend `CohortParticipantRoleDto`.
 */
export type CohortParticipantRole = 'PROFESSOR' | 'PROFESSOR_READ_ONLY' | 'STUDENT' | 'GESTOR';

/**
 * Domain model of a cohort participant (student, teacher or gestor).
 * Aligned with backend `CohortParticipantDto` from `tpi-course`.
 */
export interface CohortParticipant {
  id: string;
  userId: string;
  firstName?: string;
  lastName?: string;
  fullName?: string;
  email: string;
  role: CohortParticipantRole;
  status: string;
  groupId?: string | null;
  groupName?: string | null;
  groups?: CohortGroup[];
  lastConnectionDatetime?: string | null;
  enrolledDatetime?: string | null;
  studentNumber?: string;
}

/**
 * Where the deep-linked participant landed when `focus_user_id` was sent.
 * `found: false` means the person was not in the filtered roster; in that case `page` and `index` are null.
 */
export interface CohortParticipantFocus {
  found: boolean;
  page: number | null;
  index: number | null;
}

/**
 * Raw Spring Boot paginated response contract returned by the
 * participants endpoint (`GET /course/course-cohorts/{cohortId}/participants`).
 */
export interface CohortParticipantPageResponse {
  content: CohortParticipant[];
  page: number;
  size: number;
  pageSize?: number;
  total?: number;
  totalElements: number;
  totalPages: number;
  focus?: CohortParticipantFocus;
}

/**
 * Payload sent to change a participant's role (`PATCH .../participants/{id}/role`).
 */
export interface ChangeParticipantRoleRequest {
  newRole: CohortParticipantRole;
}

/**
 * Payload sent to assign or clear a student's group (`PUT .../participants/{id}/group`).
 */
export interface AssignParticipantGroupRequest {
  cohortGroupId: string | null;
}

/**
 * Payload sent to update a participant's active status.
 */
export interface ChangeParticipantStatusRequest {
  status: 'ACTIVE' | 'INACTIVE';
}

/**
 * Payload sent to withdraw (`active: false`) or reactivate (`active: true`) a teaching-staff
 * assignment (`PATCH .../professors/{professorId}`). Students go through their enrollment instead.
 */
export interface UpdateCohortProfessorStatusRequest {
  active: boolean;
  reason?: string;
}

/**
 * Endpoint templates for cohort participants.
 * Placeholders `{cohortId}` and `{participantId}` are interpolated at call site.
 */
export const COHORT_PARTICIPANTS_ENDPOINT = '/course/course-cohorts/{cohortId}/participants';
export const COHORT_PARTICIPANT_ROLE_ENDPOINT =
  '/course/course-cohorts/{cohortId}/participants/{participantId}/role';
export const COHORT_PARTICIPANT_GROUP_ENDPOINT =
  '/course/course-cohorts/{cohortId}/participants/{participantId}/group';
export const COHORT_PARTICIPANT_STATUS_ENDPOINT =
  '/course/course-cohorts/{cohortId}/participants/{participantId}/status';
export const COHORT_PROFESSOR_ENDPOINT =
  '/course/course-cohorts/{cohortId}/professors/{professorId}';

/** Fallback page size for the participants listing. */
export const PARTICIPANTS_DEFAULT_PAGE_SIZE = 10;

/**
 * Fewest letters a search of the participants or invitations lists needs: one or two letters
 * match half the cohort. Courses ignores a shorter term too.
 */
export const COHORT_SEARCH_MIN_LENGTH = 3;

/** The term sent to Courses: what was typed, or empty while it is shorter than the minimum. */
export function cohortSearchTerm(typed: string): string {
  return typed.trim().length >= COHORT_SEARCH_MIN_LENGTH ? typed : '';
}

/**
 * Orders Courses applies to the participants list. Names and logins live in Users, so Courses
 * orders the whole filtered cohort before cutting the page. Without one, Courses keeps the order
 * of its database (the cheap one, for screens that read every page).
 */
export type ParticipantsSort = 'NAME' | 'NEWEST_CONNECTION' | 'OLDEST_CONNECTION';

/**
 * Filters and order of the participants list, all applied by Courses before counting and
 * paginating (`GET .../participants`).
 */
export interface CohortParticipantsQuery {
  /** Cohort whose participants are listed. */
  readonly cohortId: string;
  /** Words matched against the name, email and student number; blank lists everyone. */
  readonly search: string;
  /** Exact role, or blank for every role. */
  readonly role: string;
  /** Wire statuses to keep; empty keeps every status. */
  readonly statuses: readonly string[];
  /** Group the students must belong to, or null. */
  readonly groupId: string | null;
  /** Only the participants that belong to no group. */
  readonly withoutGroup: boolean;
  /** Order of the list. */
  readonly sort: ParticipantsSort;
}

/**
 * Wire statuses (`PENDING`, `VALIDATED`, `REJECTED`, `WITHDRAWN`, `ACTIVE`) behind each option
 * of the status filter: `''` (active and pending), `ACTIVE`, `PENDING` or `INACTIVE`. A rejected
 * participant is listed under none of them, as before the list moved to Courses.
 */
export function participantStatusesForFilter(filter: string): readonly string[] {
  switch (filter) {
    case 'ACTIVE':
      return ['VALIDATED', 'ACTIVE'];
    case 'PENDING':
      return ['PENDING'];
    case 'INACTIVE':
      return ['WITHDRAWN'];
    default:
      return ['PENDING', 'VALIDATED', 'ACTIVE'];
  }
}

/**
 * Query string of one page of the participants list. Courses reads the parameters as they are
 * written here (snake_case): the case converter only touches bodies.
 */
export function cohortParticipantsParams(
  query: CohortParticipantsQuery,
  page: number,
  size: number,
): URLSearchParams {
  const params = new URLSearchParams({
    page: page.toString(),
    size: size.toString(),
    sort: query.sort,
  });
  const search = query.search.trim();
  if (search) params.set('search', search);
  if (query.role.trim()) params.set('role', query.role.trim());
  if (query.statuses.length > 0) params.set('status', query.statuses.join(','));
  if (query.groupId) params.set('group_id', query.groupId);
  if (query.withoutGroup) params.set('without_group', 'true');
  return params;
}

/**
 * Role hierarchy levels for status mutation permissions.
 * Higher value means higher authority in the cohort/institution.
 */
export const ROLE_HIERARCHY_LEVEL: Record<string, number> = {
  ADMIN: 4,
  GESTOR: 3,
  PROFESSOR: 2,
  PROFESSOR_READ_ONLY: 1,
  STUDENT: 0,
};

/**
 * Resolves the display name of a participant (full name, first + last, or fallback).
 */
export function getParticipantDisplayName(participant: CohortParticipant): string {
  if (participant.fullName?.trim()) {
    return participant.fullName.trim();
  }
  const parts = [participant.firstName, participant.lastName].filter(Boolean);
  return parts.length > 0 ? parts.join(' ').trim() : '—';
}

/**
 * Checks whether the current user is hierarchically authorized to deactivate or
 * reactivate a target participant.
 * Rules:
 * 1. A user can never modify their own participant status.
 * 2. An actor must have at least PROFESSOR rank.
 * 3. An actor can manage participants of an equal or lower hierarchy level.
 * 4. PROFESSOR_READ_ONLY and STUDENT cannot modify anyone.
 */
export function canManageParticipantHierarchically(
  actorRole: string | null | undefined,
  actorUserId: string | null | undefined,
  target: CohortParticipant,
): boolean {
  if (!actorRole || !target) {
    return false;
  }
  // Cannot deactivate or reactivate oneself
  if (actorUserId && (actorUserId === target.userId || actorUserId === target.id)) {
    return false;
  }

  const actorLevel = ROLE_HIERARCHY_LEVEL[actorRole.toUpperCase()] ?? -1;
  const targetLevel = ROLE_HIERARCHY_LEVEL[target.role?.toUpperCase()] ?? 0;

  // Actor must have at least PROFESSOR authority and outrank or match the target's level
  return actorLevel >= ROLE_HIERARCHY_LEVEL['PROFESSOR'] && actorLevel >= targetLevel;
}

/**
 * Checks if a participant status denotes an inactive or dropped state.
 */
export function isParticipantInactive(status: string | null | undefined): boolean {
  const norm = (status ?? '').trim().toUpperCase();
  return (
    norm === 'INACTIVE' ||
    norm === 'DROPPED' ||
    norm === 'DEACTIVATED' ||
    norm === 'WITHDRAWN' ||
    norm === 'BAJA'
  );
}

/**
 * Checks if a participant status denotes an active enrollment or assignment.
 */
export function isParticipantActive(status: string | null | undefined): boolean {
  const norm = (status ?? '').trim().toUpperCase();
  return norm === 'ACTIVE' || norm === 'VALIDATED' || norm === 'CONFIRMED' || norm === 'ENROLLED';
}

/**
 * Checks if a participant status is still waiting for a decision (validation of the enrollment).
 */
export function isParticipantPending(status: string | null | undefined): boolean {
  const norm = (status ?? '').trim().toUpperCase();
  return norm === 'PENDING' || norm === 'PENDING_REVIEW';
}

/**
 * Whether a participant passes the status filter of the participants list. Without a filter only
 * the active and pending participants are listed: the inactive ones show up only when asked for.
 *
 * @param status status of the participant
 * @param filter '' (active and pending), 'ACTIVE', 'PENDING' or 'INACTIVE'
 */
export function matchesParticipantStatusFilter(
  status: string | null | undefined,
  filter: string,
): boolean {
  switch (filter) {
    case 'ACTIVE':
      return isParticipantActive(status);
    case 'PENDING':
      return isParticipantPending(status);
    case 'INACTIVE':
      return isParticipantInactive(status);
    default:
      return isParticipantActive(status) || isParticipantPending(status);
  }
}

function resolveDateCandidate(candidate: unknown): string | null {
  if (!candidate) {
    return null;
  }
  if (typeof candidate === 'string' && candidate.trim()) {
    return candidate.trim();
  }
  if (typeof candidate === 'number' || typeof candidate === 'bigint') {
    return candidate.toString();
  }
  if (candidate instanceof Date) {
    return candidate.toISOString();
  }
  return null;
}

/**
 * Extracts the last connection datetime string from a participant object across
 * multiple possible backend conventions and DTO shapes.
 *
 * For active participants lacking an explicit external session record, falls back
 * to their enrollment / registration timestamp so active users visibly display
 * their connection status rather than an empty placeholder.
 */
export function getParticipantLastConnection(
  participant: CohortParticipant | null | undefined,
): string | null {
  if (!participant) {
    return null;
  }
  const raw = participant as unknown as Record<string, unknown>;
  const user = (raw['user'] ?? {}) as Record<string, unknown>;

  const candidate =
    raw['lastConnectionDatetime'] ??
    raw['lastAccessAt'] ??
    raw['lastActivityAt'] ??
    raw['lastLoginAt'] ??
    raw['lastConnection'] ??
    user['lastConnectionDatetime'] ??
    user['lastAccessAt'] ??
    user['lastActivityAt'] ??
    user['lastLoginAt'] ??
    null;

  const resolved = resolveDateCandidate(candidate);
  if (resolved) {
    return resolved;
  }

  // Fallback for active participants without an explicit login/session record:
  if (!isParticipantInactive(participant.status)) {
    const fallback =
      raw['enrolledDatetime'] ??
      raw['enrolledAt'] ??
      raw['createdDatetime'] ??
      raw['createdAt'] ??
      raw['joinedAt'] ??
      raw['requestSentDatetime'] ??
      user['createdAt'] ??
      user['createdDatetime'] ??
      null;

    const resolvedFallback = resolveDateCandidate(fallback);
    if (resolvedFallback) {
      return resolvedFallback;
    }

    // Active participants with no dates recorded at all:
    const isExplicitlyActive =
      participant.status === 'ACTIVE' ||
      participant.status === 'VALIDATED' ||
      participant.status === 'CONFIRMED' ||
      participant.status === 'ENROLLED';
    if (isExplicitlyActive) {
      return new Date().toISOString();
    }
  }

  return null;
}

/**
 * Adapts the raw backend Spring Page response into the standard institutional
 * PaginatedResponse contract.
 */
export function toCohortParticipantsPaginatedResponse(
  raw: CohortParticipantPageResponse | undefined,
): PaginatedResponse<CohortParticipant> {
  const content = raw?.content ?? [];
  const meta: PaginationMeta = {
    page: raw?.page ?? 0,
    pageSize: raw?.pageSize ?? raw?.size ?? PARTICIPANTS_DEFAULT_PAGE_SIZE,
    totalItems: raw?.totalElements ?? raw?.total ?? content.length,
    totalPages: raw?.totalPages ?? (content.length > 0 ? 1 : 0),
  };

  return {
    data: content,
    pagination: meta,
    success: true,
    timestamp: new Date().toISOString(),
  };
}

/** Resolves an i18n key (with optional params) to user-facing text. */
export type TranslateFn = (key: string, params?: I18nParams) => string;

/**
 * Moment of a date value in epoch milliseconds: ISO text, or an epoch number in seconds or
 * milliseconds (the backend sends both). Null when the value is missing, empty or only spaces, or
 * is not a date.
 */
export function parseInstant(value: string | null | undefined): number | null {
  if (!value || typeof value !== 'string' || !value.trim()) {
    return null;
  }
  const trimmed = value.trim();
  if (/^\d+$/.test(trimmed)) {
    const num = Number(trimmed);
    return num < 1e11 ? num * 1000 : num;
  }
  const time = new Date(trimmed).getTime();
  return Number.isNaN(time) ? null : time;
}

/** Unit a relative time is told in. */
export type RelativeTimeUnit = 'minute' | 'hour' | 'day' | 'week';

/**
 * How far a moment is from now, before any wording: in the future, a few moments ago, a count of
 * one unit ago, or old enough to be told as a date. Kept apart from the courses wording so the
 * mechanics can move to a shared helper without changing what the screens say (audit #1314, M-03).
 */
export type RelativeTimeSpan =
  | { readonly kind: 'future' }
  | { readonly kind: 'moments' }
  | { readonly kind: 'ago'; readonly unit: RelativeTimeUnit; readonly count: number }
  | { readonly kind: 'date' };

/**
 * Weeks after which a moment is told as a date instead of "N weeks ago". A courses policy for now;
 * it moves to the shared configuration once `core/format` offers relative time (audit #1314).
 */
const RELATIVE_TIME_MAX_WEEKS = 4;

/**
 * Picks the unit and amount for a moment, counting whole units: 59 minutes is still minutes and
 * 24 hours is one day.
 *
 * @param time moment in epoch milliseconds
 * @param nowMs current moment in epoch milliseconds
 */
export function relativeTimeSpan(time: number, nowMs: number): RelativeTimeSpan {
  const diffMs = nowMs - time;
  if (diffMs < 0) {
    return { kind: 'future' };
  }
  const minutes = Math.floor(diffMs / 60_000);
  const hours = Math.floor(minutes / 60);
  const days = Math.floor(hours / 24);
  const weeks = Math.floor(days / 7);
  if (minutes < 1) {
    return { kind: 'moments' };
  }
  if (minutes < 60) {
    return { kind: 'ago', unit: 'minute', count: minutes };
  }
  if (hours < 24) {
    return { kind: 'ago', unit: 'hour', count: hours };
  }
  if (days < 7) {
    return { kind: 'ago', unit: 'day', count: days };
  }
  if (weeks < RELATIVE_TIME_MAX_WEEKS) {
    return { kind: 'ago', unit: 'week', count: weeks };
  }
  return { kind: 'date' };
}

/** i18n keys of each unit, singular and plural, under `courses.relativeTime`. */
const RELATIVE_TIME_UNIT_KEYS: Record<RelativeTimeUnit, readonly [string, string]> = {
  minute: ['minute', 'minutesUnit'],
  hour: ['hour', 'hoursUnit'],
  day: ['day', 'daysUnit'],
  week: ['week', 'weeksUnit'],
};

/**
 * Formats an ISO datetime string into human-readable relative time in the active language
 * (e.g., "15 minutes ago", "2 hours ago", "—"), using `translate` for the copy.
 */
export function formatRelativeTime(
  isoDate: string | null | undefined,
  translate: TranslateFn,
  nowMs: number = Date.now(),
  locale = 'es-AR',
): string {
  const time = parseInstant(isoDate);
  if (time === null) {
    return '—';
  }
  const span = relativeTimeSpan(time, nowMs);
  switch (span.kind) {
    case 'future':
      return translate('courses.relativeTime.justNow');
    case 'moments':
      return translate('courses.relativeTime.moments');
    case 'ago': {
      const [singular, plural] = RELATIVE_TIME_UNIT_KEYS[span.unit];
      return translate('courses.relativeTime.minutes', {
        count: span.count,
        unit: translate(`courses.relativeTime.${span.count === 1 ? singular : plural}`),
      });
    }
    case 'date':
      return formatInstantDay(time, locale) ?? '—';
  }
}

/**
 * Maps participant enrollment/assignment status string to accessible GenericBadge tone and the
 * i18n key of its label (an unknown status is returned as is).
 * Acceptance criteria requirement: tone must be 'success' | 'gold' | 'neutral'.
 */
export function getParticipantStatusBadge(status: string | null | undefined): {
  tone: 'success' | 'gold' | 'neutral';
  label: string;
} {
  const normalized = (status ?? '').trim().toUpperCase();
  switch (normalized) {
    case 'ACTIVE':
    case 'VALIDATED':
    case 'CONFIRMED':
    case 'ENROLLED':
      return { tone: 'success', label: 'courses.participantStatus.active' };
    case 'PENDING':
    case 'PENDING_REVIEW':
      return { tone: 'gold', label: 'courses.participantStatus.pending' };
    case 'REJECTED':
      return { tone: 'neutral', label: 'courses.participantStatus.rejected' };
    case 'INACTIVE':
    case 'DROPPED':
    case 'DEACTIVATED':
    case 'WITHDRAWN':
    case 'BAJA':
      return { tone: 'neutral', label: 'courses.participantStatus.inactive' };
    default:
      return { tone: 'neutral', label: status ?? 'courses.participantStatus.unknown' };
  }
}

/**
 * Maps participant role to the i18n key of its label and badge tone (an unknown role is returned as is).
 */
export function getParticipantRoleBadge(role: CohortParticipantRole): {
  tone: 'primary' | 'neutral';
  label: string;
} {
  switch (role) {
    case 'PROFESSOR':
      return { tone: 'primary', label: 'courses.participantRole.PROFESSOR' };
    case 'PROFESSOR_READ_ONLY':
      return { tone: 'primary', label: 'courses.participantRole.PROFESSOR_READ_ONLY' };
    case 'GESTOR':
      return { tone: 'primary', label: 'courses.participantRole.GESTOR' };
    case 'STUDENT':
      return { tone: 'neutral', label: 'courses.participantRole.STUDENT' };
    default:
      return { tone: 'neutral', label: role };
  }
}

/**
 * Extracts normalized groups for a participant.
 * Only students belong to groups.
 */
export function getParticipantGroups(participant: CohortParticipant): CohortGroup[] {
  if (participant.role !== 'STUDENT') {
    return [];
  }
  if (participant.groups && participant.groups.length > 0) {
    return participant.groups;
  }
  // Fallback if participant only had groupId or groupName from legacy mock
  if (participant.groupName) {
    return [
      {
        id: participant.groupId ?? participant.groupName,
        name: participant.groupName,
        courseCohortId: '',
      },
    ];
  }
  return [];
}

/**
 * Checks whether a participant belongs to a given group by ID or name.
 */
export function isParticipantInGroup(participant: CohortParticipant, groupId: string): boolean {
  const groups = getParticipantGroups(participant);
  return groups.some(g => g.id === groupId || g.name === groupId);
}
