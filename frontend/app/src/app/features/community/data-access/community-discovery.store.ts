import { HttpResourceRef } from '@angular/common/http';
import { Injectable, computed, inject } from '@angular/core';

import { I18nPort } from '../../../core/i18n';
import { CommunityFeedStore } from './community-feed.store';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';
import { FeedPage, FeedPost, FeedTab } from './feed.models';
import { FeedCard, toFeedCard } from './feed-view';

/** Posts each discovery section shows. */
const SECTION_SIZE = 4;

/** One discovery section: its posts and the state the template needs to tell loading from empty. */
export interface DiscoverySection {
  cards: FeedCard[];
  isLoading: boolean;
  hasError: boolean;
}

/**
 * Data of the default state of the community page: «News» (recent) and «Most Rated» (popular) of
 * the selected forum, or of the whole community in the «All forums» view. «Trending Topics» comes from the side store, which already holds the tags with their usage. Nothing is requested while
 * the page shows results instead. Provided by the community page.
 */
@Injectable()
export class CommunityDiscoveryStore {
  private readonly community = inject(CommunityStore);
  private readonly feed = inject(CommunityFeedStore);
  private readonly service = inject(CommunityService);
  private readonly i18n = inject(I18nPort);

  private readonly newsResource = this.service.postsPreview(() => this.preview('recent'));
  private readonly mostRatedResource = this.service.postsPreview(() => this.preview('popular'));

  readonly news = computed(() => this.toSection(this.newsResource));
  readonly mostRated = computed(() => this.toSection(this.mostRatedResource));

  /** Changes one post in both sections in place (a vote), without asking for them again. */
  patchPost(postId: string, changes: Partial<FeedPost>): void {
    const apply = (page: FeedPage | undefined): FeedPage | undefined =>
      page
        ? { ...page, items: page.items.map(p => (p.id === postId ? { ...p, ...changes } : p)) }
        : page;
    this.newsResource.update(apply);
    this.mostRatedResource.update(apply);
  }

  /** Drops a post (just deleted) from both sections. */
  removePost(postId: string): void {
    const apply = (page: FeedPage | undefined): FeedPage | undefined =>
      page ? { ...page, items: page.items.filter(p => p.id !== postId) } : page;
    this.newsResource.update(apply);
    this.mostRatedResource.update(apply);
  }

  reloadAll(): void {
    this.newsResource.reload();
    this.mostRatedResource.reload();
  }

  reloadNews(): void {
    this.newsResource.reload();
  }

  reloadMostRated(): void {
    this.mostRatedResource.reload();
  }

  private preview(
    tab: FeedTab,
  ): { cohortId: string; tab: FeedTab; size: number; forumId?: string } | undefined {
    const cohortId = this.community.currentCohortId();
    if (!cohortId || !this.feed.isDiscovery()) return undefined;
    // No forum selected is the «All forums» view: the sections cover the whole community.
    const forumId = this.community.selectedForumKey() ?? undefined;
    return { cohortId, tab, size: SECTION_SIZE, forumId };
  }

  private toSection(resource: HttpResourceRef<FeedPage | undefined>): DiscoverySection {
    const now = new Date();
    const locale = this.i18n.locale();
    const items = resource.hasValue() ? (resource.value()?.items ?? []) : [];
    return {
      cards: items.map(post => toFeedCard(post, now, locale)),
      isLoading: resource.isLoading(),
      hasError: !!resource.error(),
    };
  }
}
