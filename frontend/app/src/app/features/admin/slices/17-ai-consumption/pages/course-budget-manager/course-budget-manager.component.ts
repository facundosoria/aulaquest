import { HttpErrorResponse } from '@angular/common/http';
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
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { catchError, of, switchMap, timeout } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDataItem,
  GenericDataList,
  GenericEmptyState,
  GenericSectionCard,
  GenericSkeleton,
  GenericStat,
} from '@2026-p4-fe/ui';

import { errorCodeMessage, errorStatus } from '../../../../../../core/http/user-error-message';
import { reloadAfterWrite } from '../../../../../../core/http/reload-after-write';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { ApiError } from '../../../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../../../core/ui/error-state/error-state.component';
import { pollEvery } from '../../../../../../core/utils/poll-every';
import { formatCreditDecimal } from '../../../../../../shared/ai-credits/data-access/ai-credit-format';
import { marketCredits } from '../../../../../../shared/ai-credits/data-access/credit-distribution';
import { isTeacherFunded } from '../../../../../../shared/ai-credits/data-access/credit-economy-presentation';
import { CreditEconomyV2Service } from '../../../../../../shared/ai-credits/data-access/credit-economy-v2.service';
import { CreditFundingV2Service } from '../../../../../../shared/ai-credits/data-access/credit-funding-v2.service';
import { AdminAiCreditsService } from '../../data-access/admin-ai-credits.service';
import type {
  AdminCourseBudgetSnapshot,
  AdminCourseCreditPool,
  CourseBudgetChange,
} from '../../data-access/admin-course-budget.models';
import { AiConsumptionService } from '../../data-access/ai-consumption.service';
import { toConsumptionProblem } from '../../data-access/consumption-error';
import {
  courseCreditsTotalError,
  creditsToUsd,
  minimumCourseCredits,
  usdToCredits,
} from '../../data-access/course-budget-credits';
import { courseBudgetChanged, courseBudgetReadsMatch } from '../../data-access/course-budget-edit';
import { formatUsd, sameUsdAmount } from '../../data-access/decimal-usd';
import { CourseBudgetEditorComponent } from '../../ui/course-budget-editor/course-budget-editor.component';

/** `409` of a total change in a course whose teachers contribute; nothing was written. */
const CONTRIBUTIONS_MANAGED = 'economic_contract_upgrade_required';

/**
 * Milliseconds between the silent reads of the course budget and pool (`pollEvery`: no button, no
 * message), the same as the course credit pages: a top-up a teacher makes shows up by itself.
 */
export const COURSE_BUDGET_POLL_MS = 15_000;

/** The contract `code` of a failure, whether the auth interceptor wrapped it or not. */
function problemCode(error: unknown): string | null {
  if (error instanceof ApiError) return error.code;
  if (!(error instanceof HttpErrorResponse)) return null;
  const body: unknown = error.error;
  return typeof body === 'object' &&
    body !== null &&
    'code' in body &&
    typeof body.code === 'string'
    ? body.code
    : null;
}

/** Whether a read failed because the session or the permission no longer allows it. */
function deniedRead(error: unknown): boolean {
  if (!error) return false;
  const status = toConsumptionProblem(error).status;
  return status === 401 || status === 403;
}

type BudgetPhase =
  | 'idle'
  | 'opening'
  | 'editing'
  | 'reviewing'
  | 'confirming'
  | 'saving'
  | 'reconciling'
  | 'uncertain';

/** Values that must be replaced by completed new requests before a review can continue. */
interface BudgetRead {
  readonly purpose: 'opening' | 'reviewing' | 'reconciling';
  readonly course: string;
  readonly budget: AdminCourseBudgetSnapshot | undefined;
  readonly pool: AdminCourseCreditPool | undefined;
  readonly budgetError: unknown;
  readonly poolError: unknown;
}

