import { errorStatus } from '../../../core/http/user-error-message';
import { ApiError } from '../../../core/models/problem-details.model';

/**
 * Dictionary key of the message for a failed post edit (PATCH of a post). The backend answers a
 * read-only community with 409, so it is told apart from a lock before the generic conflict.
 */
export function postEditErrorKey(error: unknown): string {
  if (error instanceof ApiError) {
    const slug = error.slug ?? (error.problem.type ?? '').split('/').pop() ?? '';
    if (slug === 'validation' || slug === 'validation-failed' || errorStatus(error) === 422) {
      return 'community.thread.edit.errors.validationFailed';
    }
    if (slug === 'community-read-only') return 'community.thread.errors.readOnly';
    if (slug === 'conflict' || errorStatus(error) === 409) {
      return 'community.thread.errors.locked';
    }
    if (slug === 'access-denied' || errorStatus(error) === 403) {
      return 'community.thread.errors.accessDenied';
    }
    // Moderation hid or deleted the post after the form loaded: the backend answers 404.
    if (errorStatus(error) === 404) return 'community.thread.errors.unavailable';
  }
  return 'community.thread.edit.error';
}
