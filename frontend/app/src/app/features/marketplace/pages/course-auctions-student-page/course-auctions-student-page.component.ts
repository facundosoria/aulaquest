import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import {
  GenericButton,
  GenericItemIcon,
  GenericEmptyState,
  GenericIcon,
  GenericSearchField,
  GenericPagination,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { AuthService } from '../../../../core/auth/auth.service';
import { OrganizationScopedStorageService } from '../../../../core/organization/organization-scoped-storage.service';
import { valueOr } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE_OPTIONS, persistedViewPageSize } from '../../../../core/pagination';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { StudentAuctionItem } from '../../data-access/course-auctions-student.models';
import { CourseAuctionsStudentService } from '../../data-access/course-auctions-student.service';
import { AUCTION_LIST_POLL_MS } from '../../data-access/auction-live-refresh';
import { FlashValue, createMarketChangeFlash } from '../../data-access/market-change-flash';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { parseMarketDateTime } from '../../data-access/offer-publication';
import { MarketHeaderDataService } from '../../data-access/market-header-data.service';
import { FitToWindowDirective } from '../../ui/fit-to-window/fit-to-window.directive';
import { StudentAuctionCardComponent } from '../../ui/student-auction-card/student-auction-card.component';
import { MarketHeaderComponent } from '../market-header/market-header.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';
import { pollEvery } from '../../../../core/utils/poll-every';

type ScopeFilter = 'ALL' | 'MINE';
type ModeFilter = 'ALL' | 'VISIBLE' | 'BLIND';

const PARTICIPATING_STATUSES: ReadonlySet<string> = new Set([
  'ACTIVE',
  'OUTBID',
  'WINNING',
  'HOLD_REQUESTED',
]);

/**
 * Bids whose coins Accounting still holds: an outbid one keeps its hold until closing. WINNING is
 * left out: tpi-market sets it at settlement, together with the charge, so those coins are spent.
 */
const HELD_STATUSES: ReadonlySet<string> = new Set(['ACTIVE', 'OUTBID']);

/**
 * Determines whether an auction is already closed.
 */
export function isAuctionClosed(auction: StudentAuctionItem, now: number = Date.now()): boolean {
  if (auction.status && auction.status !== 'OPEN') return true;
  // tpi-market sends zoneless UTC: `new Date` would read it in the browser's zone.
  const endsAt = parseMarketDateTime(auction.endsAt)?.getTime();
  return endsAt === undefined || endsAt <= now;
}

function lotNameOf(auction: StudentAuctionItem): string {
  return auction.lot?.name ?? auction.lot?.templateId ?? '';
}

const VIEW_PREF_KEY = 'tpi.view.marketplace';
const RESERVED_NOTICE_FEATURE = 'marketplace';

function reservedNoticeKey(userId: string): string {
  return `auctions.reservedNoticeSeen.${userId}`;
}

function readViewPref(): ViewMode {
  return readPersistedViewMode(VIEW_PREF_KEY, 'cards');
}

function writeViewPref(view: ViewMode): void {
  persistViewMode(VIEW_PREF_KEY, view);
}

/** The stages of an auction, in order, as the legend above the results names them. */
const STAGE_LEGEND = ['green', 'yellow', 'red', 'bordo', 'closed'] as const;

/**
 * Course auctions page for students: browse open auctions, filter by scope/mode and switch between
 * cards and list presentation. Each auction opens its own detail page, where the bidding is.
 */
