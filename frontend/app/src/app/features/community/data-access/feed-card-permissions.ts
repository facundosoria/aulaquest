import { GenericMenuItem } from '@2026-p4-fe/ui';

import { canDeletePost, canEditPost, ThreadViewerContext } from './thread-permissions';

/** The part of a feed card the permission rules read. */
export interface FeedCardActor {
  authorUserId: string;
  isLocked: boolean;
}

/** Whether the viewer can edit the post of the card: same rules as the thread (a feed post is never deleted). */
export function canEditFeedCard(card: FeedCardActor, viewer: ThreadViewerContext): boolean {
  return canEditPost(
    {
      isDeleted: false,
      authorUserId: card.authorUserId,
      status: card.isLocked ? 'LOCKED' : 'OPEN',
    },
    viewer,
  );
}

/** Whether the viewer can delete the post of the card: same rules as the thread. */
export function canDeleteFeedCard(card: FeedCardActor, viewer: ThreadViewerContext): boolean {
  return canDeletePost({ isDeleted: false, authorUserId: card.authorUserId }, viewer);
}

/** Items of the ⋮ menu of a card: Edit, then Delete (danger), each only when allowed. */
export function feedCardMenuItems(
  card: FeedCardActor,
  viewer: ThreadViewerContext,
  translate: (key: string) => string,
): GenericMenuItem[] {
  const items: GenericMenuItem[] = [];
  if (canEditFeedCard(card, viewer)) {
    items.push({ id: 'edit', label: translate('community.thread.actions.edit') });
  }
  if (canDeleteFeedCard(card, viewer)) {
    items.push({
      id: 'delete',
      label: translate('community.thread.actions.delete'),
      danger: true,
    });
  }
  return items;
}
