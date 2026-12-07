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
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericChart,
  type GenericChartPoint,
  GenericEmptyState,
  GenericInput,
  GenericPagination,
  GenericSectionCard,
  GenericSkeleton,
  GenericStat,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { RegionalFormatService } from '../../../../core/format';
import { userErrorMessage } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { formatCreditDecimal } from '../../../../shared/ai-credits/data-access/ai-credit-format';
import type {
  CreditAmount,
  StudentCreditSummary,
} from '../../../../shared/ai-credits/data-access/ai-credit.models';
import { creditUsageLabel } from '../../../../shared/ai-credits/data-access/credit-movement-label';
import { CreditMovementListComponent } from '../../../../shared/ai-credits/ui/credit-movement-list/credit-movement-list.component';
import { CourseTabHeaderComponent } from '../../../../shared/ui/course-tab-header/course-tab-header.component';
import { ListFilterBarComponent } from '../../../../shared/ui/list-filter-bar/list-filter-bar.component';
import { pollEvery } from '../../../../core/utils/poll-every';
import {
  COURSE_CREDITS_POLL_MS,
  canRetryCourseCredits,
  createCourseCreditContext,
} from '../../data-access/course-ai-credit-context';
import { CourseAiCreditsService } from '../../data-access/course-ai-credits.service';

/**
 * Pause after the last change of a date before the range applies: each digit typed already makes
 * a date, and neither a query nor an error message is wanted for every one of them.
 */
export const RANGE_APPLY_DELAY_MS = 400;

/**
 * "Mis créditos de IA" (Servicio de LLM / Inteligencia Artificial LF5): what the student has, used and received, a chart of what they
 * used them on (from `usage_by_category`, never added up from the
 * history) and their movements, simple. Credits are cosmetic: with 0 the screen says "0" and
 * nothing more, no warning nor blocked state. Reservations, debt, quality, tokens and USD stay out.
 *
 * The movement history reads one cursor page at a time, with no exact total.
 */
