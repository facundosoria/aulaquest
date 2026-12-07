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
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import { Subscription, finalize } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericModal,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericStat,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTableRowDetail,
  GenericTextarea,
  GenericTitle,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { RegionalFormatService } from '../../../../core/format';
import { errorCodeMessage, userErrorMessage } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  BreadcrumbService,
  PageCrumb,
  ParentCrumb,
} from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { NavigationHistoryService } from '../../../../core/layout/navigation/navigation-history.service';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import {
  PAGE_SIZE,
  PAGE_SIZE_OPTIONS,
  lastPageIndex,
  persistedPageSize,
} from '../../../../core/pagination';
import { ResourceInvalidationService } from '../../../../core/realtime/resource-invalidation.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { debouncedSearch } from '../../../../core/utils/debounced-search';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { ListFilterBarComponent } from '../../../../shared/ui/list-filter-bar/list-filter-bar.component';
import { UserMiniProfileComponent } from '../../../../shared/ui/user-mini-profile/user-mini-profile.component';
import { cohortDisplayName } from '../../../courses/data-access/cohort-settings.models';
import { challengeErrorStatus } from '../../data-access/challenge-error-message';
import {
  EMPTY_TRACKING_SUMMARY,
  TrackingAttempt,
  TrackingContext,
  TrackingPage,
  TrackingPageQuery,
  TrackingRow,
  TrackingSort,
  TrackingSummary,
  canAnnulAttempt,
  isVariantAttempt,
  trackingState,
} from '../../data-access/submission-tracking.models';
import {
  SubmissionTrackingService,
  TRACKING_MAX_PAGE_SIZE,
} from '../../data-access/submission-tracking.service';
import { variantLabel } from '../../practical-challenges/data-access/challenge-variants.rules';
import {
  CourseIntegrityRow,
  similarityPercent,
} from '../../practical-challenges/evidence/data-access/evidence-integrity';
import { IntegrityBoardService } from '../../practical-challenges/evidence/data-access/integrity-board.service';
import { EvidenceEntryLinkComponent } from '../../practical-challenges/evidence/ui/evidence-entry-link/evidence-entry-link.component';

/** Per-student attempt history state loaded lazily on row expand. */
export interface StudentHistoryEntry {
  readonly state: 'loading' | 'ready' | 'error';
  readonly attempts: readonly TrackingAttempt[];
}

/** Attempt currently targeted by the annulment modal, from either a row or its history detail. */
export interface AnnulmentTarget {
  readonly row: TrackingRow;
  readonly attempt: TrackingAttempt;
}

const RIGHT_ALIGNED_COLUMNS = new Set(['score', 'attempts', 'signals', 'similarity']);
const SECONDARY_COLUMNS = new Set(['variant', 'started', 'attempts', 'signals', 'similarity']);

const samePageQuery = (
  a: TrackingPageQuery | undefined,
  b: TrackingPageQuery | undefined,
): boolean => JSON.stringify(a) === JSON.stringify(b);

