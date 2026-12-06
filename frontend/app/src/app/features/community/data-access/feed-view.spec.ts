import '@angular/compiler';
import { describe, expect, it } from 'vitest';

import { FeedPost, FeedTag } from './feed.models';
import {
  FeedQuery,
  capExcerpt,
  MAX_FEED_TAGS,
  parseFeedQuery,
  relativeTime,
  toFeedCard,
  toFeedQueryParams,
  tabOfView,
  toFeedReturnParams,
  viewOfTab,
} from './feed-view';

const params = (
  values: Record<string, string | string[]>,
): { get(name: string): string | null; getAll(name: string): string[] } => ({
  get: (name: string): string | null => [values[name] ?? []].flat()[0] ?? null,
  getAll: (name: string): string[] => [values[name] ?? []].flat(),
});

const DEFAULTS: FeedQuery = { tab: 'recent', q: '', tags: [], page: 0, size: 10 };

const post = (overrides: Partial<FeedPost> = {}): FeedPost => ({
  id: 'p1',
  forumId: 'f1',
  postType: 'QUESTION',
  title: 'Excepción en el controlador',
  status: 'OPEN',
  author: { userId: 'u1', displayName: 'Ana María López', avatarUrl: null },
  tags: [],
  score: 3,
  answersCount: 0,
  isFeatured: false,
  hasAcceptedAnswer: false,
  createdAt: '2026-10-17T12:00:00Z',
  ...overrides,
});

const tag = (name: string): FeedTag => ({ id: name, name, normalizedName: name, usageCount: 1 });

describe('parseFeedQuery', () => {
  it('reads every filter from the URL, with the page one based for people', () => {
    expect(
      parseFeedQuery(
        params({ tab: 'popular', q: 'spring boot', tag: 'java', page: '3', size: '20' }),
      ),
    ).toEqual({ tab: 'popular', q: 'spring boot', tags: ['java'], page: 2, size: 20 });
  });

  it('accepts a typed size like 35', () => {
    expect(parseFeedQuery(params({ size: '35' })).size).toBe(35);
  });

  it('falls back to the defaults when the URL has nothing', () => {
    expect(parseFeedQuery(params({}))).toEqual(DEFAULTS);
  });

  it.each([
    ['an unknown tab', { tab: 'trending' }],
    ['a page that is not a number', { page: 'dos' }],
    ['page zero', { page: '0' }],
    ['a negative page', { page: '-1' }],
    ['a size of zero', { size: '0' }],
    ['a size above the maximum', { size: '101' }],
    ['a size that is not an integer', { size: '2.5' }],
  ])('ignores %s', (_name, values) => {
    expect(parseFeedQuery(params(values))).toEqual(DEFAULTS);
  });

  it('reads repeated tag params as a list, in order', () => {
    expect(parseFeedQuery(params({ tag: ['java', 'parcial'] })).tags).toEqual(['java', 'parcial']);
  });

  it('trims, drops empty tags and deduplicates them ignoring case', () => {
    expect(parseFeedQuery(params({ tag: [' Java ', '', 'java', 'parcial'] })).tags).toEqual([
      'Java',
      'parcial',
    ]);
  });

  it('keeps only the first MAX_FEED_TAGS tags of a hand-edited URL', () => {
    const six = ['a', 'b', 'c', 'd', 'e', 'f'];
    expect(parseFeedQuery(params({ tag: six })).tags).toEqual(six.slice(0, MAX_FEED_TAGS));
    expect(MAX_FEED_TAGS).toBe(5);
  });

  it('trims the search text and caps it at the 200 characters the backend accepts', () => {
    expect(parseFeedQuery(params({ q: `  ${'a'.repeat(250)}  ` })).q).toBe('a'.repeat(200));
  });
});

describe('toFeedQueryParams', () => {
  it('writes only what differs from the defaults, so a clean feed has a clean URL', () => {
    expect(toFeedQueryParams(DEFAULTS)).toEqual({
      tab: null,
      q: null,
      tag: null,
      page: null,
      size: null,
    });
  });

  it('writes every tag under the tag key and an empty list as null', () => {
    expect(toFeedQueryParams({ ...DEFAULTS, tags: ['java', 'parcial'] })['tag']).toEqual([
      'java',
      'parcial',
    ]);
    expect(toFeedQueryParams(DEFAULTS)['tag']).toBeNull();
  });

  it('writes the page one based', () => {
    expect(
      toFeedQueryParams({ tab: 'unanswered', q: 'jpa', tags: ['spring'], page: 1, size: 20 }),
    ).toEqual({
      tab: 'unanswered',
      q: 'jpa',
      tag: ['spring'],
      page: 2,
      size: 20,
    });
  });
});

