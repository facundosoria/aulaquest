import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../core/i18n/i18n-testing';
import { CommunitySideStore } from './community-side.store';
import { CommunityStore } from './community.store';
import { FeedPage, FeedPost, FeedTag } from './feed.models';

const COHORT = 'c1';
const TAGS_URL = `/api/community/cohorts/${COHORT}/tags`;
const STATS_URL = `/api/community/cohorts/${COHORT}/summary`;
const POSTS_URL = `/api/community/cohorts/${COHORT}/posts`;

const tag = (name: string): FeedTag => ({
  id: `t-${name}`,
  name,
  normalizedName: name,
  usageCount: 1,
});

const post = (id: string, overrides: Partial<FeedPost> = {}): FeedPost => ({
  id,
  forumId: 'f1',
  postType: 'QUESTION',
  title: `Pregunta ${id}`,
  status: 'OPEN',
  author: { userId: 'u1', displayName: 'Ana', avatarUrl: null },
  tags: [],
  score: 0,
  answersCount: 0,
  isFeatured: false,
  hasAcceptedAnswer: false,
  createdAt: new Date().toISOString(),
  ...overrides,
});

const page = (items: FeedPost[]): FeedPage => ({ items, page: 0, size: 3, total: items.length });

describe('CommunitySideStore', () => {
  let http: HttpTestingController;
  let store: CommunitySideStore;

  const postsRequest = (tab: string): TestRequest =>
    http.expectOne(req => req.url === POSTS_URL && req.params.get('tab') === tab);

  async function settle(): Promise<void> {
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();
    // The activity numbers have their own spec; here the request only has to be answered.
    http.match(STATS_URL).forEach(request =>
      request.flush({
        posts: 0,
        questions_unanswered: 0,
        medianFirstResponseSeconds: null,
      }),
    );
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideFakeI18n()],
    });
    http = TestBed.inject(HttpTestingController);
    const community = TestBed.inject(CommunityStore);
    community.reset();
    community.setCohortId(COHORT);
    community.setForums([
      {
        id: 'f1',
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
    store = TestBed.runInInjectionContext(() => new CommunitySideStore());
    TestBed.tick();
  });

  afterEach(() => {
    http.match(STATS_URL).forEach(request => request.flush({ posts: 0, questions_unanswered: 0 }));
    http.verify();
  });

  it('asks the whole community for three unanswered and three featured posts', () => {
    const tags = http.expectOne(TAGS_URL);
    const unanswered = postsRequest('unanswered');
    const featured = postsRequest('featured');

    expect(tags.request.params.keys()).toEqual([]);
    for (const request of [unanswered, featured]) {
      expect(request.request.params.get('size')).toBe('3');
      expect(request.request.params.has('forum_id')).toBe(false);
    }
  });

  it('asks for student-written posts only in the unanswered preview, not in the featured one', () => {
    http.expectOne(TAGS_URL);
    const unanswered = postsRequest('unanswered');
    const featured = postsRequest('featured');

    expect(unanswered.request.params.get('author_scope')).toBe('students');
    expect(featured.request.params.has('author_scope')).toBe(false);
  });

  it('shows 0 for posts and unanswered questions when the back returns null (no data yet)', async () => {
    http.expectOne(TAGS_URL).flush([]);
    postsRequest('unanswered').flush(page([]));
    postsRequest('featured').flush(page([]));
    http
      .expectOne(STATS_URL)
      .flush({ posts: null, questions_unanswered: null, median_first_response_seconds: null });
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();

    expect(store.stats()).toEqual({
      posts: 0,
      questionsUnanswered: 0,
      activeParticipants: 0,
      medianFirstResponseSeconds: null,
    });
  });

  it('asks again for every block on reload and shows the new numbers', async () => {
    http.expectOne(TAGS_URL).flush([]);
    postsRequest('unanswered').flush(page([]));
    postsRequest('featured').flush(page([post('p1', { title: 'Destacada' })]));
    http.expectOne(STATS_URL).flush({ posts: 37, questions_unanswered: 3 });
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();
    expect(store.stats()?.posts).toBe(37);

    store.reload();
    TestBed.tick();

    http.expectOne(TAGS_URL).flush([]);
    postsRequest('unanswered').flush(page([]));
    postsRequest('featured').flush(page([]));
    http.expectOne(STATS_URL).flush({ posts: 36, questions_unanswered: 3 });
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();

    expect(store.stats()?.posts).toBe(36);
    expect(store.featured()).toEqual([]);
  });

  it('keeps the ten most used tag names', async () => {
    http.expectOne(TAGS_URL).flush(Array.from({ length: 12 }, (_, i) => tag(`tag${i}`)));
    postsRequest('unanswered').flush(page([]));
    postsRequest('featured').flush(page([]));
    await settle();

    expect(store.tags()).toEqual(Array.from({ length: 10 }, (_, i) => `tag${i}`));
  });

  it('turns each post into a thread link with its forum and how long ago', async () => {
    http.expectOne(TAGS_URL).flush([]);
    postsRequest('unanswered').flush(page([post('p1'), post('p2', { forumId: 'gone' })]));
    postsRequest('featured').flush(page([post('p3', { isFeatured: true })]));
    await settle();

    expect(store.unanswered()).toEqual([
      {
        id: 'p1',
        title: 'Pregunta p1',
        meta: 'General · ahora',
        authorName: 'Ana',
        avatarUrl: null,
      },
      { id: 'p2', title: 'Pregunta p2', meta: 'ahora', authorName: 'Ana', avatarUrl: null },
    ]);
    expect(store.featured()).toEqual([
      {
        id: 'p3',
        title: 'Pregunta p3',
        meta: 'General · ahora',
        authorName: 'Ana',
        avatarUrl: null,
      },
    ]);
  });

  it('keeps the lists empty and flags each failed block', async () => {
    http.expectOne(TAGS_URL).flush(null, { status: 500, statusText: 'Server Error' });
    postsRequest('unanswered').flush(null, { status: 500, statusText: 'Server Error' });
    postsRequest('featured').flush(null, { status: 503, statusText: 'Unavailable' });
    await settle();

    expect(store.tags()).toEqual([]);
    expect(store.unanswered()).toEqual([]);
    expect(store.featured()).toEqual([]);
    expect(store.tagsFailed()).toBe(true);
    expect(store.unansweredFailed()).toBe(true);
    expect(store.featuredFailed()).toBe(true);
  });
});
