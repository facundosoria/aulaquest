import type { GenericMenuItem } from '@2026-p4-fe/ui';

import type { I18nPort } from '../../../../core/i18n';
import type { Forum } from '../../data-access/community.models';

/** Ids of the entries of a forum's overflow menu. */
export type ForumMenuAction = 'edit' | 'archive' | 'restore' | 'delete';

/** A menu entry picked for one forum; the page decides what happens next. */
export interface ForumActionRequest {
  action: ForumMenuAction;
  forum: Forum;
}

/**
 * Text-only entries of a forum's menu: Edit, Archive or Restore depending on the forum state, and
 * Delete. The forum does not say whether it has posts, so Delete is always offered and the backend
 * refuses it (409) when the forum is not empty.
 */
export function forumMenuItems(i18n: I18nPort, forum: Forum): GenericMenuItem[] {
  const toggle: ForumMenuAction = forum.isArchived ? 'restore' : 'archive';
  return [
    { id: 'edit', label: i18n.t('community.forums.actions.edit') },
    {
      id: toggle,
      label: i18n.t(`community.forums.actions.${toggle}`),
      danger: toggle === 'archive',
    },
    { id: 'delete', label: i18n.t('community.forums.actions.delete'), danger: true },
  ];
}

/** Accessible name of a forum's menu trigger, specific to the forum it acts on. */
export function forumMenuLabel(i18n: I18nPort, forum: Forum): string {
  return i18n.t('community.forums.actions.menuLabel', { title: forum.title });
}
