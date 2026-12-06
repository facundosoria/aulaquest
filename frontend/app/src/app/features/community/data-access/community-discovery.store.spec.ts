import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../core/i18n/i18n-testing';
import { CommunityDiscoveryStore } from './community-discovery.store';
import { CommunityFeedStore } from './community-feed.store';
import { Forum } from './community.models';
import { CommunityStore } from './community.store';

const COHORT = 'c1';
const POSTS_URL = `/api/community/cohorts/${COHORT}/posts`;

describe('CommunityDiscoveryStore', () => {
  let http: HttpTestingController;
  let community: CommunityStore;
  const isDiscovery = signal(true);

  beforeEach(() => {
    isDiscovery.set(true);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideFakeI18n(),
        CommunityDiscoveryStore,
        { provide: CommunityFeedStore, useValue: { isDiscovery } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    community = TestBed.inject(CommunityStore);
    community.setCohortId(COHORT);
    community.setForums([
      { id: 'f1', isArchived: false },
      { id: 'f2', isArchived: false },
    ] as Forum[]);
    TestBed.inject(CommunityDiscoveryStore);
  });

  afterEach(() => {
    http.verify();
  });

  const previews = (): { tab: string | null; forumId: string | null }[] => {
    TestBed.tick();
    return http
      .match(req => req.url === POSTS_URL)
      .map(req => ({
        tab: req.request.params.get('tab'),
        forumId: req.request.params.get('forum_id'),
      }));
  };

  it('asks News and Most Rated of the whole community when no forum is selected', () => {
    community.setSelectedForumId(null);

    expect(previews()).toEqual([
      { tab: 'recent', forumId: null },
      { tab: 'popular', forumId: null },
    ]);
  });

  it('narrows both sections to the selected forum', () => {
    community.setSelectedForumId('f2');

    expect(previews()).toEqual([
      { tab: 'recent', forumId: 'f2' },
      { tab: 'popular', forumId: 'f2' },
    ]);
  });

  it('does not ask again when the selected forum is replaced by an updated copy', () => {
    community.setSelectedForumId('f2');
    previews();

    community.upsertForum({ id: 'f2', isArchived: true } as Forum);
    expect(previews()).toEqual([]);

    community.replaceForums([
      { id: 'f1', isArchived: false },
      { id: 'f2', isArchived: true },
    ] as Forum[]);
    expect(previews()).toEqual([]);
  });

  it('asks nothing while the page shows results instead of the discovery sections', () => {
    isDiscovery.set(false);

    expect(previews()).toEqual([]);
  });

  describe('removePost', () => {
    const post = (id: string): Record<string, unknown> => ({
      id,
      forumId: 'f1',
      postType: 'QUESTION',
      title: `Publicación ${id} de ejemplo`,
      status: 'OPEN',
      author: { userId: 'u1', displayName: 'Ana', avatarUrl: null },
      tags: [],
      score: 1,
      answersCount: 0,
      isFeatured: false,
      hasAcceptedAnswer: false,
      createdAt: new Date().toISOString(),
    });

    async function flushSections(): Promise<CommunityDiscoveryStore> {
      const store = TestBed.inject(CommunityDiscoveryStore);
      TestBed.tick();
      const [news, popular] = http.match(req => req.url === POSTS_URL);
      news.flush({ items: [post('a'), post('b')], page: 0, size: 4, total: 2 });
      popular.flush({ items: [post('b'), post('c')], page: 0, size: 4, total: 2 });
      TestBed.tick();
      await Promise.resolve();
      TestBed.tick();
      return store;
    }

    it('drops the post from News and from Most Rated', async () => {
      const store = await flushSections();

      store.removePost('b');

      expect(store.news().cards.map(card => card.id)).toEqual(['a']);
      expect(store.mostRated().cards.map(card => card.id)).toEqual(['c']);
    });

    it('does nothing for a post that is in no section', async () => {
      const store = await flushSections();

      store.removePost('unknown');

      expect(store.news().cards.map(card => card.id)).toEqual(['a', 'b']);
      expect(store.mostRated().cards.map(card => card.id)).toEqual(['b', 'c']);
    });
  });
});
