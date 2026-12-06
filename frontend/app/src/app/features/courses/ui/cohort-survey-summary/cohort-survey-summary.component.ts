import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericChartPoint,
  GenericSkeleton,
  GenericStat,
} from '@2026-p4-fe/ui';

import { environment } from '../../../../../environments/environment';
import { AppNumberPipe, RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { BlockState } from '../../../../core/utils/block-state';
import { DashboardAccessibleChartComponent } from '../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import type { CohortSurveyKpi } from '../../data-access/cohort-dashboard.models';
import { formatPercent } from '../../data-access/cohort-dashboard.view';

/** Prefix of the texts of this block in the dictionaries. */
const KEYS = 'dashboards.course.summary.survey';

/**
 * Summary block for cohort CSAT and NPS satisfaction surveys (survey-kpi-contract.md, Module F).
 * Enforces PAR-18 minimum sample and post-close availability constraints, with CSV export.
 */
@Component({
  selector: 'app-cohort-survey-summary',
  imports: [
    DashboardAccessibleChartComponent,
    ErrorStateComponent,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericSkeleton,
    GenericStat,
    AppNumberPipe,
    TPipe,
  ],
  templateUrl: './cohort-survey-summary.component.html',
  styleUrl: './cohort-survey-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortSurveySummaryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  readonly state = input.required<BlockState>();
  readonly survey = input<CohortSurveyKpi | undefined>();
  readonly cohortId = input<string>();
  readonly forbidden = input(false);
  readonly retry = output<void>();

  protected readonly responses = computed<number>(() => this.survey()?.responses ?? 0);

  protected readonly abstentionsText = computed<string>(() => {
    const a = this.survey()?.abstentions;
    return a !== null && a !== undefined ? this.regionalFormat.number(a) : '-';
  });

  protected readonly insufficientSample = computed<boolean>(
    () => this.survey()?.insufficientSample ?? false,
  );

  protected readonly availableAfterClose = computed<boolean>(
    () => this.survey()?.availableAfterCourseClose ?? false,
  );

  protected readonly satisfiedText = computed<string>(() => {
    const s = this.survey()?.satisfiedPct;
    if (s === null || s === undefined) return '-';
    return formatPercent(Number(s), this.regionalFormat.numberLocale());
  });

  protected readonly detractorText = computed<string>(() => {
    const d = this.survey()?.detractorPct;
    if (d === null || d === undefined) return '-';
    return formatPercent(Number(d), this.regionalFormat.numberLocale());
  });

  protected readonly canShowDistribution = computed<boolean>(() => {
    return !this.insufficientSample() && !this.availableAfterClose() && this.responses() > 0;
  });

  protected readonly chartPoints = computed<GenericChartPoint[]>(() => {
    const dist = this.survey()?.distribution ?? {};
    return [1, 2, 3, 4, 5].map(stars => ({
      label: this.i18n.t(`${KEYS}.starLabel`, { stars: String(stars) }),
      value: dist[stars] ?? 0,
    }));
  });

  protected readonly exportUrl = computed<string | null>(() => {
    const id = this.cohortId();
    return id
      ? `${environment.apiUrl}/backoffice/reports/courses/${encodeURIComponent(id)}/kpis/export?format=CSV`
      : null;
  });
}
