import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http/http-context-tokens';
import { provideFakeI18n } from '../../../core/i18n/i18n-testing';
import { CommunityFeedStore } from './community-feed.store';
import { ToastService } from '../../../core/services/toast.service';
import { CohortMe, Forum } from './community.models';
import { CommunityStore } from './community.store';
import { FeedPage } from './feed.models';

const COHORT = 'c1';
const FORUM = 'f1';
const FEED_URL = `/api/community/cohorts/${COHORT}/posts`;
const VOTE_URL = '/api/community/posts/p1/vote';

const me = (overrides: Partial<CohortMe> = {}, canVote = true): CohortMe =>
  ({
    userId: 'viewer',
    cohortId: COHORT,
    cohortRole: 'STUDENT',
    isCohortModerator: false,
    isReadOnly: false,
    permissions: { canVote },
    ...overrides,
  }) as CohortMe;

const page = (overrides: Partial<FeedPage> = {}): FeedPage => ({
  items: [
    {
      id: 'p1',
      forumId: FORUM,
      postType: 'QUESTION',
      title: 'Excepción en el controlador',
      status: 'OPEN',
      author: { userId: 'u1', displayName: 'Ana María López', avatarUrl: null },
      tags: [],
      score: 3,
      answersCount: 1,
      isFeatured: false,
      hasAcceptedAnswer: false,
      createdAt: new Date().toISOString(),
    },
  ],
  page: 0,
  size: 20,
  total: 1,
  ...overrides,
});