@Component({
  selector: 'app-course-auctions-student-page',
  host: { 'data-market-viewport': '' },
  imports: [
    GenericButton,
    GenericItemIcon,
    AnnouncePaginationDirective,
    ManageMarketFrameComponent,
    ErrorStateComponent,
    FitToWindowDirective,
    GenericEmptyState,
    GenericIcon,
    GenericSearchField,
    GenericPagination,
    GenericRadioGroup,
    GenericSkeleton,
    GenericViewToggle,
    MarketHeaderComponent,
    HelpHintComponent,
    StudentAuctionCardComponent,
    TPipe,
  ],
  template: `
    <app-market-header
      [courseId]="courseId()"
      [courseName]="courseName()"
      [showInventory]="showInventory()"
    />

    <section
      class="auctions-page"
      [appFitToWindow]="fitContent()"
      fitFill
      [attr.aria-label]="'marketplace.studentAuctions.title' | t"
    >
      <div class="page-head">
        <div class="head-text">
          <div class="title-with-hint">
            <h2 class="page-title">{{ 'marketplace.studentAuctions.title' | t }}</h2>
            <app-help-hint [topic]="helpTopics.auctions" />
          </div>
        </div>

        @if (auctions().length > 0) {
          <div class="head-actions">
            <div class="head-stats">
              <div class="stat-chip" [class.active]="reservedInBids() > 0">
                <generic-item-icon kind="coin" [size]="14" aria-hidden="true" />
                <span>
                  {{
                    'marketplace.studentAuctions.stats.reservedInBids'
                      | t: { amount: reservedInBidsText() }
                  }}
                </span>
              </div>
              <div class="stat-chip">
                <generic-icon name="clock" [size]="14" />
                <span>
                  {{
                    'marketplace.studentAuctions.stats.closingSoon'
                      | t: { count: closingSoonCount() }
                  }}
                </span>
              </div>
            </div>
          </div>
        }
      </div>

      @if (auctionsResource.isLoading() && !auctionsResource.hasValue()) {
        <div class="loading-grid" [attr.aria-busy]="true">
          @for (item of loadingPlaceholders(); track item) {
            <generic-skeleton variant="card" />
          }
        </div>
      } @else if (auctionsResource.error() && !auctionsResource.hasValue()) {
        <app-error-state
          class="empty"
          [title]="'marketplace.studentAuctions.loadFailedTitle' | t"
          [description]="'marketplace.studentAuctions.loadFailedDescription' | t"
          [retryLabel]="'marketplace.studentAuctions.retry' | t"
          (retry)="retry()"
        />
      } @else if (auctions().length === 0) {
        <generic-empty-state
          class="empty"
          [title]="'marketplace.studentAuctions.emptyTitle' | t"
          [description]="'marketplace.studentAuctions.emptyHint' | t"
        />
      } @else {
        <app-manage-market-frame
          [filtersLabel]="'marketplace.studentAuctions.filtersAria' | t"
          [resultsLabel]="'marketplace.studentAuctions.title' | t"
          [activeFilters]="(scope() !== 'ALL' ? 1 : 0) + (mode() !== 'ALL' ? 1 : 0)"
          (filtersCleared)="clearFilters()"
        >
          <generic-search-field
            search
            [label]="'marketplace.studentAuctions.searchLabel' | t"
            [placeholder]="'marketplace.studentAuctions.searchPlaceholder' | t"
            [clearLabel]="'marketplace.catalog.store.clearSearch' | t"
            [value]="search()"
            (valueChange)="setSearch($event)"
          />
          <ng-container filters>
            <generic-radio-group
              name="auction-scope"
              [label]="'marketplace.studentAuctions.scopeLabel' | t"
              [options]="scopeOptions()"
              [value]="scope()"
              (valueChange)="setScope($event)"
            />

            <generic-radio-group
              name="auction-mode"
              [label]="'marketplace.studentAuctions.modeLabel' | t"
              [options]="modeOptions()"
              [value]="mode()"
              (valueChange)="setMode($event)"
            />
          </ng-container>
          <ng-container toolbar>
            <p class="count" role="status">
              {{ 'marketplace.studentAuctions.results' | t: { n: shown().length } }}
            </p>
            <generic-view-toggle
              size="control"
              [mode]="viewMode()"
              [groupLabel]="'marketplace.studentAuctions.viewToggle.group' | t"
              [cardsLabel]="'marketplace.studentAuctions.viewToggle.cards' | t"
              [cardsTitle]="'marketplace.studentAuctions.viewToggle.cardsTitle' | t"
              [listLabel]="'marketplace.studentAuctions.viewToggle.list' | t"
              [listTitle]="'marketplace.studentAuctions.viewToggle.listTitle' | t"
              (modeChange)="setViewMode($event)"
            />
          </ng-container>
          <section
            class="results"
            aria-labelledby="auctions-count"
            [attr.aria-busy]="auctionsResource.isLoading()"
          >
            <p id="auctions-count" class="tpi-sr-only" role="status">
              {{ 'marketplace.studentAuctions.results' | t: { n: shown().length } }}
            </p>

            @if (shown().length > 0) {
              <ul class="legend" [attr.aria-label]="'marketplace.studentAuctions.legend.label' | t">
                @for (stage of stageLegend; track stage) {
                  <li class="legend-item" [attr.data-stage]="stage">
                    {{ 'marketplace.studentAuctions.legend.' + stage | t }}
                  </li>
                }
              </ul>
            }

            @if (viewMode() === 'cards') {
              <div class="cards" role="list">
                @for (auction of pageAuctions(); track auction.id) {
                  <app-student-auction-card
                    role="listitem"
                    [auction]="auction"
                    [courseId]="courseId()"
                    [now]="now()"
                    [myBid]="ownBids()[auction.id]"
                    [flash]="changeFlash.active()"
                  />
                } @empty {
                  <generic-empty-state
                    class="empty"
                    [title]="emptyState().title | t"
                    [description]="emptyState().description | t"
                  >
                    <generic-button action variant="ghost" size="sm" (click)="clearFilters()">
                      {{ 'common.actions.clearFilters' | t }}
                    </generic-button>
                  </generic-empty-state>
                }
              </div>
            } @else {
              <div class="list-rows" role="list">
                @for (auction of pageAuctions(); track auction.id) {
                  <app-student-auction-card
                    role="listitem"
                    layout="row"
                    [auction]="auction"
                    [courseId]="courseId()"
                    [now]="now()"
                    [myBid]="ownBids()[auction.id]"
                    [flash]="changeFlash.active()"
                  />
                } @empty {
                  <generic-empty-state
                    class="empty"
                    [title]="emptyState().title | t"
                    [description]="emptyState().description | t"
                  >
                    <generic-button action variant="ghost" size="sm" (click)="clearFilters()">
                      {{ 'common.actions.clearFilters' | t }}
                    </generic-button>
                  </generic-empty-state>
                }
              </div>
            }

            @if (shown().length > 0) {
              <div class="pagination-wrapper">
                <generic-pagination
                  appAnnouncePagination
                  [page]="currentPage()"
                  [pageSize]="pageSize()"
                  [pageSizeOptions]="pageSizeOptions()"
                  allowCustomPageSize
                  [pageSizeLabel]="'common.pagination.pageSize' | t"
                  [total]="shown().length"
                  [noun]="'marketplace.studentAuctions.noun' | t"
                  [showingLabel]="'common.pagination.showing' | t"
                  [ofLabel]="'common.pagination.of' | t"
                  [navLabel]="'common.pagination.nav' | t"
                  [previousLabel]="'common.pagination.previous' | t"
                  [nextLabel]="'common.pagination.next' | t"
                  [pageLabel]="'common.pagination.page' | t"
                  (pageChange)="page.set($event)"
                  (pageSizeChange)="setPageSize($event)"
                />
              </div>
            }
          </section>
        </app-manage-market-frame>
      }
    </section>
  `,
  styleUrl: './course-auctions-student-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseAuctionsStudentPageComponent {
  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  private readonly auth = inject(AuthService, { optional: true });
  private readonly scopedStorage = inject(OrganizationScopedStorageService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly context = inject(CourseMarketContextService);
  private readonly headerData = inject(MarketHeaderDataService);
  private readonly auctionService = inject(CourseAuctionsStudentService);
  private readonly destroyRef = inject(DestroyRef);

  readonly courseId = input.required<string>();
  readonly courseName = this.context.courseName(() => this.courseId());
  readonly showInventory = this.context.canSeeOwnInventory;

  /** The shared options of the active view. */
  protected readonly pageSizeOptions = computed(() =>
    this.viewMode() === 'list' ? PAGE_SIZE_OPTIONS.list : PAGE_SIZE_OPTIONS.cards,
  );
  /** The size picked in the active view; back to its default when the view changes. */
  protected readonly pageSize = persistedViewPageSize(() => this.viewMode());
  protected readonly stageLegend = STAGE_LEGEND;
  protected readonly loadingPlaceholders = computed(() =>
    Array.from({ length: this.pageSize() }, (_, i) => i),
  );

  protected readonly scope = signal<ScopeFilter>('ALL');
  protected readonly mode = signal<ModeFilter>('ALL');
  protected readonly search = signal('');
  protected readonly page = signal(0);
  protected readonly viewMode = signal<ViewMode>(readViewPref());

  readonly fitContent = computed(() =>
    [
      this.scope(),
      this.mode(),
      this.search(),
      this.page(),
      this.viewMode(),
      this.pageAuctions().length,
      this.shown().length,
      this.auctionsResource.isLoading(),
      !!this.auctionsResource.error(),
      this.i18n.lang(),
    ]
      .map(String)
      .join('|'),
  );

  protected readonly ownBids = signal<Record<string, number | undefined>>({});
  /** Own bids whose coins Accounting holds: an outbid bid keeps its hold until the auction closes. */
  private readonly heldBids = signal<Record<string, number>>({});

  protected readonly auctionsResource = this.auctionService.openAuctions(() => this.courseId());

  protected readonly auctions = computed<StudentAuctionItem[]>(
    () => valueOr(this.auctionsResource, undefined) ?? [],
  );

  /** The reads in flight come from the poll (not from a retry): what they change flashes. */
  private backgroundRead = false;

  /**
   * What a background read may change in a card: its leading bid and its status (an auction the
   * professor closed). Compared by auction, so a filter or a page change never flashes.
   */
  protected readonly changeFlash = createMarketChangeFlash<string>({
    scope: () => this.courseId(),
    fromBackground: () => this.backgroundRead,
    snapshot: () => {
      if (!this.auctionsResource.hasValue()) return null;
      const values = new Map<string, FlashValue>();
      for (const auction of this.auctions()) {
        values.set(`${auction.id}:leader`, auction.bestBid ?? null);
        values.set(`${auction.id}:status`, auction.status);
      }
      return values;
    },
  });

  /**
   * The ids of the listed auctions as one key: a background read that brings the same auctions
   * keeps it equal, so the own bids are not asked for again on every poll.
   */
  private readonly auctionIdsKey = computed(() =>
    this.auctions()
      .map(a => a.id)
      .join(','),
  );
  /** Bumped to read the own bids again although the listed auctions did not change. */
  private readonly ownBidsVersion = signal(0);

  /** The single clock of the page: the cards' countdowns tick from it, once a second. */
  protected readonly now = signal(Date.now());

  protected readonly myBidsCount = computed(() => Object.keys(this.ownBids()).length);

  /** Coins still held by the student's bids across the listed auctions. */
  protected readonly reservedInBids = computed(() =>
    Object.values(this.heldBids()).reduce((sum, amount) => sum + amount, 0),
  );
  protected readonly reservedInBidsText = computed(() =>
    formatCoinAmount(this.i18n, this.reservedInBids()),
  );

  protected readonly closingSoonCount = computed(() => {
    const now = this.now();
    return this.auctions().filter(a => {
      if (isAuctionClosed(a, now)) return false;
      const diff = (parseMarketDateTime(a.endsAt)?.getTime() ?? Number.NaN) - now;
      return diff > 0 && diff < 86_400_000;
    }).length;
  });

  protected readonly filtered = computed(() => {
    const s = this.scope();
    const m = this.mode();
    const query = this.search().trim().toLowerCase();
    const bids = this.ownBids();

    return this.auctions().filter(a => {
      if (s === 'MINE' && !bids[a.id]) return false;
      if (m !== 'ALL' && a.mode !== m) return false;
      if (query) {
        const lot = a.lot;
        const name = (lot?.name ?? lot?.templateId ?? '').toLowerCase();
        const desc = (lot?.description ?? '').toLowerCase();
        if (!name.includes(query) && !desc.includes(query)) return false;
      }
      return true;
    });
  });

  protected readonly shown = computed(() => {
    const now = this.now();
    const bids = this.ownBids();

    return [...this.filtered()].sort((a, b) => {
      const aClosed = isAuctionClosed(a, now);
      const bClosed = isAuctionClosed(b, now);

      // Closed auctions always go to the very end
      if (aClosed !== bClosed) {
        return aClosed ? 1 : -1;
      }

      const aHasBid = !!bids[a.id];
      const bHasBid = !!bids[b.id];

      // Auctions in which the student has placed a bid go to the beginning
      if (aHasBid !== bHasBid) {
        return aHasBid ? -1 : 1;
      }

      // Within the same group, sort alphabetically by lot name
      const cmp = lotNameOf(a).localeCompare(lotNameOf(b), undefined, { sensitivity: 'base' });
      if (cmp !== 0) return cmp;

      const aEnds = parseMarketDateTime(a.endsAt)?.getTime() ?? 0;
      const bEnds = parseMarketDateTime(b.endsAt)?.getTime() ?? 0;
      return aEnds - bEnds;
    });
  });

  protected readonly maxPage = computed(() =>
    Math.max(0, Math.ceil(this.shown().length / this.pageSize()) - 1),
  );

  protected readonly currentPage = computed(() => Math.min(this.page(), this.maxPage()));

  protected readonly pageAuctions = computed(() => {
    const size = this.pageSize();
    const start = this.currentPage() * size;
    return this.shown().slice(start, start + size);
  });

  /** Empty copy: the course has no auctions at all, or the filters hide the ones it has. */
  protected readonly emptyState = computed(() =>
    this.auctions().length === 0
      ? {
          title: 'marketplace.studentAuctions.emptyTitle',
          description: 'marketplace.studentAuctions.emptyHint',
        }
      : {
          title: 'marketplace.studentAuctions.noResults',
          description: 'marketplace.studentAuctions.noResultsHint',
        },
  );

  protected readonly scopeOptions = computed((): GenericRadioOption[] => {
    this.i18n.lang();
    const allCount = this.auctions().length;
    const mineCount = this.myBidsCount();
    return [
      {
        value: 'ALL',
        label: `${this.i18n.t('marketplace.studentAuctions.scopes.ALL')} (${allCount})`,
      },
      {
        value: 'MINE',
        label: `${this.i18n.t('marketplace.studentAuctions.scopes.MINE')} (${mineCount})`,
      },
    ];
  });

  protected readonly modeOptions = computed((): GenericRadioOption[] => {
    this.i18n.lang();
    const all = this.auctions();
    const visibleCount = all.filter(a => a.mode === 'VISIBLE').length;
    const blindCount = all.filter(a => a.mode === 'BLIND').length;
    return [
      {
        value: 'ALL',
        label: `${this.i18n.t('marketplace.studentAuctions.allModes')} (${all.length})`,
      },
      {
        value: 'VISIBLE',
        label: `${this.i18n.t('marketplace.studentAuctions.modes.VISIBLE')} (${visibleCount})`,
      },
      {
        value: 'BLIND',
        label: `${this.i18n.t('marketplace.studentAuctions.modes.BLIND')} (${blindCount})`,
      },
    ];
  });

  constructor() {
    // Show the coin-reservation explanation once per student, only when the course has auctions
    // to browse (never on an empty course, and never repeated on every visit).
    effect(() => {
      if (this.auctions().length === 0) return;
      // Until the profile loads the student is unknown: wait instead of sharing one flag.
      const userId = this.auth?.currentUser()?.id;
      if (!userId) return;
      const key = reservedNoticeKey(userId);
      if (this.scopedStorage.getItem(RESERVED_NOTICE_FEATURE, key) === '1') return;
      this.scopedStorage.setItem(RESERVED_NOTICE_FEATURE, key, '1');
      untracked(() => {
        this.toast.show(
          'info',
          this.i18n.t('marketplace.studentAuctions.reservedTitle'),
          this.i18n.t('marketplace.studentAuctions.reservedNote'),
          10_000,
        );
      });
    });

    const timer = setInterval(() => this.now.set(Date.now()), 1000);
    this.destroyRef.onDestroy(() => clearInterval(timer));

    // Auctions open, close and change their best bid while the student looks at the list: it is
    // read again in the background, keeping the cards on screen while the read runs.
    pollEvery(
      () => {
        this.backgroundRead = true;
        this.auctionsResource.reload();
      },
      {
        intervalMs: AUCTION_LIST_POLL_MS,
        isBusy: () => this.auctionsResource.isLoading(),
      },
    );

    // A reload keeps the bids on screen until their new answer arrives, so the "my bids" count
    // does not drop to 0 in between; no auctions (another course loading) clears them. They are
    // read again when the set of listed auctions changes or on retry, not on every poll.
    effect(onCleanup => {
      const key = this.auctionIdsKey();
      const cid = this.courseId();
      this.ownBidsVersion();
      if (!cid || key === '') {
        this.ownBids.set({});
        this.heldBids.set({});
        return;
      }

      const ids = untracked(() => this.auctions().map(a => a.id));
      const sub = this.auctionService.fetchOwnBids(cid, ids).subscribe({
        next: ({ bids, hasErrors }) => {
          const mapped: Record<string, number | undefined> = {};
          const held: Record<string, number> = {};
          for (const [id, bidRes] of Object.entries(bids)) {
            if (bidRes && PARTICIPATING_STATUSES.has(bidRes.status)) {
              mapped[id] = bidRes.amount;
            }
            if (bidRes && HELD_STATUSES.has(bidRes.status)) {
              held[id] = bidRes.amount;
            }
          }
          this.ownBids.set(mapped);
          this.heldBids.set(held);
          if (hasErrors) {
            this.toast.error(
              this.i18n.t('marketplace.studentAuctions.loadBidsPartialTitle'),
              this.i18n.t('marketplace.studentAuctions.loadBidsPartialDescription'),
            );
          }
        },
        error: () => {
          this.toast.error(
            this.i18n.t('marketplace.studentAuctions.loadBidsFailedTitle'),
            this.i18n.t('marketplace.studentAuctions.loadBidsFailedDescription'),
          );
        },
      });

      onCleanup(() => sub.unsubscribe());
    });
  }

  protected setScope(scope: string | undefined): void {
    this.scope.set(scope === 'MINE' ? 'MINE' : 'ALL');
    this.page.set(0);
  }

  protected setMode(mode: string | undefined): void {
    this.mode.set((mode as ModeFilter | undefined) ?? 'ALL');
    this.page.set(0);
  }

  protected setSearch(val: string): void {
    this.search.set(val);
    this.page.set(0);
  }

  protected setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  protected setViewMode(mode: ViewMode): void {
    this.viewMode.set(mode);
    this.page.set(0);
    writeViewPref(mode);
  }

  protected clearFilters(): void {
    this.scope.set('ALL');
    this.mode.set('ALL');
    this.search.set('');
    this.page.set(0);
  }

  protected retry(): void {
    this.backgroundRead = false;
    this.auctionsResource.reload();
    this.ownBidsVersion.update(v => v + 1);
    this.headerData.reloadAccount();
  }
}
