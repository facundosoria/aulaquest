import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Signal,
  WritableSignal,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericCheckbox,
  GenericDropdown,
  GenericEmptyState,
  GenericMenuItem,
  GenericPagination,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSearchField,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { SEARCH_DEBOUNCE_MS, debouncedTerm } from '../../data-access/catalog-paging';
import {
  GoalBenefitType,
  GoalContributionMode,
} from '../../data-access/course-goals-manage.models';
import { GoalStatus, GoalSummary } from '../../data-access/course-goals-student.models';
import {
  CourseGoalsStudentService,
  StudentGoalsPageQuery,
} from '../../data-access/course-goals-student.service';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { StudentGoalTab } from '../../data-access/goal-student-display';
import { marketErrorMessage } from '../../data-access/market-api-error';
import { FitToWindowDirective } from '../../ui/fit-to-window/fit-to-window.directive';
import { GoalStudentCardComponent } from '../../ui/goal-student-card/goal-student-card.component';
import { MarketHeaderComponent } from '../market-header/market-header.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { pollEvery } from '../../../../core/utils/poll-every';
import { MARKET_LIST_POLL_MS, retainedResource } from '../../data-access/market-list-live-refresh';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { PAGE_SIZE_OPTIONS, persistedViewPageSize } from '../../../../core/pagination';

const VIEW_STORAGE_KEY = 'tpi.view.marketplace';
const FILTERS = 'marketplace.goals.student.filters';
/** Value of the benefit filter that keeps every goal. */
const ALL_BENEFITS = 'ALL';
const BENEFIT_VALUES: readonly (GoalBenefitType | typeof ALL_BENEFITS)[] = [
  ALL_BENEFITS,
  'ITEM',
  'EXTERNAL',
];
/** Value of the status filter that keeps open and finished goals together. */
const ALL_STATUSES = 'all';
const STATUS_VALUES: readonly (StudentGoalTab | typeof ALL_STATUSES)[] = [
  'inProgress',
  'finished',
  ALL_STATUSES,
];
const MODE_VALUES: readonly GoalContributionMode[] = ['FREE', 'FIXED'];
const SORT_VALUES = ['closesAt', 'progress', 'name'] as const;
type GoalSort = (typeof SORT_VALUES)[number];

/** UI state scoped to one course, as in the shop: it goes back to `initial` on another course. */
function perCourseState<T>(courseId: Signal<string>, initial: T): WritableSignal<T> {
  return linkedSignal({ source: courseId, computation: () => initial });
}

/**
 * Collective goals of a course for an enrolled student (US-9481, Taiga #9567): open goals
 * (including the ones settling or forfeiting) and finished ones, as cards or as rows. Like the
 * shop, a shared toolbar searches, opens filters (status, benefit, contribution mode),
 * sorts and switches the view.
 */