describe('CommunityFeedStore', () => {
  let http: HttpTestingController;
  let router: Router;

  async function createStore(
    url = '/',
    forumId: string | null = FORUM,
  ): Promise<CommunityFeedStore> {
    // The default state shows the discovery sections and requests no list: these tests need it.
    await router.navigateByUrl(url.includes('?') ? `${url}&browse=1` : `${url}?browse=1`);
    const community = TestBed.inject(CommunityStore);
    community.setCohortId(COHORT);
    if (forumId) {
      community.setForums([
        {
          id: forumId,
          cohortId: COHORT,
          title: 'General',
          description: null,
          displayOrder: 0,
          isOfficial: true,
          isArchived: false,
          createdByUserId: 'teacher',
          createdAt: '2026-10-01T00:00:00Z',
        },
      ]);
      // No forum is selected by default (the «All forums» view): these tests pick one.
      community.setSelectedForumId(forumId);
    }
    const store = TestBed.runInInjectionContext(() => new CommunityFeedStore());
    TestBed.tick();
    return store;
  }

  /** The feed request currently open, checked to be the only one. */
  function feedRequest(): TestRequest {
    return http.expectOne(request => request.url === FEED_URL);
  }

  /** Lets the resource publish what the backend answered. */
  async function settle(): Promise<void> {
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();
  }

  /** The request the feed sends after a filter changes: it must follow the URL. */
  async function nextRequest(param: string, value: string | null): Promise<void> {
    await vi.waitFor(() => {
      TestBed.tick();
      const open = http.match(request => request.url === FEED_URL);
      expect(open).toHaveLength(1);
      expect(open[0]?.request.params.get(param)).toBe(value);
      open[0]?.flush(page());
    });
  }

  /** Query parameters the router would show, without the host. */
  function urlParams(): URLSearchParams {
    return new URLSearchParams(router.url.split('?')[1] ?? '');
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideFakeI18n(),
        CommunityFeedStore,
      ],
    });
    TestBed.inject(CommunityStore).reset();
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  describe('request', () => {
    it('asks for the selected forum with the backend defaults, in snake_case', async () => {
      await createStore();

      const params = feedRequest().request.params;
      expect(params.get('forum_id')).toBe(FORUM);
      expect(params.get('tab')).toBe('recent');
      expect(params.get('page')).toBe('0');
      expect(params.get('size')).toBe('10');
      expect(params.has('q')).toBe(false);
      expect(params.has('tag')).toBe(false);
    });

    it('opens a shared link as it was: tab, search, tag, page and size come from the URL', async () => {
      await createStore('/?tab=popular&q=jpa&tag=spring&page=3&size=20');

      const params = feedRequest().request.params;
      expect(params.get('tab')).toBe('popular');
      expect(params.get('q')).toBe('jpa');
      expect(params.get('tag')).toBe('spring');
      expect(params.get('page')).toBe('2');
      expect(params.get('size')).toBe('20');
    });

    it('turns the page into cards and keeps the total of every match', async () => {
      const store = await createStore();

      feedRequest().flush(page({ total: 57 }));
      await settle();

      expect(store.cards().map(card => card.title)).toEqual(['Excepción en el controlador']);
      expect(store.cards()[0]?.status).toBe('answered');
      expect(store.total()).toBe(57);
    });
  });

  describe('failure', () => {
    it('leaves the list failure to the feed', async () => {
      await createStore();

      expect(feedRequest().request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('a failed request leaves no cards and no total instead of breaking the page', async () => {
      const store = await createStore();

      feedRequest().flush(
        { title: 'Service unavailable' },
        { status: 503, statusText: 'Unavailable' },
      );
      await settle();

      expect(store.feed.error()).toBeTruthy();
      expect(() => store.cards()).not.toThrow();
      expect(store.cards()).toEqual([]);
      expect(store.total()).toBe(0);
    });
  });

  describe('filters in the URL', () => {
    it('a new tab goes back to the first page', async () => {
      const store = await createStore('/?page=3');
      feedRequest().flush(page());

      store.setTab('unanswered');
      await vi.waitFor(() => expect(urlParams().get('tab')).toBe('unanswered'));

      expect(urlParams().has('page')).toBe(false);
      await nextRequest('tab', 'unanswered');
    });

    it('a page change keeps the other filters', async () => {
      const store = await createStore('/?tab=featured&tag=java');
      feedRequest().flush(page());

      store.setPage(1);
      await vi.waitFor(() => expect(urlParams().get('page')).toBe('2'));

      expect(urlParams().get('tab')).toBe('featured');
      expect(urlParams().get('tag')).toBe('java');
      await nextRequest('page', '1');
    });

    it('a new page size goes back to the first page', async () => {
      const store = await createStore('/?page=4');
      feedRequest().flush(page());

      store.setPageSize(20);
      await vi.waitFor(() => expect(urlParams().get('size')).toBe('20'));

      expect(urlParams().has('page')).toBe(false);
      await nextRequest('size', '20');
    });

    it('touching a tag filters by it from the first page, and clearing it removes it', async () => {
      const store = await createStore('/?page=2');
      feedRequest().flush(page());

      store.addTag('spring');
      await vi.waitFor(() => expect(urlParams().get('tag')).toBe('spring'));
      expect(urlParams().has('page')).toBe(false);
      await nextRequest('tag', 'spring');

      store.clearTags();
      await vi.waitFor(() => expect(urlParams().has('tag')).toBe(false));
      await nextRequest('tag', null);
    });

    it('addTag appends to the filter from the first page and sends every tag', async () => {
      const store = await createStore('/?tag=java&page=2');
      feedRequest().flush(page());

      store.addTag('parcial');
      await vi.waitFor(() => expect(urlParams().getAll('tag')).toEqual(['java', 'parcial']));

      expect(urlParams().has('page')).toBe(false);
      await vi.waitFor(() => {
        TestBed.tick();
        const open = http.match(request => request.url === FEED_URL);
        expect(open).toHaveLength(1);
        expect(open[0]?.request.params.getAll('tag')).toEqual(['java', 'parcial']);
        open[0]?.flush(page());
      });
    });

    it('addTag ignores a tag already on, whatever its case, and the sixth tag', async () => {
      const store = await createStore('/?tag=java&tag=a&tag=b&tag=c');
      feedRequest().flush(page());

      store.addTag('JAVA');
      store.addTag('d');
      await vi.waitFor(() =>
        expect(urlParams().getAll('tag')).toEqual(['java', 'a', 'b', 'c', 'd']),
      );
      expect(store.isTagLimitReached()).toBe(true);
      await nextRequest('tag', 'java');
      store.addTag('e');
      await Promise.resolve();
      expect(urlParams().getAll('tag')).toEqual(['java', 'a', 'b', 'c', 'd']);
    });

    it('toggleTag removes a tag that is on and adds one that is not', async () => {
      const store = await createStore('/?tag=java&tag=parcial');
      feedRequest().flush(page());

      store.toggleTag('java');
      await vi.waitFor(() => expect(urlParams().getAll('tag')).toEqual(['parcial']));
      await nextRequest('tag', 'parcial');
      store.toggleTag('spring');
      await vi.waitFor(() => expect(urlParams().getAll('tag')).toEqual(['parcial', 'spring']));
      await nextRequest('tag', 'parcial');
    });

    it('removeTag leaves the other tags and clearTags removes them all', async () => {
      const store = await createStore('/?tag=java&tag=parcial');
      feedRequest().flush(page());

      store.removeTag('java');
      await vi.waitFor(() => expect(urlParams().getAll('tag')).toEqual(['parcial']));
      await nextRequest('tag', 'parcial');
      store.clearTags();
      await vi.waitFor(() => expect(urlParams().has('tag')).toBe(false));
      await nextRequest('tag', null);
    });

    it('clearing the filters drops search and tag, keeps the tab and goes to the first page', async () => {
      const store = await createStore('/?tab=popular&q=jpa&tag=spring&page=3');
      feedRequest().flush(page());

      store.clearFilters();
      await vi.waitFor(() => expect(urlParams().has('q')).toBe(false));

      expect(urlParams().has('tag')).toBe(false);
      expect(urlParams().has('page')).toBe(false);
      expect(urlParams().get('tab')).toBe('popular');
      expect(store.searchText()).toBe('');
      await nextRequest('q', null);
    });

    it('the default tab leaves the URL clean', async () => {
      const store = await createStore('/?tab=popular');
      feedRequest().flush(page());

      store.setTab('recent');
      await vi.waitFor(() => expect(urlParams().has('tab')).toBe(false));
      await nextRequest('tab', 'recent');
    });
  });

  describe('search', () => {
    it('waits 300 ms after the last keystroke and then searches from the first page', async () => {
      const store = await createStore('/?page=2');
      feedRequest().flush(page());
      vi.useFakeTimers();

      store.searchText.set('jp');
      TestBed.tick();
      vi.advanceTimersByTime(200);
      store.searchText.set('jpa');
      TestBed.tick();
      vi.advanceTimersByTime(299);
      expect(urlParams().has('q')).toBe(false);

      vi.advanceTimersByTime(1);
      vi.useRealTimers();
      await vi.waitFor(() => expect(urlParams().get('q')).toBe('jpa'));
      expect(urlParams().has('page')).toBe(false);
      await nextRequest('q', 'jpa');
    });

    it('the field shows the search of the URL', async () => {
      const store = await createStore('/?q=spring');

      expect(store.searchText()).toBe('spring');
      feedRequest().flush(page());
    });
  });

  describe('all forums and cards', () => {
    it('requests without forum_id when in All Forums view', async () => {
      const store = await createStore('/', null);
      const request = feedRequest();
      expect(request.request.params.has('forum_id')).toBe(false);
      request.flush(page());
      await settle();
      expect(store.cards()).toHaveLength(1);
    });

    it('maps forumTitle on cards when forum exists', async () => {
      const store = await createStore('/', FORUM);
      const request = feedRequest();
      request.flush(page());
      await settle();
      expect(store.cards()[0]?.forumTitle).toBe('General');
    });
  });

  describe('forum list updates', () => {
    it('does not ask again when the selected forum is replaced by an updated copy', async () => {
      const store = await createStore();
      feedRequest().flush(page());
      await settle();
      const community = TestBed.inject(CommunityStore);
      const archived = { ...community.forums()[0], isArchived: true } as Forum;

      community.upsertForum(archived);
      await settle();
      community.replaceForums([{ ...archived }]);
      await settle();

      http.expectNone(request => request.url === FEED_URL);
      expect(store.cards()).toHaveLength(1);
    });

    it('asks once for all forums when the selected forum is removed', async () => {
      await createStore();
      feedRequest().flush(page());
      await settle();

      TestBed.inject(CommunityStore).removeForum(FORUM);
      await settle();

      expect(feedRequest().request.params.has('forum_id')).toBe(false);
    });
  });

  describe('locked resolutions', () => {
    it('defaults lockedCount to 0 and unlocksAt to null when backend omits them', async () => {
      const store = await createStore();
      feedRequest().flush(page());
      await settle();

      expect(store.lockedCount()).toBe(0);
      expect(store.unlocksAt()).toBeNull();
    });

    it('exposes lockedCount and unlocksAt when present in the response', async () => {
      const store = await createStore();
      feedRequest().flush(
        page({
          lockedCount: 4,
          unlocksAt: '2026-10-25T18:00:00Z',
        }),
      );
      await settle();

      expect(store.lockedCount()).toBe(4);
      expect(store.unlocksAt()).toBe('2026-10-25T18:00:00Z');
    });
  });

  describe('vote', () => {
    async function votingStore(viewer: CohortMe = me()): Promise<CommunityFeedStore> {
      const store = await createStore();
      TestBed.inject(CommunityStore).setMe(viewer);
      feedRequest().flush(page());
      await settle();
      return store;
    }

    it('moves the score and the pressed state at once, then keeps what the backend says', async () => {
      const store = await votingStore();

      store.vote('p1', 1);

      expect(store.cards()[0]).toMatchObject({ score: 4, myVote: 1 });
      expect(store.votingIds().has('p1')).toBe(true);
      const request = http.expectOne(VOTE_URL);
      expect(request.request.method).toBe('PUT');
      expect(request.request.body).toEqual({ value: 1 });

      request.flush({ score: 9, upvotesCount: 9, downvotesCount: 0, myVote: 1 });

      expect(store.cards()[0]).toMatchObject({ score: 9, myVote: 1 });
      expect(store.votingIds().has('p1')).toBe(false);
    });

    it('rolls back and says so when the vote fails', async () => {
      const store = await votingStore();
      const toast = vi.spyOn(TestBed.inject(ToastService), 'error');

      store.vote('p1', -1);
      expect(store.cards()[0]).toMatchObject({ score: 2, myVote: -1 });

      http.expectOne(VOTE_URL).flush({}, { status: 500, statusText: 'Error' });

      expect(store.cards()[0]).toMatchObject({ score: 3, myVote: 0 });
      expect(store.votingIds().has('p1')).toBe(false);
      expect(toast).toHaveBeenCalledWith('community.votes.errors.generic');
    });

    it('ignores a second click while the first vote is on its way', async () => {
      const store = await votingStore();

      store.vote('p1', 1);
      store.vote('p1', 1);

      http.expectOne(VOTE_URL).flush({ score: 4, upvotesCount: 4, downvotesCount: 0, myVote: 1 });
      expect(store.cards()[0]).toMatchObject({ score: 4, myVote: 1 });
    });

    it.each([
      ['without the vote permission', me({}, false)],
      ['in a read-only community', me({ isReadOnly: true })],
      ['on the own post', me({ userId: 'u1' })],
    ])('sends nothing %s', async (_case, viewer) => {
      const store = await votingStore(viewer);

      store.vote('p1', 1);

      http.expectNone(VOTE_URL);
      expect(store.cards()[0]).toMatchObject({ score: 3, myVote: 0 });
    });

    it('sends nothing on a locked post', async () => {
      const store = await createStore();
      TestBed.inject(CommunityStore).setMe(me());
      const locked = page();
      locked.items[0].status = 'LOCKED';
      feedRequest().flush(locked);
      await settle();

      store.vote('p1', 1);

      http.expectNone(VOTE_URL);
    });
  });

  describe('removePost', () => {
    async function twoPostStore(): Promise<CommunityFeedStore> {
      const store = await createStore();
      const two = page({ total: 2 });
      two.items.push({ ...two.items[0], id: 'p2', title: 'Segunda publicación del foro' });
      feedRequest().flush(two);
      await settle();
      return store;
    }

    it('drops the post from the page and from the total, without asking again', async () => {
      const store = await twoPostStore();

      store.removePost('p1');

      expect(store.cards().map(card => card.id)).toEqual(['p2']);
      expect(store.total()).toBe(1);
      http.expectNone(request => request.url === FEED_URL);
    });

    it('does nothing for a post that is not in the page', async () => {
      const store = await twoPostStore();

      store.removePost('unknown');

      expect(store.cards().map(card => card.id)).toEqual(['p1', 'p2']);
      expect(store.total()).toBe(2);
    });
  });
});
