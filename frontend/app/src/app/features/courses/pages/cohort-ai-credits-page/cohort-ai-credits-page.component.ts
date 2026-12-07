import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  Injector,
  afterNextRender,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { timeout } from 'rxjs';

import {
  GenericButton,
  GenericConfirmModal,
  GenericEmptyState,
  GenericCallout,
  GenericPagination,
  GenericSearchField,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import {
  errorCodeMessage,
  errorStatus,
  userErrorMessage,
} from '../../../../core/http/user-error-message';
import { reloadAfterWrite } from '../../../../core/http/reload-after-write';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { generateUuidV4 } from '../../../../core/utils/secure-random-uuid';
import { CourseBudgetManagerComponent } from '../../../admin/slices/17-ai-consumption/pages/course-budget-manager/course-budget-manager.component';
import { cohortStatusAndDates } from '../../../admin/slices/16-teacher-panel/data-access/teacher-panel.view';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { cohortDisplayName } from '../../data-access/cohort-settings.models';
import {
  type CourseAiLeaveConfirmable,
  CourseAiUnsavedChangesRegistry,
} from '../../data-access/course-ai-unsaved-changes.guard';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../core/pagination';
import { LoggerService } from '../../../../core/logger/logger.service';
import type {
  CourseCreditQuery,
  ProfessorCreditSummary,
} from '../../data-access/course-ai-credit.models';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { formatCreditDecimal } from '../../../../shared/ai-credits/data-access/ai-credit-format';
import { marketCredits } from '../../../../shared/ai-credits/data-access/credit-distribution';
import {
  CreditEconomyV2Service,
  type CreditMarketPoolsScope,
} from '../../../../shared/ai-credits/data-access/credit-economy-v2.service';
import {
  type CreditMarketPoolDetail,
  creditMarketPoolDetailOf,
} from '../../../../shared/ai-credits/data-access/credit-market-pool.models';
import {
  CreditMarketPoolsComponent,
  MARKET_POOL_CARDS_PAGE_SIZE,
  type CreditMarketPoolsPage,
  type CreditPoolReplenishOutcome,
  type CreditPoolReplenishRequest,
} from '../../../../shared/ai-credits/ui/credit-market-pools/credit-market-pools.component';
import { CourseTabHeaderComponent } from '../../../../shared/ui/course-tab-header/course-tab-header.component';
import {
  canRetryCourseCredits,
  isTransientCourseCreditsFailure,
  createCourseCreditContext,
  sameCreditQuery,
  COURSE_CREDITS_POLL_MS,
} from '../../data-access/course-ai-credit-context';
import { pollEvery } from '../../../../core/utils/poll-every';
import { createCourseCreditRoster } from '../../data-access/course-credit-roster';
import { CourseAiCreditsService } from '../../data-access/course-ai-credits.service';
import { CourseAiConsumptionService } from '../../data-access/course-ai-consumption.service';
import { isParticipantActive } from '../../data-access/cohort-groups.models';
import {
  getParticipantDisplayName,
  isParticipantInactive,
} from '../../data-access/cohort-participant.models';
import { CourseAiSectionNavComponent } from '../../ui/course-ai-section-nav/course-ai-section-nav.component';
import { CourseAiHeaderComponent } from '../../ui/course-ai-header/course-ai-header.component';
import {
  type CoursePoolFigures,
  CourseCreditPoolHeaderComponent,
} from '../../ui/course-credit-pool-header/course-credit-pool-header.component';
import { CourseCreditAdministrationComponent } from '../course-credit-administration/course-credit-administration.component';

/** Wait for a replenishment answer, as the other credit commands; past it the outcome is unknown. */
const REPLENISH_TIMEOUT_MS = 30_000;

/**
 * A replenishment the service refused: by contract a 4xx leaves no command, lots nor version change,
 * so the next attempt is a new operation. A timeout (408), no answer or a 5xx may have applied: the
 * same request keeps its key.
 */
function replenishRefused(error: unknown): boolean {
  const status = errorStatus(error);
  return status >= 400 && status < 500 && status !== 408;
}

/**
 * Curso › IA › Créditos for the teaching team, on one screen without tabs (Servicio de LLM / Inteligencia Artificial LF3):
 *
 * 1. the course budget editor, for whoever manages it (ADMIN);
 * 2. the course credits: Total · Repartido · En Mercado · Disponible, as llm-service sends them
 *    ("En Mercado" adds up every open Market pool, all pages);
 * 3. "Dar créditos" to one, several or every student, or in equal parts;
 * 4. the students with what they received, used and still have;
 * 5. the Market packages, with "Ampliar cupo".
 *
 * Out of the demo scope and not shown: teacher contributions, the credit economy V2 panel,
 * reservations, debt and technical states. The students table has one view only (a dense list to
 * compare, never browsed as cards). USD spending belongs to Consumption.
 */
@Component({
  selector: 'app-cohort-ai-credits-page',
  imports: [
    RouterLink,
    TPipe,
    AnnouncePaginationDirective,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    ErrorStateComponent,
    CourseTabHeaderComponent,
    CourseAiSectionNavComponent,
    CourseAiHeaderComponent,
    CourseCreditPoolHeaderComponent,
    CourseCreditAdministrationComponent,
    CreditMarketPoolsComponent,
    CourseBudgetManagerComponent,
  ],
  templateUrl: './cohort-ai-credits-page.component.html',
  styleUrl: './cohort-ai-credits-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortAiCreditsPageComponent implements CourseAiLeaveConfirmable {
  readonly i18n = inject(I18nPort);
  readonly context = createCourseCreditContext();
  private readonly service = inject(CourseAiCreditsService);
  private readonly economy = inject(CreditEconomyV2Service);
  private readonly permissions = inject(PermissionsService);
  private readonly facade = inject(CohortContextFacade);
  private readonly format = inject(RegionalFormatService);
  private readonly toast = inject(ToastService);
  private readonly leaveRegistry = inject(CourseAiUnsavedChangesRegistry);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  protected readonly administration = viewChild(CourseCreditAdministrationComponent);
  private readonly budgetManager = viewChild(CourseBudgetManagerComponent);
  private readonly poolsSection = viewChild(CreditMarketPoolsComponent);
  /**
   * The course budget is written by `manageCourseAiBudget` alone, from here as from the
   * Backoffice: the cohort's write membership (which an ADMIN does not have) plays no part.
   */
  readonly canManageBudget = computed(() => this.permissions.can('manageCourseAiBudget'));
  /** The course as the budget confirmation names it, from the cohort this layout loaded. */
  readonly courseLabel = computed(() => {
    this.i18n.lang();
    const cohort = this.facade.cohort();
    if (!cohort?.courseBaseName || cohort.id !== this.context.cohortId()) return '';
    const context = cohortStatusAndDates(cohort, this.i18n.locale(), this.i18n, this.format);
    return `${cohortDisplayName(cohort)} · ${context}`;
  });

  // Course credits ---------------------------------------------------------------------------

  readonly pool = this.service.poolResource(this.context.query);
  readonly poolReady = computed(() => {
    const pool = this.pool.value();
    return (
      !this.pool.error() &&
      !this.pool.isLoading() &&
      pool?.configured === true &&
      pool.courseCohortId === this.context.query()?.cohortId &&
      pool.unit === 'CREDITS' &&
      pool.policyVersion === 'CREDITS_V1' &&
      typeof pool.distributableCredits === 'string' &&
      /^[0-9]+$/.test(pool.distributableCredits) &&
      !!pool.total &&
      /^-?[0-9]+$/.test(pool.total.credits)
    );
  });
  /** `distributable_credits` once the pool is read and valid; null otherwise. */
  readonly distributable = computed(() =>
    this.poolReady() ? (this.pool.value()?.distributableCredits ?? null) : null,
  );
  /** Market can sell credits of this course (LB5); undefined on an older llm-service. */
  readonly marketSalesEnabled = computed(() => this.pool.value()?.marketSalesEnabled);
  /** Every Market pool of the course, all pages, for "En Mercado". */
  private readonly allPools = this.economy.allMarketPoolsResource(() => {
    const cohortId = this.context.query()?.cohortId;
    return cohortId ? { cohortId } : undefined;
  });
  /** Credits of the course committed in Market; null while unknown, shown as "—". */
  readonly marketTotal = computed(() =>
    this.allPools.hasValue() && !this.allPools.error()
      ? marketCredits(this.allPools.value() ?? [])
      : null,
  );
  /** The four figures of the header, each as the service sent it. */
  readonly poolFigures = computed<CoursePoolFigures | null>(() => {
    const pool = this.pool.value();
    if (!this.poolReady() || !pool) return null;
    return {
      total: pool.total.credits,
      allocated: pool.allocated.credits,
      market: this.marketTotal(),
      distributable: pool.distributableCredits,
    };
  });

  // Market pools ---------------------------------------------------------------------------

  /** Page of the Market pools on display; another cohort starts again at the first one. */
  readonly marketPoolsPage = signal<CreditMarketPoolsPage>({
    offset: 0,
    limit: MARKET_POOL_CARDS_PAGE_SIZE,
  });
  private readonly marketPoolsScope = computed<CreditMarketPoolsScope | undefined>(() => {
    const cohortId = this.context.query()?.cohortId;
    return cohortId && this.poolReady() ? { cohortId, ...this.marketPoolsPage() } : undefined;
  });
  readonly marketPools = this.economy.marketPoolsResource(this.marketPoolsScope);
  private readonly marketPoolRead = computed<CreditMarketPoolDetail>(() =>
    this.marketPoolsScope()
      ? creditMarketPoolDetailOf({
          value: this.marketPools.hasValue() ? this.marketPools.value() : undefined,
          error: this.marketPools.error(),
          loading: this.marketPools.isLoading(),
        })
      : { kind: 'pending' },
  );
  /**
   * The detail on display. While another page of the same cohort loads, the last page shown stays,
   * instead of a skeleton that would take the keyboard focus away.
   */
  readonly marketPoolDetail = linkedSignal<
    { cohortId: string | undefined; detail: CreditMarketPoolDetail },
    CreditMarketPoolDetail
  >({
    source: () => ({ cohortId: this.marketPoolsScope()?.cohortId, detail: this.marketPoolRead() }),
    computation: (read, previous) =>
      read.detail.kind === 'loading' &&
      previous?.value.kind === 'ready' &&
      previous.source.cohortId === read.cohortId
        ? previous.value
        : read.detail,
  });
  /**
   * The section shows when Market can sell credits of the course, or when the course already has
   * pools (an older llm-service without the flag, or sales turned off later).
   */
  readonly marketPoolsVisible = computed(() => {
    const detail = this.marketPoolDetail();
    return (
      this.marketSalesEnabled() === true ||
      (detail.kind === 'ready' && (detail.total > 0 || detail.offset > 0))
    );
  });
  /**
   * Market's own "publish offer" of this course, for a teacher who can write and manage the
   * catalog (otherwise `/market` is the student's market), only while Market can sell credits.
   */
  readonly createPoolLink = computed(() => {
    const cohortId = this.context.cohortId();
    return cohortId &&
      this.marketSalesEnabled() === true &&
      this.context.canWrite() &&
      this.permissions.can('manageCourseCatalog')
      ? ['/courses', cohortId, 'market', 'publish']
      : null;
  });
  /** Pool whose replenishment is on its way. */
  readonly replenishing = signal<string | null>(null);
  /** How the last replenishment ended, for its card. */
  readonly replenishOutcome = signal<CreditPoolReplenishOutcome | null>(null);
  /**
   * The key of a replenishment that may still be applied (no answer, timeout, 5xx): the same
   * request sent again reuses it, so it never adds twice; a different one gets a new key.
   */
  private replenishAttempt: { identity: string; key: string } | null = null;

  // Students -------------------------------------------------------------------------------

  /**
   * Student chosen on their detail to receive credits (`?student=`): read once, and chosen as soon
   * as the administration can take them.
   */
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly logger = inject(LoggerService);
  private destroyed = false;
  private readonly destroyRef = inject(DestroyRef);
  private readonly requestedStudent = signal(
    this.route.snapshot?.queryParamMap?.get('student') ?? null,
  );
  readonly roster = inject(CourseAiConsumptionService).studentsRosterResource(
    () => this.context.query()?.cohortId,
  );
  /** Course roster with display names; empty when the Courses read failed. */
  private readonly rosterStudents = computed(() => {
    if (this.roster.error()) return [];
    return (this.roster.value()?.students ?? [])
      .map(student => ({
        id: student.userId,
        name: getParticipantDisplayName(student),
        inactive: isParticipantInactive(student.status),
      }))
      .filter(student => student.name !== '—');
  });
  readonly inactiveStudents = computed(
    () =>
      new Set(
        this.rosterStudents()
          .filter(student => student.inactive)
          .map(student => student.id),
      ),
  );
  readonly allocationStudents = computed(() =>
    this.roster.error()
      ? []
      : (this.roster.value()?.students ?? [])
          .filter(isParticipantActive)
          .map(student => ({ id: student.userId, name: getParticipantDisplayName(student) })),
  );
  readonly names = computed<Record<string, string>>(() =>
    Object.fromEntries(this.rosterStudents().map(student => [student.id, student.name])),
  );
  readonly rosterIncomplete = computed(
    () => !this.roster.error() && this.roster.value()?.complete !== true,
  );
  readonly errorMessage = (error: unknown): string => userErrorMessage(error, this.i18n);
  readonly canRetry = canRetryCourseCredits;
  /**
   * The light course summary, read in the background only to notice a change (a use of AI, an
   * allocation) and then read the student pages again. It is not shown.
   */
  readonly summary = this.service.summaryResource(this.context.query);
  readonly rosterTable = createCourseCreditRoster(this.context.query, {
    key: 'name',
    direction: 'asc',
  });
  readonly students = this.rosterTable.students;
  readonly pageSize = this.rosterTable.pageSize;
  readonly page = this.rosterTable.page;
  readonly search = this.rosterTable.search;
  readonly sort = this.rosterTable.sort;
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  protected readonly skeletonRows = Array.from({ length: PAGE_SIZE.list }, (_, i) => i);

  readonly rows = computed<GenericTableRow[]>(() => {
    const locale = this.i18n.locale();
    const empty = this.i18n.t('courseAiCredits.students.noRecordsValue');
    return (this.rosterTable.result()?.items ?? []).map(row => {
      const balance = row.record?.balance;
      return {
        id: row.studentId,
        name: this.names()[row.studentId] ?? this.i18n.t('courseAiCredits.students.unknownName'),
        allocated: balance ? formatCreditDecimal(balance.allocated.credits, locale) : empty,
        consumed: balance ? formatCreditDecimal(balance.consumed.credits, locale) : empty,
        available: balance ? formatCreditDecimal(balance.available.credits, locale) : empty,
      };
    });
  });

  readonly studentColumns = computed<GenericTableColumn[]>(() => [
    { key: 'name', header: this.i18n.t('courseAiCredits.students.name'), sortable: true },
    ...(['allocated', 'consumed', 'available'] as const).map(key => ({
      key,
      header: this.i18n.t('courseAiCredits.students.' + key),
      align: 'right' as const,
      priority: 'secondary' as const,
      sortable: true,
    })),
    ...(this.chargeable()
      ? [{ key: 'actions', header: this.i18n.t('courseAiCredits.students.actions') }]
      : []),
  ]);
  /**
   * Whether credits can be given from the rows at all. Without a course budget or a complete roster
   * the administration already says why, so the column is left out instead of disabled.
   */
  readonly chargeable = computed(
    () =>
      this.context.canWrite() &&
      this.poolReady() &&
      !this.roster.error() &&
      this.roster.value()?.complete === true,
  );
  /** Active students of the roster: only they can receive credits. */
  private readonly activeIds = computed(
    () => new Set(this.allocationStudents().map(student => student.id)),
  );
  /** Whether a row offers the action: a student no longer active in the course gets none. */
  canCharge(studentId: string): boolean {
    return this.activeIds().has(studentId);
  }
  /** Chooses the student of a row in "Dar créditos", so no search is needed. */
  charge(studentId: string): void {
    this.administration()?.choose(studentId);
  }
  /** Names start A to Z; credit columns start with the highest amount. */
  onSort(event: { key: string; direction: 'asc' | 'desc' }): void {
    const key = event.key;
    if (key !== 'name' && key !== 'allocated' && key !== 'consumed' && key !== 'available') return;
    const current = this.sort();
    const first = key === 'name' ? 'asc' : 'desc';
    const direction = current.key === key ? (current.direction === 'asc' ? 'desc' : 'asc') : first;
    this.sort.set({ key, direction });
  }
  /** Another page of the table: the focus goes to the top of the list, the range is announced. */
  goToPage(page: number): void {
    this.page.set(page);
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('#credit-students-list')?.focus(),
      { injector: this.injector },
    );
  }
  /** "Limpiar filtros" of the filtered empty state. */
  clearSearch(): void {
    this.search.set('');
  }
  /** Relative to this page's route, so it does not repeat the course path. */
  studentLink(studentId: string): string[] {
    return ['students', studentId];
  }

  /** Typed values of the credit forms are about to be dropped by leaving: asks first. */
  readonly discardOpen = signal(false);
  private leaveDecision: ((allow: boolean) => void) | null = null;

  constructor() {
    // A page left out of range (pools closed meanwhile) goes back to the first one.
    effect(() => {
      const detail = this.marketPoolRead();
      if (detail.kind === 'ready' && detail.total > 0 && detail.offset >= detail.total)
        untracked(() => this.marketPoolsPage.set({ offset: 0, limit: detail.limit }));
    });
    // Another cohort starts at the first page of its Market pools.
    effect(() => {
      this.context.cohortId();
      untracked(() => this.marketPoolsPage.set({ offset: 0, limit: MARKET_POOL_CARDS_PAGE_SIZE }));
    });
    this.leaveRegistry.register(this);
    this.destroyRef.onDestroy(() => {
      this.destroyed = true;
      this.leaveRegistry.unregister(this);
      this.leaveDecision?.(false);
    });
    effect(() => {
      const query = this.context.query();
      if (!query) return;
      if (this.summary.status() === 'resolved' && this.summary.hasValue()) {
        const data = this.summary.value();
        if (data?.courseCohortId === query.cohortId) this.refreshStudentsOnChange(query, data);
      }
    });
    pollEvery(() => this.refreshSummary(), {
      intervalMs: COURSE_CREDITS_POLL_MS,
      isBusy: () => this.summary.isLoading(),
    });
    // Angular 22 idles an undefined request without aborting its previous load.
    effect(() => {
      if (!this.context.query()) {
        this.summary.set(undefined);
        this.roster.set(undefined);
      }
    });
    // The student chosen on their detail waits for the administration; one who is not an active
    // student of the course is dropped once the roster is complete, without choosing anyone.
    effect(() => {
      const requested = this.requestedStudent();
      const administration = this.administration();
      if (!requested || !administration?.editable()) return;
      untracked(() => {
        this.requestedStudent.set(null);
        // Used once: a reload of the page does not choose the student again. The student is chosen
        // after that navigation, which moves the focus to the page content, so the amount keeps it.
        void this.router
          .navigate([], {
            relativeTo: this.route,
            queryParams: { student: null },
            queryParamsHandling: 'merge',
            replaceUrl: true,
          })
          .catch((error: unknown) => {
            this.logger.error('Could not clear the student parameter from the URL', error);
            return null;
          })
          .then(cleared => {
            if (cleared === false) this.logger.warn('The student parameter stays in the URL');
            if (this.destroyed) return;
            // The administration may have been recreated while navigating: use the live one.
            const live = this.administration();
            if (live?.editable()) live.choose(requested);
            // Not editable right now: ask again so the effect chooses the student once it is.
            else this.requestedStudent.set(requested);
          })
          .catch((error: unknown) => this.logger.error('Could not choose the student', error));
      });
    });
    effect(() => {
      const pending = this.pendingStudentRefresh();
      if (!pending) return;
      if (!sameCreditQuery(pending, this.context.query())) {
        this.pendingStudentRefresh.set(undefined);
        return;
      }
      if (!this.students.isLoading() && this.students.hasValue() && this.students.reload()) {
        this.pendingStudentRefresh.set(undefined);
      }
    });
  }
  /**
   * Poll the summary for balance changes. A successful table read is refreshed only when the
   * balance changes (see refreshStudentsOnChange). Transient table failures retry on the next poll.
   */
  refreshSummary(): void {
    this.retryTransientStudents();
    if (
      this.context.query() &&
      !this.summary.isLoading() &&
      canRetryCourseCredits(this.summary.error())
    )
      this.summary.reload();
  }
  /** A failed table read can recover on the next poll even when the summary balance did not change. */
  private retryTransientStudents(): void {
    if (
      this.context.query() &&
      !this.students.isLoading() &&
      isTransientCourseCreditsFailure(this.students.error())
    ) {
      this.students.reload();
    }
  }
  /** Retry only the roster, preserving the financial reads and the current draft. */
  retryRoster(): void {
    if (
      this.context.query() &&
      !this.roster.isLoading() &&
      canRetryCourseCredits(this.roster.error())
    )
      this.roster.reload();
  }
  /** Balance last seen in this context, to tell a change from a repeated summary. */
  private seenBalance: { query: CourseCreditQuery; balance: string } | undefined;
  /** A balance change stays pending until the current page finishes loading. */
  private readonly pendingStudentRefresh = signal<CourseCreditQuery | undefined>(undefined);
  /**
   * There is no push from llm-service: an allocation, a top-up or an AI use shows as a change of
   * the course balance, and only then is the current student page read again, in the background.
   */
  private refreshStudentsOnChange(query: CourseCreditQuery, data: ProfessorCreditSummary): void {
    const balance = JSON.stringify(data.financial.balance);
    const seen = this.seenBalance;
    this.seenBalance = { query, balance };
    if (seen && sameCreditQuery(seen.query, query) && seen.balance !== balance) {
      this.pendingStudentRefresh.set(query);
      // Another teacher or an admin may have moved credits: the header and the limit follow.
      untracked(() => this.refreshPool());
    }
  }
  /** Total, Repartido, En Mercado and Disponible, and the limit of the allocation form. */
  refreshPool(): void {
    this.pool.reload();
    this.allPools.reload();
  }
  /**
   * Invalidate even an in-flight read that may have started before the write succeeded: a
   * resource that is loading ignores `reload()`, so it reads again once that load ends.
   */
  refreshAfterWrite(): void {
    reloadAfterWrite(this.pool, this.injector);
    reloadAfterWrite(this.allPools, this.injector);
    this.budgetManager()?.refresh();
    this.seenBalance = undefined;
    this.pendingStudentRefresh.set(undefined);
    reloadAfterWrite(this.summary, this.injector);
    this.rosterTable.refresh();
  }

  /**
   * "Ampliar cupo": sends the replenishment the teacher submitted on a card and tells the card how
   * it ended. Applied: a success toast, and the pools and the course credits are read again. A
   * failure is said inside the card (the request is quiet); a pool changed meanwhile is read again
   * so the next attempt carries its new version.
   */
  replenishPool(request: CreditPoolReplenishRequest): void {
    const cohortId = this.context.query()?.cohortId;
    if (!cohortId || this.replenishing() || !this.context.canWrite()) return;
    const identity = JSON.stringify([cohortId, request]);
    const attempt =
      this.replenishAttempt?.identity === identity
        ? this.replenishAttempt
        : { identity, key: generateUuidV4() };
    this.replenishAttempt = attempt;
    this.replenishing.set(request.poolId);
    this.economy
      .replenishMarketPool(
        cohortId,
        request.poolId,
        request.offerId,
        request.additionalPackages,
        request.expectedVersion,
        attempt.key,
      )
      .pipe(timeout(REPLENISH_TIMEOUT_MS), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.replenishAttempt = null;
          this.replenishing.set(null);
          this.replenishOutcome.set({ poolId: request.poolId, error: '', at: Date.now() });
          this.toast.success(
            this.i18n.t('aiCredits.marketPools.replenished', {
              total: formatCreditDecimal(request.addedCredits, this.i18n.locale()),
            }),
          );
          this.marketPools.reload();
          this.refreshAfterWrite();
        },
        error: (error: unknown) => {
          if (replenishRefused(error)) this.replenishAttempt = null;
          this.replenishing.set(null);
          this.replenishOutcome.set({
            poolId: request.poolId,
            error:
              errorCodeMessage(error, this.i18n) ??
              userErrorMessage(
                error,
                this.i18n,
                this.i18n.t('aiCredits.marketPools.replenishFailed'),
              ),
            at: Date.now(),
          });
          // The pool or the course changed: the next attempt reads its new version and figures.
          if (replenishRefused(error)) {
            this.marketPools.reload();
            this.pool.reload();
            this.allPools.reload();
          }
        },
      });
  }

  /**
   * Leaving the page (route guard): the budget decides first, since a write in flight holds the
   * admin; then values typed in "Dar créditos" or "Ampliar cupo" are offered for discarding.
   * Held commands are not drafts: they survive leaving.
   */
  canLeave(): Promise<boolean> {
    const manager = this.budgetManager();
    return (manager ? manager.canLeave() : Promise.resolve(true)).then(allow =>
      allow ? this.confirmDiscard() : false,
    );
  }

  decideDiscard(allow: boolean): void {
    this.discardOpen.set(false);
    const resolve = this.leaveDecision;
    this.leaveDecision = null;
    resolve?.(allow);
  }

  private confirmDiscard(): Promise<boolean> {
    const dirty = !!this.administration()?.dirty() || !!this.poolsSection()?.dirty();
    if (!dirty) return Promise.resolve(true);
    if (this.leaveDecision) return Promise.resolve(false);
    this.discardOpen.set(true);
    return new Promise(resolve => {
      this.leaveDecision = resolve;
    });
  }
}
