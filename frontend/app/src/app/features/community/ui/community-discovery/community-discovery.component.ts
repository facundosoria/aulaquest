import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericIcon,
  GenericSectionCard,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { DiscoverySection } from '../../data-access/community-discovery.store';
import { VoteValue } from '../../data-access/community.models';
import { FeedTab, FeedTag } from '../../data-access/feed.models';
import { FeedCard } from '../../data-access/feed-view';
import { ThreadViewerContext } from '../../data-access/thread-permissions';
import { CommunityPostCardComponent } from '../community-post-card/community-post-card.component';
import { CommunityTagExplorerComponent } from '../community-tag-explorer/community-tag-explorer.component';

/** Cards each section shows while it loads. */
const SKELETON_CARDS = [0, 1];

/** Which section a template instance draws. */
type DiscoveryKey = 'news' | 'mostRated';

/**
 * The default state of the community page: «Trending Topics» (tags by total usage), «News» (recent
 * posts) and «Most Rated» (popular posts), each with its own loading, empty and error state so one
 * failing never empties the rest. Presentational: «Ver todo» and the tags go out as outputs.
 */
@Component({
  selector: 'app-community-discovery',
  imports: [
    CommunityPostCardComponent,
    CommunityTagExplorerComponent,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericSectionCard,
    GenericSkeleton,
    NgTemplateOutlet,
    TPipe,
  ],
  templateUrl: './community-discovery.component.html',
  styleUrl: './community-discovery.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityDiscoveryComponent {
  readonly cohortId = input.required<string>();
  /** Tags by total usage, most used first. */
  readonly trending = input<FeedTag[]>([]);
  readonly trendingLoading = input(false);
  readonly trendingFailed = input(false);
  readonly news = input.required<DiscoverySection>();
  readonly mostRated = input.required<DiscoverySection>();
  /** Color of the cohort for the card outlines, or null for the neutral border. */
  readonly accentColor = input<string | null>(null);

  /** Whether the person may vote (permission and not read only). */
  readonly canVote = input(false);
  /** The signed-in person, so their own posts take no votes. */
  readonly currentUserId = input('');
  /** Posts with a vote on its way. */
  readonly votingIds = input<ReadonlySet<string>>(new Set());
  /** Whether the person may feature questions (permission and not read only). */
  readonly canFeature = input(false);
  /** Whether the viewer can publish a new question in the current forum/community. */
  readonly canAskQuestion = input(false);

  readonly viewer = input<ThreadViewerContext | null>(null);
  readonly editRequested = output<string>();
  readonly deleteRequested = output<string>();

  readonly vote = output<{ postId: string; value: VoteValue }>();
  /** The card whose «Destacar» or «Quitar destacado» was clicked. */
  readonly featureRequested = output<FeedCard>();

  /** The tag the person clicked, to filter the feed. */
  readonly tagSelected = output<string>();
  /** «Ver todo» of a section: the feed on that tab. */
  readonly seeAll = output<FeedTab>();
  readonly retryNews = output<void>();
  readonly retryMostRated = output<void>();

  protected readonly skeletons = SKELETON_CARDS;
  readonly askQuestion = output<void>();

  protected readonly showTrending = computed(
    () => this.trending().length > 0 || this.trendingLoading() || this.trendingFailed(),
  );

  protected readonly isForumEmpty = computed(() => {
    const news = this.news();
    const mostRated = this.mostRated();
    return (
      !news.isLoading &&
      !news.hasError &&
      news.cards.length === 0 &&
      !mostRated.isLoading &&
      !mostRated.hasError &&
      mostRated.cards.length === 0
    );
  });

  protected readonly showMostRated = computed(() => {
    const mostRated = this.mostRated();
    if (mostRated.isLoading || mostRated.hasError) return true;
    if (mostRated.cards.length === 0) return false;
    if (mostRated.cards.every(card => card.score <= 0)) return false;
    const newsIds = new Set(this.news().cards.map(card => card.id));
    return mostRated.cards.some(card => !newsIds.has(card.id));
  });

  protected tabOf(key: DiscoveryKey): FeedTab {
    return key === 'news' ? 'recent' : 'popular';
  }

  protected retry(key: DiscoveryKey): void {
    if (key === 'news') this.retryNews.emit();
    else this.retryMostRated.emit();
  }
}
