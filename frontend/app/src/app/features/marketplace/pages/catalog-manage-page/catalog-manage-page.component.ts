import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericInput,
  GenericItemIcon,
  GenericPagination,
  GenericSearchField,
  GenericSkeleton,
  GenericViewToggle,
  type GenericFilterChipOption,
  ViewMode,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { CourseGoalsManageService } from '../../data-access/course-goals-manage.service';
import {
  CatalogManageService,
  ManageCatalogSort,
  ManageCatalogStatus,
  mapOffer,
} from '../../data-access/catalog-manage.service';
import { clampToLastPage, debouncedTerm, lastLoaded } from '../../data-access/catalog-paging';
import { PAGE_SIZE_OPTIONS, persistedViewPageSize } from '../../../../core/pagination';
import { togglePayload } from '../../data-access/catalog-manage-update';
import { MAX_AI_CREDITS_PACKAGES, aiCreditsPackagesOf } from '../../data-access/ai-credits-reserve';
import {
  AiCreditsPackagesNeeded,
  AiCreditsPublishError,
  AiCreditsPublishService,
  aiCreditsReserveMessage,
} from '../../data-access/ai-credits-publish.service';
import { CourseCatalogManageOffer, ItemType } from '../../data-access/catalog-manage.models';
import { CatalogOfferComponent } from '../../ui/catalog-offer/catalog-offer.component';
import { toCatalogOfferView } from '../../ui/catalog-offer/catalog-offer-view';
import { isMarketForbidden, marketErrorMessage } from '../../data-access/market-api-error';
import { OfferPublicationState, publicationState } from '../../data-access/offer-publication';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { ManageMarketFilterComponent } from '../../ui/manage-market-filter/manage-market-filter.component';
import {
  MarketOverviewComponent,
  MarketOverviewGoal,
} from '../../ui/market-overview/market-overview.component';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import { ManageMarketNavComponent } from '../manage-market-nav/manage-market-nav.component';
import { ManageEditorDrawerComponent } from '../../ui/manage-editor-drawer/manage-editor-drawer.component';

import { injectManageMarketLink } from '../../data-access/manage-market-link';

const CLOCK_TICK_MS = 30_000;
const WEEK_DAYS = 7;

