import { DestroyRef, Injectable, computed, inject, linkedSignal, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { debounceTime, map } from 'rxjs';

import { skipErrorToast } from '../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { errorCodeMessage } from '../../../core/http/user-error-message';
import { I18nPort } from '../../../core/i18n';
import { ToastService } from '../../../core/services/toast.service';
import { VoteValue } from './community.models';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';
import { DEFAULT_FEED_TAB, FeedPage, FeedPost, FeedTab } from './feed.models';
import { BROWSE_QUERY_PARAM, isDiscoveryState, statusOfQuery } from './feed-filters';
import {
  FeedCard,
  FeedQuery,
  FeedView,
  MAX_FEED_TAGS,
  normalizeTagList,
  parseFeedQuery,
  tabOfView,
  toFeedCard,
  toFeedQueryParams,
} from './feed-view';
import { VoteState, applyVote, voteErrorKey } from './post-votes';

/** Wait after the last keystroke before searching (HU-C2.3-T3). */
const SEARCH_DEBOUNCE_MS = 300;

/** A card the vote did not come from the feed page of: the card itself and how to patch its list. */
export interface VoteSource {
  card: FeedCard;
  patch: (postId: string, changes: Partial<FeedPost>) => void;
}

/**
 * State of the cohort feed: the filters live in the URL (tab, search, tag, page and size), so a
 * shared link or a page reload opens the same feed, and the posts come from one `httpResource`
 * that follows them. Provided by the page that shows the feed, so it lives as long as that page.
 */
@Injectable()
export class CommunityFeedStore {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);
  private readonly community = inject(CommunityStore);
  private readonly communityService = inject(CommunityService);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);

  /** Filters as the URL has them. */
  readonly query = toSignal(this.route.queryParamMap.pipe(map(parseFeedQuery)), {
    initialValue: parseFeedQuery(this.route.snapshot.queryParamMap),
  });

  /** True while the URL asks for the full list even with no filter (`?browse=1`). */
  readonly browse = toSignal(
    this.route.queryParamMap.pipe(map(params => params.get(BROWSE_QUERY_PARAM) === '1')),
    { initialValue: this.route.snapshot.queryParamMap.get(BROWSE_QUERY_PARAM) === '1' },
  );

  /** Default state: the page shows the discovery sections and the list is not requested. */
  readonly isDiscovery = computed(() => isDiscoveryState(this.query(), this.browse()));

  /** What the search field shows: follows the URL, and a keystroke searches after a pause. */
  readonly searchText = linkedSignal(() => this.query().q);

  readonly feed = this.http.resource<FeedPage>(() => {
    const cohortId = this.community.currentCohortId();
    const forumId = this.community.selectedForumKey();
    if (!cohortId || this.isDiscovery()) return undefined;
    const query = this.query();
    const params: Record<string, string | number | string[]> = {
      tab: query.tab,
      page: query.page,
      size: query.size,
    };
    if (forumId) params['forum_id'] = forumId;
    if (query.q) params['q'] = query.q;
    if (query.tags.length) params['tag'] = query.tags;
    return { url: `/community/cohorts/${cohortId}/posts`, params, context: skipErrorToast() };
  });

  /** The last page answered. A resource in error throws on `value()`, so it is read only when it has one. */
  private readonly lastPage = computed(() =>
    this.feed.hasValue() ? this.feed.value() : undefined,
  );

  readonly cards = computed(() => {
    const now = new Date();
    const locale = this.i18n.locale();
    const forums = this.community.forums();
    return (this.lastPage()?.items ?? []).map(post => {
      const forum = forums.find(f => f.id === post.forumId);
      return toFeedCard(post, now, locale, forum?.title);
    });
  });

  readonly total = computed(() => this.lastPage()?.total ?? 0);

  /** Number of resolutions matching filters not visible yet to the viewer (D18, HU-C7.2). */
  readonly lockedCount = computed(() => this.lastPage()?.lockedCount ?? 0);

  /** Estimated release ISO timestamp for locked resolutions of a single challenge, or null. */
  readonly unlocksAt = computed(() => this.lastPage()?.unlocksAt ?? null);

  /** Same rule as the thread: the permission, and never in a read-only community. */
  readonly canVote = computed(
    () => (this.community.me()?.permissions.canVote ?? false) && !this.community.isReadOnly(),
  );

  /** The signed-in person, to tell their own posts apart. */
  readonly currentUserId = computed(() => this.community.me()?.userId ?? '');

  /** Posts with a vote on its way: their buttons wait. */
  readonly votingIds = signal<ReadonlySet<string>>(new Set());

  constructor() {
    toObservable(this.searchText)
      .pipe(debounceTime(SEARCH_DEBOUNCE_MS), takeUntilDestroyed())
      .subscribe(text => {
        const q = text.trim();
        // Typing back to what the URL already says is not a new search.
        if (q !== this.query().q) this.update({ q, page: 0 }, true);
      });
  }

  setTab(tab: FeedTab): void {
    this.update({ tab, page: 0 });
  }

  setPage(page: number): void {
    this.update({ page });
  }

  setPageSize(size: number): void {
    this.update({ size, page: 0 });
  }

  /** Whether the filter already holds the most tags the feed combines. */
  readonly isTagLimitReached = computed(() => this.query().tags.length >= MAX_FEED_TAGS);

  /** Narrows the feed by one more tag; a tag already on, or one past the limit, changes nothing. */
  addTag(tag: string): void {
    const tags = normalizeTagList([...this.query().tags, tag]);
    if (tags.length === this.query().tags.length) return;
    this.update({ tags, page: 0 });
  }

  /** The hero chips: a tag that is on comes off, one that is not goes on. */
  toggleTag(tag: string): void {
    const key = tag.trim().toLowerCase();
    if (this.query().tags.some(on => on.toLowerCase() === key)) this.removeTag(tag);
    else this.addTag(tag);
  }

  removeTag(tag: string): void {
    const key = tag.trim().toLowerCase();
    this.update({ tags: this.query().tags.filter(on => on.toLowerCase() !== key), page: 0 });
  }

  clearTags(): void {
    this.update({ tags: [], page: 0 });
  }

  /** Drops the search and the tag; the tab stays, since it is a view, not a filter the person typed. */
  clearFilters(): void {
    this.searchText.set('');
    this.update({ q: '', tags: [], page: 0 });
  }

  /** Searches at once, without waiting for the typing pause (a suggestion or a recent search). */
  setSearch(text: string): void {
    const q = text.trim();
    this.searchText.set(q);
    this.update({ q, page: 0 });
  }

  /** The status select of the hero: «Todas» keeps the current sort, the rest open their tab. */
  setStatus(view: FeedView): void {
    if (view === statusOfQuery(this.query())) return;
    this.update({ tab: tabOfView(view), page: 0 });
  }

  /** Back to the discovery state: no search, tag or status, and no explicit full list. */
  resetAll(): void {
    this.searchText.set('');
    this.update({ q: '', tags: [], tab: DEFAULT_FEED_TAB, page: 0 }, false, false);
  }

  /** «Ver todo» of a discovery section: the full list of that tab, with no filter. */
  browseTab(tab: FeedTab): void {
    this.update({ tab, page: 0 }, false, true);
  }

  reload(): void {
    this.feed.reload();
  }

  /**
   * Votes a post of the page: the card changes at once and goes back if the backend refuses. Same
   * rules as the thread: no vote without permission, in read only, on a locked post or on the own
   * post, and one vote at a time per post.
   * @param postId the post
   * @param value the button clicked
   */
  vote(postId: string, value: VoteValue, source?: VoteSource): void {
    // The discovery sections vote their own cards and patch their own pages.
    const card = source?.card ?? this.cards().find(c => c.id === postId);
    const patch =
      source?.patch ??
      ((id: string, changes: Partial<FeedPost>): void => this.patchPost(id, changes));
    if (
      !card ||
      !this.canVote() ||
      card.isLocked ||
      card.authorUserId === this.currentUserId() ||
      this.votingIds().has(postId)
    ) {
      return;
    }
    const previous: VoteState = { score: card.score, myVote: card.myVote };
    patch(postId, applyVote(previous, value));
    this.votingIds.update(ids => new Set(ids).add(postId));

    this.communityService
      .votePost(postId, value)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: res => {
          patch(postId, { score: res.score, myVote: res.myVote });
          this.endVote(postId);
        },
        error: err => {
          patch(postId, previous);
          this.endVote(postId);
          this.toast.error(errorCodeMessage(err, this.i18n) ?? this.i18n.t(voteErrorKey(err)));
        },
      });
  }

  /** Changes one post of the page in place, without asking for the page again. */
  private patchPost(postId: string, changes: Partial<FeedPost>): void {
    this.feed.update(page =>
      page
        ? { ...page, items: page.items.map(p => (p.id === postId ? { ...p, ...changes } : p)) }
        : page,
    );
  }

  /** Drops a post (just deleted) from the page and from its total, without asking for the page again. */
  removePost(postId: string): void {
    this.feed.update(page => {
      if (!page?.items.some(p => p.id === postId)) return page;
      return {
        ...page,
        items: page.items.filter(p => p.id !== postId),
        total: Math.max(0, page.total - 1),
      };
    });
  }

  private endVote(postId: string): void {
    this.votingIds.update(ids => {
      const next = new Set(ids);
      next.delete(postId);
      return next;
    });
  }

  /**
   * Moves the filters forward in the URL; the request follows from there.
   * @param changes the filters that change
   * @param replaceUrl true for typing, so each search does not add a history entry
   * @param browse whether the full list stays open with no filter; defaults to what the URL has
   */
  private update(
    changes: Partial<FeedQuery>,
    replaceUrl = false,
    browse: boolean = this.browse(),
  ): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        ...toFeedQueryParams({ ...this.query(), ...changes }),
        [BROWSE_QUERY_PARAM]: browse ? '1' : null,
      },
      queryParamsHandling: 'merge',
      replaceUrl,
    });
  }
}
