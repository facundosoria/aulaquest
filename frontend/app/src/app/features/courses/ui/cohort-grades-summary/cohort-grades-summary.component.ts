import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericEmptyState,
  GenericSkeleton,
  GenericStat,
  GenericTable,
  GenericTableColumn,
  GenericTablePaginationLabels,
  GenericTableRow,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../core/pagination/pagination';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { BlockState } from '../../../../core/utils/block-state';
import { DashboardAccessibleChartComponent } from '../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import { formatGeneratedAt, formatPercent } from '../../data-access/cohort-dashboard.view';
import {
  CourseGradesSummaryView,
  FINAL_SCORE_BUCKETS,
  GradesSummaryGradebook,
} from '../../data-access/cohort-grades-summary.models';
import { CohortGradesHeatmapComponent } from '../cohort-grades-heatmap/cohort-grades-heatmap.component';
import { CohortSummarySectionComponent } from '../cohort-summary-section/cohort-summary-section.component';

/** Prefix of the texts of this block in the dictionaries. */
const KEYS = 'dashboards.course.summary.grades';

/**
 * The grades section of the cohort summary: how many students approved, failed, are in progress or
 * have not started, the average and median of the final score and how the scores are spread. It
 * starts closed, and its summary line carries the approved students and the attempts waiting for a
 * correction. Presentational: the page decides when to read and in what state the request is. A
 * failed read replaces the section with an error, so it is on screen and not behind a closed
 * section. A score nobody has is explained in words and never drawn as 0.
 */
@Component({
  selector: 'app-cohort-grades-summary',
  imports: [
    CohortGradesHeatmapComponent,
    CohortSummarySectionComponent,
    DashboardAccessibleChartComponent,
    ErrorStateComponent,
    GenericEmptyState,
    GenericSkeleton,
    GenericStat,
    GenericTable,
    GenericTitle,
    TPipe,
  ],
  templateUrl: './cohort-grades-summary.component.html',
  styleUrl: './cohort-grades-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGradesSummaryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** How the request of the grades is doing. */
  readonly state = input.required<BlockState>();
  /** The summary; only read while `state` is `ready`. */
  readonly summary = input<CourseGradesSummaryView>();
  /** The request was refused (403): there is nothing to retry. */
  readonly forbidden = input(false);
  /** Student-by-challenge grades for the heatmap; without them the heatmap is not drawn. */
  readonly gradebook = input<GradesSummaryGradebook | null>(null);
  /** Where the whole gradebook is, offered under the heatmap. */
  readonly gradesLink = input<readonly string[] | null>(null);
  readonly retry = output<void>();

  /** Whether the section is open: it starts closed and opens on its own. */
  protected readonly open = signal(false);

  protected readonly hasData = computed<boolean>(() => this.summary()?.status === 'AVAILABLE');

  protected readonly distribution = computed(() =>
    FINAL_SCORE_BUCKETS.map(bucket => ({
      label: bucket,
      value: this.summary()?.finalScore.distribution[bucket] ?? 0,
    })),
  );

  protected readonly stats = computed(() => {
    const data = this.summary();
    if (!data) {
      return null;
    }
    // Reading the locale makes every text below follow the language.
    const locale = this.i18n.locale();
    const whole = new Intl.NumberFormat(locale);
    const oneDecimal = new Intl.NumberFormat(locale, { maximumFractionDigits: 1 });
    const { students, finalScore } = data;
    const score = (value: number | null): string =>
      value === null ? this.i18n.t(`${KEYS}.noScore`) : oneDecimal.format(value);
    return {
      approved: whole.format(students.approved),
      approvedHint: students.total
        ? this.i18n.t(`${KEYS}.approvedHint`, {
            percent: formatPercent((students.approved / students.total) * 100, locale),
            total: whole.format(students.total),
          })
        : '',
      failed: whole.format(students.failed),
      inProgress: whole.format(students.inProgress),
      notStarted: whole.format(students.notStarted),
      pending: whole.format(students.pendingCorrectionAttempts),
      average: score(finalScore.average),
      median: score(finalScore.median),
      total: whole.format(students.total),
    };
  });

  protected readonly challengeColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'title', header: this.i18n.t(`${KEYS}.challenges.challenge`) },
      { key: 'approval', header: this.i18n.t(`${KEYS}.challenges.approval`), align: 'right' },
      { key: 'attempts', header: this.i18n.t(`${KEYS}.challenges.attempts`), align: 'right' },
      { key: 'pending', header: this.i18n.t(`${KEYS}.challenges.pending`), align: 'right' },
    ];
  });

  /**
   * Rows per page of the challenges table: the list standard, so a course with many challenges
   * keeps the section the same height and the professor pages through the rest.
   */
  protected readonly challengesPageSize = signal<number>(PAGE_SIZE.list);
  protected readonly challengesPageSizeOptions = PAGE_SIZE_OPTIONS.list;

  protected readonly challengesPagination = computed<GenericTablePaginationLabels>(() => {
    this.i18n.lang();
    return {
      noun: this.i18n.t(`${KEYS}.challenges.noun`),
      showingLabel: this.i18n.t('common.pagination.showing'),
      ofLabel: this.i18n.t('common.pagination.of'),
      pageSizeLabel: this.i18n.t('common.pagination.pageSize'),
      navLabel: this.i18n.t('common.pagination.nav'),
      previousLabel: this.i18n.t('common.pagination.previous'),
      nextLabel: this.i18n.t('common.pagination.next'),
      pageLabel: this.i18n.t('common.pagination.page'),
    };
  });

  /** One row per challenge in roadmap order, never sorted by a metric. */
  protected readonly challengeRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const locale = this.i18n.locale();
    const oneDecimal = new Intl.NumberFormat(locale, { maximumFractionDigits: 1 });
    const noData = this.i18n.t(`${KEYS}.challenges.noData`);
    return (this.summary()?.challenges ?? []).map(challenge => ({
      id: challenge.challengeId,
      title: challenge.title,
      approval:
        challenge.approvalRatePct === null
          ? noData
          : formatPercent(challenge.approvalRatePct, locale),
      attempts:
        challenge.averageAttempts === null ? noData : oneDecimal.format(challenge.averageAttempts),
      pending: challenge.pendingCorrection,
    }));
  });

  protected readonly generatedAt = computed<string>(() =>
    formatGeneratedAt(this.summary()?.generatedAt ?? undefined, this.regionalFormat),
  );

  /** The line under the title while the section is closed. */
  protected readonly summaryLine = computed<string>(() => {
    this.i18n.lang();
    const numbers = this.stats();
    if (!numbers) {
      return this.i18n.t('dashboards.course.summary.sectionLoading');
    }
    if (!this.hasData()) {
      return this.i18n.t(`${KEYS}.summaryNoData`);
    }
    return this.i18n.t(`${KEYS}.summary`, {
      approved: numbers.approved,
      total: numbers.total,
      pending: numbers.pending,
    });
  });
}
