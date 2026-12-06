import type { GenericIconName } from '@2026-p4-fe/ui';

import { formatRelativeTime } from '../../../core/format';
import { parsePageSize } from '../../../core/pagination';
import {
  attachmentIcon,
  attachmentPreviewKind,
  formatFileSize,
  safePreviewUrl,
} from './attachment-preview';
import { UserVote } from './community.models';

import {
  DEFAULT_FEED_PAGE_SIZE,
  DEFAULT_FEED_TAB,
  FEED_TABS,
  FeedAttachment,
  FeedPost,
  FeedTab,
  PostType,
} from './feed.models';

/** Filters of the feed, as the screen holds them. `page` is zero based. */
export interface FeedQuery {
  tab: FeedTab;
  q: string;
  tags: string[];
  page: number;
  size: number;
}

/** The single status a card shows (Resuelta / Respondida / Sin respuesta). */
export type FeedCardStatus = 'resolved' | 'answered' | 'unanswered';

/** Moderation lifecycle state shown alongside the resolution status when applicable. */
export type FeedCardLifecycleStatus = 'DUPLICATE' | 'LOCKED' | 'CLOSED';

/** What a feed card shows, already split into parts so the template never joins strings. */
export interface FeedCard {
  id: string;
  title: string;
  status: FeedCardStatus;
  /** Moderation lifecycle status (`DUPLICATE`, `LOCKED`, `CLOSED`), or null for `OPEN` / `HIDDEN`. */
  lifecycleStatus?: FeedCardLifecycleStatus | null;
  isFeatured: boolean;
  isHidden: boolean;
  /** At most {@link MAX_CARD_TAGS}; the rest is {@link extraTagCount}. */
  tags: string[];
  extraTagCount: number;
  authorName: string;
  /** Presigned photo URL from users-service, or null: the avatar falls back to initials. */
  avatarUrl: string | null;
  /** ISO instant, for the `<time datetime>` attribute. */
  createdAt: string;
  /** "hace 2 horas", in the active language. */
  createdAgo: string;
  score: number;
  answersCount: number;
  /** Name of the forum when displayed across all forums. */
  forumTitle?: string;
  /** The viewer's vote; 0 while the backend does not send it. */
  myVote: UserVote;
  /** Plain-text start of the body, or null to show none. */
  excerpt: string | null;
  /** To tell the viewer's own post apart: nobody votes their own content. */
  authorUserId: string;
  /** Only questions can be featured. */
  postType: PostType;
  /** A locked post takes no votes. */
  isLocked: boolean;
  /** A teacher validated the post (a challenge resolution). */
  isTeacherValidated?: boolean;
  /** Images shown complete in the card gallery, in upload order. */
  images: FeedCardImage[];
  /** Every other attachment, shown as a chip. */
  files: FeedCardFile[];
}

/** An image of the card gallery: its file name is also its alt text. */
export interface FeedCardImage {
  id: string;
  name: string;
  url: string;
}

/** A file chip of the card: the size is already formatted. */
export interface FeedCardFile {
  id: string;
  name: string;
  size: string;
  icon: GenericIconName;
}

interface ParamReader {
  get(name: string): string | null;
  getAll(name: string): string[];
}

/** Most tags the feed combines (the backend rejects more); a post must carry all of them. */
export const MAX_FEED_TAGS = 5;

/**
 * Trims, drops empty entries, deduplicates ignoring case and keeps at most `MAX_FEED_TAGS`.
 * @param values raw tag names
 * @returns the tags the feed can use, in their original order
 */
export function normalizeTagList(values: readonly string[]): string[] {
  const seen = new Set<string>();
  const tags: string[] = [];
  for (const value of values) {
    const tag = value.trim();
    if (tag && !seen.has(tag.toLowerCase())) {
      seen.add(tag.toLowerCase());
      tags.push(tag);
    }
  }
  return tags.slice(0, MAX_FEED_TAGS);
}

/** Tags a card shows before "+N", so every card keeps the same height. */
export const MAX_CARD_TAGS = 2;

/** Characters of the excerpt a card carries; the CSS clamp still decides how many lines show. */
export const MAX_CARD_EXCERPT = 160;

/** Longest `q` the backend accepts. */
const MAX_QUERY_LENGTH = 200;

/**
 * Reads the feed filters from the URL. Anything unknown or malformed falls back to its default, so
 * a hand-edited or old link still opens a working feed. The URL page is one based, for people.
 * @param params the query parameters of the route
 * @returns the filters to show and request
 */
export function parseFeedQuery(params: ParamReader): FeedQuery {
  const tab = params.get('tab');
  const page = Number(params.get('page'));
  return {
    tab: isFeedTab(tab) ? tab : DEFAULT_FEED_TAB,
    q: (params.get('q') ?? '').trim().slice(0, MAX_QUERY_LENGTH),
    tags: normalizeTagList(params.getAll('tag')),
    page: Number.isInteger(page) && page >= 1 ? page - 1 : 0,
    size: parsePageSize(params.get('size'), DEFAULT_FEED_PAGE_SIZE),
  };
}

/**
 * Turns the filters into query parameters for the router. A default becomes `null`, which removes
 * it from the URL, so a clean feed has a clean URL.
 * @param query the filters
 * @returns the parameters to merge into the current URL
 */
export function toFeedQueryParams(
  query: FeedQuery,
): Record<string, string | number | string[] | null> {
  return {
    tab: query.tab === DEFAULT_FEED_TAB ? null : query.tab,
    q: query.q || null,
    tag: query.tags.length ? query.tags : null,
    page: query.page > 0 ? query.page + 1 : null,
    size: query.size === DEFAULT_FEED_PAGE_SIZE ? null : query.size,
  };
}

