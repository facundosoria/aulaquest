import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericListItem,
  GenericPagination,
  GenericSkeleton,
  GenericTitle,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { TPipe } from '../../../../../../core/i18n';
import {
  MAX_PAGE_SIZE,
  PAGE_SIZE_OPTIONS,
  persistedViewPageSize,
} from '../../../../../../core/pagination';
import { ErrorStateComponent } from '../../../../../../core/ui/error-state/error-state.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import { SurveyComment } from '../../data-access/survey-comments.models';
import { COMMENTS_PAGE_SIZE, MAX_COMMENT_PAGES } from '../../data-access/survey-comments.service';

/** Storage key for the per-screen layout preference; falls back to the System Settings default. */
export const SURVEY_COMMENTS_VIEW_KEY = 'tpi.view.admin.kpiComments';

/** Storage key suffix for per-view page sizes, synced with the System Settings default list limit. */
export const SURVEY_COMMENTS_PAGE_SIZE_KEY = 'admin.kpiComments';

/**
 * The open comments of a survey, anonymous: only the text of each one under the question it
 * answers, in the order given (the service mixes all cohort comments once up front so order never
 * leaks upstream order), with no author, date or identifier. The parent gates on AVAILABLE CSAT
 * KPIs; upstream privacy and deployment must be verified separately (tpi-course#287/#292).
 * Supports cards/list view toggle and pagination synchronized with System Settings preferences.
 */
@Component({
  selector: 'app-survey-comments',
  imports: [
    AnnouncePaginationDirective,
    ErrorStateComponent,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericListItem,
    GenericPagination,
    GenericSkeleton,
    GenericTitle,
    GenericViewToggle,
    TPipe,
  ],
  templateUrl: './survey-comments.component.html',
  styleUrl: './survey-comments.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SurveyCommentsComponent {
  /** Shuffled comments loaded for the cohort. */
  readonly comments = input.required<SurveyComment[]>();

  /** Whether the last request failed. */
  readonly hasError = input(false);

  /** Whether the cohort comments already finished loading, empty or not. */
  readonly loaded = input(false);

  /** Whether loading stopped before all pages could be confirmed. */
  readonly truncated = input(false);

  /** Total supplied by T02, when available. */
  readonly reportedTotal = input<number | null>(null);

  protected readonly maxComments = COMMENTS_PAGE_SIZE * MAX_COMMENT_PAGES;

  /** The user requests a retry after an error. */
  readonly retry = output<void>();

  /** Cards or list layout, initialized from the per-screen choice or System Settings default. */
  readonly viewMode = signal<ViewMode>(readPersistedViewMode(SURVEY_COMMENTS_VIEW_KEY, 'cards'));

  /** Items per page for the active view; list view inherits the System Settings default limit. */
  readonly pageSize = persistedViewPageSize(() => this.viewMode(), SURVEY_COMMENTS_PAGE_SIZE_KEY);

  /** Shared options for the active layout, offered alongside custom page sizes. */
  protected readonly pageSizeOptions = computed<number[]>(() =>
    [
      ...new Set([
        ...(this.viewMode() === 'list' ? PAGE_SIZE_OPTIONS.list : PAGE_SIZE_OPTIONS.cards),
        this.pageSize(),
      ]),
    ].sort((a, b) => a - b),
  );

  protected readonly maxPageSize = MAX_PAGE_SIZE;

  /** Zero-based current page; resets to the first page when comments or page size change. */
  readonly page = linkedSignal({
    source: () => ({ comments: this.comments(), size: this.pageSize() }),
    computation: () => 0,
  });

  protected readonly total = computed(() => this.comments().length);

  protected readonly visibleComments = computed(() => {
    const size = this.pageSize();
    const start = this.page() * size;
    return this.comments().slice(start, start + size);
  });

  protected readonly showPagination = computed(
    () => this.total() > this.pageSizeOptions()[0] || this.total() > this.pageSize(),
  );

  /** Count announced to assistive technology after recovering from an initial load error. */
  protected readonly announcedCount = signal<number | null>(null);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Whether a user-triggered retry is waiting to move focus once results render. */
  private readonly pendingRetryFocus = signal(false);

  constructor() {
    effect(() => {
      const count = this.comments().length;
      const pending = this.pendingRetryFocus();
      const failed = this.hasError();
      const loaded = this.loaded();
      if (!pending) return;
      if (failed) {
        this.pendingRetryFocus.set(false);
        return;
      }
      if (!loaded) return;
      this.pendingRetryFocus.set(false);
      if (count > 0) this.announcedCount.set(count);
      afterNextRender(() => this.focusFirstOrBlock(count > 0), { injector: this.injector });
    });
  }

  protected changeViewMode(mode: ViewMode): void {
    this.viewMode.set(mode);
    persistViewMode(SURVEY_COMMENTS_VIEW_KEY, mode);
  }

  protected changePage(nextPage: number): void {
    this.page.set(nextPage);
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('.survey-comments')?.focus(),
      { injector: this.injector },
    );
  }

  protected changePageSize(nextSize: number): void {
    this.pageSize.set(nextSize);
  }

  protected askRetry(): void {
    this.pendingRetryFocus.set(true);
    this.retry.emit();
  }

  private focusFirstOrBlock(hasComments: boolean): void {
    const root = this.host.nativeElement;
    const target = hasComments
      ? (root.querySelector<HTMLElement>('.comment-card-item, .comment-row') ??
        root.querySelector<HTMLElement>('.survey-comments'))
      : root.querySelector<HTMLElement>('.survey-comments');
    target?.focus();
  }
}
