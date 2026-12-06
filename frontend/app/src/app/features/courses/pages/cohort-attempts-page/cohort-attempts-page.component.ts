import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterNextRender,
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
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericDrawer,
  GenericEmptyState,
  GenericIcon,
  GenericItemIcon,
  GenericPopover,
  GenericSelect,
  GenericPagination,
  GenericSearchField,
  GenericSelectOption,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { valueOr } from '../../../../core/http/safe-resource';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE_OPTIONS, persistedViewPageSize } from '../../../../core/pagination';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { pollEvery } from '../../../../core/utils/poll-every';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGradesService } from '../../data-access/cohort-grades.service';
import {
  AttemptHistoryQuery,
  AttemptHistoryResponse,
  AttemptHistoryState,
  AttemptHistorySummary,
  AttemptHistoryType,
  CourseGradeBreakdown,
  CourseGradeChallenge,
  GradeCellState,
} from '../../data-access/cohort-grades.models';
import { formatGradeScore, gradeCellState } from '../../data-access/cohort-grades.view';
import { CohortGradeBreakdownComponent } from '../../ui/cohort-grade-breakdown/cohort-grade-breakdown.component';
import { StudentAttemptsTableComponent } from '../../ui/student-attempts-table/student-attempts-table.component';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';

const VIEW_KEY = 'tpi.view.courses.myAttempts';

/** The list refreshes itself; page, filters and search live in signals and are kept. */
const ATTEMPTS_POLL_MS = 15_000;
const ALL = 'ALL';
const STATE_FILTERS: GradeCellState[] = ['passed', 'failed', 'pendingCorrection', 'inProgress'];
const TYPE_FILTERS = ['THEORETICAL', 'PRACTICAL'] as const;
const SEARCH_DEBOUNCE_MS = 300;

/**
 * Course-scoped own history laid out like the professor gradebook: one row per challenge with
 * its counted score, rewards and attempts, and a drawer with only that challenge's attempts.
 */