/**
 * Cuts a text at a word boundary with an ellipsis, so the DOM never carries a long body.
 * @param text the plain-text start of the body
 * @param max the most characters to keep, ellipsis included
 * @returns the text, or itself when it already fits
 */
export function capExcerpt(text: string, max = MAX_CARD_EXCERPT): string {
  const clean = text.trim().replace(/\s+/g, ' ');
  if (clean.length <= max) return clean;
  const room = clean.slice(0, max - 1);
  const lastSpace = room.lastIndexOf(' ');
  // Mid-word only when the first word alone is longer than the cap.
  const cut = lastSpace > 0 ? room.slice(0, lastSpace) : room;
  return `${cut.replace(/[\s.,;:!?-]+$/, '')}…`;
}

/**
 * Builds the card of a post.
 * @param post the post as the backend sends it
 * @param now the instant the relative time is measured from
 * @param locale the active locale, e.g. `es-AR`
 * @returns the parts the card shows
 */
export function toFeedCard(
  post: FeedPost,
  now: Date,
  locale: string,
  forumTitle?: string,
): FeedCard {
  return {
    id: post.id,
    title: post.title,
    status: statusOf(post),
    lifecycleStatus: lifecycleStatusOf(post),
    isFeatured: post.isFeatured,
    isHidden: post.status === 'HIDDEN',
    tags: post.tags.slice(0, MAX_CARD_TAGS).map(tag => tag.name),
    extraTagCount: Math.max(post.tags.length - MAX_CARD_TAGS, 0),
    authorName: post.author.displayName,
    avatarUrl: post.author.avatarUrl,
    createdAt: post.createdAt,
    createdAgo: relativeTime(post.createdAt, now, locale),
    score: post.score,
    answersCount: post.answersCount,
    forumTitle,
    myVote: post.myVote ?? 0,
    excerpt: post.excerpt?.trim() ? capExcerpt(post.excerpt) : null,
    authorUserId: post.author.userId,
    postType: post.postType,
    isLocked: post.status === 'LOCKED',
    isTeacherValidated: post.isTeacherValidated ?? false,
    ...splitAttachments(post.attachments ?? []),
  };
}

/**
 * How long ago something happened ("hace 2 horas", "ayer"), in the given locale.
 * Delegated to core/format/formatRelativeTime to eliminate duplicate relative time implementations.
 *
 * @param iso the instant, ISO 8601
 * @param now the instant to measure from
 * @param locale the active locale
 * @returns the text, or empty for an unreadable date
 */
export function relativeTime(iso: string, now: Date, locale: string): string {
  return formatRelativeTime(iso, { now, locale });
}

/**
 * Splits the attachments of a post into gallery images and file chips. An image without a usable
 * preview URL becomes a chip, so the card never draws a broken image.
 */
function splitAttachments(attachments: FeedAttachment[]): Pick<FeedCard, 'images' | 'files'> {
  const images: FeedCardImage[] = [];
  const files: FeedCardFile[] = [];
  for (const attachment of attachments) {
    const url = safePreviewUrl(attachment.previewUrl);
    if (url && attachmentPreviewKind(attachment.filename) === 'image') {
      images.push({ id: attachment.id, name: attachment.filename, url });
    } else {
      files.push({
        id: attachment.id,
        name: attachment.filename,
        size: formatFileSize(attachment.fileSize),
        icon: attachmentIcon(attachment.filename),
      });
    }
  }
  return { images, files };
}

function isFeedTab(value: string | null): value is FeedTab {
  return (FEED_TABS as readonly string[]).includes(value ?? '');
}

function statusOf(post: FeedPost): FeedCardStatus {
  if (post.hasAcceptedAnswer) return 'resolved';
  return post.answersCount > 0 ? 'answered' : 'unanswered';
}

function lifecycleStatusOf(post: FeedPost): FeedCardLifecycleStatus | null {
  return post.status === 'DUPLICATE' || post.status === 'LOCKED' || post.status === 'CLOSED'
    ? post.status
    : null;
}

/**
 * Query parameters that carry the forum and the tab of the feed to the question editor and back, so
 * leaving the editor lands on the same view. A missing forum or the default tab is left out (`null`
 * drops it from the URL).
 * @param forumId the selected forum, if any
 * @param tab the active tab of the feed
 * @returns the parameters to put on the link or navigation
 */
export function toFeedReturnParams(
  forumId: string | null | undefined,
  tab: FeedTab,
): Record<string, string | null> {
  return { foro: forumId ?? null, tab: tab === DEFAULT_FEED_TAB ? null : tab };
}

/** Views of the «Explorar» list, in the order the screen shows them. */
export const FEED_VIEWS = ['all', 'featured', 'answered', 'unanswered', 'resolutions'] as const;

export type FeedView = (typeof FEED_VIEWS)[number];

/**
 * The view a tab belongs to: «Todas» holds the two sorts (recent and popular), every other tab is a
 * view of its own.
 * @param tab the tab of the feed
 * @returns the view to mark as current
 */
export function viewOfTab(tab: FeedTab): FeedView {
  return tab === 'recent' || tab === 'popular' ? 'all' : tab;
}

/**
 * The tab a view opens on: «Todas» starts on the default sort.
 * @param view the view the person picked
 * @returns the tab to request
 */
export function tabOfView(view: FeedView): FeedTab {
  return view === 'all' ? DEFAULT_FEED_TAB : view;
}
