import { HttpErrorResponse } from '@angular/common/http';

import type { I18nParams } from '../../../core/i18n';
import {
  ApiError,
  problemTypeSlug,
  type ProblemDetails,
} from '../../../core/models/problem-details.model';
import {
  FORUM_MAX_PER_COHORT,
  type ForumFieldErrors,
  type ForumFieldKey,
} from './community-forum-form.models';

/** How a failed forum create / edit / archive / delete call is explained to the person. */
export type ForumMutationErrorKind =
  | 'validation'
  | 'read-only'
  | 'has-posts'
  | 'limit-reached'
  | 'forbidden'
  | 'not-found'
  | 'unavailable'
  | 'unknown';

/** A failed forum mutation reduced to i18n keys; the backend text is never exposed. */
export interface ForumMutationError {
  kind: ForumMutationErrorKind;
  /** Per-field messages of a 422, keyed by the form's camelCase field. */
  fieldErrors: ForumFieldErrors;
  /** Message not tied to a field, or null when the field errors say everything. */
  messageKey: string | null;
  /** Values the message interpolates, when it has any (the limit of forums, for instance). */
  messageParams?: I18nParams;
}

const KEY_PREFIX = 'community.forums.errors';

/** Server field names (snake_case, or camelCase when already converted) to form fields. */
const FIELD_BY_SERVER_NAME: Readonly<Record<string, ForumFieldKey>> = {
  title: 'title',
  description: 'description',
};

const asRecord = (value: unknown): Record<string, unknown> =>
  typeof value === 'object' && value !== null ? (value as Record<string, unknown>) : {};

/** The problem document, whether `authInterceptor` wrapped it in an `ApiError` or not. */
interface FailureFacts {
  status: number;
  slug: string | null;
  body: Record<string, unknown>;
}

function factsOf(error: unknown): FailureFacts | null {
  if (error instanceof ApiError) {
    const problem: ProblemDetails = error.problem;
    return { status: problem.status, slug: error.slug, body: asRecord(problem) };
  }
  if (error instanceof HttpErrorResponse) {
    const body = asRecord(error.error);
    const slug =
      typeof body['type'] === 'string' ? problemTypeSlug(body as unknown as ProblemDetails) : null;
    return { status: error.status, slug, body };
  }
  return null;
}

/** Splits the RFC 9457 `errors` member of a 422 into known field errors and a leftover flag. */
function validationErrors(body: Record<string, unknown>): {
  fieldErrors: ForumFieldErrors;
  hasUnmapped: boolean;
} {
  const fieldErrors: ForumFieldErrors = {};
  const entries = Array.isArray(body['errors']) ? (body['errors'] as unknown[]) : [];
  let hasUnmapped = entries.length === 0;
  for (const entry of entries) {
    const serverField = asRecord(entry)['field'];
    const field = typeof serverField === 'string' ? FIELD_BY_SERVER_NAME[serverField] : undefined;
    if (field === undefined) {
      hasUnmapped = true;
    } else {
      fieldErrors[field] ??= `${KEY_PREFIX}.field.${field}`;
    }
  }
  return { fieldErrors, hasUnmapped };
}

const general = (kind: ForumMutationErrorKind, key: string): ForumMutationError => ({
  kind,
  fieldErrors: {},
  messageKey: `${KEY_PREFIX}.${key}`,
});

/** Classifies a failed forum mutation by status and problem type, never by message text. */
export function toForumMutationError(error: unknown): ForumMutationError {
  const facts = factsOf(error);
  if (!facts) return general('unknown', 'unknown');

  const { status, slug, body } = facts;
  if (status === 422) {
    const { fieldErrors, hasUnmapped } = validationErrors(body);
    return {
      kind: 'validation',
      fieldErrors,
      messageKey: hasUnmapped ? `${KEY_PREFIX}.validation` : null,
    };
  }
  if (status === 409 && slug === 'community-read-only') return general('read-only', 'readOnly');
  // Creating a forum in a cohort that already has the most it can hold.
  if (status === 409 && slug === 'forum-limit-reached') {
    const max = asRecord(body['params'])['max'];
    return {
      ...general('limit-reached', 'limitReached'),
      messageParams: { max: typeof max === 'number' && max > 0 ? max : FORUM_MAX_PER_COHORT },
    };
  }
  // Only deleting a forum answers `conflict`: it still holds posts, so it can only be archived.
  if (status === 409 && slug === 'conflict') return general('has-posts', 'hasPosts');
  if (status === 403) return general('forbidden', 'forbidden');
  if (status === 404) return general('not-found', 'notFound');
  if (status === 0 || status >= 500) return general('unavailable', 'unavailable');
  return general('unknown', 'unknown');
}
