import { ApiError } from '../../../core/models/problem-details.model';
import type { CohortPermissions, PostModerationAction, PostStatus } from './community.models';

/**
 * State changes a moderator can apply to a question, following the transitions the
 * backend accepts: only an open question can be closed, only a closed one reopened, an open
 * or closed one locked, and only a locked one unlocked.
 *
 * @param status Current status of the question.
 * @param permissions Moderation permissions of the viewer in the cohort.
 * @returns The actions to offer, in menu order.
 */
export function availableStatusActions(
  status: PostStatus,
  permissions: Pick<CohortPermissions, 'canCloseQuestions' | 'canLockPosts'>,
): PostModerationAction[] {
  const actions: PostModerationAction[] = [];
  if (permissions.canCloseQuestions) {
    if (status === 'OPEN') actions.push('CLOSE');
    if (status === 'CLOSED') actions.push('REOPEN');
  }
  if (permissions.canLockPosts) {
    if (status === 'OPEN' || status === 'CLOSED') actions.push('LOCK');
    if (status === 'LOCKED') actions.push('UNLOCK');
  }
  return actions;
}

/**
 * Whether a question still takes new answers. The backend rejects them on a closed,
 * locked, duplicated or hidden question.
 *
 * @param status Current status of the question.
 */
export function acceptsAnswers(status: PostStatus): boolean {
  return (
    status !== 'CLOSED' && status !== 'LOCKED' && status !== 'DUPLICATE' && status !== 'HIDDEN'
  );
}

/**
 * Maps a failed moderation call to an i18n key under the `base` of the action.
 *
 * @param error What the moderation request threw.
 * @param base Key prefix ending in a dot, e.g. `community.postModeration.errors.`.
 * @returns The key of the message to show.
 */
export function moderationErrorKey(error: unknown, base: string): string {
  if (!(error instanceof ApiError)) return `${base}generic`;
  const slug = (error.problem.type ?? '').split('/').pop() ?? '';
  const status = error.problem.status;
  if (slug === 'community-read-only') return `${base}readOnly`;
  if (slug === 'conflict' || status === 409) return `${base}conflict`;
  if (slug === 'access-denied' || status === 403) return `${base}forbidden`;
  if (status === 404) return `${base}notFound`;
  if (slug === 'validation' || slug === 'validation-failed' || status === 422 || status === 400) {
    return `${base}invalid`;
  }
  return `${base}generic`;
}
