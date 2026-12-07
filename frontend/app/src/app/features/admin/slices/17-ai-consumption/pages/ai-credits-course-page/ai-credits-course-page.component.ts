import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import {
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericEmptyState,
  GenericInput,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { AppDateTimePipe, RegionalFormatService } from '../../../../../../core/format';
import { PageComponent } from '../../../../../../core/layout/page/page.component';
import { pollEvery } from '../../../../../../core/utils/poll-every';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { creditRangeIsValid } from '../../../../../../shared/ai-credits/data-access/ai-credit-format';

import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { cohortStatusAndDates } from '../../../16-teacher-panel/data-access/teacher-panel.view';
import {
  AdminCourseCreditQuery,
  AdminCourseCreditSummary,
  CourseCreditCosts,
  CourseCreditGroup,
} from '../../data-access/admin-ai-credit.models';
import { costIsUnpriced, creditUsdText } from '../../data-access/admin-ai-credit-format';
import { AdminAiCreditsService } from '../../data-access/admin-ai-credits.service';
import { domainLabel } from '../../data-access/ai-domain-labels';
import { ConsumptionProblem, toConsumptionProblem } from '../../data-access/consumption-error';
import { AI_CONSUMPTION_HELP_TOPICS } from '../../help-topics';
import { AdminCreditTokenUsageComponent } from '../../ui/admin-credit-token-usage/admin-credit-token-usage.component';
import { ConsumptionPageHeadComponent } from '../../ui/consumption-page-head/consumption-page-head.component';
import { ConsumptionStateComponent } from '../../ui/consumption-state/consumption-state.component';
import { CourseBudgetManagerComponent } from '../course-budget-manager/course-budget-manager.component';

/**
 * Milliseconds between the silent reads of the course accounts (`pollEvery`: no button, no
 * message), the same as the course credit pages: a top-up a teacher makes shows up by itself.
 */
export const ADMIN_CREDITS_POLL_MS = 15_000;

/** One feature of the course, as the table lists it. */
interface FeatureRow extends GenericTableRow {
  [key: string]: string;
  key: string;
  feature: string;
  label: string;
  attempts: string;
  tokens: string;
  cost: string;
}

/**
 * Course Credits screen and the routed physical usage detail of Course Consumption.
 * Credits shows the course credits and their sale in Market. The usage detail shows the
 * physical usage of the selected period, in total and by feature. Both URLs keep the course.
 *
 * - Credits (Servicio de LLM / Inteligencia Artificial LF2) is `CourseBudgetManagerComponent` alone, the same one Curso → IA →
 *   Créditos shows to an ADMIN: the course credits in credits, the four figures and the Market
 *   sale. Student balances, the credit policy and the economy V2 panel are not shown.
 * - The usage detail reads the course summary; the period only filters the physical usage.
 * - There is no refresh button: the summary is read again when the course or the period changes,
 *   and a failure offers its own retry.
 * - Nothing is computed: amounts are the decimal strings the service sent, null is unknown.
 */
@Component({
  selector: 'app-ai-credits-course-page',
  imports: [
    ConsumptionPageHeadComponent,
    AppDateTimePipe,
    NgTemplateOutlet,
    GenericButton,
    PageComponent,
    GenericCallout,
    GenericDisclosure,
    GenericEmptyState,
    GenericInput,
    GenericTable,
    GenericTableCell,
    GenericTitle,
    HelpHintComponent,
    CoursePickerComponent,
    ConsumptionStateComponent,
    AdminCreditTokenUsageComponent,
    TPipe,
    CourseBudgetManagerComponent,
  ],
  templateUrl: './ai-credits-course-page.component.html',
  styleUrl: './ai-credits-course-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AiCreditsCoursePageComponent {
  protected readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly service = inject(AdminAiCreditsService);
  private readonly catalog = inject(AdminCourseCatalogService);
  readonly usageDetail = this.route.snapshot.data?.['usageDetail'] === true;

  protected readonly help = AI_CONSUMPTION_HELP_TOPICS;

  private readonly budgetManager = viewChild(CourseBudgetManagerComponent);
  readonly courseCohortId = signal(
    this.route.snapshot.paramMap?.get('courseId') ??
      this.route.snapshot.queryParamMap.get('course') ??
      '',
  );

  /** The course as the confirmation and the usage detail name it, once the catalog knows it. */
  readonly courseLabel = computed(() => {
    this.i18n.lang();
    if (this.catalog.state() !== 'ready') return '';
    const course = this.catalog.entries().find(entry => entry.id === this.courseCohortId());
    if (!course?.name) return '';
    const context = cohortStatusAndDates(course, this.i18n.locale(), this.i18n, this.format);
    return `${course.name} · ${context}`;
  });
  readonly fromDraft = signal('');
  readonly toDraft = signal('');
  /** Whether the typed period is invalid; shown after "Aplicar". */
  readonly rangeError = signal(false);
  /** Period applied to the summary; empty lets the service use the current month. */
  readonly range = signal<{ from?: string; to?: string }>({});

  /** The summary is read for the usage detail only: Credits shows no student balances. */
  readonly query = computed<AdminCourseCreditQuery | undefined>(() => {
    const courseCohortId = this.usageDetail ? this.courseCohortId() : '';
    return courseCohortId ? { courseCohortId, ...this.range() } : undefined;
  });

  private readonly summary = this.service.courseSummaryResource(() => this.query());

  /**
   * The summary of the course on display. A failure hides it: a read that failed must not show an
   * earlier balance as the current one.
   */
  readonly summaryData = computed<AdminCourseCreditSummary | undefined>(() => {
    if (this.summary.error() || !this.summary.hasValue()) {
      return undefined;
    }
    const value = this.summary.value();
    return value?.courseCohortId === this.courseCohortId() ? value : undefined;
  });

  readonly summaryLoading = computed(() => this.summary.isLoading());
  readonly summaryProblem = computed<ConsumptionProblem | null>(() => {
    const error = this.summary.error();
    return error ? toConsumptionProblem(error) : null;
  });

  readonly physicalCost = computed(() => {
    this.i18n.lang();
    const costs = this.summaryData()?.physical.totals.costs;
    if (!costs) {
      return null;
    }
    if (costIsUnpriced(costs)) {
      return {
        value: this.i18n.t('admin.aiConsumption.credits.course.costUnpriced'),
        complete: false,
        unpriced: true,
      };
    }
    const unknown = this.i18n.t('admin.aiConsumption.credits.amount.unknown');
    return costs.costUsd !== null
      ? {
          value: creditUsdText(costs.costUsd, this.i18n.locale(), unknown),
          complete: true,
          unpriced: false,
        }
      : {
          value: creditUsdText(costs.knownCostUsd, this.i18n.locale(), unknown),
          complete: false,
          unpriced: false,
        };
  });

  /** The features of the course with usage, as the service listed them. */
  readonly features = computed<FeatureRow[]>(() => {
    this.i18n.lang();
    const groups = this.summaryData()?.physical.domains ?? [];
    return groups.map(group => this.featureRow(group));
  });

  /** Columns of the features table: the numbers right-aligned, as on the Funcionalidades screen. */
  protected readonly featureColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string =>
      this.i18n.t('admin.aiConsumption.credits.course.columns.' + key);
    return [
      { key: 'feature', header: header('feature') },
      { key: 'attempts', header: header('attempts'), align: 'right' },
      { key: 'tokens', header: header('tokens'), align: 'right' },
      { key: 'cost', header: header('cost'), align: 'right' },
    ];
  });

  constructor() {
    if (this.usageDetail) this.catalog.ensureLoaded();
    // The router reuses this screen when only the course changes, so the course follows the URL.
    const courseParams = this.usageDetail ? this.route.paramMap : this.route.queryParamMap;
    courseParams?.pipe(takeUntilDestroyed()).subscribe(params => {
      const course = params.get(this.usageDetail ? 'courseId' : 'course') ?? '';
      if (course !== this.courseCohortId()) this.courseCohortId.set(course);
    });
    // The URL keeps the course, so a reload or a shared link opens the same one.
    effect(() => {
      if (this.usageDetail) return;
      const selectedCourse = this.courseCohortId();
      const course = selectedCourse === '' ? null : selectedCourse;
      untracked(() => {
        const params = this.route.snapshot.queryParamMap;
        // An old link may still carry a student: the screen never shows one, so it is dropped.
        if (params.get('course') !== course || params.has('student')) {
          void this.router.navigate([], {
            relativeTo: this.route,
            queryParams: { course, student: null },
            queryParamsHandling: 'merge',
            replaceUrl: true,
          });
        }
      });
    });
    pollEvery(
      () => {
        if (this.query() && !deniedRead(this.summary.error())) this.summary.reload();
      },
      { intervalMs: ADMIN_CREDITS_POLL_MS, isBusy: () => this.summaryLoading() },
    );
  }

  /**
   * Picks a course. A budget write or check in flight keeps the current one; a budget draft is
   * offered for discarding first.
   *
   * @param courseCohortId course picked; empty for none.
   */
  selectCourse(courseCohortId: string): void {
    if (courseCohortId === this.courseCohortId()) return;
    const manager = this.budgetManager();
    if (!manager?.needsLeaveCheck()) {
      this.courseCohortId.set(courseCohortId);
      return;
    }
    void manager.confirmSwitch().then(allow => {
      if (allow) this.courseCohortId.set(courseCohortId);
    });
  }

  /**
   * Uses the shared route guard; query changes also run it on this route. The budget decides: a
   * write in flight holds the admin, a draft is offered for discarding.
   */
  canLeave(): Promise<boolean> {
    const manager = this.budgetManager();
    return manager ? manager.canLeave() : Promise.resolve(true);
  }

  /** Applies the typed period when both days are valid, or both are empty. */
  applyRange(): void {
    const from = this.fromDraft().trim();
    const to = this.toDraft().trim();
    if ((from === '') !== (to === '') || !creditRangeIsValid(from, to)) {
      this.rangeError.set(true);
      return;
    }
    this.rangeError.set(false);
    const current = this.range();
    if (current.from !== (from || undefined) || current.to !== (to || undefined)) {
      this.range.set(from && to ? { from, to } : {});
    }
  }

  /** Goes back to the default period. */
  clearRange(): void {
    this.fromDraft.set('');
    this.toDraft.set('');
    this.rangeError.set(false);
    if (this.range().from || this.range().to) {
      this.range.set({});
    }
  }

  /** Reads the summary again after a failure, or after the budget or the economy changed. */
  reloadSummary(): void {
    if (this.query()) {
      this.summary.reload();
    }
  }

  private featureRow(group: CourseCreditGroup): FeatureRow {
    const locale = this.i18n.locale();
    const unknown = this.i18n.t('admin.aiConsumption.credits.amount.unknown');
    const numbers = { format: (n: number): string => this.format.number(n) };
    const { usage, costs } = group.totals;
    // A feature the screen does not know, or none at all, keeps a neutral label.
    const label = domainLabel(group.key ?? '', this.i18n);
    return {
      key: group.key ?? '',
      label,
      feature: label,
      attempts: numbers.format(usage.recordedAttempts),
      tokens:
        usage.tokensTotal === null
          ? this.i18n.t('admin.aiConsumption.credits.course.partialValue', {
              value: numbers.format(usage.knownTokensTotal),
            })
          : numbers.format(usage.tokensTotal),
      cost: this.featureCost(costs, locale, unknown),
    };
  }

  /** Cost of a feature: exact, its known part marked incomplete, or unpriced; never a false zero. */
  private featureCost(costs: CourseCreditCosts, locale: string, unknown: string): string {
    if (costIsUnpriced(costs)) {
      return this.i18n.t('admin.aiConsumption.credits.course.costUnpriced');
    }
    return costs.costUsd === null
      ? this.i18n.t('admin.aiConsumption.credits.course.partialValue', {
          value: creditUsdText(costs.knownCostUsd, locale, unknown),
        })
      : creditUsdText(costs.costUsd, locale, unknown);
  }
}

/** Whether a read failed because the session or the permission no longer allows it. */
function deniedRead(error: unknown): boolean {
  if (!error) return false;
  const status = toConsumptionProblem(error).status;
  return status === 401 || status === 403;
}