describe('toFeedReturnParams', () => {
  it('carries the forum and a non-default tab', () => {
    expect(toFeedReturnParams('f1', 'unanswered')).toEqual({ foro: 'f1', tab: 'unanswered' });
  });

  it('leaves out the default tab and a missing forum', () => {
    expect(toFeedReturnParams(null, 'recent')).toEqual({ foro: null, tab: null });
    expect(toFeedReturnParams(undefined, 'recent')).toEqual({ foro: null, tab: null });
  });
});

describe('toFeedCard', () => {
  const now = new Date('2026-10-17T14:00:00Z');

  it.each([
    ['resolved', { hasAcceptedAnswer: true, answersCount: 2 }],
    ['answered', { answersCount: 2 }],
    ['unanswered', { answersCount: 0 }],
  ] as const)('gives a single status: %s', (status, overrides) => {
    expect(toFeedCard(post(overrides), now, 'es-AR').status).toBe(status);
  });

  it.each([
    ['OPEN', null],
    ['HIDDEN', null],
    ['DUPLICATE', 'DUPLICATE'],
    ['LOCKED', 'LOCKED'],
    ['CLOSED', 'CLOSED'],
  ] as const)('maps post status %s to lifecycleStatus %s', (status, expected) => {
    expect(toFeedCard(post({ status }), now, 'es-AR').lifecycleStatus).toBe(expected);
  });

  it('shows at most two tags and counts the rest', () => {
    const card = toFeedCard(
      post({ tags: ['java', 'spring', 'jpa', 'sql'].map(tag) }),
      now,
      'es-AR',
    );

    expect(card.tags).toEqual(['java', 'spring']);
    expect(card.extraTagCount).toBe(2);
  });

  it('carries the author photo so the card can show it, or null when there is none', () => {
    const withPhoto = post({
      author: {
        userId: 'u1',
        displayName: 'Ana María López',
        avatarUrl: 'https://cdn.test/u1.png',
      },
    });

    expect(toFeedCard(withPhoto, now, 'es-AR').avatarUrl).toBe('https://cdn.test/u1.png');
    expect(toFeedCard(post(), now, 'es-AR').avatarUrl).toBeNull();
  });

  it('keeps the author, the counts and the marks as separate parts', () => {
    const card = toFeedCard(
      post({ score: -2, answersCount: 5, isFeatured: true, status: 'HIDDEN' }),
      now,
      'es-AR',
    );

    expect(card).toMatchObject({
      id: 'p1',
      title: 'Excepción en el controlador',
      authorName: 'Ana María López',
      score: -2,
      answersCount: 5,
      isFeatured: true,
      isHidden: true,
      createdAt: '2026-10-17T12:00:00Z',
      createdAgo: 'hace 2 horas',
    });
  });

  it('carries the teacher validation of the post and reads a missing flag as false', () => {
    expect(toFeedCard(post({ isTeacherValidated: true }), now, 'es-AR').isTeacherValidated).toBe(
      true,
    );
    expect(toFeedCard(post(), now, 'es-AR').isTeacherValidated).toBe(false);
  });

  it('defaults the vote to none and the excerpt to null while the backend does not send them', () => {
    const card = toFeedCard(post(), now, 'es-AR');

    expect(card.myVote).toBe(0);
    expect(card.excerpt).toBeNull();
  });

  it('carries the vote, the excerpt, the author id, the type and the lock for the card actions', () => {
    const card = toFeedCard(
      post({ myVote: -1, excerpt: 'Me falla el mapeo', status: 'LOCKED' }),
      now,
      'es-AR',
    );

    expect(card).toMatchObject({
      myVote: -1,
      excerpt: 'Me falla el mapeo',
      authorUserId: 'u1',
      postType: 'QUESTION',
      isLocked: true,
    });
    expect(toFeedCard(post(), now, 'es-AR').isLocked).toBe(false);
  });

  it('treats an empty excerpt as none', () => {
    expect(toFeedCard(post({ excerpt: '  ' }), now, 'es-AR').excerpt).toBeNull();
  });

  it('splits the attachments into gallery images and file chips', () => {
    const card = toFeedCard(
      post({
        attachments: [
          { id: 'a1', filename: 'diagram.png', fileSize: 2048, previewUrl: 'https://s3.test/a1' },
          { id: 'a2', filename: 'guide.pdf', fileSize: 1048576, previewUrl: null },
          { id: 'a3', filename: 'Main.java', fileSize: 500, previewUrl: null },
          { id: 'a4', filename: 'photo.jpg', fileSize: 10, previewUrl: 'https://s3.test/a4' },
        ],
      }),
      now,
      'es-AR',
    );

    expect(card.images).toEqual([
      { id: 'a1', name: 'diagram.png', url: 'https://s3.test/a1' },
      { id: 'a4', name: 'photo.jpg', url: 'https://s3.test/a4' },
    ]);
    expect(card.files).toEqual([
      { id: 'a2', name: 'guide.pdf', size: '1.0 MB', icon: 'pdf' },
      { id: 'a3', name: 'Main.java', size: '500 B', icon: 'scroll' },
    ]);
  });

  it('shows an image without a usable URL as a chip, never as a broken image', () => {
    const card = toFeedCard(
      post({
        attachments: [
          { id: 'a1', filename: 'diagram.png', fileSize: 2048, previewUrl: null },
          { id: 'a2', filename: 'x.png', fileSize: 1, previewUrl: 'javascript:alert(1)' },
        ],
      }),
      now,
      'es-AR',
    );

    expect(card.images).toEqual([]);
    expect(card.files.map(file => file.id)).toEqual(['a1', 'a2']);
  });

  it('reads missing attachments as none', () => {
    const card = toFeedCard(post(), now, 'es-AR');

    expect(card.images).toEqual([]);
    expect(card.files).toEqual([]);
  });
});