@Component({
  selector: 'app-course-goals-student-page',
  host: { 'data-market-viewport': '' },
  imports: [
    AnnouncePaginationDirective,
    ManageMarketFrameComponent,
    GenericButton,
    ErrorStateComponent,
    GenericCheckbox,
    GenericDropdown,
    GenericEmptyState,
    GenericPagination,
    GenericRadioGroup,
    GenericSearchField,
    GenericSkeleton,
    GenericViewToggle,
    GoalStudentCardComponent,
    FitToWindowDirective,
    MarketHeaderComponent,
    HelpHintComponent,
    TPipe,
  ],
  template: `
    <app-market-header
      [courseId]="courseId()"
      [courseName]="courseName()"
      [showInventory]="showInventory()"
    />

    <section class="goals-page" [appFitToWindow]="fitContent()" fitFill>
      <div class="head-block">
        <header class="page-head">
          <div class="head-text">
            <div class="title-with-hint">
              <h2 class="page-title">{{ 'marketplace.goals.student.title' | t }}</h2>
              <app-help-hint [topic]="helpTopics.communityGoals" />
            </div>
          </div>
        </header>
      </div>

      <app-manage-market-frame
        [filtersLabel]="'marketplace.goals.student.filters.label' | t"
        [resultsLabel]="'marketplace.goals.student.title' | t"
        [activeFilters]="
          (statusFilter() !== 'inProgress' ? 1 : 0) +
          (benefitFilter() !== allBenefits ? 1 : 0) +
          (modeFilter().length > 0 ? 1 : 0)
        "
        (filtersCleared)="clearFilters()"
      >
        <generic-search-field
          search
          [label]="'marketplace.goals.student.filters.searchLabel' | t"
          [placeholder]="'marketplace.goals.student.filters.searchPlaceholder' | t"
          [clearLabel]="'marketplace.goals.student.filters.clearSearch' | t"
          [(value)]="searchQuery"
        />
        <ng-container filters>
          <generic-radio-group
            name="goal-status"
            [label]="'marketplace.goals.student.filters.statusLabel' | t"
            [options]="statusOptions()"
            [value]="statusFilter()"
            (valueChange)="setStatus($event)"
          />
          <generic-radio-group
            name="goal-benefit"
            [label]="'marketplace.goals.student.filters.benefitLabel' | t"
            [options]="benefitOptions()"
            [value]="benefitFilter()"
            (valueChange)="benefitFilter.set($event ?? allBenefits)"
          />
          <fieldset class="checks">
            <legend>{{ 'marketplace.goals.student.filters.modeLabel' | t }}</legend>
            @for (mode of modeValues; track mode) {
              <generic-checkbox
                [label]="'marketplace.goals.student.mode.' + mode | t"
                [checked]="modeFilter().includes(mode)"
                (checkedChange)="toggleMode(mode, $event)"
              />
            }
          </fieldset>
        </ng-container>
        <ng-container toolbar>
          <p class="count" role="status">
            @if (!loadingFirstTime() && !errorMessage()) {
              {{ resultsLabel() }}
            }
          </p>
          <generic-dropdown
            [label]="sortTrigger()"
            [items]="sortOptions()"
            align="right"
            (itemSelect)="setSort($event.id)"
          />
          <generic-view-toggle
            class="view-switch"
            size="control"
            [mode]="viewMode()"
            [groupLabel]="'marketplace.goals.manage.viewToggle.group' | t"
            [cardsLabel]="'marketplace.goals.manage.viewToggle.cards' | t"
            [listLabel]="'marketplace.goals.manage.viewToggle.list' | t"
            [cardsTitle]="'marketplace.goals.manage.viewToggle.cardsTitle' | t"
            [listTitle]="'marketplace.goals.manage.viewToggle.listTitle' | t"
            (modeChange)="onViewModeChange($event)"
          />
        </ng-container>
        <!-- Focus target after a page change: it stays mounted while the tab changes. -->
        <div #results class="results" tabindex="-1" [attr.aria-busy]="loadingFirstTime()">
          @if (loadingFirstTime()) {
            <div aria-busy="true">
              <div class="loading-grid" aria-hidden="true">
                @for (item of loadingPlaceholders(); track item) {
                  <generic-skeleton variant="card" />
                }
              </div>
            </div>
            <p class="tpi-sr-only" role="status">{{ 'marketplace.goals.student.loading' | t }}</p>
          } @else if (errorMessage(); as message) {
            <app-error-state
              [title]="'marketplace.goals.student.loadFailedTitle' | t"
              [description]="message"
              [retryLabel]="'marketplace.goals.student.retry' | t"
              (retry)="goalsResource.reload()"
            />
          } @else if (statusTotal() === 0) {
            <generic-empty-state
              [title]="'marketplace.goals.student.empty.' + statusFilter() + 'Title' | t"
              [description]="
                'marketplace.goals.student.empty.' + statusFilter() + 'Description' | t
              "
            />
          } @else if (shownGoals().length === 0) {
            <generic-empty-state
              [title]="'marketplace.goals.student.filters.noResultsTitle' | t"
              [description]="'marketplace.goals.student.filters.noResultsDescription' | t"
            >
              <generic-button action variant="ghost" size="sm" (click)="clearFilters()">
                {{ 'marketplace.goals.student.filters.clear' | t }}
              </generic-button>
            </generic-empty-state>
          } @else {
            <ul
              [class]="viewMode() === 'cards' ? 'goals-grid' : 'goals-rows'"
              [attr.aria-label]="'marketplace.goals.student.title' | t"
            >
              @for (goal of pagedGoals(); track goal.goalId) {
                <li class="goal-item">
                  <app-goal-student-card
                    [courseId]="courseId()"
                    [goal]="goal"
                    [now]="now()"
                    [layout]="viewMode() === 'cards' ? 'card' : 'row'"
                  />
                </li>
              }
            </ul>

            <div class="pagination-wrapper">
              <generic-pagination
                appAnnouncePagination
                [noun]="'marketplace.goals.manage.pager.noun' | t"
                [showingLabel]="'marketplace.goals.manage.pager.showing' | t"
                [ofLabel]="'marketplace.goals.manage.pager.of' | t"
                [navLabel]="'marketplace.goals.manage.pager.nav' | t"
                [previousLabel]="'marketplace.goals.manage.pager.previous' | t"
                [nextLabel]="'marketplace.goals.manage.pager.next' | t"
                [pageLabel]="'marketplace.goals.manage.pager.page' | t"
                [pageSizeOptions]="pageSizeOptions()"
                allowCustomPageSize
                [total]="totalGoals()"
                [pageSize]="pageSize()"
                [page]="page()"
                (pageChange)="onPageChange($event)"
                (pageSizeChange)="setPageSize($event)"
                [pageSizeLabel]="'common.pagination.pageSize' | t"
              />
            </div>
            <p class="tpi-sr-only" aria-live="polite" role="status">{{ pageAnnouncement() }}</p>
          }
        </div>
      </app-manage-market-frame>
    </section>
  `,
  styleUrl: './course-goals-student-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseGoalsStudentPageComponent {
  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  private readonly goalsService = inject(CourseGoalsStudentService);
  private readonly context = inject(CourseMarketContextService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly courseId = input.required<string>();
  readonly courseName = this.context.courseName(() => this.courseId());
  readonly showInventory = this.context.canSeeOwnInventory;

  /** Which goals the list shows: open (settling/forfeiting too), finished, or all of them. */
  readonly statusFilter = perCourseState<StudentGoalTab | typeof ALL_STATUSES>(
    this.courseId,
    'inProgress',
  );

  readonly allBenefits = ALL_BENEFITS;
  readonly modeValues = MODE_VALUES;
  /** `ALL` or a benefit type; a plain string because the radio group binds one. */
  readonly benefitFilter = perCourseState<string>(this.courseId, ALL_BENEFITS);
  /** Contribution modes to keep; none checked keeps every goal. */
  readonly modeFilter = perCourseState<readonly GoalContributionMode[]>(this.courseId, []);
  readonly searchQuery = perCourseState(this.courseId, '');
  /**
   * The search term the server is asked for: the typed one, once the person stops typing. It
   * starts empty, as the search does: the course input is not set yet while the page is built.
   */
  private readonly appliedSearch = debouncedTerm(() => this.searchQuery(), SEARCH_DEBOUNCE_MS, '');
  readonly sort = perCourseState<GoalSort>(this.courseId, 'closesAt');

  /** The single clock of the page: the countdown of every goal ticks from it, once a second. */
  readonly now = signal(Date.now());
  /** The shared options of the active view. */
  readonly pageSizeOptions = computed(() =>
    this.viewMode() === 'list' ? PAGE_SIZE_OPTIONS.list : PAGE_SIZE_OPTIONS.cards,
  );
  /** Goals on a page, as the student chose for the view: the server pages them. Back to the default when the view changes. */
  readonly pageSize = persistedViewPageSize(() => this.viewMode());

  /** The first page again whenever the course, the status, a filter, the search or the order change. */
  readonly page = linkedSignal<string, number>({
    source: () =>
      [
        this.pageSize(),
        this.courseId(),
        this.statusFilter(),
        this.benefitFilter(),
        this.modeFilter().join(','),
        this.appliedSearch(),
        this.sort(),
      ].join('|'),
    computation: () => 0,
  });
  private readonly results = viewChild<ElementRef<HTMLElement>>('results');
  /** One skeleton per goal of a page, so the page keeps its height when the goals arrive. */
  readonly loadingPlaceholders = computed(() =>
    Array.from({ length: this.pageSize() }, (_, i) => i),
  );
  readonly viewMode = signal<ViewMode>(this.readInitialView());

  readonly selectedStatuses = computed<readonly GoalStatus[]>(() => {
    switch (this.statusFilter()) {
      case 'inProgress':
        return ['OPEN', 'SETTLING', 'FORFEITING'];
      case 'finished':
        return ['FUNDED', 'FAILED', 'CANCELLED'];
      default:
        return ['OPEN', 'SETTLING', 'FORFEITING', 'FUNDED', 'FAILED', 'CANCELLED'];
    }
  });
  readonly query = computed<StudentGoalsPageQuery>(() => ({
    page: this.page(),
    size: this.pageSize(),
    statuses: this.selectedStatuses(),
    benefitType:
      this.benefitFilter() === ALL_BENEFITS ? undefined : (this.benefitFilter() as GoalBenefitType),
    contributionModes: this.modeFilter(),
    search: this.appliedSearch(),
    sort:
      this.sort() === 'closesAt' ? 'CLOSES_AT' : this.sort() === 'progress' ? 'PROGRESS' : 'NAME',
  }));
  readonly goalsResource = this.goalsService.list(() => this.courseId(), this.query);
  /** Counts cover the whole selected status, independently of search and other filters. */
  readonly benefitCounts = BENEFIT_VALUES.map(benefitType =>
    this.goalsService.list(
      () => this.courseId(),
      () => ({
        page: 0,
        size: 1,
        statuses: this.selectedStatuses(),
        benefitType: benefitType === ALL_BENEFITS ? undefined : benefitType,
      }),
    ),
  );
  private readonly goalsScope = computed(() => `${this.courseId()}|${this.statusFilter()}`);
  private readonly goalsState = retainedResource(this.goalsResource, this.goalsScope, () =>
    JSON.stringify(this.query()),
  );
  private readonly benefitCountStates = this.benefitCounts.map(count =>
    retainedResource(count, this.goalsScope),
  );
  readonly statusTotal = computed(() => this.benefitCountStates[0].value()?.page.totalElements);
  readonly totalGoals = computed(() => this.goalsState.value()?.page.totalElements ?? 0);

  readonly loadingFirstTime = this.goalsState.isFirstLoading;

  readonly errorMessage = computed(() => {
    const err = this.goalsState.initialError();
    if (!err) return undefined;
    this.i18n.lang();
    return marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.goals.student.loadFailed'));
  });

  /**
   * What changes the height of the page, for its fit to the screen: the status, the page, the
   * view, the goals on it, first-load loading or failing, the language.
   */
  readonly fitContent = computed(() =>
    [
      this.statusFilter(),
      this.page(),
      this.viewMode(),
      this.pagedGoals().length,
      this.shownGoals().length,
      this.loadingFirstTime(),
      !!this.errorMessage(),
      this.i18n.lang(),
    ]
      .map(String)
      .join('|'),
  );

  /** Filtering, sorting and slicing happen on the server, before its totals are computed. */
  readonly shownGoals = computed<GoalSummary[]>(() => this.goalsState.value()?.content ?? []);
  readonly pagedGoals = this.shownGoals;

  /** Each benefit with how many goals of the status have it, whatever the other filters say. */
  readonly benefitOptions = computed((): GenericRadioOption[] => {
    this.i18n.lang();
    return BENEFIT_VALUES.map((value, index) => {
      const count = this.benefitCountStates[index].value()?.page.totalElements;
      const label =
        value === ALL_BENEFITS
          ? this.i18n.t(`${FILTERS}.all`)
          : this.i18n.t(`marketplace.goals.student.benefitType.${value}`);
      return { value, label: count === undefined ? label : `${label} (${count})` };
    });
  });

  readonly sortOptions = computed((): GenericMenuItem[] => {
    this.i18n.lang();
    return SORT_VALUES.map(id => ({ id, label: this.i18n.t(`${FILTERS}.sort.${id}`) }));
  });
  /** The trigger names the order in use, so the menu needs no label above it. */
  readonly sortTrigger = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${FILTERS}.sortTrigger`, {
      sort: this.i18n.t(`${FILTERS}.sort.${this.sort()}`),
    });
  });

  /** "4 metas", or "1 meta": the translations have no plural forms. */
  readonly resultsLabel = computed(() => {
    this.i18n.lang();
    const n = this.totalGoals();
    return this.i18n.t(`${FILTERS}.${n === 1 ? 'resultsOne' : 'results'}`, { n });
  });

  /** Any filter or search is on: "Limpiar filtros" has something to clear. */
  readonly hasFilters = computed(
    () =>
      this.statusFilter() !== 'inProgress' ||
      this.searchQuery() !== '' ||
      this.benefitFilter() !== ALL_BENEFITS ||
      this.modeFilter().length > 0,
  );

  readonly statusOptions = computed((): GenericRadioOption[] => {
    this.i18n.lang();
    return STATUS_VALUES.map(value => ({
      value,
      label: this.i18n.t(`${FILTERS}.status.${value}`),
    }));
  });

  /** Announces the shown range, e.g. "Mostrando 13–24 de 30 metas". */
  readonly pageAnnouncement = computed(() => {
    this.i18n.lang();
    const total = this.totalGoals();
    const shown = this.pagedGoals().length;
    if (total === 0 || shown === 0) return '';
    const from = this.page() * this.pageSize() + 1;
    return this.i18n.t('marketplace.goals.manage.pager.range', {
      from,
      to: from + shown - 1,
      total,
    });
  });

  constructor() {
    const timer = setInterval(() => this.now.set(Date.now()), 1000);
    this.destroyRef.onDestroy(() => clearInterval(timer));

    // Goals and benefit counts reload silently in the background so newly created or
    // funded goals appear without pressing F5.
    pollEvery(
      () => {
        this.goalsResource.reload();
        for (const count of this.benefitCounts) {
          count.reload();
        }
      },
      {
        intervalMs: MARKET_LIST_POLL_MS,
        isBusy: () => this.goalsResource.isLoading() || this.benefitCounts.some(c => c.isLoading()),
      },
    );

    // A reload can shrink the list (e.g. a goal got funded and moved to "Terminadas"):
    // go back to the last page that still exists.
    effect(() => {
      if (
        this.goalsResource.isLoading() ||
        this.goalsResource.error() ||
        !this.goalsResource.hasValue()
      )
        return;
      const metadata = this.goalsResource.value()?.page;
      if (metadata?.number !== untracked(() => this.page())) return;
      const lastPage = Math.max(0, metadata.totalPages - 1);
      if (untracked(() => this.page()) > lastPage) this.page.set(lastPage);
    });
  }

  setStatus(value: string | undefined): void {
    if (value !== 'inProgress' && value !== 'finished' && value !== ALL_STATUSES) return;
    this.statusFilter.set(value);
  }

  toggleMode(mode: GoalContributionMode, checked: boolean): void {
    this.modeFilter.update(modes =>
      checked ? [...modes.filter(m => m !== mode), mode] : modes.filter(m => m !== mode),
    );
  }

  setSort(id: string): void {
    if ((SORT_VALUES as readonly string[]).includes(id)) this.sort.set(id as GoalSort);
  }

  clearFilters(): void {
    this.statusFilter.set('inProgress');
    this.benefitFilter.set(ALL_BENEFITS);
    this.modeFilter.set([]);
    this.searchQuery.set('');
  }

  setPageSize(size: number): void {
    // The page goes back to the first one by itself: the page size is part of its source.
    this.pageSize.set(size);
  }

  onPageChange(page: number): void {
    this.page.set(page);
    // Keyboard users land on the new results instead of staying on the pager.
    this.results()?.nativeElement.focus();
  }

  onViewModeChange(mode: ViewMode): void {
    this.viewMode.set(mode);
    persistViewMode(VIEW_STORAGE_KEY, mode);
  }

  private readInitialView(): ViewMode {
    return readPersistedViewMode(VIEW_STORAGE_KEY, 'cards');
  }
}