/**
 * "Créditos del curso" for the ADMIN (Servicio de LLM / Inteligencia Artificial LF2), in Backoffice → Consumo de IA → Créditos and in
 * Curso → IA → Créditos, so both routes write the same way:
 *
 * - "Este curso tiene N créditos…" and four figures: credits of the course, given out, in Market
 *   (open and closing pools) and available, each as llm-service sends it.
 * - The total is typed in credits, with "≈ US$" beside it; llm-service still receives the exact
 *   USD total (1 USD = 100 000 credits). It replaces the current total, is checked live against
 *   what the course already committed, reviewed against a fresh read, confirmed, and checked again
 *   when its answer is lost: it is never sent twice blindly.
 * - "Habilitar venta en Mercado", once, with a confirmation that says it cannot be undone.
 *
 * Only `manageCourseAiBudget` writes the total and only `manageCourseCreditEconomy` enables the
 * sale; the cohort's own write membership plays no part. Versions, audit data and the economy V2
 * vocabulary are not shown.
 */
@Component({
  selector: 'app-course-budget-manager',
  imports: [
    TPipe,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDataList,
    GenericEmptyState,
    GenericSectionCard,
    GenericSkeleton,
    GenericStat,
    ErrorStateComponent,
    CourseBudgetEditorComponent,
  ],
  templateUrl: './course-budget-manager.component.html',
  styleUrl: './course-budget-manager.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseBudgetManagerComponent {
  /** Course cohort whose budget is shown; empty shows nothing. */
  readonly cohortId = input('');
  /** Name of the course as the confirmation says it; writing waits until it is known. */
  readonly courseLabel = input('');
  /** Cohort whose total change the service refused because teachers fund it. */
  private readonly refusedCohort = signal<string | null>(null);
  /** A change was applied (saved or found applied after a lost answer). */
  readonly saved = output<void>();

  protected readonly i18n = inject(I18nPort);
  private readonly service = inject(AdminAiCreditsService);
  private readonly commands = inject(AiConsumptionService);
  private readonly economy = inject(CreditEconomyV2Service);
  private readonly funding = inject(CreditFundingV2Service);
  private readonly permissions = inject(PermissionsService);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  private readonly budget = this.service.budgetResource(() => this.cohortId());
  private readonly pool = this.service.poolResource(() => this.cohortId());
  /** Every Market pool of the course, for "En Mercado" and the minimum total. */
  private readonly allPools = this.economy.allMarketPoolsResource(() =>
    this.cohortId() ? { cohortId: this.cohortId() } : undefined,
  );
  private readonly contributionScope = computed(() => {
    const cohortId = this.cohortId();
    return cohortId && this.canManage() && this.permissions.can('readCourseCreditFunding')
      ? { cohortId }
      : undefined;
  });
  // These optional reads inform the editor; only a known approved contribution locks it.
  // error-toast-exempt: unknown contribution data leaves the editor available.
  private readonly fundingEconomy = this.economy.fundingEconomyResource(this.contributionScope);
  private readonly fundingMode = computed(() =>
    this.fundingEconomy.hasValue() ? this.fundingEconomy.value()?.mode : undefined,
  );
  // error-toast-exempt: unknown contribution data leaves the editor available.
  private readonly fundingSources = this.economy.fundingSourcesResource(() =>
    this.fundingMode() === 'MANAGED' ? this.contributionScope() : undefined,
  );
  readonly lockedByContributions = computed(
    () =>
      this.refusedCohort() === this.cohortId() ||
      isTeacherFunded(
        this.fundingMode(),
        this.fundingSources.hasValue() ? this.fundingSources.value() : undefined,
      ),
  );

  readonly budgetPhase = signal<BudgetPhase>('idle');
  readonly budgetEditorOpen = signal(false);
  readonly budgetDirty = signal(false);
  /** A draft or a reviewed change the admin would lose: the one condition every leave check uses. */
  readonly dirty = computed(() => this.budgetDirty() || !!this.budgetChange());
  readonly budgetInitialCredits = signal('0');
  readonly budgetNotice = signal('');
  readonly budgetMinimum = signal<string | null>(null);
  readonly budgetChange = signal<CourseBudgetChange | null>(null);
  readonly budgetDiscardOpen = signal(false);
  private readonly budgetBaseline = signal<AdminCourseBudgetSnapshot | null>(null);
  private readonly budgetRead = signal<BudgetRead | null>(null);
  private leaveDecision: ((allow: boolean) => void) | null = null;

  readonly budgetLoading = computed(() => this.budget.isLoading() || this.pool.isLoading());
  readonly budgetData = computed(() => (this.budget.hasValue() ? this.budget.value() : undefined));
  readonly budgetPool = computed(() => (this.pool.hasValue() ? this.pool.value() : undefined));
  readonly budgetReady = computed(
    () =>
      !this.budget.error() &&
      !this.pool.error() &&
      courseBudgetReadsMatch(this.cohortId(), this.budgetData(), this.budgetPool()),
  );
  readonly budgetProblem = computed(
    () =>
      !!this.budget.error() ||
      !!this.pool.error() ||
      (!this.budgetLoading() && !!this.budgetData() && !!this.budgetPool() && !this.budgetReady()),
  );
  readonly budgetBusy = computed(() =>
    ['opening', 'reviewing', 'saving', 'reconciling'].includes(this.budgetPhase()),
  );
  /** Whether switching course or leaving needs a check: a write, a check, a draft or a change. */
  readonly needsLeaveCheck = computed(() => this.budgetBusy() || this.dirty());
  /** Computed, so a permission snapshot that arrives later still decides it. */
  readonly canManage = computed(() => this.permissions.can('manageCourseAiBudget'));
  readonly budgetLocked = computed(
    () =>
      this.budgetBusy() ||
      ['confirming', 'uncertain'].includes(this.budgetPhase()) ||
      !this.canManage(),
  );
  readonly budgetWritable = computed(
    () => this.canManage() && !!this.courseLabel() && !this.lockedByContributions(),
  );

  /** Credits committed in Market; null while unknown, shown as "—". */
  readonly marketTotal = computed(() =>
    this.allPools.hasValue() && !this.allPools.error()
      ? marketCredits(this.allPools.value() ?? [])
      : null,
  );
  /** The least total the editor accepts: given out plus Market (only given out if unknown). */
  readonly minimumCredits = computed(() =>
    minimumCourseCredits(this.budgetPool()?.allocated.credits ?? null, this.marketTotal()),
  );
  /** "Este curso tiene N créditos…", or none yet. */
  readonly lead = computed(() => {
    this.i18n.lang();
    const pool = this.budgetPool();
    return pool?.configured
      ? this.i18n.t('admin.aiConsumption.credits.budget.lead', {
          credits: formatCreditDecimal(pool.total.credits, this.i18n.locale()),
        })
      : '';
  });
  /** Créditos del curso · Repartidos · En Mercado · Disponibles, each as sent. */
  readonly figures = computed(() => {
    this.i18n.lang();
    const pool = this.budgetPool();
    if (!pool) return [];
    const locale = this.i18n.locale();
    const value = (credits: string | null): string =>
      credits === null ? '—' : formatCreditDecimal(credits, locale);
    const label = (key: string): string =>
      this.i18n.t('admin.aiConsumption.credits.budget.figures.' + key);
    return [
      { key: 'total', label: label('total'), value: value(pool.total.credits) },
      { key: 'allocated', label: label('allocated'), value: value(pool.allocated.credits) },
      { key: 'market', label: label('market'), value: value(this.marketTotal()) },
      {
        key: 'distributable',
        label: label('distributable'),
        value: value(pool.distributableCredits),
      },
    ];
  });
  readonly budgetConfirmation = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const change = this.budgetChange();
    if (!change) return [];
    const prefix = 'admin.aiConsumption.credits.budget.';
    return [
      { label: this.i18n.t(prefix + 'course'), value: this.courseLabel() },
      {
        label: this.i18n.t(prefix + 'currentTotal'),
        value:
          change.previousVersion === 0
            ? this.i18n.t(prefix + 'notConfigured')
            : this.creditsWithUsd(change.previousTotalUsd),
      },
      { label: this.i18n.t(prefix + 'newTotal'), value: this.creditsWithUsd(change.totalUsd) },
      { label: this.i18n.t(prefix + 'reason'), value: change.reason },
    ];
  });

  // Market sale ------------------------------------------------------------------------------

  /** Who decides the credit economy of the course (ADMIN) can enable the sale. */
  readonly canEnableSales = computed(() => this.permissions.can('manageCourseCreditEconomy'));
  /** Market can sell credits of this course; undefined on an older llm-service. */
  readonly salesEnabled = computed(() => this.budgetPool()?.marketSalesEnabled);
  readonly salesConfirmOpen = signal(false);
  readonly salesBusy = signal(false);

  constructor() {
    this.destroyRef.onDestroy(() => this.leaveDecision?.(false));
    effect(() => {
      this.cohortId();
      untracked(() => {
        this.resetBudgetEditor();
        this.salesConfirmOpen.set(false);
      });
    });
    effect(() => {
      const read = this.budgetRead();
      if (read?.course !== this.cohortId() || this.budgetLoading()) return;
      if (
        read.purpose === 'opening' &&
        (this.fundingEconomy.isLoading() || this.fundingSources.isLoading())
      )
        return;
      const budgetError = this.budget.error();
      const poolError = this.pool.error();
      const failed =
        (budgetError !== undefined && budgetError !== read.budgetError) ||
        (poolError !== undefined && poolError !== read.poolError);
      const budget = this.budgetData();
      const pool = this.budgetPool();
      if (failed) {
        untracked(() => this.finishBudgetRead(null));
      } else if (budget && pool && budget !== read.budget && pool !== read.pool) {
        untracked(() => this.finishBudgetRead(this.budgetReady() ? budget : null));
      }
    });
    pollEvery(() => this.refresh(), {
      intervalMs: COURSE_BUDGET_POLL_MS,
      isBusy: () => this.budgetLoading(),
    });
  }

  /**
   * Teachers give credits while the admin looks at the course: the budget, the pool and the Market
   * pools are read again, keeping what is on screen meanwhile. Nothing is read while the budget is
   * being edited or a write is being checked, so a draft never moves under the admin.
   */
  refresh(): void {
    if (
      this.cohortId() &&
      this.budgetPhase() === 'idle' &&
      !this.budgetEditorOpen() &&
      !this.salesBusy() &&
      !deniedRead(this.budget.error()) &&
      !deniedRead(this.pool.error())
    ) {
      // Also called right after a write of the page: a read that left before it is followed by
      // another one, or it would land the old figures until the next poll.
      for (const read of [
        this.budget,
        this.pool,
        this.allPools,
        this.fundingEconomy,
        this.fundingSources,
      ]) {
        reloadAfterWrite(read, this.injector);
      }
    }
  }

  /**
   * Whether the host may switch to another course now. A write in flight blocks it (and says so);
   * a draft or a reviewed change asks first.
   */
  confirmSwitch(): Promise<boolean> {
    if (this.budgetBusy()) {
      if (this.budgetPhase() === 'saving') this.budgetNotice.set('leaveBlocked');
      return Promise.resolve(false);
    }
    return this.canLeave();
  }

  /**
   * For the route guard of the host. Only a write in flight holds the admin: it ends within its
   * timeout and its result must be seen. A read has no timeout, so it never traps the screen; at
   * most the draft is offered for discarding.
   */
  canLeave(): Promise<boolean> {
    if (this.budgetPhase() === 'saving' || this.salesBusy()) {
      this.budgetNotice.set('leaveBlocked');
      return Promise.resolve(false);
    }
    if (this.budgetPhase() === 'confirming') this.cancelBudgetConfirmation();
    if (!this.dirty()) return Promise.resolve(true);
    if (this.leaveDecision) return Promise.resolve(false);
    this.budgetDiscardOpen.set(true);
    return new Promise(resolve => {
      this.leaveDecision = resolve;
    });
  }

  decideBudgetDiscard(allow: boolean): void {
    this.budgetDiscardOpen.set(false);
    const resolve = this.leaveDecision;
    this.leaveDecision = null;
    if (allow) this.resetBudgetEditor();
    resolve?.(allow);
  }

  cancelBudgetEditor(): void {
    if (this.budgetBusy()) return;
    void this.canLeave().then(allow => {
      if (allow) this.resetBudgetEditor(true);
    });
  }

  openBudgetEditor(): void {
    if (
      !this.budgetWritable() ||
      !this.budgetReady() ||
      this.budgetLoading() ||
      this.budgetEditorOpen()
    )
      return;
    this.beginBudgetRead('opening');
  }

  reloadBudget(): void {
    if (this.budgetBusy()) return;
    if (this.budgetPhase() === 'uncertain') {
      this.beginBudgetRead('reconciling');
    } else {
      this.budget.reload();
      this.pool.reload();
      this.allPools.reload();
    }
  }

  /** Takes the reviewed total in credits; the command carries its exact USD. */
  reviewBudget(draft: { totalCredits: string; reason: string }): void {
    const baseline = this.budgetBaseline();
    if (
      !baseline ||
      this.budgetLocked() ||
      !this.budgetWritable() ||
      baseline.courseCohortId !== this.cohortId()
    )
      return;
    // Revalidate the event too: the server remains the final authority.
    const totalUsd = creditsToUsd(draft.totalCredits);
    const reason = draft.reason.trim();
    if (
      totalUsd === null ||
      courseCreditsTotalError(draft.totalCredits, this.minimumCredits()) !== null ||
      !reason ||
      reason.length > 500
    )
      return;
    this.budgetChange.set(
      Object.freeze({
        courseCohortId: baseline.courseCohortId,
        previousTotalUsd: baseline.totalUsd,
        previousVersion: baseline.version,
        totalUsd,
        reason,
      }),
    );
    this.beginBudgetRead('reviewing');
  }

  cancelBudgetConfirmation(): void {
    if (this.budgetPhase() !== 'confirming') return;
    this.budgetChange.set(null);
    this.budgetPhase.set('editing');
  }

  confirmBudgetChange(): void {
    const change = this.budgetChange();
    const current = this.budgetData();
    if (
      this.budgetPhase() !== 'confirming' ||
      !change ||
      !this.budgetWritable() ||
      change.courseCohortId !== this.cohortId()
    )
      return;
    if (
      !this.budgetReady() ||
      current?.version !== change.previousVersion ||
      !sameUsdAmount(current.totalUsd, change.previousTotalUsd)
    ) {
      this.cancelBudgetConfirmation();
      this.budgetNotice.set('changed');
      return;
    }
    this.budgetPhase.set('saving');
    this.commands
      .setCourseBudget(change.courseCohortId, { totalUsd: change.totalUsd, reason: change.reason })
      .pipe(timeout(30_000), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          if (this.budgetChange() !== change || this.cohortId() !== change.courseCohortId) return;
          this.resetBudgetEditor(true);
          this.toast.success(this.i18n.t('admin.aiConsumption.credits.budget.saved'));
          reloadAfterWrite(this.budget, this.injector);
          reloadAfterWrite(this.pool, this.injector);
          this.saved.emit();
        },
        error: (error: unknown) => {
          if (this.budgetChange() !== change || this.cohortId() !== change.courseCohortId) return;
          const problem = toConsumptionProblem(error);
          if (problem.status === 409 && problemCode(error) === CONTRIBUTIONS_MANAGED) {
            // Teachers fund this course: its total is managed elsewhere, so a retry with another
            // amount cannot succeed and the editor closes.
            this.resetBudgetEditor(true);
            this.refusedCohort.set(change.courseCohortId);
            this.budgetNotice.set('contributionsManaged');
          } else if (problem.status === 0 || problem.status === 408 || problem.status >= 500) {
            this.beginBudgetRead('reconciling');
          } else {
            this.budgetChange.set(null);
            this.budgetPhase.set('editing');
            this.budgetMinimum.set(problem.minimumUsd);
            this.budgetNotice.set(
              problem.status === 401 || problem.status === 403
                ? 'denied'
                : problem.status === 429
                  ? 'rateLimited'
                  : problem.status === 404
                    ? 'notFound'
                    : problem.code === 'invalid_amount' && problem.minimumUsd
                      ? 'minimum'
                      : 'rejected',
            );
          }
        },
      });
  }

  budgetMessage(): string {
    const notice = this.budgetNotice();
    const minimum = this.budgetMinimum();
    return notice
      ? this.i18n.t('admin.aiConsumption.credits.budget.' + notice, {
          amount: minimum ? this.creditsWithUsd(minimum) : '',
        })
      : '';
  }

  /**
   * "Habilitar venta" in the confirmation: turns the course to MANAGED once. The confirmation stays
   * open with both buttons disabled while the activation and fresh pool read are in flight.
   * The server's pool flag decides whether sales are enabled.
   */
  enableSales(): void {
    const cohortId = this.cohortId();
    if (!cohortId || !this.canEnableSales() || this.salesBusy()) return;
    this.salesBusy.set(true);
    this.funding
      .enableMarketSales(cohortId)
      .pipe(
        switchMap(() =>
          // error-toast-exempt: an unreadable flag is reported by the verification warning below.
          this.service.readPool(cohortId).pipe(
            timeout(30_000),
            catchError(() => of(null)),
          ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: pool => {
          this.salesBusy.set(false);
          this.salesConfirmOpen.set(false);
          if (this.cohortId() !== cohortId) return;
          const key = 'admin.aiConsumption.credits.sales.';
          if (pool?.courseCohortId !== cohortId) {
            this.toast.warning(this.i18n.t(key + 'verificationFailed'));
            this.pool.reload();
          } else {
            this.pool.set(pool);
            if (pool.marketSalesEnabled === false)
              this.toast.warning(this.i18n.t(key + 'serverDisabled'));
            else this.toast.success(this.i18n.t(key + 'enabledToast'));
          }
          this.saved.emit();
        },
        error: (error: unknown) => {
          this.salesBusy.set(false);
          this.salesConfirmOpen.set(false);
          if (this.cohortId() !== cohortId) return;
          this.toast.error(this.salesError(error));
          this.pool.reload();
        },
      });
  }

  /** What a failed activation says: the code's own text, or one per status, never the detail. */
  private salesError(error: unknown): string {
    const prefix = 'admin.aiConsumption.credits.sales.errors.';
    const byCode = errorCodeMessage(error, this.i18n);
    if (byCode) return byCode;
    const status = errorStatus(error);
    if (status === 401 || status === 403) return this.i18n.t(prefix + 'denied');
    if (status === 404) return this.i18n.t(prefix + 'unavailable');
    if (status === 409 || status === 422) return this.i18n.t(prefix + 'conditions');
    return this.i18n.t(prefix + 'unknown');
  }

  /** "200.000 créditos (≈ US$ 2,00)" from an exact USD total. */
  private creditsWithUsd(usd: string): string {
    const credits = usdToCredits(usd);
    const locale = this.i18n.locale();
    return credits === null
      ? formatUsd(usd, locale)
      : this.i18n.t('admin.aiConsumption.credits.budget.creditsWithUsd', {
          credits: formatCreditDecimal(credits, locale),
          usd: formatUsd(usd, locale),
        });
  }

  private beginBudgetRead(purpose: BudgetRead['purpose']): void {
    this.budgetRead.set({
      purpose,
      course: this.cohortId(),
      budget: this.budgetData(),
      pool: this.budgetPool(),
      budgetError: this.budget.error(),
      poolError: this.pool.error(),
    });
    this.budgetNotice.set(purpose === 'reconciling' ? 'checkingResult' : '');
    this.budgetMinimum.set(null);
    this.budgetPhase.set(purpose);
    this.budget.reload();
    this.pool.reload();
  }

  private finishBudgetRead(current: AdminCourseBudgetSnapshot | null): void {
    const read = this.budgetRead();
    if (!read) return;
    this.budgetRead.set(null);
    if (!current) {
      this.budgetPhase.set(
        read.purpose === 'reconciling' ? 'uncertain' : this.budgetEditorOpen() ? 'editing' : 'idle',
      );
      // A failed read is already told by the error state of the budget, with its own retry.
      this.budgetNotice.set(read.purpose === 'reconciling' ? 'uncertain' : '');
      if (read.purpose !== 'reconciling') this.budgetChange.set(null);
      return;
    }
    const change = this.budgetChange();
    if (read.purpose === 'reconciling') {
      if (
        change &&
        current.version > change.previousVersion &&
        sameUsdAmount(current.totalUsd, change.totalUsd)
      ) {
        this.resetBudgetEditor(true);
        this.toast.info(this.i18n.t('admin.aiConsumption.credits.budget.reconciled'));
        this.saved.emit();
        return;
      }
      // The same version means the write has not landed yet, and it may still land after a
      // timeout or a 5xx: the result stays unknown until the admin checks again.
      if (change?.previousVersion === current.version) {
        this.budgetBaseline.set(current);
        this.budgetPhase.set('uncertain');
        this.budgetNotice.set('uncertain');
        return;
      }
      this.budgetBaseline.set(current);
      this.budgetChange.set(null);
      this.budgetPhase.set('editing');
      this.budgetNotice.set('differentResult');
    } else if (read.purpose === 'opening') {
      if (this.lockedByContributions()) {
        this.resetBudgetEditor();
        return;
      }
      this.budgetBaseline.set(current);
      // A course without credits starts empty, so the admin types the first total.
      const credits = usdToCredits(current.totalUsd);
      this.budgetInitialCredits.set(credits && credits !== '0' ? credits : '');
      this.budgetEditorOpen.set(true);
      this.budgetPhase.set('editing');
    } else {
      const baseline = this.budgetBaseline();
      this.budgetBaseline.set(current);
      if (!baseline || courseBudgetChanged(baseline, current)) {
        this.budgetChange.set(null);
        this.budgetPhase.set('editing');
        this.budgetNotice.set('changed');
      } else if (
        change &&
        current.version > 0 &&
        sameUsdAmount(current.totalUsd, change.totalUsd)
      ) {
        this.budgetChange.set(null);
        this.budgetPhase.set('editing');
        this.budgetNotice.set('unchanged');
      } else {
        this.budgetPhase.set('confirming');
      }
    }
  }

  private resetBudgetEditor(restoreFocus = false): void {
    this.budgetRead.set(null);
    this.budgetChange.set(null);
    this.budgetBaseline.set(null);
    this.budgetEditorOpen.set(false);
    this.budgetDirty.set(false);
    this.budgetNotice.set('');
    this.budgetMinimum.set(null);
    this.budgetPhase.set('idle');
    if (restoreFocus) {
      afterNextRender(
        () =>
          this.host.nativeElement
            .querySelector<HTMLElement>('[data-budget-action] button')
            ?.focus(),
        { injector: this.injector },
      );
    }
  }
}