@Component({
  selector: 'app-cohort-attempts-page',
  imports: [
    AnnouncePaginationDirective,
    OverlayFocusDirective,
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericDrawer,
    GenericEmptyState,
    GenericIcon,
    GenericItemIcon,
    GenericPopover,
    GenericSelect,
    GenericPagination,
    GenericSearchField,
    GenericViewToggle,
    CohortGradeBreakdownComponent,
    StudentAttemptsTableComponent,
    TPipe,
  ],
  template: `
    <section
      #heading
      tabindex="-1"
      [attr.aria-label]="'courses.nav.myAttempts' | t"
      [attr.aria-busy]="isRefreshing()"
    >
      <p class="visually-hidden" role="status" aria-live="polite">{{ liveStatus() }}</p>

      @if (state() === 'ready' && summary(); as grade) {
        <dl class="course-summary">
          <div class="fact">
            <dt>
              {{
                (isClosed() ? 'courses.grades.breakdown.final' : 'courses.grades.breakdown.current')
                  | t
              }}
            </dt>
            <dd
              class="final"
              [class.passed]="grade.status === 'APPROVED'"
              [class.failed]="grade.status === 'FAILED'"
            >
              <generic-icon name="star" [size]="20" label="" />
              {{ finalLabel() ?? ('courses.grades.cellShort.notStarted' | t) }}
            </dd>
          </div>
          <div class="fact">
            <dt>{{ 'courses.grades.breakdown.status' | t }}</dt>
            <dd>
              @if (grade.status === 'FAILED') {
                <generic-badge tone="danger" size="sm">
                  {{ 'courses.grades.status.' + grade.status | t }}
                </generic-badge>
              } @else {
                <generic-badge tone="primary" size="sm">
                  {{ 'courses.grades.status.' + grade.status | t }}
                </generic-badge>
              }
            </dd>
          </div>
          <div class="fact">
            <dt>{{ 'courses.attempts.summary.xp' | t }}</dt>
            <dd class="reward" data-total="xp">
              <generic-item-icon kind="xp" [size]="24" />
              {{ totals().xp }}
            </dd>
          </div>
          <div class="fact">
            <dt>{{ 'courses.attempts.summary.coins' | t }}</dt>
            <dd class="reward" data-total="coins">
              <generic-item-icon kind="coin" [size]="24" />
              {{ totals().coins }}
            </dd>
          </div>
        </dl>
      }

      <div class="toolbar">
        <generic-search-field
          [label]="'myAttempts.search' | t"
          [placeholder]="'myAttempts.searchPlaceholder' | t"
          [clearLabel]="'myAttempts.clearSearch' | t"
          [value]="search()"
          (valueChange)="setSearch($event)"
        />
        <div class="filter-group">
          <generic-popover
            [triggerLabel]="'common.filters.regionLabel' | t"
            [panelLabel]="'common.filters.regionLabel' | t"
            alignment="end"
            [(open)]="filtersOpen"
          >
            <span popoverTrigger class="filter-trigger">
              <generic-icon name="filter" [size]="18" label="" />
            </span>
            <div class="filters-panel">
              <generic-select
                [label]="'courses.attempts.filters.state' | t"
                [options]="stateOptions()"
                [value]="stateFilter()"
                (valueChange)="setStateFilter($event)"
              />
              <generic-select
                [label]="'courses.attempts.filters.type' | t"
                [options]="typeOptions()"
                [value]="typeFilter()"
                (valueChange)="setTypeFilter($event)"
              />
              <div class="filters-actions">
                <generic-button variant="secondary" size="sm" (click)="filtersOpen.set(false)">
                  {{ 'common.actions.close' | t }}
                </generic-button>
              </div>
            </div>
          </generic-popover>
          @if (filtering()) {
            <generic-button variant="ghost" size="sm" (click)="clearFilters()">
              {{ 'common.actions.clearFilters' | t }} ({{ activeFiltersCount() }})
            </generic-button>
          }
        </div>
        <generic-view-toggle
          size="control"
          [mode]="mode()"
          (modeChange)="setMode($event)"
          [groupLabel]="'myAttempts.view.label' | t"
          [cardsLabel]="'myAttempts.view.cards' | t"
          [cardsTitle]="'myAttempts.view.cards' | t"
          [listLabel]="'myAttempts.view.list' | t"
          [listTitle]="'myAttempts.view.list' | t"
        />
      </div>

      @switch (state()) {
        @case ('loading') {
          <app-cohort-grade-breakdown state="loading" [studentView]="true" />
        }
        @case ('error') {
          <app-error-state
            [title]="'courses.grades.breakdown.errorTitle' | t"
            [description]="'courses.grades.breakdown.errorDescription' | t"
            [retryLabel]="'courses.grades.breakdown.retry' | t"
            (retry)="history.reload()"
          />
        }
        @default {
          @if (!data().length) {
            <generic-empty-state
              [title]="(filtering() ? 'myAttempts.filteredTitle' : 'myAttempts.emptyTitle') | t"
              [description]="
                (filtering() ? 'myAttempts.filteredBody' : 'courses.attempts.emptyBody') | t
              "
            >
              @if (filtering()) {
                <generic-button action variant="secondary" (click)="clearFilters()">
                  {{ 'myAttempts.clearFilters' | t }}
                </generic-button>
              }
            </generic-empty-state>
          } @else {
            <app-student-attempts-table
              [challenges]="data()"
              [cards]="mode() === 'cards'"
              [selectedChallengeId]="selectedId()"
              (selectionChange)="open($event)"
            />
          }
        }
      }

      @if (totalItems() > pageSizeOptions()[0]) {
        <div class="pagination">
          <generic-pagination
            appAnnouncePagination
            [page]="page()"
            (pageChange)="setPage($event)"
            [pageSize]="pageSize()"
            (pageSizeChange)="setPageSize($event)"
            [pageSizeOptions]="pageSizeOptions()"
            allowCustomPageSize
            [total]="totalItems()"
            [noun]="'courses.attempts.noun' | t"
            [showingLabel]="'common.pagination.showing' | t"
            [ofLabel]="'common.pagination.of' | t"
            [pageSizeLabel]="'common.pagination.pageSize' | t"
            [navLabel]="'common.pagination.nav' | t"
            [previousLabel]="'common.pagination.previous' | t"
            [nextLabel]="'common.pagination.next' | t"
            [pageLabel]="'common.pagination.page' | t"
          />
        </div>
      }
    </section>

    <generic-drawer
      side="right"
      size="xl"
      [open]="!!selected()"
      [title]="selected()?.title ?? ''"
      [subtitle]="'courses.attempts.drawer.subtitle' | t"
      [closeLabel]="'courses.attempts.drawer.close' | t"
      (closed)="close()"
    >
      @if (selectedBreakdown(); as single) {
        @if (selectedIndex() >= 0) {
          <div class="drawer-nav">
            <button
              type="button"
              genericButton
              variant="quiet"
              size="sm"
              iconOnly
              data-nav="previous"
              [disabled]="!canStepPrev()"
              [attr.aria-label]="'courses.attempts.drawer.previous' | t"
              (click)="step(-1)"
            >
              <generic-icon name="arrow-left" [size]="16" label="" />
            </button>
            <span class="drawer-counter" aria-live="polite">
              {{ selected()?.title?.trim() || ('myAttempts.unknownTitle' | t) }}
            </span>
            <button
              type="button"
              genericButton
              variant="quiet"
              size="sm"
              iconOnly
              data-nav="next"
              [disabled]="!canStepNext()"
              [attr.aria-label]="'courses.attempts.drawer.next' | t"
              (click)="step(1)"
            >
              <generic-icon name="arrow-right" [size]="16" label="" />
            </button>
          </div>
        }
        <app-cohort-grade-breakdown
          state="ready"
          [breakdown]="single"
          [cohortId]="cohortId()"
          [studentView]="true"
          [showSummary]="false"
          [expandedChallengeId]="selectedId()"
        />
      }
    </generic-drawer>
  `,
  styleUrl: './cohort-attempts-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortAttemptsPageComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly gradesService = inject(CohortGradesService);

  /** Challenge requested by the route; it opens the drawer once the history is loaded. */
  readonly challengeId = input<string>();
  readonly cohortId = computed(() => this.facade.cohort()?.id);

  readonly search = signal('');
  readonly debouncedSearch = signal('');
  readonly filtersOpen = signal(false);
  readonly stateFilter = signal<string>(ALL);
  readonly typeFilter = signal<string>(ALL);
  readonly mode = signal<ViewMode>(readPersistedViewMode(VIEW_KEY, 'list'));
  /** Cards use the cards profile, the list the list profile; switching the view resets the size. */
  readonly pageSize = persistedViewPageSize(() => this.mode());
  readonly pageSizeOptions = computed(() =>
    this.mode() === 'cards' ? PAGE_SIZE_OPTIONS.cards : PAGE_SIZE_OPTIONS.list,
  );
  readonly page = signal(0);

  /** Deep link challenge from route; reset when user explicitly pages or focus resolves. */
  readonly deepLinkTarget = linkedSignal<string | undefined, string | undefined>({
    source: () => this.challengeId(),
    computation: source => {
      this.deepLinkRetriedWithoutFilters = false;
      return source;
    },
  });
  private deepLinkRetriedWithoutFilters = false;

  /** Stepping across page boundaries in drawer sets 'first' or 'last' to pick once page loads. */
  readonly pendingSelection = signal<'first' | 'last' | null>(null);

  readonly query = computed<AttemptHistoryQuery | undefined>(() => {
    const courseId = this.cohortId();
    if (!courseId) return undefined;
    const search = this.debouncedSearch().trim();
    const state = this.stateFilter();
    const type = this.typeFilter();
    const deepId = this.deepLinkTarget();

    return {
      courseId,
      page: this.page(),
      pageSize: this.pageSize(),
      search: search ? search : undefined,
      state: state !== ALL ? (state as AttemptHistoryState) : undefined,
      type: type !== ALL ? (type as AttemptHistoryType) : undefined,
      challengeId: deepId,
    };
  });

  readonly history = this.gradesService.ownAttemptHistory(this.query);

  /** Retain previous successful response during background refetch. */
  readonly lastResponse = linkedSignal<
    AttemptHistoryResponse | undefined,
    AttemptHistoryResponse | undefined
  >({
    source: () => valueOr(this.history, undefined),
    computation: (next, previous) => {
      if (this.history.error()) return undefined;
      return next ?? previous?.value;
    },
  });

  readonly response = computed(() => valueOr(this.history, undefined) ?? this.lastResponse());
  readonly data = computed(() => this.response()?.data ?? []);
  readonly totalItems = computed(() => this.response()?.pagination.totalItems ?? 0);
  readonly totalPages = computed(() => this.response()?.pagination.totalPages ?? 0);

  readonly summary = linkedSignal<AttemptHistorySummary | null, AttemptHistorySummary | null>({
    source: () => this.response()?.summary ?? null,
    computation: (next, previous) => next ?? previous?.value ?? null,
  });

  readonly filtering = computed(
    () => !!this.search().trim() || this.stateFilter() !== ALL || this.typeFilter() !== ALL,
  );

  /** How many of the search, the state and the type narrow the list. */
  readonly activeFiltersCount = computed(
    () =>
      (this.search().trim() ? 1 : 0) +
      (this.stateFilter() !== ALL ? 1 : 0) +
      (this.typeFilter() !== ALL ? 1 : 0),
  );

  readonly isRefreshing = computed(() => this.history.isLoading() && !!this.lastResponse());

  readonly state = computed(() => {
    if (this.history.error()) return 'error';
    if (!this.lastResponse() && this.history.isLoading()) return 'loading';
    return 'ready';
  });

  readonly isClosed = computed(() => {
    const status = this.summary()?.status;
    return status === 'APPROVED' || status === 'FAILED';
  });

  readonly finalLabel = computed(() => {
    const summary = this.summary();
    return summary ? formatGradeScore(summary.finalScore, this.i18n.locale()) : null;
  });

  readonly totals = computed(() => ({
    xp: this.summary()?.xp ?? 0,
    coins: this.summary()?.coins ?? 0,
  }));

  readonly liveStatus = computed<string>(() => {
    this.i18n.lang();
    if (this.state() === 'loading') {
      return this.i18n.t('courses.grades.breakdown.loading');
    }
    return this.i18n.t('courses.attempts.count', { count: this.totalItems() });
  });

  /** Challenge open in drawer. */
  private readonly currentChallenge = signal<CourseGradeChallenge | null>(null);
  readonly selectedId = signal<string | null>(null);

  readonly selected = computed<CourseGradeChallenge | null>(() => {
    const id = this.selectedId();
    if (!id) return null;
    return this.currentChallenge() ?? this.data().find(c => c.challengeId === id) ?? null;
  });

  readonly selectedIndex = computed(() => {
    const id = this.selectedId();
    if (!id) return -1;
    return this.data().findIndex(challenge => challenge.challengeId === id);
  });

  readonly selectedBreakdown = computed<CourseGradeBreakdown | null>(() => {
    const summary = this.summary();
    const challenge = this.selected();
    if (!summary || !challenge) return null;
    return {
      studentId: summary.studentId,
      finalScore: summary.finalScore,
      status: summary.status,
      rule: summary.rule,
      approvalThreshold: summary.approvalThreshold,
      calculatedAt: summary.calculatedAt,
      challenges: [challenge],
    };
  });

  readonly canStepPrev = computed(() => {
    const p = this.page();
    const idx = this.selectedIndex();
    if (idx < 0) return false;
    return !(p === 0 && idx === 0);
  });

  readonly canStepNext = computed(() => {
    const p = this.page();
    const idx = this.selectedIndex();
    const totalP = this.totalPages();
    const count = this.data().length;
    if (idx < 0 || count === 0) return false;
    return !(p >= totalP - 1 && idx >= count - 1);
  });

  readonly stateOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: ALL, label: this.i18n.t('myAttempts.allStatuses') },
      ...STATE_FILTERS.map(state => ({
        value: state,
        label: this.i18n.t('courses.grades.cell.' + state),
      })),
    ];
  });

  readonly typeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: ALL, label: this.i18n.t('myAttempts.allTypes') },
      ...TYPE_FILTERS.map(type => ({
        value: type,
        label: this.i18n.t('myAttempts.types.' + type),
      })),
    ];
  });

  private readonly heading = viewChild.required<unknown, ElementRef<HTMLElement>>('heading', {
    read: ElementRef,
  });

  constructor() {
    afterNextRender(() => this.heading().nativeElement.focus({ preventScroll: true }));

    pollEvery(() => this.history.reload(), {
      intervalMs: ATTEMPTS_POLL_MS,
      isBusy: () => this.history.isLoading(),
    });

    // Debounce search typing ~300ms before it updates debouncedSearch; reset page synchronously with debounced update
    effect(onCleanup => {
      const next = this.search().trim();
      if (next === untracked(this.debouncedSearch)) return;
      if (next === '') {
        this.page.set(0);
        this.debouncedSearch.set('');
        return;
      }
      const timer = setTimeout(() => {
        this.page.set(0);
        this.debouncedSearch.set(next);
      }, SEARCH_DEBOUNCE_MS);
      onCleanup(() => clearTimeout(timer));
    });

    // Handle responses: drawer pending step, deep link focus, vanished page
    effect(() => {
      const res = valueOr(this.history, undefined);
      if (!res) return;

      // 1. Resolve pending drawer navigation across page boundary (only if drawer remains open)
      const pending = untracked(this.pendingSelection);
      if (pending) {
        this.pendingSelection.set(null);
        if (untracked(this.selectedId)) {
          const items = res.data;
          if (items.length > 0) {
            const target = pending === 'first' ? items[0] : items[items.length - 1];
            this.currentChallenge.set(target);
            this.selectedId.set(target.challengeId);
          }
        }
      }

      // 2. Resolve deep link focus
      const deepId = untracked(this.deepLinkTarget);
      if (res.focus) {
        if (res.focus.found) {
          this.deepLinkTarget.set(undefined);
          this.page.set(res.focus.page);
          if (deepId) {
            const match = res.data.find(c => c.challengeId === deepId) ?? null;
            this.currentChallenge.set(match);
            this.selectedId.set(deepId);
          }
        } else {
          const hasFilters =
            !!untracked(this.search).trim() ||
            untracked(this.stateFilter) !== ALL ||
            untracked(this.typeFilter) !== ALL;
          if (hasFilters && !this.deepLinkRetriedWithoutFilters) {
            this.deepLinkRetriedWithoutFilters = true;
            this.clearFilters();
          } else {
            this.deepLinkTarget.set(undefined);
            this.close();
          }
        }
      } else if (deepId) {
        const match = res.data.find(c => c.challengeId === deepId);
        if (match) {
          this.deepLinkTarget.set(undefined);
          this.currentChallenge.set(match);
          this.selectedId.set(deepId);
        } else {
          this.deepLinkTarget.set(undefined);
        }
      }

      // 3. Vanished page: totalItems > 0 and page >= totalPages and data is empty
      const currentPage = untracked(this.page);
      if (
        res.data.length === 0 &&
        res.pagination.totalItems > 0 &&
        currentPage >= res.pagination.totalPages
      ) {
        this.page.set(Math.max(0, res.pagination.totalPages - 1));
      }
    });
  }

  setMode(mode: ViewMode): void {
    this.pendingSelection.set(null);
    this.mode.set(mode);
    this.page.set(0);
    persistViewMode(VIEW_KEY, mode);
  }

  setPageSize(size: number): void {
    this.pageSize.set(size);
    this.pendingSelection.set(null);
    this.deepLinkTarget.set(undefined);
    this.page.set(0);
  }

  setPage(page: number): void {
    this.pendingSelection.set(null);
    this.deepLinkTarget.set(undefined);
    this.page.set(page);
    this.heading().nativeElement.focus();
  }

  open(challengeId: string): void {
    const match = this.data().find(c => c.challengeId === challengeId) ?? null;
    this.currentChallenge.set(match);
    this.selectedId.set(challengeId);
  }

  close(): void {
    this.pendingSelection.set(null);
    this.selectedId.set(null);
    this.currentChallenge.set(null);
  }

  step(delta: number): void {
    const index = this.selectedIndex();
    if (index < 0) return;
    const targetIndex = index + delta;
    const currentData = this.data();
    if (targetIndex >= 0 && targetIndex < currentData.length) {
      const next = currentData[targetIndex];
      if (next) {
        this.currentChallenge.set(next);
        this.selectedId.set(next.challengeId);
      }
      return;
    }
    const totalPages = this.totalPages();
    if (delta < 0 && this.page() > 0) {
      this.pendingSelection.set('last');
      this.page.set(this.page() - 1);
    } else if (delta > 0 && this.page() < totalPages - 1) {
      this.pendingSelection.set('first');
      this.page.set(this.page() + 1);
    }
  }

  setSearch(value: string): void {
    this.pendingSelection.set(null);
    this.search.set(value);
    this.closeIfFilteredOut();
  }

  setStateFilter(value: string): void {
    this.pendingSelection.set(null);
    this.stateFilter.set(value);
    this.page.set(0);
    this.closeIfFilteredOut();
  }

  setTypeFilter(value: string): void {
    this.pendingSelection.set(null);
    this.typeFilter.set(value);
    this.page.set(0);
    this.closeIfFilteredOut();
  }

  clearFilters(): void {
    this.pendingSelection.set(null);
    this.search.set('');
    this.debouncedSearch.set('');
    this.stateFilter.set(ALL);
    this.typeFilter.set(ALL);
    this.page.set(0);
  }

  private closeIfFilteredOut(): void {
    const sel = this.selected();
    if (!sel) return;
    const query = this.search().trim().toLocaleLowerCase();
    const state = this.stateFilter();
    const type = this.typeFilter();
    const matchesQuery = !query || (sel.title ?? '').toLocaleLowerCase().includes(query);
    const matchesState = state === ALL || gradeCellState(sel) === state;
    const matchesType = type === ALL || sel.contentType === type;
    if (!matchesQuery || !matchesState || !matchesType) {
      this.close();
    }
  }
}