/** `yyyy-MM-dd` of a date, in local time: the day the professor sees on the calendar. */
function dayOf(date: Date): string {
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${date.getFullYear()}-${month}-${day}`;
}

/** The last seven days up to today, as the days the sales summary is asked for. */
function lastWeek(today: Date): { from: string; to: string } {
  const from = new Date(today);
  from.setDate(from.getDate() - WEEK_DAYS);
  return { from: dayOf(from), to: dayOf(today) };
}
const VIEW_KEY = 'tpi.view.marketplace';

const CATEGORY_IDS = [
  'all',
  'SHIELD',
  'BOOST_XP',
  'BOOST_COINS',
  'LIFE',
  'AI_CREDITS',
  'ROBOT_SKIN',
] as const;

/** Status filter values: `ALL` or a publication state. */
const STATUS_VALUES = ['ALL', 'ACTIVE', 'INACTIVE', 'EXPIRED'] as const;

/** Orders of the store, as in the prototype; `recent` (newest first) is the default. */
const SORT_VALUES = ['recent', 'sold', 'priceAsc', 'priceDesc', 'name'] as const;
export type CatalogManageSort = (typeof SORT_VALUES)[number];

function isSort(value: string): value is CatalogManageSort {
  return (SORT_VALUES as readonly string[]).includes(value);
}

/** The order the server applies for each sort of the select. */
const SORT_PARAM: Record<CatalogManageSort, ManageCatalogSort> = {
  recent: 'recent',
  sold: 'sold',
  priceAsc: 'price_asc',
  priceDesc: 'price_desc',
  name: 'name',
};

/** The item type a category value names; `undefined` for `all`. */
function itemTypeOf(category: string): ItemType | undefined {
  return category === 'SHIELD' ||
    category === 'BOOST_XP' ||
    category === 'BOOST_COINS' ||
    category === 'LIFE' ||
    category === 'AI_CREDITS' ||
    category === 'ROBOT_SKIN'
    ? category
    : undefined;
}

/** The publication state a status value names; `undefined` for `ALL`, which sends no filter. */
function statusOf(value: string): ManageCatalogStatus | undefined {
  return value === 'ALL' ? undefined : STATUS_VALUES.find(status => status === value);
}

/**
 * Tienda section of the professor market: the market header, type and status filters in the side
 * column (each option with its count), and a toolbar with search, result count, order, view and
 * "Publicar ítem" over the offers as cards or rows, eight per page. The server filters, orders and
 * pages; each option count is a page-of-one request. Each offer can be paused or
 * activated right from its card. The catalog totals live in Análisis. `courseId` is bound from the route
 * (see `marketplace.routes.ts`). A read-only professor or an archived cohort
 * gets the same catalog without publishing, editing or toggling.
 */
@Component({
  selector: 'app-catalog-manage-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    ErrorStateComponent,
    GenericButton,
    GenericButtonStyle,
    GenericConfirmModal,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericInput,
    GenericItemIcon,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    GenericViewToggle,
    RouterLink,
    TPipe,
    CatalogOfferComponent,
    CourseClosedNoticeComponent,
    ManageEditorDrawerComponent,
    ManageForbiddenStateComponent,
    ManageMarketFilterComponent,
    ManageMarketFrameComponent,
    ManageMarketNavComponent,
    MarketOverviewComponent,
  ],
  template: `
    @if (forbidden()) {
      <app-manage-forbidden-state />
    } @else {
      <section class="page">
        <app-manage-market-nav [courseId]="courseId()" section="store" />

        @if (courseClosed()) {
          <app-course-closed-notice audience="professor" />
        } @else if (professorReadOnly()) {
          <generic-callout tone="info" [live]="false">
            <p>{{ 'marketplace.manage.readOnlySubtitle' | t }}</p>
          </generic-callout>
        } @else if (contextFailed()) {
          <!-- Without the course the page cannot tell what the user may do, so it offers no action. -->
          <generic-callout
            class="course-failed"
            tone="danger"
            [title]="'marketplace.manage.cohortFailedTitle' | t"
          >
            <p>{{ 'marketplace.manage.cohortFailedStore' | t }}</p>
            <generic-button variant="ghost" size="sm" (click)="retryContext()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        }

        @if (!errorMessage()) {
          <app-market-overview
            [published]="publishedTotal()"
            [paused]="pausedTotal()"
            [purchases]="weeklyOrders()"
            [purchaseCoins]="weeklyCoins()"
            [goal]="overviewGoal()"
          />
        }

        @if (loadingFirstTime()) {
          <div aria-busy="true">
            <div class="offers" aria-hidden="true" [attr.data-view]="view()">
              @for (placeholder of loadingPlaceholders(); track placeholder) {
                @if (view() === 'list') {
                  <generic-skeleton variant="text" [lines]="2" />
                } @else {
                  <generic-skeleton variant="card" />
                }
              }
            </div>
          </div>
          <p class="tpi-sr-only" role="status">{{ 'marketplace.manage.loadingOffers' | t }}</p>
        } @else if (errorMessage(); as message) {
          <app-error-state
            [title]="'marketplace.manage.loadFailedTitle' | t"
            [description]="message"
            [retryLabel]="'marketplace.manage.retry' | t"
            (retry)="catalog.reload()"
          />
        } @else if (catalogEmpty()) {
          <generic-empty-state
            [title]="'marketplace.manage.emptyTitle' | t"
            [description]="'marketplace.manage.emptyDescription' | t"
          >
            <generic-item-icon icon kind="chest" [size]="56" />
            @if (!readOnly()) {
              <div action class="start">
                <a genericButton variant="primary" size="sm" [routerLink]="publishLink()">
                  <generic-icon name="plus" [size]="18" />
                  {{ 'marketplace.manage.publishFirst' | t }}
                </a>
                <p class="start-label">{{ 'marketplace.manage.emptyStartWith' | t }}</p>
                <ul class="start-types">
                  @for (type of startTypes(); track type.id) {
                    <li>
                      <a genericButton variant="secondary" size="sm" [routerLink]="type.link">
                        {{ type.label }}
                      </a>
                    </li>
                  }
                </ul>
              </div>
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
              [label]="'marketplace.manage.searchLabel' | t"
              [clearLabel]="'marketplace.manage.clearSearch' | t"
              [placeholder]="'marketplace.manage.searchPlaceholder' | t"
              [(value)]="searchQuery"
            />

            <ng-container filters>
              <app-manage-market-filter
                [label]="'marketplace.professor.store.typeLabel' | t"
                [options]="typeOptions()"
                [value]="selectedCategory()"
                (valueChange)="selectedCategory.set($event)"
              />
              <app-manage-market-filter
                [label]="'marketplace.professor.store.statusLabel' | t"
                [options]="statusOptions()"
                [value]="statusFilter()"
                (valueChange)="statusFilter.set($event)"
              />
              <app-manage-market-filter
                [label]="'marketplace.professor.store.sortGroupLabel' | t"
                [options]="sortOptions()"
                [value]="sort()"
                (valueChange)="onSortChange($event)"
              />
            </ng-container>

            <ng-container toolbar>
              <p class="count" role="status">{{ resultsStatus() }}</p>
              <generic-view-toggle
                class="view-toggle"
                size="control"
                [groupLabel]="'marketplace.manage.viewLabel' | t"
                [cardsLabel]="'marketplace.catalog.store.viewCards' | t"
                [cardsTitle]="'marketplace.catalog.store.viewCardsTitle' | t"
                [listLabel]="'marketplace.catalog.store.viewList' | t"
                [listTitle]="'marketplace.catalog.store.viewListTitle' | t"
                [mode]="view()"
                (modeChange)="onViewChange($event)"
              />
              @if (!readOnly()) {
                <a genericButton variant="primary" [routerLink]="publishLink()">
                  <generic-icon name="plus" [size]="18" />
                  {{ 'marketplace.professor.store.publish' | t }}
                </a>
              }
            </ng-container>

            @if (finishPrompt(); as prompt) {
              <generic-callout
                class="finish-prompt"
                tone="info"
                [title]="'marketplace.manage.aiCreditsPublish.finishTitle' | t"
              >
                <p>
                  {{ 'marketplace.manage.aiCreditsPublish.finishHint' | t: { name: prompt.name } }}
                </p>
                <generic-input
                  [label]="'marketplace.offerForm.packagesLabel' | t"
                  type="text"
                  inputmode="numeric"
                  [required]="true"
                  [value]="finishPackages()"
                  (valueChange)="finishPackages.set($event)"
                  [error]="finishPackagesError()"
                />
                <div class="finish-actions">
                  <generic-button variant="primary" size="sm" (click)="confirmFinishPackages()">
                    {{ 'marketplace.manage.aiCreditsPublish.finishConfirm' | t }}
                  </generic-button>
                  <generic-button variant="ghost" size="sm" (click)="finishPrompt.set(null)">
                    {{ 'marketplace.manage.cancel' | t }}
                  </generic-button>
                </div>
              </generic-callout>
            }

            @if (offers().length === 0) {
              <generic-empty-state
                [title]="'marketplace.manage.noMatch' | t"
                [description]="'marketplace.professor.store.noMatchHint' | t"
              >
                <generic-button action variant="ghost" size="sm" (click)="clearFilters()">
                  {{ 'common.actions.clearFilters' | t }}
                </generic-button>
              </generic-empty-state>
            } @else {
              <div class="offers" role="list" [attr.data-view]="view()">
                @for (offer of pageOffers(); track offer.id) {
                  <app-catalog-offer
                    role="listitem"
                    [offer]="offer"
                    [view]="view()"
                    [readOnly]="readOnly()"
                    [busy]="toggling().has(offer.id)"
                    (toggleActive)="toggleOffer($event)"
                    (finishPublish)="finishPublish($event)"
                    (edit)="editOffer($event)"
                  />
                }
              </div>
            }

            @if (total() > 0) {
              <div class="pager">
                <generic-pagination
                  appAnnouncePagination
                  [noun]="'marketplace.manage.noun' | t"
                  [total]="total()"
                  [pageSize]="pageSize()"
                  [pageSizeOptions]="pageSizeOptions()"
                  allowCustomPageSize
                  [page]="page()"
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

      @if (pauseCandidate(); as offer) {
        <generic-confirm-modal
          [open]="true"
          [title]="'marketplace.manage.pauseConfirm.title' | t: { name: offer.customName }"
          [message]="'marketplace.manage.pauseConfirm.message' | t"
          [confirmLabel]="'marketplace.manage.pauseConfirm.confirm' | t"
          [cancelLabel]="'marketplace.manage.cancel' | t"
          (confirmed)="confirmPause()"
          (cancelled)="dismissPause()"
        />
      }
    }

    <!-- Publishing and editing an offer open over the catalog: the child routes render here. The
         outlet is always present so the route can activate; the panel shows only while one does. -->
    <app-manage-editor-drawer
      [courseId]="courseId()"
      [closeLink]="publishCloseLink()"
      (closed)="onEditorDeactivate()"
    />
  `,
  styleUrl: './catalog-manage-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CatalogManagePageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly manageService = inject(CatalogManageService);
  private readonly aiPublish = inject(AiCreditsPublishService);
  private readonly router = inject(Router);
  private readonly permissions = inject(PermissionsService);
  private readonly toast = inject(ToastService);
  private readonly context = inject(CourseMarketContextService);
  private readonly goalsService = inject(CourseGoalsManageService);

  protected readonly publishCloseLink = computed(() => this.link(this.courseId()));

  protected onEditorDeactivate(): void {
    // The catalog stays mounted under the panel: what was published or edited shows up now.
    this.catalog.reload();
    this.statusTotals.forEach(total => total.reload());
    this.typeTotals.forEach(total => total.reload());
    this.publishedResource.reload();
    this.pausedResource.reload();
    this.weekSales.reload();
  }

  /** Route param `:courseId` bound via `withComponentInputBinding`. */
  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();

  /** Courses archived the course: the catalog stays visible but is read-only. */
  readonly courseClosed = this.context.courseClosed(() => this.courseId());

  /** Fails closed: nothing can be changed until the cohort context says so. */
  private readonly canMutate = this.context.canMutate(() => this.courseId());

  /** The course lookup failed: the page cannot say what the user may do, so it says so. */
  protected readonly contextFailed = this.context.courseFailed(() => this.courseId());

  protected retryContext(): void {
    this.context.retryCourse(this.courseId());
  }

  /** The professor holds read-only access to this cohort. */
  protected readonly professorReadOnly = this.context.professorReadOnly(() => this.courseId());

  /**
   * Nobody publishes, edits or toggles here: an archived cohort, a read-only
   * professor, or a cohort context that has not resolved (yet).
   */
  readonly readOnly = computed(() => !this.canMutate());

  readonly canEdit = computed(() => this.permissions.can('editCourseCatalog'));

  /** The course whose catalog is read; none without the permission, so nothing is requested. */
  private readonly editableCourseId = computed(() =>
    this.canEdit() ? this.courseId() : undefined,
  );

  /** One server page: it filters, orders and pages. */
  readonly catalog = this.manageService.catalogPageResource({
    courseId: this.editableCourseId,
    itemType: () => itemTypeOf(this.selectedCategory()),
    status: () => statusOf(this.statusFilter()),
    q: () => this.appliedSearch(),
    sort: () => SORT_PARAM[this.sort()],
    page: () => this.requestedPage(),
    size: () => this.pageSize(),
  });

  /** The last page that arrived, kept while the next one loads so the list does not flicker. */
  private readonly loaded = lastLoaded(this.catalog, this.courseId);

  /** Offers of the page shown, empty while nothing arrived or the request failed. */
  readonly offers = computed(() => (this.loaded()?.content ?? []).map(mapOffer));

  /** Offers the filters leave across all pages, as the server counts them. */
  readonly total = computed(() => this.loaded()?.page.totalElements ?? 0);

  /** Whole page renders the forbidden state instead of its content when true. */
  readonly forbidden = computed(() => !this.canEdit() || isMarketForbidden(this.catalog.error()));

  /** Spinner only before the first answer: a reload keeps the page in place. */
  readonly loadingFirstTime = computed(() => this.catalog.isLoading() && !this.loaded());

  /** The course has no offers at all: none and no filter to blame. */
  protected readonly catalogEmpty = computed(() => this.total() === 0 && !this.hasFilters());

  readonly errorMessage = computed(() => {
    const error = this.catalog.error();
    if (!error || isMarketForbidden(error)) return undefined;
    this.i18n.lang();
    return marketErrorMessage(
      this.i18n,
      error,
      this.i18n.t('marketplace.manage.loadCatalogFallback'),
    );
  });

  /**
   * Clock the publication states are resolved against. It ticks so an offer
   * whose deadline passes while the page is open turns "Vencida" without a reload.
   */
  readonly now = signal(new Date());

  constructor() {
    clampToLastPage(
      this.requestedPage,
      () => (this.catalog.hasValue() ? this.catalog.value().page.totalElements : undefined),
      () => this.pageSize(),
    );
    // The reloaded catalog is what proves a toggle took effect: only then are its offers free again.
    effect(() => {
      if (!this.catalog.isLoading() && untracked(() => this.awaitingReload().size > 0)) {
        untracked(() => this.awaitingReload.set(new Set()));
      }
    });
    const timer = setInterval(() => this.now.set(new Date()), CLOCK_TICK_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  private stateOf(offer: CourseCatalogManageOffer): OfferPublicationState {
    return publicationState(offer, this.now());
  }

  /** Offers on sale and offers paused, whatever the filters say: they feed the overview strip. */
  private readonly publishedResource = this.manageService.catalogTotalResource({
    courseId: this.editableCourseId,
    status: () => 'ACTIVE',
  });
  private readonly pausedResource = this.manageService.catalogTotalResource({
    courseId: this.editableCourseId,
    status: () => 'INACTIVE',
  });
  /** What the store sold in the last seven days. */
  private readonly weekSales = this.manageService.salesSummaryResource(() => {
    const courseId = this.editableCourseId();
    return courseId ? { courseId, ...lastWeek(new Date()) } : undefined;
  });
  /** The goal that is open now, if any: one page of one. */
  private readonly openGoals = this.goalsService.list(
    this.editableCourseId,
    () => 'OPEN',
    () => 0,
    () => 1,
  );

  protected readonly publishedTotal = computed(() =>
    this.publishedResource.hasValue() ? this.publishedResource.value().page.totalElements : null,
  );
  protected readonly pausedTotal = computed(() =>
    this.pausedResource.hasValue() ? this.pausedResource.value().page.totalElements : null,
  );
  protected readonly weeklyOrders = computed(() =>
    this.weekSales.hasValue() ? this.weekSales.value().confirmedOrders : null,
  );
  protected readonly weeklyCoins = computed(() =>
    this.weekSales.hasValue() ? this.weekSales.value().totalCoinsSpent : null,
  );
  protected readonly overviewGoal = computed((): MarketOverviewGoal | null | undefined => {
    if (!this.openGoals.hasValue()) return undefined;
    const goal = this.openGoals.value().content[0];
    return goal
      ? {
          percent: goal.progressPercent,
          confirmed: goal.confirmedAmount,
          target: goal.targetAmount,
        }
      : null;
  });

  /** Offers of each type whatever the other filters say: a page-of-one request per option. */
  private readonly typeTotals = CATEGORY_IDS.map(value =>
    this.manageService.catalogTotalResource({
      courseId: this.editableCourseId,
      itemType: () => itemTypeOf(value),
    }),
  );

  /** Offers of each status in the chosen type. */
  private readonly statusTotals = STATUS_VALUES.map(value =>
    this.manageService.catalogTotalResource({
      courseId: this.editableCourseId,
      itemType: () => itemTypeOf(this.selectedCategory()),
      status: () => value,
    }),
  );
  /** Kept while the counts of another type load, so the options do not flash to zero. */
  private readonly statusCounts = this.statusTotals.map(total => lastLoaded(total, this.courseId));

  /**
   * Type filter, each option with how many offers of that type the catalog holds. AI credits only
   * show once the course has one (or the filter is on): Mercado sells them behind a flag.
   */
  readonly typeOptions = computed((): GenericFilterChipOption[] => {
    this.i18n.lang();
    return CATEGORY_IDS.flatMap((value, index) => {
      const total = this.typeTotals[index];
      const count = total.hasValue() ? total.value().page.totalElements : 0;
      const sellsOnDemand = value === 'AI_CREDITS' || value === 'ROBOT_SKIN';
      if (sellsOnDemand && count === 0 && this.selectedCategory() !== value) return [];
      return [{ value, label: this.i18n.t(`marketplace.professor.store.type.${value}`), count }];
    });
  });

  readonly sortOptions = computed((): GenericFilterChipOption[] => {
    this.i18n.lang();
    return SORT_VALUES.map(value => ({
      value,
      label: this.i18n.t(`marketplace.professor.store.sort.${value}`),
    }));
  });
  /** The shared options of the active view; the size goes back to its default when the view changes. */
  readonly pageSizeOptions = computed(() =>
    this.view() === 'list' ? PAGE_SIZE_OPTIONS.list : PAGE_SIZE_OPTIONS.cards,
  );
  readonly pageSize = persistedViewPageSize(() => this.view());

  /** One skeleton per offer of the first page, shaped like the view, while the catalog loads. */
  protected readonly loadingPlaceholders = computed(() =>
    Array.from({ length: this.pageSize() }, (_, index) => index),
  );

  readonly selectedCategory = signal<string>('all');
  readonly searchQuery = signal<string>('');
  /** The search term the server was asked for: the typed one, once the person stops typing. */
  private readonly appliedSearch = debouncedTerm(() => this.searchQuery());
  /** `ALL` or a publication state; a plain string because the segmented control binds one. */
  readonly statusFilter = signal<string>('ALL');
  /** Cards by default; the choice is remembered for the next visit. */
  readonly view = signal<ViewMode>(readPersistedViewMode(VIEW_KEY, 'cards'));
  readonly sort = signal<CatalogManageSort>('recent');

  readonly hasFilters = computed(
    () =>
      this.selectedCategory() !== 'all' ||
      this.statusFilter() !== 'ALL' ||
      this.searchQuery().trim() !== '',
  );

  /** How many filters of the filters popover (not the search) are away from "all". */
  readonly activeFiltersCount = computed(
    () => Number(this.selectedCategory() !== 'all') + Number(this.statusFilter() !== 'ALL'),
  );

  readonly publishLink = computed(() => this.link(this.courseId(), 'publish'));

  /** The four things the empty store can start with, each one's own publish screen. */
  protected readonly startTypes = computed(() => {
    this.i18n.lang();
    const courseId = this.courseId();
    return [
      { id: 'item', label: this.i18n.t('marketplace.manage.startItem'), link: this.publishLink() },
      {
        id: 'chest',
        label: this.i18n.t('marketplace.manage.startChest'),
        link: this.link(courseId, 'publish', 'chest'),
      },
      {
        id: 'auction',
        label: this.i18n.t('marketplace.manage.startAuction'),
        link: this.link(courseId, 'publish', 'auction'),
      },
      {
        id: 'goal',
        label: this.i18n.t('marketplace.manage.startGoal'),
        link: this.link(courseId, 'publish', 'goal'),
      },
    ];
  });

  /** Status filter with how many offers of the chosen type each one holds. */
  readonly statusOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    return STATUS_VALUES.map((value, index) => ({
      value,
      label: this.i18n.t(`marketplace.manage.status.${value}`),
      count: this.statusCounts[index]()?.page.totalElements ?? 0,
    }));
  });

  /**
   * Page the user asked for: the first one again whenever a filter, the search, the order, the
   * view or the page size changes.
   */
  readonly requestedPage = linkedSignal<string, number>({
    source: () =>
      `${this.courseId()}|${this.selectedCategory()}|${this.statusFilter()}|${this.appliedSearch()}|${this.sort()}|${this.view()}|${this.pageSize()}`,
    computation: () => 0,
  });

  /** The page shown; it is pulled back to the last one when the server reports fewer offers. */
  readonly page = computed(() => this.requestedPage());

  readonly pageOffers = computed(() => {
    this.i18n.lang();
    const expiry = { format: this.regionalFormat, now: this.now() };
    return this.offers().map(offer =>
      toCatalogOfferView(this.i18n, offer, this.stateOf(offer), expiry),
    );
  });

  /** One polite line for assistive technology: how many offers the filters leave. */
  readonly resultsStatus = computed(() => {
    this.i18n.lang();
    const count = this.total();
    return count === 1
      ? this.i18n.t('marketplace.manage.countOne')
      : this.i18n.t('marketplace.manage.countMany', { count });
  });

  /** Offers whose pause/activate request is in flight. */
  private readonly inFlight = signal<ReadonlySet<number>>(new Set());

  /** Offers whose request succeeded but whose reloaded catalog has not arrived yet. */
  private readonly awaitingReload = signal<ReadonlySet<number>>(new Set());

  /** Offers that must not be toggled again: `offers()` may still hold their pre-change value. */
  readonly toggling = computed(() => new Set([...this.inFlight(), ...this.awaitingReload()]));

  goToPublish(): void {
    if (this.readOnly()) {
      return;
    }
    void this.router.navigate(this.link(this.courseId(), 'publish'));
  }

  setPageSize(size: number): void {
    // The page goes back to the first one by itself: the size is part of its source.
    this.pageSize.set(size);
  }

  onViewChange(mode: ViewMode): void {
    this.view.set(mode);
    persistViewMode(VIEW_KEY, mode);
  }

  onSortChange(value: string): void {
    if (isSort(value)) {
      this.sort.set(value);
    }
  }

  editOffer(offerId: number): void {
    if (this.readOnly() || this.isFixedOffer(offerId)) {
      return;
    }
    void this.router.navigate(this.link(this.courseId(), 'edit', offerId));
  }

  /** A robot skin is set by the platform: the professor cannot edit, reprice or pause it. */
  private isFixedOffer(offerId: number): boolean {
    return this.offers().find(candidate => candidate.id === offerId)?.itemType === 'ROBOT_SKIN';
  }

  /** The offer waiting for the pause confirmation, with the name the dialog shows. */
  readonly pauseCandidate = signal<{ id: number; customName: string } | null>(null);

  /**
   * Activating restores the offer right away; pausing takes it out of the students' view,
   * so it asks for confirmation first (sheet row 70).
   */
  toggleOffer(offerId: number): void {
    const offer = this.offers().find(candidate => candidate.id === offerId);
    if (!offer || this.readOnly() || this.isFixedOffer(offerId) || this.toggling().has(offerId)) {
      return;
    }
    if (offer.active) {
      this.pauseCandidate.set({ id: offer.id, customName: offer.customName });
      return;
    }
    // Only an offer with no linked quota needs the resume flow (pools lookup, maybe a new
    // reserve); one that already has its pool is a plain toggle, as before.
    if (offer.configuration.itemType === 'AI_CREDITS' && !offer.capacityPoolId) {
      this.finishPublish(offerId);
      return;
    }
    this.applyToggle(offerId);
  }

  confirmPause(): void {
    const offer = this.pauseCandidate();
    this.pauseCandidate.set(null);
    if (offer) {
      this.applyToggle(offer.id);
    }
  }

  dismissPause(): void {
    this.pauseCandidate.set(null);
  }

  /** Pauses or activates an offer in place, then reloads the catalog and says what happened. */
  private applyToggle(offerId: number): void {
    const offer = this.offers().find(candidate => candidate.id === offerId);
    if (!offer || this.readOnly() || this.toggling().has(offerId)) {
      return;
    }
    const active = !offer.active;
    this.setToggling(offerId, true);
    this.manageService.update(this.courseId(), offerId, togglePayload(offer, active)).subscribe({
      next: () => {
        this.awaitingReload.update(current => new Set(current).add(offerId));
        this.setToggling(offerId, false);
        this.catalog.reload();
        this.statusTotals.forEach(total => total.reload());
        this.publishedResource.reload();
        this.pausedResource.reload();
        if (active) {
          this.toast.success(
            this.i18n.t('marketplace.manage.backInStore', { name: offer.customName }),
          );
        } else {
          this.toast.info(
            this.i18n.t('marketplace.manage.removedFromStore', { name: offer.customName }),
          );
        }
      },
      error: (error: unknown) => {
        this.setToggling(offerId, false);
        this.toast.error(
          marketErrorMessage(this.i18n, error, this.i18n.t('marketplace.manage.toggleFallback')),
        );
      },
    });
  }

  /** The paused AI credits offer whose packages must be typed again: this browser lost them. */
  readonly finishPrompt = signal<{
    readonly offer: CourseCatalogManageOffer;
    readonly name: string;
  } | null>(null);
  readonly finishPackages = signal('');
  private readonly finishPackagesChecked = signal(false);

  readonly finishPackagesError = computed(() => {
    this.i18n.lang();
    return this.finishPackagesChecked() && aiCreditsPackagesOf(this.finishPackages()) === null
      ? this.i18n.t('marketplace.offerForm.error.packagesInvalid', { max: MAX_AI_CREDITS_PACKAGES })
      : '';
  });

  /**
   * "Terminar de publicar": asks LLM for the quotas of the course first, so a quota that exists is
   * never reserved twice, and then activates the offer. The packages come from this browser; when
   * they are lost and a quota must be reserved, the professor types them.
   */
  finishPublish(offerId: number): void {
    const offer = this.offers().find(candidate => candidate.id === offerId);
    if (!offer || this.readOnly() || this.toggling().has(offerId)) {
      return;
    }
    this.runFinish(offer, this.aiPublish.rememberedPackages(this.courseId(), offerId));
  }

  confirmFinishPackages(): void {
    const prompt = this.finishPrompt();
    const packages = aiCreditsPackagesOf(this.finishPackages());
    if (!prompt) return;
    this.finishPackagesChecked.set(true);
    if (packages === null) return;
    this.finishPrompt.set(null);
    this.runFinish(prompt.offer, packages);
  }

  private runFinish(offer: CourseCatalogManageOffer, packages: number | undefined): void {
    if (offer.configuration.itemType !== 'AI_CREDITS') return;
    this.setToggling(offer.id, true);
    this.aiPublish
      .resume(this.courseId(), {
        offerId: offer.id,
        packageCredits: offer.configuration.creditsQuantity,
        packages,
      })
      .subscribe({
        next: () => {
          this.awaitingReload.update(current => new Set(current).add(offer.id));
          this.setToggling(offer.id, false);
          this.catalog.reload();
          this.statusTotals.forEach(total => total.reload());
          this.publishedResource.reload();
          this.pausedResource.reload();
          this.toast.success(
            this.i18n.t('marketplace.manage.backInStore', { name: offer.customName }),
          );
        },
        error: (error: unknown) => {
          this.setToggling(offer.id, false);
          if (
            error instanceof AiCreditsPublishError &&
            error.cause instanceof AiCreditsPackagesNeeded
          ) {
            this.finishPackages.set('');
            this.finishPackagesChecked.set(false);
            this.finishPrompt.set({ offer, name: offer.customName });
            return;
          }
          const cause = error instanceof AiCreditsPublishError ? error.cause : error;
          const reserved = error instanceof AiCreditsPublishError && error.stage === 'reserve';
          this.toast.error(
            (reserved ? aiCreditsReserveMessage(this.i18n, cause) : '') ||
              marketErrorMessage(
                this.i18n,
                cause,
                this.i18n.t('marketplace.manage.publishFallback'),
              ),
          );
        },
      });
  }

  clearFilters(): void {
    this.clearPanelFilters();
    this.searchQuery.set('');
  }

  /** Resets the filters of the popover and leaves the search as it is. */
  clearPanelFilters(): void {
    this.selectedCategory.set('all');
    this.statusFilter.set('ALL');
  }

  private setToggling(offerId: number, inFlight: boolean): void {
    this.inFlight.update(current => {
      const next = new Set(current);
      if (inFlight) {
        next.add(offerId);
      } else {
        next.delete(offerId);
      }
      return next;
    });
  }
}
