import { GenericMenuItem } from '@2026-p4-fe/ui';

import {
  CohortPermissions,
  PostDetail,
  PostModerationAction,
  ThreadAnswer,
} from './community.models';
import { availableStatusActions } from './post-moderation';

export const MODERATION_ITEM_PREFIX = 'moderate:';
export const DUPLICATE_ITEM_ID = 'duplicate';

/**
 * Snapshot of the current viewer's credentials, roles and permissions
 * evaluating actions on a community thread.
 */
export interface ThreadViewerContext {
  userId: string | null | undefined;
  cohortRole: string;
  isStaff: boolean;
  isReadOnly: boolean;
  permissions?: CohortPermissions | null;
}

/** Whether the viewer can edit the post. */
export function canEditPost(
  post: Pick<PostDetail, 'isDeleted' | 'authorUserId' | 'status'>,
  viewer: ThreadViewerContext,
): boolean {
  if (post.isDeleted || viewer.isReadOnly) return false;
  const isPostAuthor = Boolean(viewer.userId && post.authorUserId === viewer.userId);
  if (isPostAuthor) {
    return post.status !== 'LOCKED' && post.status !== 'HIDDEN';
  }
  if (viewer.isStaff) {
    return true;
  }
  if (viewer.permissions?.canEditTagsAndTitles) {
    return true;
  }
  return false;
}

/** Whether the viewer can delete the post. */
export function canDeletePost(
  post: Pick<PostDetail, 'isDeleted' | 'authorUserId'>,
  viewer: ThreadViewerContext,
): boolean {
  if (post.isDeleted || viewer.isReadOnly) return false;
  const isPostAuthor = Boolean(viewer.userId && post.authorUserId === viewer.userId);
  return isPostAuthor || viewer.isStaff;
}

/** Whether the viewer can edit an answer in the thread. */
export function canEditAnswer(
  answer: ThreadAnswer,
  post: PostDetail | null,
  viewer: ThreadViewerContext,
): boolean {
  if (answer.isDeleted || viewer.isReadOnly) return false;
  const isAnswerAuthor = Boolean(viewer.userId && answer.authorUserId === viewer.userId);
  if (isAnswerAuthor) {
    return post?.status !== 'LOCKED' && !answer.isHidden;
  }
  if (viewer.isStaff) {
    return true;
  }
  return false;
}

/** Whether the viewer can delete an answer. */
export function canDeleteAnswer(answer: ThreadAnswer, viewer: ThreadViewerContext): boolean {
  if (answer.isDeleted || viewer.isReadOnly) return false;
  const isAnswerAuthor = Boolean(viewer.userId && answer.authorUserId === viewer.userId);
  return isAnswerAuthor || viewer.isStaff;
}

/**
 * Whether the viewer can report content by authorUserId.
 * Read-only communities refuse reports, and reporting own content is not allowed.
 */
export function canReport(authorUserId: string, viewer: ThreadViewerContext): boolean {
  if (viewer.isReadOnly || !viewer.userId) return false;
  return authorUserId !== viewer.userId;
}

/** Whether the viewer can feature or unfeature the post. */
export function canFeaturePost(post: PostDetail, viewer: ThreadViewerContext): boolean {
  return (
    (viewer.permissions?.canFeaturePosts ?? false) &&
    post.postType === 'QUESTION' &&
    !post.isDeleted &&
    !viewer.isReadOnly
  );
}

/** Whether the viewer can mark the post as a duplicate question. */
export function canMarkDuplicatePost(post: PostDetail, viewer: ThreadViewerContext): boolean {
  return (
    (viewer.permissions?.canMarkDuplicates ?? false) &&
    post.postType === 'QUESTION' &&
    post.status !== 'DUPLICATE' &&
    !post.isDeleted &&
    !viewer.isReadOnly
  );
}

/** Available status actions (e.g. LOCK, UNLOCK, CLOSE) by permission and status. */
export function getStatusActions(
  post: PostDetail,
  viewer: ThreadViewerContext,
): PostModerationAction[] {
  const permissions = viewer.permissions;
  if (!permissions || post.isDeleted || viewer.isReadOnly) return [];
  return availableStatusActions(post.status, permissions);
}

/** Assembles the post dropdown menu items based on viewer permissions. */
export function buildPostMenuItems(
  post: PostDetail,
  viewer: ThreadViewerContext,
  translate: (key: string) => string,
): GenericMenuItem[] {
  const items: GenericMenuItem[] = [];
  if (canEditPost(post, viewer)) {
    items.push({
      id: 'edit',
      label: translate('community.thread.actions.edit'),
    });
  }
  for (const action of getStatusActions(post, viewer)) {
    items.push({
      id: `${MODERATION_ITEM_PREFIX}${action}`,
      label: translate(`community.thread.actions.${action.toLowerCase()}`),
    });
  }
  if (canFeaturePost(post, viewer)) {
    items.push({
      id: `${MODERATION_ITEM_PREFIX}${post.isFeatured ? 'UNFEATURE' : 'FEATURE'}`,
      label: translate(`community.thread.actions.${post.isFeatured ? 'unfeature' : 'feature'}`),
    });
  }
  if (canMarkDuplicatePost(post, viewer)) {
    items.push({
      id: DUPLICATE_ITEM_ID,
      label: translate('community.thread.actions.duplicate'),
    });
  }
  if (canDeletePost(post, viewer)) {
    items.push({
      id: 'delete',
      label: translate('community.thread.actions.delete'),
      danger: true,
    });
  }
  return items;
}

/** Assembles the answer dropdown menu items based on viewer permissions. */
export function buildAnswerMenuItems(
  answer: ThreadAnswer,
  post: PostDetail | null,
  viewer: ThreadViewerContext,
  translate: (key: string) => string,
): GenericMenuItem[] {
  const items: GenericMenuItem[] = [];
  if (canEditAnswer(answer, post, viewer)) {
    items.push({
      id: 'edit',
      label: translate('community.thread.actions.edit'),
    });
  }
  if (canDeleteAnswer(answer, viewer)) {
    items.push({
      id: 'delete',
      label: translate('community.thread.actions.delete'),
      danger: true,
    });
  }
  return items;
}
