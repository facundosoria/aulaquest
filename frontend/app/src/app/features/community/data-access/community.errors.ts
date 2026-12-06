import { HttpErrorResponse } from '@angular/common/http';

import { ApiError } from '../../../core/models/problem-details.model';

/** Action whose failure is being described. */
export type CommunityAction =
  'report' | 'hide' | 'dismiss' | 'restore' | 'load' | 'publish' | 'assign' | 'revoke';

/**
 * Why a community call failed, from the reader's side. Every action has its own message for
 * every cause, so no failure ever falls back to a generic text.
 */
export type CommunityFailureCause =
  | 'offline'
  | 'session'
  | 'forbidden'
  | 'notFound'
  | 'conflict'
  | 'readOnly'
  | 'invalid'
  | 'tooMany'
  | 'unavailable'
  | 'server'
  | 'contract'
  | 'unexpected';

/** Key of the message shown when the reader already reported the content (409 on `report`). */
export const REPORT_DUPLICATE_KEY = 'community.errors.report.conflict';

/**
 * Problem slugs the community endpoints and the gateway answer, by cause. They are plain
 * strings so this feature never has to widen `ErrorTypeSlug` in `core/`.
 */
const CAUSE_BY_SLUG: Readonly<Record<string, CommunityFailureCause>> = {
  'community-read-only': 'readOnly',
  conflict: 'conflict',
  'edit-conflict': 'conflict',
  'access-denied': 'forbidden',
  'invalid-audience': 'forbidden',
  'not-authenticated': 'session',
  'session-closed': 'session',
  'session-superseded': 'session',
  'not-found': 'notFound',
  'resource-not-found': 'notFound',
  'validation-failed': 'invalid',
  validation: 'invalid',
  'bad-request': 'invalid',
  'too-many-attempts': 'tooMany',
  'service-unavailable': 'unavailable',
  'internal-error': 'server',
  'unexpected-error': 'server',
  'route-not-found': 'contract',
  'method-not-allowed': 'contract',
  'not-acceptable': 'contract',
  'unsupported-media-type': 'contract',
};

/**
 * Specific slugs for post publishing that translate directly into tailored publish messages.
 */
const PUBLISH_SLUG_MAP: Readonly<Record<string, string>> = {
  'resolution-not-allowed-yet': 'resolutionNotAllowed',
  'challenge-not-found': 'challengeNotFound',
  'challenge-not-published': 'challengeNotPublished',
  'forum-archived': 'conflict',
};

/**
 * Field of a 422 the reader can fix, by the name the backend reports (snake_case on the
 * wire, camelCase when the body went through the case converter).
 */
const FIELD_BY_NAME: Readonly<Record<string, string>> = {
  description: 'description',
  resolution_notes: 'resolutionNotes',
  resolutionNotes: 'resolutionNotes',
  report_id: 'reportId',
  reportId: 'reportId',
  action: 'action',
  status: 'status',
  target_type: 'target',
  targetType: 'target',
  target_id: 'target',
  targetId: 'target',
  page: 'page',
  size: 'page',
  search: 'search',
  challenge_id: 'challengeId',
  challengeId: 'challengeId',
  title: 'postTitle',
  content_markdown: 'content',
  contentMarkdown: 'content',
  tags: 'tags',
  post_type: 'postType',
  postType: 'postType',
  forum_id: 'forumId',
  forumId: 'forumId',
  student_user_id: 'student',
  studentUserId: 'student',
  expires_at: 'expiresAt',
  expiresAt: 'expiresAt',
  revocation_reason: 'revocationReason',
  revocationReason: 'revocationReason',
};

/** One entry of the `errors` member a 422 carries. */
interface FieldError {
  readonly field?: unknown;
}

/** Problem slug of the failure, or `null` when it carries no problem+json body. */
function wireSlug(error: unknown): string | null {
  return error instanceof ApiError ? error.slug : null;
}

/** HTTP status of the failure, `0` when the request never reached the backend, or `null`. */
function wireStatus(error: unknown): number | null {
  if (error instanceof ApiError) return error.problem.status;
  if (error instanceof HttpErrorResponse) return error.status;
  return null;
}

/** Cause read from the HTTP status, for failures that arrive without a problem body. */
function causeOfStatus(status: number): CommunityFailureCause {
  if (status === 0) return 'offline';
  if (status === 401) return 'session';
  if (status === 403) return 'forbidden';
  if (status === 404) return 'notFound';
  if (status === 405 || status === 406 || status === 415) return 'contract';
  if (status === 409) return 'conflict';
  if (status === 400 || status === 422) return 'invalid';
  if (status === 429) return 'tooMany';
  if (status === 502 || status === 503 || status === 504) return 'unavailable';
  if (status >= 500) return 'server';
  return 'unexpected';
}

/**
 * Why a community call failed. The problem `type` decides first, as the gateway contract
 * asks; the HTTP status only covers failures that carry no problem body (a proxy, a lost
 * connection).
 *
 * @param error Failure thrown by `CommunityService` or by a resource.
 * @returns The cause the reader is told about.
 */
export function communityFailureCause(error: unknown): CommunityFailureCause {
  const slug = wireSlug(error);
  if (slug && slug in CAUSE_BY_SLUG) return CAUSE_BY_SLUG[slug];
  const status = wireStatus(error);
  return status === null ? 'unexpected' : causeOfStatus(status);
}

/** Field of a 422 the reader can fix, as an i18n key suffix, or `null` when none applies. */
function invalidField(error: unknown, action: CommunityAction): string | null {
  if (!(error instanceof ApiError)) return null;
  const errors = (error.problem as unknown as { errors?: unknown }).errors;
  if (!Array.isArray(errors)) return null;
  for (const entry of errors as FieldError[]) {
    const name = typeof entry?.field === 'string' ? entry.field : '';
    if (name === 'reason') return action === 'report' ? 'reportReason' : 'moderationReason';
    if (name in FIELD_BY_NAME) return FIELD_BY_NAME[name];
  }
  return null;
}

/**
 * i18n key of the message a screen renders next to the control that failed: one message per
 * action and cause, or the exact field to fix when the backend names it.
 *
 * @param error Failure thrown by `CommunityService` (an `ApiError` for problem+json).
 * @param action Action that failed.
 * @returns Key under `community.errors.*` holding the user-facing message.
 */
export function describeCommunityFailure(error: unknown, action: CommunityAction): string {
  if (action === 'publish') {
    const slug = wireSlug(error);
    if (slug && slug in PUBLISH_SLUG_MAP) {
      return `community.errors.publish.${PUBLISH_SLUG_MAP[slug]}`;
    }
  }
  const cause = communityFailureCause(error);
  if (cause === 'invalid') {
    const field = invalidField(error, action);
    if (field) return `community.errors.field.${field}`;
  }
  return `community.errors.${action}.${cause}`;
}