describe('relativeTime', () => {
  const now = new Date('2026-10-17T14:00:00Z');

  it.each([
    ['2026-10-17T13:59:40Z', 'es-AR', 'ahora'],
    ['2026-10-17T13:45:00Z', 'es-AR', 'hace 15 minutos'],
    ['2026-10-16T14:00:00Z', 'es-AR', 'ayer'],
    ['2026-10-03T14:00:00Z', 'es-AR', 'hace 2 semanas'],
    ['2026-07-17T14:00:00Z', 'es-AR', 'hace 3 meses'],
    ['2026-10-17T12:00:00Z', 'en', '2 hours ago'],
  ])('%s in %s is "%s"', (iso, locale, expected) => {
    expect(relativeTime(iso, now, locale)).toBe(expected);
  });

  it('says "ahora" for a clock slightly ahead of the browser instead of a future time', () => {
    expect(relativeTime('2026-10-17T14:00:30Z', now, 'es-AR')).toBe('ahora');
  });

  it('gives an empty text for an unreadable date', () => {
    expect(relativeTime('no-es-fecha', now, 'es-AR')).toBe('');
  });
});

describe('feed views', () => {
  it.each([
    ['recent', 'all'],
    ['popular', 'all'],
    ['featured', 'featured'],
    ['unanswered', 'unanswered'],
    ['resolutions', 'resolutions'],
  ] as const)('the %s tab belongs to the %s view', (tab, view) => {
    expect(viewOfTab(tab)).toBe(view);
  });

  it.each([
    ['all', 'recent'],
    ['featured', 'featured'],
    ['unanswered', 'unanswered'],
    ['resolutions', 'resolutions'],
  ] as const)('the %s view opens on the %s tab', (view, tab) => {
    expect(tabOfView(view)).toBe(tab);
  });
});

describe('capExcerpt', () => {
  it('keeps a short text as it is', () => {
    expect(capExcerpt('  corto   y claro ')).toBe('corto y claro');
  });

  it('cuts a long text on a word boundary with an ellipsis, within the cap', () => {
    const text = 'palabra '.repeat(40);
    const capped = capExcerpt(text, 30);
    expect(capped.length).toBeLessThanOrEqual(30);
    expect(capped.endsWith('…')).toBe(true);
    expect(
      capped
        .slice(0, -1)
        .split(' ')
        .every(word => word === 'palabra'),
    ).toBe(true);
  });

  it('cuts inside a single word only when it alone is longer than the cap', () => {
    expect(capExcerpt('x'.repeat(50), 10)).toBe(`${'x'.repeat(9)}…`);
  });
});
