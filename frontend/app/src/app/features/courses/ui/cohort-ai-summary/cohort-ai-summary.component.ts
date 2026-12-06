import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import {
  GenericCard,
  GenericChartPoint,
  GenericEmptyState,
  GenericSkeleton,
  GenericStat,
} from '@2026-p4-fe/ui';

import { AppNumberPipe } from '../../../../core/format';
import { TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { BlockState } from '../../../../core/utils/block-state';
import { DashboardAccessibleChartComponent } from '../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import type { CourseAiSummary } from '../../data-access/course-ai-consumption.models';

/**
 * Summary block for cohort AI consumption (calls, tokens, cost and providers) (L1, Module F).
 * Presentational component rendering AI tutor metrics and an accessible usage chart.
 */
@Component({
  selector: 'app-cohort-ai-summary',
  imports: [
    DashboardAccessibleChartComponent,
    ErrorStateComponent,
    GenericCard,
    GenericEmptyState,
    GenericSkeleton,
    GenericStat,
    AppNumberPipe,
    TPipe,
  ],
  templateUrl: './cohort-ai-summary.component.html',
  styleUrl: './cohort-ai-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortAiSummaryComponent {
  readonly state = input.required<BlockState>();
  readonly aiSummary = input<CourseAiSummary | undefined>();
  readonly forbidden = input(false);
  readonly retry = output<void>();

  protected readonly calls = computed<number>(() => this.aiSummary()?.calls ?? 0);

  protected readonly totalTokens = computed<number>(() => {
    const data = this.aiSummary();
    return data ? data.tokensIn + data.tokensOut : 0;
  });

  protected readonly costFormatted = computed<string>(() => {
    const cost = this.aiSummary()?.costUsd;
    return cost ? `$${cost}` : '$0.00';
  });

  protected readonly hasUsage = computed<boolean>(() => this.calls() > 0);

  protected readonly providers = computed(() => this.aiSummary()?.providers ?? []);

  protected readonly chartPoints = computed<GenericChartPoint[]>(() => {
    return this.providers().map(p => ({
      label: p.provider,
      value: p.calls,
    }));
  });
}
