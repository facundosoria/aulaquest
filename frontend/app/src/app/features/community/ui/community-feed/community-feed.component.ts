import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  input,
  output,
  signal,
  viewChild,
  inject,
} from '@angular/core';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericPagination,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { PAGE_SIZE_OPTIONS } from '../../../../core/pagination';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { VoteValue } from '../../data-access/community.models';
import { FeedTab } from '../../data-access/feed.models';
import { FeedCard, FeedQuery, viewOfTab } from '../../data-access/feed-view';
import { ThreadViewerContext } from '../../data-access/thread-permissions';
import { CommunityPostCardComponent } from '../community-post-card/community-post-card.component';
import { tagTone } from '../tag-tone/tag-tone';

/** Cards shown while the first page loads. */
const SKELETON_CARDS = [0, 1, 2];

/**
 * The feed of a forum: the Recientes/Populares sort (only in the «Todas» view; the views live in
 * the left column), the active tags (same color as in the post cards), the cards/list toggle, the
 * posts and the pagination. The page projects its search above them (`feedSearch`). Presentational: the
 * filters arrive as a {@link FeedQuery} and every other change goes out as an output, so the URL
 * stays the only state.
 * Cards is the default view (list-views skill: content to browse).
 */
@Component({
  selector: 'app-community-feed',
  imports: [
    CommunityPostCardComponent,
    ErrorStateComponent,
    GenericBadge,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericPagination,
    GenericSegmented,
    GenericSkeleton,
    TPipe,
  ],
  templateUrl: './community-feed.component.html',
  styleUrl: './community-feed.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityFeedComponent {
  /** Tone of an active tag filter: the same one its chips have in the post cards. */
  protected readonly tone = tagTone;

  readonly cohortId = input.required<string>();
  readonly query = input.required<FeedQuery>();
  readonly cards = input.required<FeedCard[]>();
  /** Every post that matches the filters, not only this page. */
  readonly total = input.required<number>();
  readonly isLoading = input(false);
  readonly hasError = input(false);
  /** Whether the person may ask in this forum (permission and not read only). */
  readonly canAskQuestion = input(false);
  /** Color of the cohort for the card outlines, or null for the neutral border. */
  readonly accentColor = input<string | null>(null);
  /** Whether to show the forum name on cards (e.g. in "All Forums" view). */
  readonly showForumName = input(false);
  /** Number of resolutions for this challenge/filter that are locked for this viewer (D18). */
  readonly lockedCount = input(0);
  /** Estimated release ISO timestamp for locked resolutions of a single challenge. */
  readonly unlocksAt = input<string | null>(null);
  /** Whether the person may vote (permission and not read only). */
  readonly canVote = input(false);
  /** The signed-in person, so their own posts take no votes. */
  readonly currentUserId = input('');
  /** Posts with a vote on its way. */
  readonly votingIds = input<ReadonlySet<string>>(new Set());
  /** Whether the person may feature questions (permission and not read only). */
  readonly canFeature = input(false);

  readonly viewer = input<ThreadViewerContext | null>(null);
  readonly editRequested = output<string>();
  readonly deleteRequested = output<string>();

  readonly tagSelected = output<string>();
  /** The tag whose «clear» button was pressed. */
  readonly tagRemoved = output<string>();
  readonly clearFilters = output<void>();
  /** Whether the full list was opened from «Ver todo», so the person can go back to the news. */
  readonly canReturnToNews = input(false);
  /** «Volver a novedades»: back to the discovery sections. */
  readonly backToNews = output<void>();
  readonly pageChange = output<number>();
  readonly pageSizeChange = output<number>();
  readonly retry = output<void>();
  readonly askQuestion = output<void>();
  readonly publishResolution = output<void>();
  /** The sort of «Todas» the person picked (`recent` or `popular`). */
  readonly sortChange = output<FeedTab>();
  readonly vote = output<{ postId: string; value: VoteValue }>();
  /** The card whose «Destacar» or «Quitar destacado» was clicked. */
  readonly featureRequested = output<FeedCard>();

  protected readonly skeletons = SKELETON_CARDS;

  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** Sorts of «Todas». */
  private static readonly SORTS: readonly FeedTab[] = ['recent', 'popular'];

  protected readonly sortOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return CommunityFeedComponent.SORTS.map(value => ({
      value,
      label: this.i18n.t(`community.feed.tabs.${value}`),
    }));
  });

  protected readonly isAllView = computed(() => viewOfTab(this.query().tab) === 'all');

  protected readonly isResolutionsTab = computed(() => this.query().tab === 'resolutions');

  protected readonly hasLockedResolutions = computed(
    () => this.isResolutionsTab() && this.lockedCount() > 0,
  );

  protected readonly formattedUnlocksAt = computed(() => {
    const raw = this.unlocksAt();
    if (!raw) return null;
    try {
      const date = new Date(raw);
      if (isNaN(date.getTime())) return null;
      return this.format.dateTime(date);
    } catch {
      return null;
    }
  });

  protected readonly isFiltered = computed(() => !!this.query().q || this.query().tags.length > 0);

  protected readonly hasPosts = computed(() => this.cards().length > 0);

  /** Range shown, for the live summary ("Mostrando 13–24 de 57 preguntas"). */
  protected readonly range = computed(() => {
    const { page, size } = this.query();
    const total = this.total();
    const offset = page * size;
    const visible = Math.min(this.cards().length, Math.max(0, total - offset));
    return {
      from: visible === 0 ? 0 : offset + 1,
      to: visible === 0 ? 0 : offset + visible,
      total,
    };
  });

  private readonly results = viewChild<ElementRef<HTMLElement>>('results');

  /**
   * Set by a page change to the posts that are on screen at that moment. Once a different set is in
   * and nothing is loading, focus moves to the top of the results. Waiting only for "not loading"
   * is not enough: right after the click the container has not yet started the request, so that
   * would focus with the old page still there.
   */
  private readonly postsBeforePageChange = signal<readonly FeedCard[] | null>(null);

  constructor() {
    effect(() => {
      const before = this.postsBeforePageChange();
      if (before === null || this.isLoading() || this.cards() === before) return;
      this.postsBeforePageChange.set(null);
      this.results()?.nativeElement.focus({ preventScroll: false });
    });
  }

  protected onSort(value: string): void {
    const sort = CommunityFeedComponent.SORTS.find(tab => tab === value);
    if (sort) this.sortChange.emit(sort);
  }

  protected onPageChange(page: number): void {
    this.postsBeforePageChange.set(this.cards());
    this.pageChange.emit(page);
  }
}
