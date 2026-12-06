import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { Observable, switchMap } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericDateTimeField,
  GenericEmptyState,
  GenericIcon,
  GenericModal,
  GenericPagination,
  GenericSearchField,
  GenericFilterChipOption,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { nowDateTimeValue, RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { pollEvery } from '../../../../core/utils/poll-every';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { localDateTimeValue, toAuctionStart } from '../../data-access/auction-form';
import {
  AuctionDraftSort,
  AuctionMode,
  AuctionResponse,
} from '../../data-access/auction-manage.models';
import { AuctionManageService } from '../../data-access/auction-manage.service';
import { AUCTION_LIST_POLL_MS } from '../../data-access/auction-live-refresh';
import { FlashValue, createMarketChangeFlash } from '../../data-access/market-change-flash';
import {
  AUCTION_STATUS_GROUPS,
  AuctionAction,
  AuctionCardView,
  AuctionStatusGroup,
  formatAuctionDateTime,
  toAuctionCardView,
} from '../../data-access/auction-manage-view';
import { clampToLastPage, debouncedTerm, lastLoaded } from '../../data-access/catalog-paging';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { createMarketCelebration } from '../../data-access/market-celebration';
import { isMarketForbidden, marketErrorMessage } from '../../data-access/market-api-error';
import { AuctionCardComponent } from '../../ui/auction-card/auction-card.component';
import { AuctionRowComponent } from '../../ui/auction-row/auction-row.component';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';
import { ManageMarketFilterComponent } from '../../ui/manage-market-filter/manage-market-filter.component';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import { ManageMarketNavComponent } from '../manage-market-nav/manage-market-nav.component';
import { ManageEditorDrawerComponent } from '../../ui/manage-editor-drawer/manage-editor-drawer.component';

import { injectManageMarketLink } from '../../data-access/manage-market-link';
import { PAGE_SIZE_OPTIONS, persistedViewPageSize } from '../../../../core/pagination';

const VIEW_KEY = 'tpi.view.marketplace';
/** Minutes between the time options of the schedule dialog. */
const SCHEDULE_MINUTE_STEP = 5;
/**
 * Margin of the suggested opening, so it is still in the future when the dialog is confirmed:
 * tpi-market refuses a start that is not (MARKET_AUCTION_START_NOT_IN_FUTURE).
 */
const SCHEDULE_LEAD_MINUTES = 10;
const MODES = ['ALL', 'VISIBLE', 'BLIND'] as const;
const AUCTION_MODES: readonly AuctionMode[] = ['VISIBLE', 'BLIND'];
const SORTS = ['schedule', 'updated', 'created'] as const;

type AuctionSort = (typeof SORTS)[number];

/** Server order for each order of the page. */
const DRAFT_SORT: Readonly<Record<AuctionSort, AuctionDraftSort>> = {
  schedule: 'schedule',
  updated: 'updated_desc',
  created: 'created_desc',
};

/**
 * Subastas section of the professor market: every auction of the course (`GET /auctions/manage`)
 * in one list the server filters by state and bidding mode, searches, orders and pages, in cards or
 * rows, and the
 * actions of each state behind a confirmation: open a draft now, schedule it, discard it, cancel
 * a scheduled or open auction.
 */
@Component({
  selector: 'app-auctions-manage-page',
  imports: [
    AnnouncePaginationDirective,
    AuctionCardComponent,
    AuctionRowComponent,
    CourseClosedNoticeComponent,
    ErrorStateComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericDateTimeField,
    GenericEmptyState,
    GenericIcon,
    GenericModal,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    GenericSkeleton,
    GenericViewToggle,
    ManageEditorDrawerComponent,
    ManageForbiddenStateComponent,
    ManageMarketFilterComponent,
    ManageMarketFrameComponent,
    ManageMarketNavComponent,
    OverlayFocusDirective,
    RouterLink,
    TPipe,
  ],
  template: `
    @if (forbidden()) {
      <app-manage-forbidden-state />
    } @else {
      <section class="page">
        <app-manage-market-nav [courseId]="courseId()" section="auctions" />

        @if (courseClosed()) {
          <app-course-closed-notice audience="professor" />
        } @else if (contextFailed()) {
          <!-- Without the course the page cannot tell what the user may do, so it offers no action. -->
          <generic-callout
            class="course-failed"
            tone="danger"
            [title]="'marketplace.manage.cohortFailedTitle' | t"
          >
            <p>{{ 'marketplace.manage.cohortFailedAuctions' | t }}</p>
            <generic-button variant="ghost" size="sm" (click)="retryContext()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        }

        @if (loadingFirstTime()) {
          <div aria-busy="true">
            <div class="auctions-grid" aria-hidden="true" [attr.data-view]="view()">
              @for (placeholder of placeholders(); track placeholder) {
                @if (view() === 'list') {
                  <generic-skeleton variant="text" [lines]="2" />
                } @else {
                  <generic-skeleton variant="card" />
                }
              }
            </div>
          </div>
          <p class="tpi-sr-only" role="status">
            {{ 'marketplace.professor.auctions.loading' | t }}
          </p>
        } @else if (errorMessage(); as message) {
          <app-error-state
            [title]="'marketplace.professor.auctions.loadFailedTitle' | t"
            [description]="message"
            [retryLabel]="'common.actions.retry' | t"
            (retry)="reloadAll()"
          />
        } @else if (courseEmpty()) {
          <generic-empty-state
            [title]="'marketplace.professor.auctions.emptyTitle' | t"
            [description]="'marketplace.professor.auctions.emptyDescription' | t"
          >
            @if (!readOnly()) {
              <a action genericButton variant="primary" size="sm" [routerLink]="createLink()">
                {{ 'marketplace.professor.auctions.createFirst' | t }}
              </a>
            }
          </generic-empty-state>
        } @else {
          <app-manage-market-frame
            [filtersLabel]="'marketplace.professor.nav.filters' | t"
            [resultsLabel]="'marketplace.professor.nav.results' | t"
            [activeFilters]="activeFiltersCount()"
            (filtersCleared)="clearPanelFilters()"
          >
            <generic-search-field
              search
              [label]="'marketplace.professor.auctions.searchLabel' | t"
              [clearLabel]="'marketplace.manage.clearSearch' | t"
              [placeholder]="'marketplace.professor.auctions.searchPlaceholder' | t"
              [(value)]="searchQuery"
            />

            <ng-container filters>
              <app-manage-market-filter
                [label]="'marketplace.professor.auctions.statusLabel' | t"
                [options]="statusOptions()"
                [value]="statusFilter()"
                (valueChange)="statusFilter.set($event)"
              />
              <app-manage-market-filter
                [label]="'marketplace.professor.auctions.modeLabel' | t"
                [options]="modeOptions()"
                [value]="modeFilter()"
                (valueChange)="modeFilter.set($event)"
              />
            </ng-container>

            <ng-container toolbar>
              <p class="count" role="status">{{ countLabel() }}</p>
              <generic-select
                [ariaLabel]="'marketplace.professor.auctions.sortLabel' | t"
                [options]="sortOptions()"
                [value]="sort()"
                (valueChange)="onSortChange($event)"
              />
              <generic-view-toggle
                class="view-toggle"
                size="control"
                [groupLabel]="'marketplace.professor.auctions.viewLabel' | t"
                [cardsLabel]="'marketplace.catalog.store.viewCards' | t"
                [cardsTitle]="'marketplace.catalog.store.viewCardsTitle' | t"
                [listLabel]="'marketplace.catalog.store.viewList' | t"
                [listTitle]="'marketplace.catalog.store.viewListTitle' | t"
                [mode]="view()"
                (modeChange)="onViewChange($event)"
              />
              @if (!readOnly()) {
                <a genericButton variant="primary" [routerLink]="createLink()">
                  <generic-icon name="plus" [size]="18" />
                  {{ 'marketplace.professor.auctions.create' | t }}
                </a>
              }
            </ng-container>

            @if (total() === 0) {
              <generic-empty-state
                [title]="'marketplace.professor.auctions.noMatch' | t"
                [description]="'marketplace.professor.auctions.noMatchHint' | t"
              >
                <generic-button action variant="ghost" size="sm" (click)="clearFilters()">
                  {{ 'common.actions.clearFilters' | t }}
                </generic-button>
              </generic-empty-state>
            } @else if (view() === 'cards') {
              <ul
                class="auctions-grid"
                [attr.aria-label]="'marketplace.professor.nav.auctions' | t"
              >
                @for (auction of pageItems(); track auction.id) {
                  <li>
                    <app-auction-card
                      [attr.data-celebrate]="celebration.active().has(auction.id) ? true : null"
                      [auction]="auction"
                      [detailLink]="detailLink(auction.id)"
                      [readOnly]="readOnly()"
                      [busy]="busyId() === auction.id"
                      [flash]="changeFlash.active()"
                      (action)="onAction(auction, $event)"
                    />
                  </li>
                }
              </ul>
            } @else {
              <ul
                class="auctions-list"
                [attr.aria-label]="'marketplace.professor.nav.auctions' | t"
              >
                @for (auction of pageItems(); track auction.id) {
                  <li>
                    <app-auction-row
                      [auction]="auction"
                      [detailLink]="detailLink(auction.id)"
                      [readOnly]="readOnly()"
                      [busy]="busyId() === auction.id"
                      [flash]="changeFlash.active()"
                      (action)="onAction(auction, $event)"
                    />
                  </li>
                }
              </ul>
            }

            @if (total() > 0) {
              <div class="pager">
                <generic-pagination
                  appAnnouncePagination
                  [noun]="'marketplace.professor.auctions.noun' | t"
                  [total]="total()"
                  [pageSize]="pageSize()"
                  [pageSizeOptions]="pageSizeOptions()"
                  allowCustomPageSize
                  [page]="requestedPage()"
                  [showingLabel]="'common.pagination.showing' | t"
                  [ofLabel]="'common.pagination.of' | t"
                  [navLabel]="'common.pagination.nav' | t"
                  [previousLabel]="'common.pagination.previous' | t"
                  [nextLabel]="'common.pagination.next' | t"
                  [pageLabel]="'common.pagination.page' | t"
                  [pageSizeLabel]="'common.pagination.pageSize' | t"
                  (pageChange)="requestedPage.set($event)"
                  (pageSizeChange)="setPageSize($event)"
                />
              </div>
            }
          </app-manage-market-frame>
        }
      </section>

      <generic-confirm-modal
        [(open)]="openNowOpen"
        [title]="'marketplace.professor.auctions.modals.openTitle' | t"
        [message]="'marketplace.professor.auctions.modals.openBody' | t"
        [confirmLabel]="'marketplace.professor.auctions.modals.openConfirm' | t"
        [cancelLabel]="'marketplace.professor.auctions.modals.back' | t"
        (confirmed)="confirmOpenNow()"
        (cancelled)="target.set(null)"
      />
      <generic-confirm-modal
        destructive
        [(open)]="cancelOpen"
        [title]="'marketplace.professor.auctions.modals.cancelTitle' | t"
        [message]="'marketplace.professor.auctions.modals.cancelBody' | t"
        [confirmLabel]="'marketplace.professor.auctions.modals.cancelConfirm' | t"
        [cancelLabel]="'marketplace.professor.auctions.modals.keep' | t"
        (confirmed)="confirmCancel()"
        (cancelled)="target.set(null)"
      />
      <generic-confirm-modal
        destructive
        [(open)]="discardOpen"
        [title]="'marketplace.professor.auctions.modals.discardTitle' | t"
        [message]="'marketplace.professor.auctions.modals.discardBody' | t"
        [confirmLabel]="'marketplace.professor.auctions.modals.discardConfirm' | t"
        [cancelLabel]="'marketplace.professor.auctions.modals.keepDraft' | t"
        (confirmed)="confirmCancel()"
        (cancelled)="target.set(null)"
      />
      <!-- Asks for a value and waits for the server: GenericModal, not GenericConfirmModal. -->
      <generic-modal
        size="sm"
        [(open)]="scheduleOpen"
        [title]="'marketplace.professor.auctions.modals.scheduleTitle' | t"
        [dismissable]="busyId() === null"
        [closeLabel]="'common.actions.close' | t"
        (closed)="target.set(null)"
      >
        <div class="schedule-body">
          <p>{{ 'marketplace.professor.auctions.modals.scheduleBody' | t }}</p>
          @if (scheduleFailure(); as failure) {
            <!-- The dialog stays open with the chosen date: the failure is told here, not in a toast. -->
            <generic-callout tone="danger" density="compact">{{ failure }}</generic-callout>
          }
          <generic-date-time-field
            [required]="true"
            [label]="'marketplace.professor.auctions.modals.scheduleLabel' | t"
            [min]="minStart()"
            [minuteStep]="scheduleMinuteStep"
            [error]="scheduleError()"
            [(value)]="scheduleAt"
          />
        </div>
        <div footer class="modal-footer">
          <generic-button
            variant="ghost"
            [disabled]="busyId() !== null"
            (click)="scheduleOpen.set(false)"
          >
            {{ 'marketplace.professor.auctions.modals.back' | t }}
          </generic-button>
          <generic-button
            variant="primary"
            [disabled]="busyId() !== null"
            (click)="confirmSchedule()"
          >
            {{
              (busyId() !== null
                ? 'marketplace.professor.auctions.modals.scheduling'
                : 'marketplace.professor.auctions.modals.scheduleConfirm'
              ) | t
            }}
          </generic-button>
        </div>
      </generic-modal>
    }

    <app-manage-editor-drawer
      [courseId]="courseId()"
      [closeLink]="auctionsCloseLink()"
      [showKindChips]="false"
      (closed)="onDrawerClosed()"
    />
  `,
  styleUrl: './auctions-manage-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionsManagePageComponent {
  protected readonly auctionsCloseLink = computed(() => this.link(this.courseId(), 'auctions'));

  onDrawerClosed(): void {
    this.reloadAll();
  }

  readonly celebration = createMarketCelebration<string>();
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly service = inject(AuctionManageService);
  private readonly permissions = inject(PermissionsService);
  private readonly context = inject(CourseMarketContextService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);

  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();

  readonly courseClosed = this.context.courseClosed(() => this.courseId());
  private readonly canMutate = this.context.canMutate(() => this.courseId());
  readonly readOnly = computed(() => !this.canMutate());

  /** The course lookup failed: the page cannot say what the user may do, so it says so. */
  protected readonly contextFailed = this.context.courseFailed(() => this.courseId());

  protected retryContext(): void {
    this.context.retryCourse(this.courseId());
  }
  private readonly canEdit = computed(() => this.permissions.can('editCourseCatalog'));
  private readonly course = (): string | undefined =>
    this.canEdit() ? this.courseId() : undefined;

  readonly statusFilter = signal<string>('ALL');
  readonly modeFilter = signal<string>('ALL');
  readonly searchQuery = signal('');
  readonly sort = signal<AuctionSort>('schedule');
  /** Cards by default; the choice is remembered for the next visit. */
  readonly view = signal<ViewMode>(readPersistedViewMode(VIEW_KEY, 'cards'));
  /** The shared options of the active view; the size goes back to its default when the view changes. */
  readonly pageSizeOptions = computed(() =>
    this.view() === 'list' ? PAGE_SIZE_OPTIONS.list : PAGE_SIZE_OPTIONS.cards,
  );
  readonly pageSize = persistedViewPageSize(() => this.view());
  /** One skeleton per auction of a page, shaped like the view. */
  protected readonly placeholders = computed(() =>
    Array.from({ length: this.pageSize() }, (_, index) => index),
  );

  private readonly appliedSearch = debouncedTerm(() => this.searchQuery());
  private readonly statusParam = (): AuctionStatusGroup | undefined =>
    AUCTION_STATUS_GROUPS.find(group => group === this.statusFilter());
  private readonly modeParam = (): AuctionMode | undefined =>
    AUCTION_MODES.find(mode => mode === this.modeFilter());

  private readonly filtersKey = computed(() =>
    JSON.stringify([
      this.course(),
      this.statusParam(),
      this.modeParam(),
      this.appliedSearch(),
      this.sort(),
      this.pageSize(),
    ]),
  );
  readonly requestedPage = linkedSignal({
    source: this.filtersKey,
    computation: () => 0,
  });

  /** The server filters, orders and pages; the page shows the one it answers. */
  readonly list = this.service.manageList(this.course, {
    status: this.statusParam,
    mode: this.modeParam,
    q: () => this.appliedSearch(),
    sort: () => DRAFT_SORT[this.sort()],
    page: () => this.requestedPage(),
    size: () => this.pageSize(),
  });
  /** Kept while the next page loads, so the list does not flash to skeletons. */
  private readonly loaded = lastLoaded(this.list, this.courseId);

  /** Auctions of each state group in the chosen mode: a page-of-one request per option. */
  private readonly statusTotalRequests = (['ALL', ...AUCTION_STATUS_GROUPS] as const).map(value =>
    this.service.manageList(this.course, {
      status: () => (value === 'ALL' ? undefined : value),
      mode: this.modeParam,
      size: () => 1,
    }),
  );
  /** Kept while the counts of another mode load, so the options do not flash to zero. */
  private readonly statusTotals = this.statusTotalRequests.map(total =>
    lastLoaded(total, this.courseId),
  );
  /** Auctions of each mode. */
  private readonly modeTotals = MODES.map(value =>
    this.service.manageList(this.course, {
      mode: () => (value === 'ALL' ? undefined : value),
      size: () => 1,
    }),
  );
  /**
   * Every auction of the course, whatever the filters: tells "no auctions yet" from "no match".
   * The "Todas" mode count asks exactly that, so it is reused instead of a request of its own.
   */
  private readonly courseTotal = this.modeTotals[0];

  readonly forbidden = computed(
    () =>
      !this.canEdit() ||
      isMarketForbidden(this.list.error()) ||
      isMarketForbidden(this.courseTotal.error()),
  );

  readonly loadingFirstTime = computed(
    () =>
      (this.list.isLoading() && this.loaded() === undefined) ||
      (this.courseTotal.isLoading() && !this.courseTotal.hasValue()),
  );

  readonly errorMessage = computed(() => {
    const error = this.list.error() ?? this.courseTotal.error();
    if (!error || isMarketForbidden(error)) return undefined;
    this.i18n.lang();
    return marketErrorMessage(
      this.i18n,
      error,
      this.i18n.t('marketplace.professor.auctions.loadFallback'),
    );
  });

  /** The course has no auction at all, whatever the filters say. */
  readonly courseEmpty = computed(
    () => this.courseTotal.hasValue() && this.courseTotal.value()?.page.totalElements === 0,
  );

  /** Auctions the server matched with the filters and the search, across every page. */
  readonly total = computed(() => this.loaded()?.page.totalElements ?? 0);

  readonly statusOptions = computed((): GenericFilterChipOption[] => {
    this.i18n.lang();
    return (['ALL', ...AUCTION_STATUS_GROUPS] as const).map((value, index) => ({
      value,
      label: this.i18n.t(`marketplace.professor.auctions.group.${value}`),
      count: this.statusTotals[index]()?.page.totalElements ?? 0,
    }));
  });

  readonly modeOptions = computed((): GenericFilterChipOption[] => {
    this.i18n.lang();
    return MODES.map((value, index) => ({
      value,
      label: this.i18n.t(`marketplace.professor.auctions.modeFilter.${value}`),
      count: this.modeTotals[index].hasValue()
        ? (this.modeTotals[index].value()?.page.totalElements ?? 0)
        : 0,
    }));
  });

  readonly sortOptions = computed((): GenericSelectOption[] => {
    this.i18n.lang();
    return SORTS.map(value => ({
      value,
      label: this.i18n.t(`marketplace.professor.auctions.sort.${value}`),
    }));
  });

  readonly hasFilters = computed(
    () =>
      this.statusFilter() !== 'ALL' ||
      this.modeFilter() !== 'ALL' ||
      this.searchQuery().trim() !== '',
  );

  /** How many filters of the filters popover (not the search) are away from "all". */
  readonly activeFiltersCount = computed(
    () => Number(this.statusFilter() !== 'ALL') + Number(this.modeFilter() !== 'ALL'),
  );

  /** The auctions of the page the server answered. */
  readonly pageItems = computed((): AuctionCardView[] => {
    this.i18n.lang();
    return (this.loaded()?.content ?? []).map(auction =>
      toAuctionCardView(this.i18n, this.format, auction),
    );
  });

  /** The page and filters of the last poll. A user query, command or retry starts a new baseline. */
  private readonly listQuery = computed(() =>
    JSON.stringify([this.filtersKey(), this.requestedPage()]),
  );
  private polledQuery: string | null = null;

  /**
   * What a background read may change in a card or row: its best bid and its status. Compared by
   * auction, so another page, filter or sort never flashes; a command's own result does not either.
   */
  protected readonly changeFlash = createMarketChangeFlash<string>({
    scope: this.listQuery,
    fromBackground: () => {
      const polled = this.polledQuery === this.listQuery();
      this.polledQuery = null;
      return polled;
    },
    snapshot: () => {
      if (this.list.status() !== 'resolved') return null;
      const values = new Map<string, FlashValue>();
      for (const auction of untracked(this.pageItems)) {
        values.set(`${auction.id}:bid`, auction.bidAmount ?? auction.bidText);
        values.set(`${auction.id}:status`, auction.status);
      }
      return values;
    },
  });

  constructor() {
    clampToLastPage(
      this.requestedPage,
      () => (this.list.hasValue() ? this.list.value()?.page.totalElements : undefined),
      () => this.pageSize(),
    );

    // Auctions get bids, open on schedule and end while the professor looks at the list: it and
    // its totals are read again in the background. A tick is skipped while a read runs, while a
    // command runs or while a dialog about one auction is open, so the list never shifts under it.
    pollEvery(() => this.reloadInBackground(), {
      intervalMs: AUCTION_LIST_POLL_MS,
      isBusy: () =>
        this.target() !== null ||
        this.busyId() !== null ||
        [this.list, ...this.statusTotalRequests, ...this.modeTotals].some(r => r.isLoading()),
    });
  }

  readonly countLabel = computed(() => {
    this.i18n.lang();
    const count = this.total();
    return count === 1
      ? this.i18n.t('marketplace.professor.auctions.countOne')
      : this.i18n.t('marketplace.professor.auctions.countMany', { count });
  });

  readonly createLink = computed(() => this.link(this.courseId(), 'auctions', 'new'));

  // Actions --------------------------------------------------------------------------------------

  /** The auction an open dialog is about. */
  readonly target = signal<AuctionCardView | null>(null);
  readonly busyId = signal<string | null>(null);
  readonly openNowOpen = signal(false);
  readonly cancelOpen = signal(false);
  readonly discardOpen = signal(false);
  readonly scheduleOpen = signal(false);
  /** Opening typed in the schedule dialog (`yyyy-MM-ddTHH:mm`). */
  readonly scheduleAt = signal('');
  private readonly scheduleTried = signal(false);
  /** Why the last schedule attempt failed; the dialog stays open with the chosen date. */
  readonly scheduleFailure = signal<string | null>(null);

  readonly scheduleError = computed(() => {
    this.i18n.lang();
    return this.scheduleTried() && !this.scheduleAt()
      ? this.i18n.t('marketplace.professor.auctions.modals.scheduleRequired')
      : '';
  });

  /** Earliest opening the dialog offers: now in local time, to the minute, read on each open. */
  readonly minStart = linkedSignal({
    source: this.scheduleOpen,
    computation: () => localDateTimeValue(new Date()),
  });
  protected readonly scheduleMinuteStep = SCHEDULE_MINUTE_STEP;

  /**
   * Opening the dialog suggests: today, `SCHEDULE_LEAD_MINUTES` ahead and on the next time option,
   * never before `minStart`. The professor only moves what differs.
   */
  private suggestedScheduleAt(): string {
    const lead = new Date(Date.now() + SCHEDULE_LEAD_MINUTES * 60_000);
    const suggested = nowDateTimeValue(lead, SCHEDULE_MINUTE_STEP);
    const min = this.minStart();
    return suggested < min ? min : suggested;
  }

  detailLink(id: string): readonly unknown[] {
    return this.link(this.courseId(), 'auctions', id);
  }

  setPageSize(size: number): void {
    // The page goes back to the first one by itself: the page size is part of its source.
    this.pageSize.set(size);
  }

  onViewChange(mode: ViewMode): void {
    this.view.set(mode);
    persistViewMode(VIEW_KEY, mode);
  }

  onSortChange(value: string): void {
    const sort = SORTS.find(candidate => candidate === value);
    if (sort) this.sort.set(sort);
  }

  clearFilters(): void {
    this.clearPanelFilters();
    this.searchQuery.set('');
  }

  /** Resets the filters of the popover and leaves the search as it is. */
  clearPanelFilters(): void {
    this.statusFilter.set('ALL');
    this.modeFilter.set('ALL');
  }

  /** Reads the list and its totals again after something the professor did (a command, a retry). */
  reloadAll(): void {
    this.polledQuery = null;
    this.reloadLists();
  }

  /** One tick of the poll: what it changes was done by someone else and flashes. */
  private reloadInBackground(): void {
    this.polledQuery = this.listQuery();
    this.reloadLists();
  }

  private reloadLists(): void {
    this.list.reload();
    this.statusTotalRequests.forEach(total => total.reload());
    this.modeTotals.forEach(total => total.reload());
  }

  onAction(auction: AuctionCardView, action: AuctionAction): void {
    if (this.readOnly() || this.busyId() !== null) return;
    this.target.set(auction);
    switch (action) {
      case 'openNow':
        this.openNowOpen.set(true);
        break;
      case 'schedule':
        this.scheduleTried.set(false);
        this.scheduleFailure.set(null);
        this.scheduleOpen.set(true);
        // Read after opening, so `minStart` is already the one of this open.
        this.scheduleAt.set(this.suggestedScheduleAt());
        break;
      case 'cancel':
        this.cancelOpen.set(true);
        break;
      case 'discard':
        this.discardOpen.set(true);
        break;
      case 'edit':
        this.target.set(null);
        void this.router.navigate([...this.detailLink(auction.id), 'edit']);
        break;
    }
  }

  confirmOpenNow(): void {
    this.run(
      (course, auction) =>
        this.versioned(course, auction, version =>
          this.service.openNow(course, auction.id, { version }),
        ),
      () => this.i18n.t('marketplace.professor.auctions.toasts.opened'),
    );
  }

  /** Cancels a scheduled or open auction, or discards a draft (the same command). */
  confirmCancel(): void {
    const draft = this.target()?.status === 'DRAFT';
    this.run(
      (course, auction) =>
        this.versioned(course, auction, version =>
          this.service.cancel(course, auction.id, { version }),
        ),
      () =>
        this.i18n.t(
          draft
            ? 'marketplace.professor.auctions.toasts.discarded'
            : 'marketplace.professor.auctions.toasts.cancelled',
        ),
    );
  }

  confirmSchedule(): void {
    this.scheduleTried.set(true);
    const at = this.scheduleAt();
    if (!at) return;
    const start = toAuctionStart(at);
    this.scheduleFailure.set(null);
    this.run(
      (course, auction) =>
        this.versioned(course, auction, version =>
          this.service.schedule(course, auction.id, { scheduledStartAt: start, version }),
        ),
      () =>
        this.i18n.t('marketplace.professor.auctions.toasts.scheduled', {
          date: formatAuctionDateTime(start, this.format),
        }),
      () => this.scheduleOpen.set(false),
      message => this.scheduleFailure.set(message),
    );
  }

  /** The list copy may lack the version: it is read from `GET /{id}` first, never guessed. */
  private versioned(
    course: string,
    auction: AuctionCardView,
    command: (version: number) => Observable<AuctionResponse>,
  ): Observable<AuctionResponse> {
    return this.service.versionOf(course, auction.id, auction.version).pipe(switchMap(command));
  }

  /**
   * Sends one command for the target auction, then says what happened and reads every list again.
   * `done` runs after a success; a failure goes to `failed` when given (a dialog that keeps what was
   * typed), otherwise `done` runs too and the failure is a toast.
   */
  private run(
    command: (course: string, auction: AuctionCardView) => Observable<AuctionResponse>,
    success: () => string,
    done: () => void = () => undefined,
    failed?: (message: string) => void,
  ): void {
    const auction = this.target();
    if (!auction || this.readOnly() || this.busyId() !== null) return;
    this.busyId.set(auction.id);
    command(this.courseId(), auction).subscribe({
      next: updated => {
        if (updated.status === 'OPEN' || updated.status === 'SCHEDULED')
          this.celebration.play(auction.id);
        this.busyId.set(null);
        this.target.set(null);
        done();
        this.toast.success(success());
        this.reloadAll();
      },
      error: (error: unknown) => {
        this.busyId.set(null);
        const message = marketErrorMessage(
          this.i18n,
          error,
          this.i18n.t('marketplace.professor.auctions.toasts.error'),
        );
        if (failed) {
          failed(message);
          return;
        }
        done();
        this.toast.error(message);
      },
    });
  }
}
