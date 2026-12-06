import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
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
import { Router, RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericPagination,
  type GenericFilterChipOption,
  GenericSearchField,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { overlayTrigger } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import {
  GoalBenefitType,
  GoalStatus,
  GoalSummary,
} from '../../data-access/course-goals-manage.models';
import { CourseGoalsManageService } from '../../data-access/course-goals-manage.service';
import { createMarketCelebration } from '../../data-access/market-celebration';
import { isMarketForbidden, marketErrorMessage } from '../../data-access/market-api-error';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { GoalCardComponent } from '../../ui/goal-card/goal-card.component';
import { GoalRowComponent } from '../../ui/goal-row/goal-row.component';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { ManageMarketFilterComponent } from '../../ui/manage-market-filter/manage-market-filter.component';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import { ManageMarketNavComponent } from '../manage-market-nav/manage-market-nav.component';
import { ManageEditorDrawerComponent } from '../../ui/manage-editor-drawer/manage-editor-drawer.component';

import { injectManageMarketLink } from '../../data-access/manage-market-link';
import { PAGE_SIZE_OPTIONS, persistedViewPageSize } from '../../../../core/pagination';

/** Benefit filter values: `ALL` or a goal benefit type. */
const BENEFIT_VALUES = ['ALL', 'ITEM', 'EXTERNAL'] as const;

const CLOCK_TICK_MS = 30_000;
const VIEW_STORAGE_KEY = 'tpi.view.marketplace';
const STATUS_TABS: (GoalStatus | 'ALL')[] = [
  'ALL',
  'OPEN',
  'DRAFT',
  'FUNDED',
  'SETTLING',
  'FORFEITING',
  'FAILED',
  'CANCELLED',
];

/**
 * Metas colaborativas section of the professor market (US-9480, Taiga #9545): the market header,
 * status and benefit filters in the side column, and a toolbar with search, count, view and
 * "Nueva meta" over the goals as cards or rows. Status, benefit, title search and pagination
 * run on the server, so results beyond the first hundred goals remain searchable.
 */
@Component({
  selector: 'app-course-goals-manage-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    ErrorStateComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    GenericViewToggle,
    RouterLink,
    CourseClosedNoticeComponent,
    GoalCardComponent,
    GoalRowComponent,
    ManageEditorDrawerComponent,
    ManageForbiddenStateComponent,
    ManageMarketFilterComponent,
    ManageMarketFrameComponent,
    ManageMarketNavComponent,
    TPipe,
  ],
  template: `
    @if (forbidden()) {
      <app-manage-forbidden-state />
    } @else {
      <section class="page">
        <app-manage-market-nav [courseId]="courseId()" section="goals" />

        @if (courseClosed()) {
          <app-course-closed-notice audience="professor" />
        } @else if (contextFailed()) {
          <!-- Without the course the page cannot tell what the user may do, so it offers no action. -->
          <generic-callout
            class="course-failed"
            tone="danger"
            [title]="'marketplace.manage.cohortFailedTitle' | t"
          >
            <p>{{ 'marketplace.goals.manage.cohortFailedCreate' | t }}</p>
            <generic-button variant="ghost" size="sm" (click)="retryContext()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        }

        <app-manage-market-frame
          [filtersLabel]="'marketplace.professor.nav.filters' | t"
          [resultsLabel]="'marketplace.professor.nav.results' | t"
          [activeFilters]="activeFiltersCount()"
          (filtersCleared)="clearPanelFilters()"
        >
          <generic-search-field
            search
            [label]="'marketplace.professor.goals.searchLabel' | t"
            [clearLabel]="'marketplace.manage.clearSearch' | t"
            [placeholder]="'marketplace.professor.goals.searchPlaceholder' | t"
            [(value)]="searchQuery"
          />

          <ng-container filters>
            <!-- TODO(backend): GET /goals has no per-status counts, so the options carry none. -->
            <app-manage-market-filter
              [label]="'marketplace.professor.goals.statusLabel' | t"
              [options]="statusOptions()"
              [value]="selectedStatus()"
              (valueChange)="onStatusChange($event)"
            />
            <app-manage-market-filter
              [label]="'marketplace.professor.goals.benefitLabel' | t"
              [options]="benefitOptions()"
              [value]="benefitFilter()"
              (valueChange)="benefitFilter.set($event)"
            />
          </ng-container>

          <ng-container toolbar>
            <p class="count" role="status">{{ countLabel() }}</p>
            <generic-view-toggle
              class="view-toggle"
              size="control"
              [mode]="viewMode()"
              [groupLabel]="'marketplace.goals.manage.viewToggle.group' | t"
              [cardsLabel]="'marketplace.goals.manage.viewToggle.cards' | t"
              [listLabel]="'marketplace.goals.manage.viewToggle.list' | t"
              [cardsTitle]="'marketplace.goals.manage.viewToggle.cardsTitle' | t"
              [listTitle]="'marketplace.goals.manage.viewToggle.listTitle' | t"
              (modeChange)="onViewModeChange($event)"
            />
            @if (!readOnly()) {
              <a genericButton variant="primary" [routerLink]="createLink()">
                <generic-icon name="plus" [size]="18" />
                {{ 'marketplace.goals.manage.create' | t }}
              </a>
            }
          </ng-container>

          <!-- Focus target after a page change: it stays mounted while the next page loads. -->
          <div
            #results
            class="goals-results"
            tabindex="-1"
            [attr.aria-busy]="goalsResource.isLoading()"
          >
            @if (loadingFirstTime()) {
              <div aria-busy="true">
                <div
                  aria-hidden="true"
                  [class.goals-grid]="viewMode() === 'cards'"
                  [class.goals-list]="viewMode() === 'list'"
                >
                  @for (item of loadingPlaceholders(); track item) {
                    @if (viewMode() === 'list') {
                      <generic-skeleton variant="text" [lines]="2" />
                    } @else {
                      <generic-skeleton variant="card" />
                    }
                  }
                </div>
              </div>
              <p class="tpi-sr-only" role="status">{{ 'marketplace.goals.manage.loading' | t }}</p>
            } @else if (errorMessage(); as message) {
              <app-error-state
                [title]="'marketplace.manage.loadFailedTitle' | t"
                [description]="message"
                [retryLabel]="'marketplace.manage.retry' | t"
                (retry)="goalsResource.reload()"
              />
            } @else if (displayedGoals().length === 0) {
              @if (hasFilters()) {
                <generic-empty-state
                  [title]="filteredEmptyTitle() | t"
                  [description]="'marketplace.goals.manage.filteredEmptyDescription' | t"
                >
                  <generic-button action variant="ghost" size="sm" (click)="clearFilters()">
                    {{ 'common.actions.clearFilters' | t }}
                  </generic-button>
                </generic-empty-state>
              } @else {
                <generic-empty-state
                  [title]="'marketplace.goals.manage.emptyTitle' | t"
                  [description]="'marketplace.goals.manage.emptyDescription' | t"
                >
                  @if (!readOnly()) {
                    <a action genericButton variant="primary" size="sm" [routerLink]="createLink()">
                      {{ 'marketplace.goals.manage.createFirst' | t }}
                    </a>
                  }
                </generic-empty-state>
              }
            } @else {
              @if (viewMode() === 'cards') {
                <ul class="goals-grid" [attr.aria-label]="'marketplace.professor.nav.goals' | t">
                  @for (goal of displayedGoals(); track goal.goalId) {
                    <li class="goal-item">
                      <app-goal-card
                        [attr.data-celebrate]="celebration.active().has(goal.goalId) ? true : null"
                        [courseId]="courseId()"
                        [goal]="goal"
                        [readOnly]="readOnly()"
                        [now]="now()"
                        [busy]="actionInFlight() !== null"
                        (viewDetail)="openGoal($event)"
                        (edit)="openGoal($event, true)"
                        (publish)="openPublishModal($event)"
                        (cancelGoal)="openCancelModal($event)"
                        (discard)="openDiscardModal($event)"
                      />
                    </li>
                  }
                </ul>
              } @else {
                <ul class="goals-list" [attr.aria-label]="'marketplace.professor.nav.goals' | t">
                  @for (goal of displayedGoals(); track goal.goalId) {
                    <li>
                      <app-goal-row
                        [courseId]="courseId()"
                        [goal]="goal"
                        [readOnly]="readOnly()"
                        [now]="now()"
                        [busy]="actionInFlight() !== null"
                        (publish)="openPublishModal($event)"
                        (cancelGoal)="openCancelModal($event)"
                        (discard)="openDiscardModal($event)"
                      />
                    </li>
                  }
                </ul>
              }
            }

            @if (!loadingFirstTime() && !errorMessage() && listTotal() > 0) {
              <div class="pager">
                <generic-pagination
                  appAnnouncePagination
                  [noun]="'marketplace.goals.manage.pager.noun' | t"
                  [showingLabel]="'common.pagination.showing' | t"
                  [ofLabel]="'common.pagination.of' | t"
                  [navLabel]="'common.pagination.nav' | t"
                  [previousLabel]="'common.pagination.previous' | t"
                  [nextLabel]="'common.pagination.next' | t"
                  [pageLabel]="'common.pagination.page' | t"
                  [pageSizeLabel]="'common.pagination.pageSize' | t"
                  [pageSizeOptions]="pageSizeOptions()"
                  allowCustomPageSize
                  [total]="listTotal()"
                  [pageSize]="pageSize()"
                  [page]="shownPage()"
                  (pageChange)="onPageChange($event)"
                  (pageSizeChange)="setPageSize($event)"
                />
              </div>
            }
          </div>
        </app-manage-market-frame>
      </section>

      <generic-confirm-modal
        [(open)]="publishModalOpen"
        [title]="'marketplace.goals.manage.modals.publishTitle' | t"
        [message]="'marketplace.goals.manage.modals.publishBody' | t"
        [confirmLabel]="'marketplace.goals.manage.modals.publishConfirm' | t"
        [cancelLabel]="'marketplace.goals.manage.modals.publishKeep' | t"
        (confirmed)="confirmPublish()"
        (cancelled)="dismissDialog()"
      />

      <!-- Cancel Confirmation Modal (D11) -->
      <generic-confirm-modal
        destructive
        [(open)]="cancelModalOpen"
        [title]="'marketplace.goals.manage.modals.cancelTitle' | t"
        [message]="'marketplace.goals.manage.modals.cancelBody' | t"
        [confirmLabel]="'marketplace.goals.manage.modals.cancelConfirm' | t"
        [cancelLabel]="'marketplace.goals.manage.modals.keepGoal' | t"
        (confirmed)="confirmCancel()"
        (cancelled)="dismissDialog()"
      />

      <!-- Discard Draft Modal -->
      <generic-confirm-modal
        destructive
        [(open)]="discardModalOpen"
        [title]="'marketplace.goals.manage.modals.discardTitle' | t"
        [message]="'marketplace.goals.manage.modals.discardBody' | t"
        [confirmLabel]="'marketplace.goals.manage.modals.discardConfirm' | t"
        [cancelLabel]="'marketplace.goals.manage.modals.keepDraft' | t"
        (confirmed)="confirmDiscard()"
        (cancelled)="dismissDialog()"
      />
    }

    <app-manage-editor-drawer
      [courseId]="courseId()"
      [closeLink]="goalsCloseLink()"
      [showKindChips]="false"
      (closed)="onDrawerClosed()"
    />
  `,
  styleUrl: './course-goals-manage-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseGoalsManagePageComponent {
  protected readonly goalsCloseLink = computed(() => this.link(this.courseId(), 'goals'));

  onDrawerClosed(): void {
    this.reloadGoals();
  }

  readonly celebration = createMarketCelebration<number>();
  private readonly injector = inject(Injector);
  private readonly document = inject(DOCUMENT);
  /** The control that opened the current dialog, to return focus to it if the action fails. */
  private opener: HTMLElement | null = null;
  /** The responses of a mutation may arrive after the user left the page: no focus work then. */
  private destroyed = false;
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly goalsService = inject(CourseGoalsManageService);
  private readonly permissions = inject(PermissionsService);
  private readonly toast = inject(ToastService);
  private readonly context = inject(CourseMarketContextService);

  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();

  readonly courseClosed = this.context.courseClosed(() => this.courseId());
  private readonly canMutate = this.context.canMutate(() => this.courseId());
  readonly readOnly = computed(() => !this.canMutate());
  /** The lookup of the course failed: the create and row actions are missing for that reason. */
  readonly contextFailed = this.context.courseFailed(() => this.courseId());

  retryContext(): void {
    this.context.retryCourse(this.courseId());
  }

  readonly canEdit = computed(() => this.permissions.can('editCourseCatalog'));

  readonly selectedStatus = signal<string>('ALL');
  readonly viewMode = signal<ViewMode>(readPersistedViewMode(VIEW_STORAGE_KEY, 'cards'));
  /** The shared options of the active view; the size goes back to its default when the view changes. */
  readonly pageSizeOptions = computed(() =>
    this.viewMode() === 'list' ? PAGE_SIZE_OPTIONS.list : PAGE_SIZE_OPTIONS.cards,
  );
  readonly pageSize = persistedViewPageSize(() => this.viewMode());
  /**
   * Another course, filter or view (whose page size differs) starts again from the first page in
   * the same request, so it never asks for a page past the end of the new result.
   */
  readonly page = linkedSignal<string, number>({
    source: () =>
      [
        this.courseId(),
        this.selectedStatus(),
        this.benefitFilter(),
        this.searchQuery(),
        this.pageSize(),
      ].join('|'),
    computation: () => 0,
  });

  private readonly results = viewChild<ElementRef<HTMLElement>>('results');
  /** One skeleton per goal of a page, shaped like the view. */
  readonly loadingPlaceholders = computed(() =>
    Array.from({ length: this.pageSize() }, (_, i) => i),
  );

  protected openGoal(id: number, edit = false): void {
    const segments = edit ? [id, 'edit'] : [id];
    void this.router.navigate(this.link(this.courseId(), 'goals', ...segments));
  }

  onViewModeChange(mode: ViewMode): void {
    if (mode === this.viewMode()) return;
    this.viewMode.set(mode);
    persistViewMode(VIEW_STORAGE_KEY, mode);
  }

  onStatusChange(status: string): void {
    this.selectedStatus.set(status);
    this.page.set(0);
  }

  readonly queryStatus = computed((): GoalStatus | undefined => {
    const s = this.selectedStatus();
    return s === 'ALL' ? undefined : (s as GoalStatus);
  });

  /** `ALL` or a benefit type. */
  readonly benefitFilter = signal<string>('ALL');
  readonly searchQuery = signal('');

  readonly hasBenefitOrSearch = computed(
    () => this.benefitFilter() !== 'ALL' || this.searchQuery().trim() !== '',
  );

  readonly goalsResource = this.goalsService.list(
    () => (this.canEdit() ? this.courseId() : undefined),
    () => this.queryStatus(),
    () => this.page(),
    () => this.pageSize(),
    () => ({
      benefitType:
        this.benefitFilter() === 'ALL' ? undefined : (this.benefitFilter() as GoalBenefitType),
      search: this.searchQuery(),
    }),
  );

  /** Benefit totals cover the selected status, independently of the current page/search. */
  readonly benefitCounts = BENEFIT_VALUES.map(benefitType =>
    this.goalsService.list(
      () => (this.canEdit() ? this.courseId() : undefined),
      () => this.queryStatus(),
      () => 0,
      () => 1,
      () => ({ benefitType: benefitType === 'ALL' ? undefined : benefitType }),
    ),
  );

  readonly goals = computed((): GoalSummary[] => {
    if (this.goalsResource.error()) return [];
    return this.goalsResource.value()?.content ?? [];
  });

  readonly totalElements = computed(() =>
    this.goalsResource.error() ? 0 : (this.goalsResource.value()?.page.totalElements ?? 0),
  );

  /**
   * Clock the goal closing states are resolved against. It ticks so a goal whose deadline
   * approaches or passes while the page is open is flagged without a reload.
   */
  readonly now = signal(new Date());

  constructor() {
    const clock = setInterval(() => this.now.set(new Date()), CLOCK_TICK_MS);
    inject(DestroyRef).onDestroy(() => {
      clearInterval(clock);
      this.destroyed = true;
    });

    // Any mutation, filter or course change can leave the requested page past the
    // end (e.g. cancelling the only OPEN goal of the last filtered page). The pager
    // is hidden on an empty page, so the list moves back to the last page that exists.
    effect(() => {
      if (this.goalsResource.isLoading() || this.goalsResource.error()) return;
      const response = this.goalsResource.value();
      if (
        !response ||
        response.content.length > 0 ||
        response.page.number !== untracked(() => this.page())
      ) {
        return;
      }
      const lastPage = Math.max(0, response.page.totalPages - 1);
      if (untracked(() => this.page()) > lastPage) this.page.set(lastPage);
    });
  }

  private reloadGoals(): void {
    this.goalsResource.reload();
    this.benefitCounts.forEach(resource => resource.reload());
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

  readonly forbidden = computed(
    () => !this.canEdit() || isMarketForbidden(this.goalsResource.error()),
  );

  readonly loadingFirstTime = computed(
    () => this.goalsResource.isLoading() && !this.goalsResource.hasValue(),
  );

  readonly errorMessage = computed(() => {
    const err = this.goalsResource.error();
    if (!err || isMarketForbidden(err)) return undefined;
    this.i18n.lang();
    return marketErrorMessage(
      this.i18n,
      err,
      this.i18n.t('marketplace.manage.loadCatalogFallback'),
    );
  });

  readonly statusOptions = computed<(GenericFilterChipOption & { readonly id: string })[]>(() => {
    this.i18n.lang();
    return STATUS_TABS.map(status => ({
      id: status,
      value: status,
      label: this.i18n.t(`marketplace.professor.goals.status.${status}`),
    }));
  });

  readonly statusTabs = this.statusOptions;

  readonly benefitOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    return BENEFIT_VALUES.map((value, index) => {
      const resource = this.benefitCounts[index];
      return {
        value,
        label: this.i18n.t(`marketplace.professor.goals.benefit.${value}`),
        count: resource.error() ? undefined : resource.value()?.page.totalElements,
      };
    });
  });

  readonly hasFilters = computed(
    () => this.selectedStatus() !== 'ALL' || this.hasBenefitOrSearch(),
  );

  /** How many filters of the filters popover (not the search) are away from "all". */
  readonly activeFiltersCount = computed(
    () => Number(this.selectedStatus() !== 'ALL') + Number(this.benefitFilter() !== 'ALL'),
  );

  /** The server page and totals are authoritative, including while filters are active. */
  readonly listTotal = this.totalElements;
  readonly shownPage = this.page;
  readonly displayedGoals = this.goals;

  readonly filteredEmptyTitle = computed(() =>
    !this.hasBenefitOrSearch()
      ? 'marketplace.goals.manage.filteredEmptyTitle'
      : 'marketplace.professor.goals.noMatch',
  );

  readonly countLabel = computed(() => {
    this.i18n.lang();
    const count = this.listTotal();
    return count === 1
      ? this.i18n.t('marketplace.professor.goals.countOne')
      : this.i18n.t('marketplace.professor.goals.countMany', { count });
  });

  readonly createLink = computed(() => this.link(this.courseId(), 'goals', 'publish'));

  clearFilters(): void {
    this.searchQuery.set('');
    this.clearPanelFilters();
  }

  /** Resets the filters of the popover and leaves the search as it is. */
  clearPanelFilters(): void {
    this.benefitFilter.set('ALL');
    this.onStatusChange('ALL');
  }

  // Action modals state
  readonly publishModalOpen = signal(false);
  private readonly publishTargetId = signal<number | null>(null);
  readonly cancelModalOpen = signal(false);
  readonly discardModalOpen = signal(false);
  readonly activeGoalId = signal<number | null>(null);
  readonly actionInFlight = signal<number | null>(null);

  openPublishModal(goalId: number): void {
    if (this.readOnly() || this.actionInFlight() !== null) return;
    this.opener = overlayTrigger(this.document);
    this.publishTargetId.set(goalId);
    this.publishModalOpen.set(true);
  }

  confirmPublish(): void {
    const goalId = this.publishTargetId();
    this.publishTargetId.set(null);
    this.publishModalOpen.set(false);
    if (goalId !== null) this.onPublishDraft(goalId);
  }

  onPublishDraft(goalId: number): void {
    if (this.readOnly() || this.actionInFlight() !== null) return;
    this.actionInFlight.set(goalId);
    this.focusStableTarget();
    this.goalsService.publish(this.courseId(), goalId).subscribe({
      next: () => {
        this.celebration.play(goalId);
        this.actionInFlight.set(null);
        this.toast.success(this.i18n.t('marketplace.goals.manage.toasts.published'));
        this.reloadGoals();
      },
      error: (err: unknown) => {
        this.actionInFlight.set(null);
        this.restoreFocus();
        this.toast.error(
          marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.goals.manage.toasts.error')),
        );
      },
    });
  }

  /**
   * The kit removes the focused dialog on confirm and the trigger is disabled while the request
   * runs, so focus would sit on <body> until the response. Focus moves to a stable page target
   * right away and stays there when the request succeeds.
   */
  private focusStableTarget(): void {
    if (this.destroyed) return;
    afterNextRender(
      () => {
        if (!this.destroyed) this.results()?.nativeElement.focus();
      },
      { injector: this.injector },
    );
  }

  /**
   * Returns focus to the recorded trigger when it is still there and enabled (the dialog was
   * dismissed or the request failed; it re-enables once the in-flight state clears), otherwise to
   * the stable page target.
   */
  private restoreFocus(): void {
    const opener = this.opener;
    this.opener = null;
    if (this.destroyed) return;
    afterNextRender(
      () => {
        if (this.destroyed) return;
        if (opener?.isConnected && !opener.matches(':disabled')) opener.focus();
        else this.results()?.nativeElement.focus();
      },
      { injector: this.injector },
    );
  }

  openCancelModal(goalId: number): void {
    if (this.readOnly() || this.actionInFlight() !== null) return;
    this.opener = overlayTrigger(this.document);
    this.activeGoalId.set(goalId);
    this.cancelModalOpen.set(true);
  }

  openDiscardModal(goalId: number): void {
    if (this.readOnly() || this.actionInFlight() !== null) return;
    this.opener = overlayTrigger(this.document);
    this.activeGoalId.set(goalId);
    this.discardModalOpen.set(true);
  }

  /** The dialog was dismissed (button or Esc): nothing was sent, focus goes back to the trigger. */
  dismissDialog(): void {
    this.closeModals();
    this.publishTargetId.set(null);
    this.restoreFocus();
  }

  closeModals(): void {
    this.cancelModalOpen.set(false);
    this.discardModalOpen.set(false);
    this.activeGoalId.set(null);
  }

  confirmCancel(): void {
    const goalId = this.activeGoalId();
    if (!goalId || this.readOnly() || this.actionInFlight() !== null) return;

    this.actionInFlight.set(goalId);

    this.focusStableTarget();
    this.goalsService.cancel(this.courseId(), goalId).subscribe({
      next: () => {
        this.actionInFlight.set(null);
        this.closeModals();
        this.toast.success(this.i18n.t('marketplace.goals.manage.toasts.cancelled'));
        this.reloadGoals();
      },
      error: (err: unknown) => {
        this.actionInFlight.set(null);
        this.restoreFocus();
        this.toast.error(
          marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.goals.manage.toasts.error')),
        );
      },
    });
  }

  confirmDiscard(): void {
    const goalId = this.activeGoalId();
    if (!goalId || this.readOnly() || this.actionInFlight() !== null) return;

    this.actionInFlight.set(goalId);

    this.focusStableTarget();
    this.goalsService.discard(this.courseId(), goalId).subscribe({
      next: () => {
        this.actionInFlight.set(null);
        this.closeModals();
        this.toast.success(this.i18n.t('marketplace.goals.manage.toasts.discarded'));
        if (this.goals().length === 1 && this.page() > 0) {
          this.page.update(p => p - 1);
        }
        this.reloadGoals();
      },
      error: (err: unknown) => {
        this.actionInFlight.set(null);
        this.restoreFocus();
        this.toast.error(
          marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.goals.manage.toasts.error')),
        );
      },
    });
  }
}
