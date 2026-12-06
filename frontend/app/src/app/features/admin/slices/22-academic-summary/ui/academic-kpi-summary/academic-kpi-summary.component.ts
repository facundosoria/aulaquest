import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericStat } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  PlatformApprovalRate,
  PlatformRiskDistribution,
  platformRiskCounts,
} from '../../data-access/academic-summary.models';

@Component({
  selector: 'app-academic-kpi-summary',
  standalone: true,
  imports: [GenericStat, TPipe],
  templateUrl: './academic-kpi-summary.component.html',
  styleUrl: './academic-kpi-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AcademicKpiSummaryComponent {
  private readonly i18n = inject(I18nPort);

  readonly approvalRate = input<PlatformApprovalRate | null>(null);
  readonly riskDistribution = input<PlatformRiskDistribution | null>(null);

  protected readonly approvalValue = computed(() => {
    const rate = this.approvalRate();
    if (!rate || rate.status === 'NO_DATA') {
      return this.i18n.t('admin.academicSummary.kpis.noData');
    }
    if (rate.status === 'INSUFFICIENT_SAMPLE') {
      return this.i18n.t('admin.academicSummary.kpis.insufficientSample');
    }
    return rate.pct !== null ? `${rate.pct}%` : '—';
  });

  protected readonly enrollmentsValue = computed(() => {
    const dist = this.riskDistribution();
    if (!dist || dist.status === 'NO_DATA') {
      return this.i18n.t('admin.academicSummary.kpis.noData');
    }
    if (dist.status === 'INSUFFICIENT_SAMPLE') {
      return this.i18n.t('admin.academicSummary.kpis.insufficientSample');
    }
    return dist.enrollments ?? '—';
  });

  protected readonly riskCounts = computed(() => {
    const dist = this.riskDistribution();
    if (!dist) return null;
    return platformRiskCounts({ riskDistribution: dist });
  });
}
