import { errorStatus } from '../../../core/http/user-error-message';
import { ApiError } from '../../../core/models/problem-details.model';

/**
 * Dictionary key of the message for a failed delete of a post or an answer. The backend answers a
 * read-only community and an archived forum with 409 too, so both are told apart from a lock
 * before the generic conflict.
 */
export function postDeleteErrorKey(error: unknown): string {
  if (error instanceof ApiError) {
    const slug = (error.problem.type ?? '').split('/').pop() ?? '';
    if (slug === 'community-read-only') return 'community.thread.errors.readOnly';
    if (slug === 'forum-archived') return 'errors.byCode.COMMUNITY_FORUM_ARCHIVED';
    if (slug === 'conflict' || errorStatus(error) === 409) {
      return 'community.thread.errors.locked';
    }
    if (slug === 'access-denied' || errorStatus(error) === 403) {
      return 'community.thread.errors.accessDenied';
    }
  }
  return 'community.thread.deleteConfirm.error';
}