@Component({
  selector: 'app-my-ai-credits-page',
  imports: [
    TPipe,
    AnnouncePaginationDirective,
    GenericButton,
    GenericCallout,
    GenericChart,
    GenericEmptyState,
    GenericInput,
    GenericPagination,
    GenericSectionCard,
    GenericSkeleton,
    GenericStat,
    ErrorStateComponent,
    ListFilterBarComponent,
    CourseTabHeaderComponent,
    CreditMovementListComponent,
  ],
  templateUrl: './my-ai-credits-page.component.html',
  styleUrl: './my-ai-credits-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MyAiCreditsPageComponent {
  readonly i18n = inject(I18nPort);
  private readonly service = inject(CourseAiCreditsService);
  private readonly format = inject(RegionalFormatService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  /** Course and the optional date range of the history, shared with the professor screens. */
  readonly context = createCourseCreditContext();
  readonly summary = this.service.myCreditsResource(() => this.context.cohortId() ?? undefined);
  private readonly retained = signal<StudentCreditSummary | undefined>(undefined);
  /**
   * Last balance of this course: it stays while a refresh fails, so a temporary failure never reads
   * as an empty account. A denial hides it.
   */
  readonly data = computed(() => {
    if (this.summary.hasValue()) return this.summary.value();
    const retained = this.retained();
    return retained?.courseCohortId === this.context.cohortId() &&
      canRetryCourseCredits(this.summary.error())
      ? retained
      : undefined;
  });
  readonly errorMessage = (error: unknown): string => userErrorMessage(error, this.i18n);
  readonly canRetry = canRetryCourseCredits;

  /** "Tengo N · usé M · recibí R", each as the service sent it. */
  readonly figures = computed(() => {
    this.i18n.lang();
    const balance = this.data()?.balance;
    if (!balance) return [];
    const value = (amount: CreditAmount): string =>
      formatCreditDecimal(amount.credits, this.i18n.locale());
    return [
      {
        key: 'available',
        label: this.i18n.t('myAiCredits.available'),
        value: value(balance.available),
      },
      {
        key: 'consumed',
        label: this.i18n.t('myAiCredits.consumed'),
        value: value(balance.consumed),
      },
      {
        key: 'allocated',
        label: this.i18n.t('myAiCredits.allocated'),
        value: value(balance.allocated),
      },
    ];
  });

  /**
   * What the credits were used on, by AI feature, as llm-service totals them. Undefined when the
   * service does not report it (LEDGER mode or an older llm-service): the chart is not shown.
   */
  readonly usage = computed<GenericChartPoint[] | undefined>(() => {
    this.i18n.lang();
    const categories = this.data()?.usageByCategory;
    if (!categories?.length) return undefined;
    return categories.map(category => ({
      label: this.i18n.t(creditUsageLabel(category.domain).key),
      value: Number(category.used.credits),
    }));
  });
  readonly usageEmpty = computed(() => (this.usage() ?? []).every(point => point.value <= 0));
  readonly creditFormat = (value: number): string =>
    formatCreditDecimal(String(Math.round(value)), this.i18n.locale());

  // Movements --------------------------------------------------------------------------------

  readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  protected readonly skeletonRows = Array.from({ length: PAGE_SIZE.list }, (_, i) => i);
  readonly history = this.service.myMovementsResource(() => {
    const cohortId = this.context.cohortId();
    return cohortId ? { cohortId, ...this.context.range() } : undefined;
  }, this.pageSize);
  readonly historyWindow = this.history.window;
  readonly movements = computed(() => this.historyWindow()?.items ?? []);
  readonly page = this.history.page;
  /** A range the student applied. */
  readonly filtered = computed(() => !!this.context.range().from);
  /** When the balance was read, in the regional format the rest of the page uses. */
  readonly updated = computed(() => {
    this.i18n.lang();
    const asOf = this.data()?.asOf;
    return asOf ? this.format.dateTime(asOf) : '';
  });
  /** The pending application of a typed range, replaced by each new change. */
  private rangeTimer: ReturnType<typeof setTimeout> | undefined;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.rangeTimer));
    // Read again silently while the page is on screen; a denial stops asking. The last balance
    // stays on screen while each read runs.
    pollEvery(
      () => {
        if (canRetryCourseCredits(this.summary.error())) this.summary.reload();
      },
      { intervalMs: COURSE_CREDITS_POLL_MS, isBusy: () => this.summary.isLoading() },
    );
    effect(() => {
      const cohortId = this.context.cohortId();
      const mine = this.summary.hasValue() ? this.summary.value() : undefined;
      if (!cohortId) {
        this.retained.set(undefined);
        return;
      }
      if (mine?.courseCohortId !== cohortId) return;
      const previous = untracked(this.retained);
      this.retained.set(mine);
      // A balance that moved has movements the list does not show yet (a use of the Tutor, a
      // purchase): only the newest page is read again, keeping the list on screen meanwhile.
      if (previous?.courseCohortId === cohortId && accountChanged(previous, mine))
        untracked(() => this.history.refreshLatest());
    });
  }

  /** Another page: the focus goes to the top of the list and the range is announced. */
  goToPage(page: number): void {
    if (!this.history.goToPage(page)) return;
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('#my-credits-history')?.focus(),
      { injector: this.injector },
    );
  }

  /** A new page size starts again at the first page. */
  setPageSize(size: number): void {
    this.pageSize.set(size);
  }

  /**
   * Takes one day of the range. The range applies once both days are there, or clears once both
   * are empty; half a range waits without an error, so typing the first day is not a mistake.
   * It applies, and a wrong one is said, only once typing pauses.
   */
  setRangeDay(field: 'from' | 'to', value: string): void {
    (field === 'from' ? this.context.from : this.context.to).set(value);
    this.context.rangeError.set(false);
    clearTimeout(this.rangeTimer);
    if (!this.context.halfRange())
      this.rangeTimer = setTimeout(() => this.context.applyRange(), RANGE_APPLY_DELAY_MS);
  }

  /** "Limpiar filtros": back to the whole history, dropping a range still waiting to apply. */
  clearRange(): void {
    clearTimeout(this.rangeTimer);
    this.context.clearRange();
  }
}

/** Whether the account moved between two reads. */
function accountChanged(before: StudentCreditSummary, after: StudentCreditSummary): boolean {
  return JSON.stringify(before.balance) !== JSON.stringify(after.balance);
}
