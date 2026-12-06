import { describe, expect, it } from 'vitest';

import { CohortPermissions } from './community.models';
import {
  canDeleteFeedCard,
  canEditFeedCard,
  feedCardMenuItems,
  FeedCardActor,
} from './feed-card-permissions';
import { ThreadViewerContext } from './thread-permissions';

const card = (overrides: Partial<FeedCardActor> = {}): FeedCardActor => ({
  authorUserId: 'author',
  isLocked: false,
  ...overrides,
});

const viewer = (overrides: Partial<ThreadViewerContext> = {}): ThreadViewerContext => ({
  userId: 'viewer',
  cohortRole: 'STUDENT',
  isStaff: false,
  isReadOnly: false,
  permissions: null,
  ...overrides,
});

const own = viewer({ userId: 'author' });
const staff = viewer({ cohortRole: 'PROFESSOR', isStaff: true });
const tagEditor = viewer({
  permissions: { canEditTagsAndTitles: true } as CohortPermissions,
});

describe('feed card permissions', () => {
  describe('canEditFeedCard', () => {
    it('lets the author edit', () => {
      expect(canEditFeedCard(card(), own)).toBe(true);
    });

    it('stops the author once the post is locked', () => {
      expect(canEditFeedCard(card({ isLocked: true }), own)).toBe(false);
    });

    it('lets staff edit, also a locked post', () => {
      expect(canEditFeedCard(card(), staff)).toBe(true);
      expect(canEditFeedCard(card({ isLocked: true }), staff)).toBe(true);
    });

    it('lets who may edit titles and tags edit', () => {
      expect(canEditFeedCard(card(), tagEditor)).toBe(true);
    });

    it('refuses another student', () => {
      expect(canEditFeedCard(card(), viewer())).toBe(false);
    });

    it('refuses everybody in a read-only community', () => {
      expect(canEditFeedCard(card(), { ...own, isReadOnly: true })).toBe(false);
      expect(canEditFeedCard(card(), { ...staff, isReadOnly: true })).toBe(false);
    });

    it('refuses an anonymous viewer', () => {
      expect(canEditFeedCard(card(), viewer({ userId: null }))).toBe(false);
    });
  });

  describe('canDeleteFeedCard', () => {
    it('lets the author and staff delete, also a locked post', () => {
      expect(canDeleteFeedCard(card(), own)).toBe(true);
      expect(canDeleteFeedCard(card({ isLocked: true }), own)).toBe(true);
      expect(canDeleteFeedCard(card(), staff)).toBe(true);
    });

    it('refuses who may only edit titles and tags, and other students', () => {
      expect(canDeleteFeedCard(card(), tagEditor)).toBe(false);
      expect(canDeleteFeedCard(card(), viewer())).toBe(false);
    });

    it('refuses everybody in a read-only community', () => {
      expect(canDeleteFeedCard(card(), { ...own, isReadOnly: true })).toBe(false);
      expect(canDeleteFeedCard(card(), { ...staff, isReadOnly: true })).toBe(false);
    });
  });

  describe('feedCardMenuItems', () => {
    const t = (key: string): string => `t:${key}`;

    it('lists Edit and then Delete (danger) for the author', () => {
      expect(feedCardMenuItems(card(), own, t)).toEqual([
        { id: 'edit', label: 't:community.thread.actions.edit' },
        { id: 'delete', label: 't:community.thread.actions.delete', danger: true },
      ]);
    });

    it('lists only Delete for the author of a locked post', () => {
      expect(feedCardMenuItems(card({ isLocked: true }), own, t).map(i => i.id)).toEqual([
        'delete',
      ]);
    });

    it('lists only Edit for who may only edit titles and tags', () => {
      expect(feedCardMenuItems(card(), tagEditor, t).map(i => i.id)).toEqual(['edit']);
    });

    it('lists nothing for another student or a read-only community', () => {
      expect(feedCardMenuItems(card(), viewer(), t)).toEqual([]);
      expect(feedCardMenuItems(card(), { ...own, isReadOnly: true }, t)).toEqual([]);
    });
  });
});
