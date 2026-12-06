import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericCallout,
  GenericCard,
  GenericChartPoint,
  GenericSkeleton,
  GenericStat,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { BlockState } from '../../../../core/utils/block-state';
import { DashboardAccessibleChartComponent } from '../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import type { CohortRiskSummary } from '../../data-access/cohort-dashboard.models';
import { formatPercent } from '../../data-access/cohort-dashboard.view';

/** Prefix of the texts of this block in the dictionaries. */
const KEYS = 'dashboards.course.summary.risk';

/**
 * Summary block for student risk and cohort approval rate (HU12/HU14, Module F).
 * Presentational component rendering risk distribution, high-risk warnings and accessible chart.
 */
@Component({
  selector: 'app-cohort-risk-summary',
  imports: [
    DashboardAccessibleChartComponent,
    ErrorStateComponent,
    GenericCallout,
    GenericCard,
    GenericSkeleton,
    GenericStat,
    TPipe,
  ],
  templateUrl: './cohort-risk-summary.component.html',
  styleUrl: './cohort-risk-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortRiskSummaryComponent {
  private readonly i18n = inject(I18nPort);

  readonly state = input.required<BlockState>();
  readonly risk = input<CohortRiskSummary | undefined>();
  readonly forbidden = input(false);
  readonly retry = output<void>();

  protected readonly approvalRateText = computed<string>(() => {
    const rate = this.risk()?.courseApprovalRate;
    if (rate === null || rate === undefined) {
      return this.i18n.t(`${KEYS}.notAvailable`);
    }
    return formatPercent(rate, this.i18n.locale());
  });

  protected readonly lowRiskCount = computed<number>(
    () => this.risk()?.riskDistribution?.['GREEN'] ?? 0,
  );

  protected readonly medRiskCount = computed<number>(
    () => this.risk()?.riskDistribution?.['YELLOW'] ?? 0,
  );

  protected readonly highRiskCount = computed<number>(
    () => this.risk()?.riskDistribution?.['RED'] ?? 0,
  );

  protected readonly totalEvaluated = computed<number>(
    () => this.lowRiskCount() + this.medRiskCount() + this.highRiskCount(),
  );

  protected readonly hasRiskData = computed<boolean>(() => this.totalEvaluated() > 0);

  protected readonly chartPoints = computed<GenericChartPoint[]>(() => {
    return [
      { label: this.i18n.t(`${KEYS}.lowRisk`), value: this.lowRiskCount() },
      { label: this.i18n.t(`${KEYS}.mediumRisk`), value: this.medRiskCount() },
      { label: this.i18n.t(`${KEYS}.highRisk`), value: this.highRiskCount() },
    ];
  });
}
