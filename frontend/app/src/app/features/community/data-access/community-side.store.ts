import { HttpResourceRef } from '@angular/common/http';
import { Injectable, computed, inject } from '@angular/core';

import { I18nPort } from '../../../core/i18n';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';
import { FeedAuthorScope, FeedPage, FeedTab, FeedTag } from './feed.models';
import { relativeTime } from './feed-view';

/** A post of the side column: a link to its thread with a second line (forum · how long ago). */
export interface SidePost {
  id: string;
  title: string;
  meta: string;
  authorName: string | null;
  avatarUrl: string | null;
}

/** Activity numbers shown in «Acerca de la comunidad». */
export interface CommunityActivity {
  posts: number;
  questionsUnanswered: number;
  activeParticipants: number;
  medianFirstResponseSeconds: number | null;
}

/** Popular tags the side column shows. */
const MAX_TAGS = 10;

/** Posts each activity block shows. */
const PREVIEW_SIZE = 3;

/**
 * Community-wide blocks of the side column: popular tags, unanswered posts and featured posts.
 * Each one comes from its own resource keyed by the cohort; a failure only affects its block, the
 * feed never waits for them. The page calls `reload` after a publish, a delete or a feature, the
 * actions that change their numbers; a vote does not reload them. Provided by the community page.
 */
@Injectable()
export class CommunitySideStore {
  private readonly community = inject(CommunityStore);
  private readonly service = inject(CommunityService);
  private readonly i18n = inject(I18nPort);

  private readonly cohortId = (): string | undefined =>
    this.community.currentCohortId() ?? undefined;

  private readonly tagsResource = this.service.popularTags(this.cohortId);
  private readonly statsResource = this.service.stats(this.cohortId);
  // «Help your peers» lists questions students can answer, so staff-written posts are left out.
  private readonly unansweredResource = this.service.postsPreview(() =>
    this.preview('unanswered', 'students'),
  );
  private readonly featuredResource = this.service.postsPreview(() => this.preview('featured'));

  /** Asks again for every block; each one keeps showing its last value until the new one arrives. */
  reload(): void {
    this.tagsResource.reload();
    this.statsResource.reload();
    this.unansweredResource.reload();
    this.featuredResource.reload();
  }

  readonly tags = computed(() =>
    (valueOf(this.tagsResource) ?? []).slice(0, MAX_TAGS).map(tag => tag.name),
  );

  /** The tags with their total usage, most used first (hero suggestions and «Trending Topics»). */
  readonly tagItems = computed<FeedTag[]>(() =>
    [...(valueOf(this.tagsResource) ?? [])].sort((a, b) => b.usageCount - a.usageCount),
  );

  readonly tagsLoading = computed(() => this.tagsResource.isLoading());

  readonly tagsFailed = computed(() => !!this.tagsResource.error());

  /** Activity numbers of the community, or null until they arrive (or when they fail). */
  readonly stats = computed<CommunityActivity | null>(() => {
    const raw = valueOf(this.statsResource);
    if (!raw) return null;
    return {
      // The back sends null (never 0) when an indicator cannot be computed, e.g. a community without posts.
      posts: raw.posts ?? 0,
      questionsUnanswered: raw.questionsUnanswered ?? 0,
      activeParticipants: raw.activeParticipants_7d ?? raw.activeParticipants7d ?? 0,
      medianFirstResponseSeconds: raw.medianFirstResponseSeconds ?? null,
    };
  });

  readonly statsLoading = computed(() => this.statsResource.isLoading());

  readonly statsFailed = computed(() => !!this.statsResource.error());

  readonly unanswered = computed(() => this.toSidePosts(valueOf(this.unansweredResource)));

  readonly unansweredFailed = computed(() => !!this.unansweredResource.error());

  readonly featured = computed(() => this.toSidePosts(valueOf(this.featuredResource)));

  readonly featuredFailed = computed(() => !!this.featuredResource.error());

  private preview(
    tab: FeedTab,
    authorScope?: FeedAuthorScope,
  ): { cohortId: string; tab: FeedTab; size: number; authorScope?: FeedAuthorScope } | undefined {
    const cohortId = this.cohortId();
    if (!cohortId) return undefined;
    return authorScope
      ? { cohortId, tab, size: PREVIEW_SIZE, authorScope }
      : { cohortId, tab, size: PREVIEW_SIZE };
  }

  private toSidePosts(page: FeedPage | undefined): SidePost[] {
    const now = new Date();
    const locale = this.i18n.locale();
    const forums = new Map(this.community.forums().map(forum => [forum.id, forum.title]));
    return (page?.items ?? []).map(post => ({
      id: post.id,
      title: post.title,
      meta: [forums.get(post.forumId), relativeTime(post.createdAt, now, locale)]
        .filter(Boolean)
        .join(' · '),
      authorName: post.author.displayName ?? null,
      avatarUrl: post.author.avatarUrl ?? null,
    }));
  }
}

/** A resource in error throws on `value()`, so it is read only when it has one. */
function valueOf<T>(resource: HttpResourceRef<T | undefined>): T | undefined {
  return resource.hasValue() ? resource.value() : undefined;
}
