import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { CommunityStore } from './community.store';
import { CohortCommunity, CohortMe, Forum } from './community.models';

describe('CommunityStore', () => {
  let store: CommunityStore;

  const mockCohortId = 'cohort-abc-123';

  const mockMe: CohortMe = {
    userId: 'user-1',
    cohortId: mockCohortId,
    cohortRole: 'STUDENT',
    isCohortModerator: false,
    isReadOnly: false,
    permissions: {
      canCreatePosts: true,
      canReply: true,
      canVote: true,
      canEditTagsAndTitles: false,
      canCloseQuestions: false,
      canMarkDuplicates: false,
      canHideContent: false,
      canManageReports: false,
      canValidateOfficially: false,
      canLockPosts: false,
      canFeaturePosts: false,
      canAssignModerators: false,
      canViewAudit: false,
      canCreateForums: false,
    },
  };

  const mockCommunity: CohortCommunity = {
    id: 'comm-1',
    cohortId: mockCohortId,
    courseBaseId: 'base-1',
    name: 'Comunidad Programación IV',
    status: 'ACTIVE',
    createdAt: '2026-10-19T00:00:00Z',
    archivedAt: null,
  };

  beforeEach(() => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [CommunityStore],
    });
    store = TestBed.inject(CommunityStore);
  });

  it('initializes with default empty state', () => {
    expect(store.currentCohortId()).toBeNull();
    expect(store.community()).toBeNull();
    expect(store.me()).toBeNull();
    expect(store.forums()).toEqual([]);
    expect(store.selectedForumId()).toBeNull();
    expect(store.isReadOnly()).toBe(false);
  });

  describe('cohortColor', () => {
    it('is null while there is no community, and when the cohort has no color', () => {
      expect(store.cohortColor()).toBeNull();

      store.setCommunity(mockCommunity);
      expect(store.cohortColor()).toBeNull();

      store.setCommunity({ ...mockCommunity, cohortColor: null });
      expect(store.cohortColor()).toBeNull();
    });

    it('is the color the back sends', () => {
      store.setCommunity({ ...mockCommunity, cohortColor: '#3A86FF' });

      expect(store.cohortColor()).toBe('#3A86FF');
    });

    it.each(['blue', '#FFF', '3A86FF', '#3A86FFAA', ' #3A86FF', 'url(//evil.test/x)', '#3A86FF;x'])(
      'ignores %s: it ends in a style binding, so only #RRGGBB goes through',
      value => {
        store.setCommunity({ ...mockCommunity, cohortColor: value });

        expect(store.cohortColor()).toBeNull();
      },
    );
  });

  it('updates state and reacts to read-only status', () => {
    store.setCohortId(mockCohortId);
    store.setCommunity(mockCommunity);
    store.setMe(mockMe);

    expect(store.currentCohortId()).toBe(mockCohortId);
    expect(store.isReadOnly()).toBe(false);
    expect(store.canCreatePosts()).toBe(true);

    // When community is archived
    store.setCommunity({ ...mockCommunity, status: 'READ_ONLY' });
    expect(store.isReadOnly()).toBe(true);
    expect(store.canCreatePosts()).toBe(false);
  });

  it('manages forums and computes active forums sorted by displayOrder', () => {
    const forums: Forum[] = [
      {
        id: 'f-2',
        cohortId: mockCohortId,
        title: 'Foro Práctico',
        description: null,
        displayOrder: 2,
        isOfficial: true,
        isArchived: false,
        createdByUserId: 'u-1',
        createdAt: '2026-10-19T00:00:00Z',
      },
      {
        id: 'f-1',
        cohortId: mockCohortId,
        title: 'Foro General',
        description: null,
        displayOrder: 1,
        isOfficial: true,
        isArchived: false,
        createdByUserId: 'u-1',
        createdAt: '2026-10-19T00:00:00Z',
      },
      {
        id: 'f-archived',
        cohortId: mockCohortId,
        title: 'Foro Viejo',
        description: null,
        displayOrder: 0,
        isOfficial: true,
        isArchived: true,
        createdByUserId: 'u-1',
        createdAt: '2026-10-19T00:00:00Z',
      },
    ];

    store.setForums(forums);

    expect(store.activeForums().map(f => f.id)).toEqual(['f-1', 'f-2']);
    // Without a selection, selectedForum is null (Todos los foros)
    expect(store.selectedForum()).toBeNull();

    // Select valid active forum
    store.setSelectedForumId('f-2');
    expect(store.selectedForum()?.title).toBe('Foro Práctico');

    // An archived forum stays selectable: it is listed and readable
    store.setSelectedForumId('f-archived');
    expect(store.selectedForum()?.title).toBe('Foro Viejo');

    // An unknown id falls back to the first active forum in server order (f-2 here)
    store.setSelectedForumId('f-1');
    expect(store.selectedForum()?.title).toBe('Foro General');
    store.setSelectedForumId('invalid-forum-id');
    expect(store.selectedForum()).toBeNull();
  });

  it('applies cohort data and sets preferred active forum with fallback', () => {
    const forums: Forum[] = [
      {
        id: 'f-1',
        cohortId: mockCohortId,
        title: 'Foro General',
        description: null,
        displayOrder: 1,
        isOfficial: true,
        isArchived: false,
        createdByUserId: 'u-1',
        createdAt: '2026-10-19T00:00:00Z',
      },
      {
        id: 'f-2',
        cohortId: mockCohortId,
        title: 'Foro Práctico',
        description: null,
        displayOrder: 2,
        isOfficial: true,
        isArchived: false,
        createdByUserId: 'u-1',
        createdAt: '2026-10-19T00:00:00Z',
      },
      {
        id: 'f-archived',
        cohortId: mockCohortId,
        title: 'Foro Viejo',
        description: null,
        displayOrder: 0,
        isOfficial: true,
        isArchived: true,
        createdByUserId: 'u-1',
        createdAt: '2026-10-19T00:00:00Z',
      },
    ];

    // With valid preferred forum
    store.applyCohortData({ me: mockMe, community: mockCommunity, forums }, 'f-2');
    expect(store.community()).toEqual(mockCommunity);
    expect(store.me()).toEqual(mockMe);
    expect(store.forums()).toEqual(forums);
    expect(store.selectedForumId()).toBe('f-2');

    // With archived preferred forum -> archived forums are selectable, so it is kept
    store.applyCohortData({ me: mockMe, community: mockCommunity, forums }, 'f-archived');
    expect(store.selectedForumId()).toBe('f-archived');

    // With an unknown preferred forum -> falls back to null ("Todos los foros")
    store.applyCohortData({ me: mockMe, community: mockCommunity, forums }, 'f-unknown');
    expect(store.selectedForumId()).toBeNull();

    // Without preferred forum -> preserves the current selection if it still exists
    store.setSelectedForumId('f-2');
    store.applyCohortData({ me: mockMe, community: mockCommunity, forums });
    expect(store.selectedForumId()).toBe('f-2');

    // ... archived or not
    store.setSelectedForumId('f-archived');
    store.applyCohortData({ me: mockMe, community: mockCommunity, forums });
    expect(store.selectedForumId()).toBe('f-archived');

    // ... and falls back when the current selection no longer exists
    store.setSelectedForumId('f-gone');
    store.applyCohortData({ me: mockMe, community: mockCommunity, forums });
    expect(store.selectedForumId()).toBeNull();
  });

  describe('forum management', () => {
    const forum = (id: string, displayOrder: number, isArchived = false): Forum => ({
      id,
      cohortId: mockCohortId,
      title: `Foro ${id}`,
      description: null,
      displayOrder,
      isOfficial: true,
      isArchived,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    });

    const withCreateForums = (isReadOnly: boolean): CohortMe => ({
      ...mockMe,
      cohortRole: 'PROFESSOR',
      isReadOnly,
      permissions: { ...mockMe.permissions, canCreateForums: true },
    });

    it('keeps the server order in forums() without re-sorting', () => {
      const forums = [forum('b', 5), forum('a', 1), forum('c', 3, true)];
      store.setForums(forums);

      expect(store.forums().map(f => f.id)).toEqual(['b', 'a', 'c']);
    });

    it('canManageForums ignores read-only while canCreateForums requires an active community', () => {
      expect(store.canManageForums()).toBe(false);

      store.setMe(withCreateForums(false));
      store.setCommunity(mockCommunity);
      expect(store.canManageForums()).toBe(true);
      expect(store.canCreateForums()).toBe(true);

      store.setCommunity({ ...mockCommunity, status: 'READ_ONLY' });
      expect(store.canManageForums()).toBe(true);
      expect(store.canCreateForums()).toBe(false);

      store.setCommunity(mockCommunity);
      store.setMe(withCreateForums(true));
      expect(store.canManageForums()).toBe(true);
      expect(store.canCreateForums()).toBe(false);

      store.setMe(mockMe);
      expect(store.canManageForums()).toBe(false);
    });

    it('never lets a student manage forums, even if the permission arrives as true', () => {
      store.setMe({
        ...mockMe,
        cohortRole: 'STUDENT',
        permissions: { ...mockMe.permissions, canCreateForums: true },
      });
      store.setCommunity(mockCommunity);

      expect(store.isStaff()).toBe(false);
      expect(store.canManageForums()).toBe(false);
      expect(store.canCreateForums()).toBe(false);
    });

    it('selectedForum is null when no forum is selected even if forums are archived', () => {
      store.setForums([forum('x', 1, true), forum('y', 2, true)]);

      expect(store.selectedForum()).toBeNull();
    });

    it('selectedForum is null without forums', () => {
      expect(store.selectedForum()).toBeNull();
    });

    it('selectedForum is null when no forum is selected', () => {
      store.setForums([forum('old', 0, true), forum('a', 1), forum('b', 2)]);

      expect(store.selectedForum()).toBeNull();
    });

    it('selectedForumKey is the id of the selected forum, or null without one', () => {
      store.setForums([forum('a', 1), forum('b', 2)]);
      expect(store.selectedForumKey()).toBeNull();

      store.setSelectedForumId('b');
      expect(store.selectedForumKey()).toBe('b');

      store.setSelectedForumId('gone');
      expect(store.selectedForumKey()).toBeNull();
    });

    it('upsertForum replaces one forum by id and keeps the order and the selection', () => {
      store.setForums([forum('a', 1), forum('b', 2), forum('c', 3)]);
      store.setSelectedForumId('b');

      store.upsertForum({ ...forum('b', 2), isArchived: true });

      expect(store.forums().map(f => f.id)).toEqual(['a', 'b', 'c']);
      expect(store.forums().map(f => f.isArchived)).toEqual([false, true, false]);
      expect(store.selectedForumId()).toBe('b');
      expect(store.selectedForum()?.isArchived).toBe(true);
    });

    it('upsertForum ignores a forum that is not in the list', () => {
      store.setForums([forum('a', 1)]);

      store.upsertForum(forum('other', 2));

      expect(store.forums().map(f => f.id)).toEqual(['a']);
    });

    it('reorderForums applies the order, rewrites displayOrder 0..n-1 and keeps the selection', () => {
      store.setForums([forum('a', 1), forum('b', 2), forum('c', 3, true)]);
      store.setSelectedForumId('b');

      store.reorderForums(['c', 'a', 'b']);

      expect(store.forums().map(f => f.id)).toEqual(['c', 'a', 'b']);
      expect(store.forums().map(f => f.displayOrder)).toEqual([0, 1, 2]);
      expect(store.forums()[0].isArchived).toBe(true);
      expect(store.selectedForumId()).toBe('b');
      expect(store.selectedForum()?.id).toBe('b');
    });

    it('reorderForums returns the previous list so the order can be restored', () => {
      const original = [forum('a', 1), forum('b', 2), forum('c', 3)];
      store.setForums(original);

      const snapshot = store.reorderForums(['b', 'c', 'a']);
      expect(snapshot).toBe(original);
      expect(store.forums().map(f => f.id)).toEqual(['b', 'c', 'a']);

      store.restoreForums(snapshot);

      expect(store.forums()).toBe(original);
      expect(store.forums().map(f => f.displayOrder)).toEqual([1, 2, 3]);
    });

    it('reorderForums ignores unknown and repeated ids and keeps unlisted forums at the end', () => {
      store.setForums([forum('a', 1), forum('b', 2), forum('c', 3)]);

      store.reorderForums(['c', 'gone', 'c']);

      expect(store.forums().map(f => f.id)).toEqual(['c', 'a', 'b']);
      expect(store.forums().map(f => f.displayOrder)).toEqual([0, 1, 2]);
    });

    it('activeForums follows the new order after reorderForums', () => {
      store.setForums([forum('a', 1), forum('b', 2, true), forum('c', 3)]);

      store.reorderForums(['c', 'b', 'a']);

      expect(store.activeForums().map(f => f.id)).toEqual(['c', 'a']);
    });

    it('removeForum drops the forum and sends the selection to all forums only if it was that one', () => {
      store.setForums([forum('a', 1), forum('b', 2)]);
      store.setSelectedForumId('a');

      store.removeForum('b');
      expect(store.forums().map(f => f.id)).toEqual(['a']);
      expect(store.selectedForumId()).toBe('a');

      store.removeForum('a');
      expect(store.forums()).toEqual([]);
      expect(store.selectedForumId()).toBeNull();
    });

    it('applyCohortData preserves null selectedForumId when nothing is selected', () => {
      store.applyCohortData({
        me: mockMe,
        community: mockCommunity,
        forums: [forum('old', 0, true), forum('a', 1)],
      });

      expect(store.selectedForumId()).toBeNull();
    });

    it('applyCohortData with only archived forums preserves null selectedForumId', () => {
      store.applyCohortData({
        me: mockMe,
        community: mockCommunity,
        forums: [forum('x', 1, true), forum('y', 2, true)],
      });

      expect(store.selectedForumId()).toBeNull();
    });

    it('applyCohortData with no forums clears the selection', () => {
      store.setSelectedForumId('f-1');
      store.applyCohortData({ me: mockMe, community: mockCommunity, forums: [] });

      expect(store.selectedForumId()).toBeNull();
      expect(store.selectedForum()).toBeNull();
    });

    describe('replaceForums', () => {
      it('replaces the list and keeps the selection while the forum still exists', () => {
        store.setForums([forum('a', 1), forum('b', 2)]);
        store.setSelectedForumId('b');

        store.replaceForums([forum('b', 1), forum('a', 2), forum('c', 3)]);

        expect(store.forums().map(f => f.id)).toEqual(['b', 'a', 'c']);
        expect(store.selectedForumId()).toBe('b');
      });

      it('keeps an archived forum selected', () => {
        store.setForums([forum('a', 1), forum('b', 2)]);
        store.setSelectedForumId('b');

        store.replaceForums([forum('a', 1), forum('b', 2, true)]);

        expect(store.selectedForumId()).toBe('b');
        expect(store.selectedForum()?.isArchived).toBe(true);
      });

      it('clears selection when the selection disappears', () => {
        store.setForums([forum('a', 1), forum('b', 2)]);
        store.setSelectedForumId('b');

        store.replaceForums([forum('z', 0, true), forum('a', 1)]);

        expect(store.selectedForumId()).toBeNull();
      });

      it('clears selection when all are archived and the selection disappears', () => {
        store.setSelectedForumId('gone');

        store.replaceForums([forum('x', 1, true), forum('y', 2, true)]);

        expect(store.selectedForumId()).toBeNull();
      });

      it('clears the selection when the new list is empty', () => {
        store.setSelectedForumId('a');

        store.replaceForums([]);

        expect(store.selectedForumId()).toBeNull();
      });
    });
  });

  it('resets state properly', () => {
    store.setCohortId(mockCohortId);
    store.setCommunity(mockCommunity);
    store.reset();

    expect(store.currentCohortId()).toBeNull();
    expect(store.community()).toBeNull();
  });
});