/** Teacher tracking is scoped by the challenge route and the explicit cohort query parameter. */
// ui-review: student submission tracking is a dense data table; a cards view adds nothing.
@Component({
  selector: 'app-submission-tracking-page',
  imports: [
    AnnouncePaginationDirective,
    BackLinkComponent,
    ErrorStateComponent,
    ListFilterBarComponent,
    OverlayFocusDirective,
    TPipe,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericModal,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    GenericSkeleton,
    GenericStat,
    GenericTable,
    GenericTableCell,
    GenericTableRowDetail,
    GenericTextarea,
    GenericTitle,
    GenericTooltip,
    EvidenceEntryLinkComponent,
    UserMiniProfileComponent,
  ],
  templateUrl: './submission-tracking-page.component.html',
  styleUrl: './submission-tracking-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SubmissionTrackingPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly service = inject(SubmissionTrackingService);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly integrityBoard = inject(IntegrityBoardService);
  private readonly toast = inject(ToastService);
  private readonly permissions = inject(PermissionsService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  readonly i18n = inject(I18nPort);
  private readonly breadcrumbs = inject(BreadcrumbService);
  protected readonly navigationOrigin = inject(NavigationHistoryService).challengeOrigin;

  private readonly params = toSignal(this.route.paramMap, {
    initialValue: this.route.snapshot.paramMap,
  });
  private readonly query = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  private readonly heading = viewChild<unknown, ElementRef<HTMLElement>>('heading', {
    read: ElementRef,
  });
  private readonly results = viewChild<ElementRef<HTMLElement>>('results');

  readonly context = computed<TrackingContext | undefined>(() => {
    const challengeId = this.params().get('challengeId')?.trim();
    const cohortId = this.query().get('cohortId')?.trim();
    return challengeId && cohortId ? { challengeId, cohortId } : undefined;
  });

  private readonly contextKey = computed(() => {
    const current = this.context();
    return current ? `${current.cohortId}|${current.challengeId}` : '';
  });

  /** Back to the actual entry screen, else the Entregas tab of the cohort, else the courses list. */
  readonly backTree = computed(() => {
    const origin = this.navigationOrigin();
    if (origin) return origin.tree;
    const prefix = organizationPathPrefix(this.router.url);
    const cohortId = this.context()?.cohortId;
    return cohortId
      ? this.router.createUrlTree([
          scopeOrganizationPath(prefix, '/courses'),
          cohortId,
          'submissions',
        ])
      : this.router.createUrlTree([scopeOrganizationPath(prefix, '/courses')]);
  });

  /** Destination label matching `backTree()`. */
  readonly backLinkLabel = computed(() => {
    this.i18n.lang();
    const origin = this.navigationOrigin();
    if (origin?.label) return origin.label;
    return this.context()?.cohortId
      ? this.i18n.t('courses.routes.gradesSubmissions.title')
      : this.i18n.t('navbar.items.courses');
  });

  readonly backLinkAriaLabel = computed(() =>
    this.i18n.t('common.actions.backTo', { name: this.backLinkLabel() }),
  );

  readonly headerResource = this.service.headerResource(this.context);
  readonly header = computed(() =>
    this.headerResource.hasValue() ? this.headerResource.value() : undefined,
  );

  readonly parentCrumb = computed<ParentCrumb>(() => {
    const cohortId = this.context()?.cohortId;
    if (cohortId) {
      const cohort = this.header()?.cohort;
      const courseLabel = cohort ? cohortDisplayName(cohort) : null;
      const crumbs: PageCrumb[] = [
        { label: this.i18n.t('navbar.items.courses'), path: '/courses' },
      ];
      if (courseLabel) {
        crumbs.push({
          label: courseLabel,
          path: `/courses/${encodeURIComponent(cohortId)}/general`,
        });
      }
      crumbs.push({
        label: this.i18n.t('courses.routes.gradesSubmissions.title'),
        path: `/courses/${encodeURIComponent(cohortId)}/submissions`,
      });
      return crumbs;
    }
    return null;
  });

  readonly summaryResource = this.service.summaryResource(this.context);

  private readonly lastSummary = linkedSignal<
    { contextKey: string; value: TrackingSummary | undefined },
    TrackingSummary | undefined
  >({
    source: () => ({
      contextKey: this.contextKey(),
      value: this.summaryResource.hasValue() ? this.summaryResource.value() : undefined,
    }),
    computation: ({ contextKey, value }, previous) =>
      value ?? (previous?.source.contextKey === contextKey ? previous.value : undefined),
  });

  readonly summary = computed<TrackingSummary>(() => this.lastSummary() ?? EMPTY_TRACKING_SUMMARY);

  /** Search box: waits 300 ms before asking the server, Enter applies immediately. */
  private readonly searchBox = debouncedSearch();
  readonly search = this.searchBox.text;

  readonly sort = signal<TrackingSort>('name');
  /** Toggle owned by the theoretical subclass; switches paging to Motor's attempts view. */
  readonly hideNotStarted = signal(false);

  readonly effectiveSort = computed<TrackingSort>(() =>
    this.hideNotStarted() && this.sort() === 'name' ? 'started_at_desc' : this.sort(),
  );

  readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  protected readonly maxPageSize = TRACKING_MAX_PAGE_SIZE;

  /** Zero-based page index; resets to 0 whenever context, search, sort, page size or toggle changes. */
  readonly page = linkedSignal<unknown, number>({
    source: () => ({
      contextKey: this.contextKey(),
      search: this.searchBox.applied(),
      sort: this.effectiveSort(),
      size: this.pageSize(),
      hideNotStarted: this.hideNotStarted(),
    }),
    computation: () => 0,
  });

  readonly pageQuery = computed<TrackingPageQuery | undefined>(
    () => {
      const context = this.context();
      if (!context) return undefined;
      return {
        context,
        page: this.page(),
        size: this.pageSize(),
        search: this.searchBox.applied(),
        sort: this.effectiveSort(),
        hideNotStarted: this.hideNotStarted(),
      };
    },
    { equal: samePageQuery },
  );

  readonly pageResource = this.service.pageResource(this.pageQuery);

  /** Keeps the last loaded page visible while reloading or after a failed reload for the same context. */
  readonly lastPage = linkedSignal<
    { contextKey: string; value: TrackingPage | undefined },
    TrackingPage | undefined
  >({
    source: () => ({
      contextKey: this.contextKey(),
      value: this.pageResource.hasValue() ? this.pageResource.value() : undefined,
    }),
    computation: ({ contextKey, value }, previous) =>
      value ?? (previous?.source.contextKey === contextKey ? previous.value : undefined),
  });

  /**
   * Background reads triggered by server push must not mark results `aria-busy` or flash an error
   * callout over the page already on screen.
   */
  private readonly backgroundRead = signal(false);
  private readonly silentFailure = signal(false);
  private readonly shouldFocusResultsAfterLoad = signal(false);

  private readonly endBackgroundRead = effect(() => {
    const loading = this.pageResource.isLoading();
    const failed = this.pageResource.status() === 'error';
    untracked(() => {
      if (loading) {
        if (!this.backgroundRead()) this.silentFailure.set(false);
        return;
      }
      this.silentFailure.set(failed && this.backgroundRead());
      this.backgroundRead.set(false);
    });
  });

  readonly isRefreshing = computed(
    () => this.pageResource.isLoading() && !!this.lastPage() && !this.backgroundRead(),
  );

  readonly isPageError = computed(
    () => this.pageResource.status() === 'error' && !!this.lastPage() && !this.silentFailure(),
  );

  /** Initial load of the screen (no header or no page on screen yet). */
  readonly loadingInFront = computed(
    () =>
      (this.headerResource.isLoading() && !this.header()) ||
      (this.pageResource.isLoading() && !this.lastPage()),
  );

  readonly hasFatalError = computed(
    () =>
      (!this.header() && this.headerResource.status() === 'error') ||
      (!this.lastPage() && this.pageResource.status() === 'error'),
  );

  /**
   * Whether a row belongs to the tracking. Every student does here; a challenge that only some
   * students may start leaves the others out of the page on screen (server totals stay global).
   * @param _row the row of one student
   * @returns true to show it
   */
  protected isTracked(_row: TrackingRow): boolean {
    return true;
  }

  readonly rows = computed<TrackingRow[]>(() =>
    (this.lastPage()?.rows ?? []).filter(row => this.isTracked(row)),
  );
  readonly totalRows = computed<number>(() => this.lastPage()?.total ?? 0);
  readonly isTooBroadSearch = computed<boolean>(() => this.lastPage()?.tooBroad === true);
  readonly activeFilterCount = computed(
    () => (this.search().trim() ? 1 : 0) + (this.hideNotStarted() ? 1 : 0),
  );
  readonly barTotal = computed<number | null>(() => {
    if (this.isTooBroadSearch()) return null;
    return this.lastPage() ? this.totalRows() : null;
  });

  readonly sortOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const options: GenericSelectOption[] = [];
    if (!this.hideNotStarted()) {
      options.push({ value: 'name', label: this.i18n.t('submissionTracking.sort.name') });
    }
    options.push(
      { value: 'started_at_desc', label: this.i18n.t('submissionTracking.sort.recent') },
      { value: 'status', label: this.i18n.t('submissionTracking.sort.status') },
      { value: 'score_desc', label: this.i18n.t('submissionTracking.sort.scoreDesc') },
      { value: 'score_asc', label: this.i18n.t('submissionTracking.sort.scoreAsc') },
    );
    return options;
  });

  /** Expanded student row keys (`rowKey="id"` = `studentId`) for lazy attempt history. */
  readonly expandedRowKeys = signal<string[]>([]);
  private readonly historyCache = signal<ReadonlyMap<string, StudentHistoryEntry>>(new Map());
  private readonly historyReads = new Map<string, Subscription>();

  readonly canExpandRow = (row: GenericTableRow): boolean =>
    (this.rowMap().get(String(row['id']))?.attemptCount ?? 0) > 0;

  /**
   * Watches server-pushed attempt invalidations for this course and challenge, reloading the
   * current page, summary, and any open row history without resetting page, search, or sort.
   */
  private readonly watching = inject(ResourceInvalidationService).watch(
    'course-attempts',
    () => {
      const current = this.context();
      return current ? { courseId: current.cohortId, challengeId: current.challengeId } : null;
    },
    () => this.reloadInBackground(),
  );

  readonly selected = signal<AnnulmentTarget | null>(null);
  readonly reason = signal('');
  readonly submitted = signal(false);
  readonly submitting = signal(false);
  readonly mutationError = signal('');
  readonly reasonError = computed(() =>
    this.submitted() && !this.reason().trim()
      ? this.i18n.t('submissionTracking.reasonRequired')
      : '',
  );
  readonly canWrite = computed(() => {
    const role = this.header()?.cohort.professorRole;
    return role === 'PROFESSOR' || role === 'GESTOR';
  });
  readonly canReviewEvidence = computed(() => this.permissions.can('viewAttemptEvidence'));
  /** The evidence route belongs to the practical slice, so a theoretical challenge has none. */
  readonly showsEvidence = computed(
    () => this.canReviewEvidence() && this.header()?.challenge.type === 'PRACTICAL',
  );
  /**
   * Load failure text: the text of a specific backend `code` first, then this screen's 403 text
   * (the generic `access-denied` type must not replace it), then the agreed type text or the
   * screen text. Never the backend detail.
   */
  readonly errorMessage = computed(() => {
    this.i18n.lang();
    const resourceError: unknown = this.headerResource.error() ?? this.pageResource.error();
    const error =
      resourceError instanceof Error && resourceError.cause ? resourceError.cause : resourceError;
    // Motor's 403 arrives as `ApiError` through the interceptor, a raw one as `HttpErrorResponse`.
    return (
      errorCodeMessage(error, this.i18n) ??
      (challengeErrorStatus(error) === 403
        ? this.i18n.t('submissionTracking.forbidden')
        : userErrorMessage(error, this.i18n, this.i18n.t('submissionTracking.loadError')))
    );
  });
  /** Hook of the theoretical tracking, which extends this page: whether a row opens its delivery. */
  readonly showsTeacherReview = computed(() => false);
  /** The variant column appears only when some latest attempt of the page ran on a variant. */
  readonly showsVariants = computed(() =>
    this.rows().some(row => row.attempt !== null && isVariantAttempt(row.attempt)),
  );
  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const keys = this.showsVariants()
      ? ['student', 'variant', 'state', 'started', 'score', 'attempts']
      : ['student', 'state', 'started', 'score', 'attempts'];
    // The signals sit next to the attempts for who may read the evidence of a practical challenge.
    const withSignals = this.showsEvidence() ? [...keys, 'signals', 'similarity'] : keys;
    // Capability-only reviewers need the action column for the evidence hand-off.
    const hasActions = this.canWrite() || this.showsEvidence() || this.showsTeacherReview();
    return (hasActions ? [...withSignals, 'action'] : withSignals).map(key => ({
      key,
      header: this.i18n.t(
        key === 'variant' ? 'challengeVariants.columns.label' : 'submissionTracking.columns.' + key,
      ),
      ...(RIGHT_ALIGNED_COLUMNS.has(key) ? { align: 'right' as const } : {}),
      ...(SECONDARY_COLUMNS.has(key) ? { priority: 'secondary' as const } : {}),
    }));
  });
  /** The signals of each attempt of the challenge, by attempt id; empty until they are read. */
  private readonly board = signal<ReadonlyMap<string, CourseIntegrityRow>>(new Map());
  /** Whether the signals are being read, were read, or could not be read. */
  readonly boardState = signal<'idle' | 'loading' | 'ready' | 'failed'>('idle');
  private boardRead?: Subscription;
  readonly tableRows = computed<GenericTableRow[]>(() => this.rows().map(row => ({ id: row.id })));
  readonly rowMap = computed(() => new Map(this.rows().map(row => [row.id, row])));

  constructor() {
    this.breadcrumbs.bindParentCrumb(() => this.parentCrumb());
    effect(() => {
      this.contextKey();
      untracked(() => {
        this.selected.set(null);
        this.mutationError.set('');
        this.expandedRowKeys.set([]);
        this.dropHistoryCache();
      });
    });
    effect(() => {
      const tracked = this.context();
      const wanted = this.showsEvidence();
      untracked(() => this.readBoard(wanted ? tracked : undefined));
    });
    effect(() => {
      const keys = this.expandedRowKeys();
      const context = this.context();
      if (!context) return;
      untracked(() => {
        for (const studentId of keys) {
          if (!this.historyCache().has(studentId)) {
            this.loadStudentHistory(context, studentId);
          }
        }
      });
    });
    effect(() => {
      const result = this.pageResource.hasValue() ? this.pageResource.value() : undefined;
      if (!result) return;
      untracked(() => {
        const currentPage = this.page();
        if (result.rows.length === 0 && result.total > 0 && currentPage > 0) {
          this.page.set(lastPageIndex(result.total, this.pageSize()));
          return;
        }
        if (this.shouldFocusResultsAfterLoad()) {
          this.shouldFocusResultsAfterLoad.set(false);
          this.results()?.nativeElement.focus();
        }
      });
    });
    this.destroyRef.onDestroy(() => {
      this.boardRead?.unsubscribe();
      this.dropHistoryCache();
    });
    afterNextRender(() => this.heading()?.nativeElement.focus());
  }

  /**
   * Reads the current page and summary again in the background without flashing skeletons or error
   * callouts. Clears cached attempt histories so expanded rows reload fresh attempts too.
   */
  protected reloadInBackground(): void {
    if (!this.context()) return;
    this.backgroundRead.set(true);
    this.clearHistoryCache();
    this.pageResource.reload();
    this.summaryResource.reload();
  }

  /** Explicit retry triggered by the user from an error state or callout. */
  reloadAll(): void {
    this.clearHistoryCache();
    if (!this.header()) this.headerResource.reload();
    this.pageResource.reload();
    this.summaryResource.reload();
  }

  applySearchNow(): void {
    this.searchBox.applyNow();
  }

  clearFilters(): void {
    this.searchBox.clear();
    this.hideNotStarted.set(false);
  }

  setSort(value: string): void {
    if (
      value === 'name' ||
      value === 'started_at_desc' ||
      value === 'status' ||
      value === 'score_desc' ||
      value === 'score_asc'
    ) {
      this.sort.set(value);
    }
  }

  onPageChange(nextPage: number): void {
    this.shouldFocusResultsAfterLoad.set(true);
    this.page.set(nextPage);
  }

  onPageSizeChange(size: number): void {
    this.shouldFocusResultsAfterLoad.set(true);
    this.pageSize.set(size);
  }

  historyOf(studentId: string): StudentHistoryEntry | undefined {
    return this.historyCache().get(studentId);
  }

  retryStudentHistory(studentId: string): void {
    const context = this.context();
    if (!context) return;
    this.loadStudentHistory(context, studentId);
  }

  protected clearHistoryCache(): void {
    this.dropHistoryCache();
    const context = this.context();
    if (!context) return;
    for (const studentId of this.expandedRowKeys()) {
      this.loadStudentHistory(context, studentId);
    }
  }

  private dropHistoryCache(): void {
    for (const subscription of this.historyReads.values()) {
      subscription.unsubscribe();
    }
    this.historyReads.clear();
    this.historyCache.set(new Map());
  }

  private loadStudentHistory(context: TrackingContext, studentId: string): void {
    this.historyReads.get(studentId)?.unsubscribe();
    this.setHistoryEntry(studentId, { state: 'loading', attempts: [] });
    const subscription = this.service.studentHistory(context, studentId).subscribe({
      next: attempts => {
        if (!this.sameContext(context)) return;
        this.setHistoryEntry(studentId, { state: 'ready', attempts });
      },
      error: () => {
        if (!this.sameContext(context)) return;
        this.setHistoryEntry(studentId, { state: 'error', attempts: [] });
      },
    });
    this.historyReads.set(studentId, subscription);
  }

  private setHistoryEntry(studentId: string, entry: StudentHistoryEntry): void {
    this.historyCache.update(current => {
      const next = new Map(current);
      next.set(studentId, entry);
      return next;
    });
  }

  /** Reads the signals of the challenge in the background, so a slow read never holds the table. */
  private readBoard(tracked: TrackingContext | undefined): void {
    this.boardRead?.unsubscribe();
    this.board.set(new Map());
    if (!tracked) {
      this.boardState.set('idle');
      return;
    }
    this.boardState.set('loading');
    this.boardRead = this.integrityBoard.board(tracked.cohortId, tracked.challengeId).subscribe({
      next: board => {
        this.board.set(board);
        this.boardState.set('ready');
      },
      error: () => this.boardState.set('failed'),
    });
  }

  /** Signals to review of an attempt, a dash while unknown. */
  signalsLabel(row: TrackingRow): string {
    const signals = this.signalsOf(row);
    return signals ? String(signals.priorityCount) : this.pendingLabel(row);
  }

  /** Highest similarity of an attempt with another submission of the course, a dash when it has none. */
  similarityLabel(row: TrackingRow): string {
    const signals = this.signalsOf(row);
    if (!signals) return this.pendingLabel(row);
    return signals.maxSimilarity === null ? '—' : `${similarityPercent(signals.maxSimilarity)} %`;
  }

  private signalsOf(row: TrackingRow): CourseIntegrityRow | undefined {
    return row.attempt ? this.board().get(row.attempt.attemptId) : undefined;
  }

  private pendingLabel(row: TrackingRow): string {
    return row.attempt && this.boardState() === 'loading' ? '…' : '—';
  }

  rowFor(row: GenericTableRow): TrackingRow {
    return this.rowMap().get(String(row['id']))!;
  }

  studentLabel(row: TrackingRow): string {
    return row.name ?? this.i18n.t('submissionTracking.unknownName');
  }

  attemptCountLabel(row: TrackingRow): string {
    if (row.attemptCount <= 0) return '—';
    return row.attemptCount === 1
      ? this.i18n.t('submissionTracking.attemptsCountOne')
      : this.i18n.t('submissionTracking.attemptsCount', { count: row.attemptCount });
  }

  stateLabel(row: TrackingRow): string {
    return this.attemptStateLabel(row.attempt);
  }

  attemptStateLabel(attempt: TrackingAttempt | null): string {
    return this.i18n.t('submissionTracking.states.' + trackingState(attempt));
  }

  /**
   * Variant the attempt ran on: its number in the pool when the pool can be read, else its id
   * shortened. An attempt on the base itself is named as the base.
   */
  variantText(row: TrackingRow): string {
    const attempt = row.attempt;
    if (!attempt) return '—';
    if (!isVariantAttempt(attempt)) return this.i18n.t('challengeVariants.base');
    const variantId = attempt.variantId ?? '';
    const pool = this.lastPage()?.variantPool ?? null;
    if (pool?.some(item => item.id === variantId)) {
      const label = variantLabel({ id: variantId, challengeId: attempt.challengeId }, pool);
      if (label.kind === 'variant') {
        return this.i18n.t('challengeVariants.variantNumber', { number: label.number });
      }
    }
    return this.i18n.t('challengeVariants.review.variantFallback', { id: variantId.slice(0, 8) });
  }

  /** Outlined badges mark closures without an academic result, apart from a failed grade. */
  stateAppearance(row: TrackingRow): 'soft' | 'outline' {
    return this.attemptStateAppearance(row.attempt);
  }

  attemptStateAppearance(attempt: TrackingAttempt | null): 'soft' | 'outline' {
    return ['cancelled', 'expired', 'abandoned', 'failed'].includes(trackingState(attempt))
      ? 'outline'
      : 'soft';
  }

  stateTone(row: TrackingRow): 'primary' | 'gold' | 'success' | 'danger' | 'neutral' {
    return this.attemptStateTone(row.attempt);
  }

  attemptStateTone(
    attempt: TrackingAttempt | null,
  ): 'primary' | 'gold' | 'success' | 'danger' | 'neutral' {
    switch (trackingState(attempt)) {
      case 'solving':
      case 'provisioning':
        return 'primary';
      case 'awaitingCorrection':
        return 'gold';
      case 'passed':
        return 'success';
      case 'cancelled':
      case 'notPassed':
        return 'danger';
      default:
        return 'neutral';
    }
  }

  startedLabel(row: TrackingRow): string {
    return this.attemptStartedLabel(row.attempt);
  }

  attemptStartedLabel(attempt: TrackingAttempt | null): string {
    const date = attempt?.startedAt;
    if (!date) return '—';
    const parsed = new Date(date);
    return Number.isNaN(parsed.getTime()) ? '—' : this.regionalFormat.dateTime(date);
  }

  /** Score that counts (el equipo del módulo-HU41): the effective one when the engine reports it. */
  scoreLabel(row: TrackingRow): string {
    return this.attemptScoreLabel(row.attempt);
  }

  attemptScoreLabel(attempt: TrackingAttempt | null): string {
    const score = attempt?.effectiveScore ?? attempt?.score;
    // Motor returns a raw corrector score, not a guaranteed /100 scale.
    return score == null ? '—' : this.formatScore(score);
  }

  /** Original score, shown only when the retry penalty changed it. */
  rawScoreLabel(row: TrackingRow): string {
    return this.attemptRawScoreLabel(row.attempt);
  }

  attemptRawScoreLabel(attempt: TrackingAttempt | null): string {
    if (attempt?.effectiveScore == null || attempt.score == null) return '';
    if (attempt.effectiveScore === attempt.score) return '';
    return this.i18n.t('submissionTracking.rawScore', { score: this.formatScore(attempt.score) });
  }

  private formatScore(score: number): string {
    return this.regionalFormat.number(score);
  }

  /** Whether the row's latest attempt offers annulment; closed attempts show no button. */
  annullable(row: TrackingRow): boolean {
    return this.canAnnulSpecificAttempt(row.attempt);
  }

  /** Whether any specific attempt (latest or from history detail) can be annulled. */
  canAnnulSpecificAttempt(attempt: TrackingAttempt | null): boolean {
    return this.canWrite() && canAnnulAttempt(attempt);
  }

  canAnnul(row: TrackingRow, attempt: TrackingAttempt | null = row.attempt): boolean {
    return this.canAnnulSpecificAttempt(attempt) && !this.submitting();
  }

  annulLabel(row: TrackingRow): string {
    return this.i18n.t('submissionTracking.annulFor', { name: this.studentLabel(row) });
  }

  annulAttemptLabel(row: TrackingRow, attempt: TrackingAttempt): string {
    if (attempt.attemptNumber === null) return this.annulLabel(row);
    return this.i18n.t('submissionTracking.annulAttemptFor', {
      number: attempt.attemptNumber,
      name: this.studentLabel(row),
    });
  }

  openAnnulment(row: TrackingRow, attempt: TrackingAttempt | null = row.attempt): void {
    if (!attempt || !this.canAnnul(row, attempt)) return;
    this.reason.set('');
    this.submitted.set(false);
    this.mutationError.set('');
    this.selected.set({ row, attempt });
  }

  closeAnnulment(): void {
    if (!this.submitting()) this.selected.set(null);
  }

  submitAnnulment(event: Event): void {
    event.preventDefault();
    this.submitted.set(true);
    const target = this.selected();
    const context = this.context();
    if (!context || !target || !this.canAnnul(target.row, target.attempt)) return;
    if (this.reasonError()) {
      afterNextRender(
        () =>
          this.host.nativeElement
            .querySelector<HTMLElement>('.annul-form [aria-invalid="true"]')
            ?.focus(),
        { injector: this.injector },
      );
      return;
    }
    this.submitting.set(true);
    this.mutationError.set('');
    this.service
      .annul(context, target.attempt.attemptId, this.reason())
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.submitting.set(false)),
      )
      .subscribe({
        next: () => {
          if (!this.sameContext(context)) return;
          this.selected.set(null);
          this.toast.success(this.i18n.t('submissionTracking.annulled'));
          this.clearHistoryCache();
          this.pageResource.reload();
          this.summaryResource.reload();
        },
        error: (error: unknown) => {
          if (!this.sameContext(context)) return;
          this.mutationError.set(
            errorCodeMessage(error, this.i18n) ??
              this.i18n.t(
                challengeErrorStatus(error) === 409
                  ? 'submissionTracking.closedError'
                  : challengeErrorStatus(error) === 403
                    ? 'submissionTracking.forbidden'
                    : 'submissionTracking.annulError',
              ),
          );
        },
      });
  }

  private sameContext(context: TrackingContext): boolean {
    return (
      this.context()?.challengeId === context.challengeId &&
      this.context()?.cohortId === context.cohortId
    );
  }
}
