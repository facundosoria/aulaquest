import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericChart,
  GenericSectionCard,
  GenericStat,
  GenericCallout,
  GenericTable,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { RegionalFormatService } from '../../../../core/format';
import { CreditTokenUsageComponent } from '../../../../shared/ai-credits/ui/credit-token-usage/credit-token-usage.component';
import { courseCreditDomain, courseCreditCost } from '../../data-access/course-ai-credit-context';
import type {
  CourseCreditGroup,
  CourseCreditPhysicalReport,
} from '../../data-access/course-ai-credit.models';

@Component({
  selector: 'app-course-credit-physical',
  imports: [
    TPipe,
    GenericChart,
    GenericSectionCard,
    GenericStat,
    GenericCallout,
    GenericTable,
    CreditTokenUsageComponent,
  ],
  templateUrl: './course-credit-physical.component.html',
  styleUrl: './course-credit-physical.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseCreditPhysicalComponent {
  readonly report = input.required<CourseCreditPhysicalReport>();
  readonly i18n = inject(I18nPort);
  readonly regionalFormat = inject(RegionalFormatService);
  readonly breakdown = input<'domains' | 'periods'>('domains');
  /**
   * Only the breakdown (chart and table), for a page that already shows the period cost and
   * explains its scope. The default keeps the totals, the explanation and the token detail.
   */
  readonly breakdownOnly = input(false);
  protected readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  readonly columns = computed(() => [
    { key: 'name', header: this.i18n.t('courseAiCredits.physical.group') },
    { key: 'total', header: this.i18n.t('aiCredits.tokens.total') },
    { key: 'cost', header: this.i18n.t('courseAiCredits.physical.cost') },
  ]);
  readonly domains = computed(() => this.rows(this.report().domains, true));
  readonly periods = computed(() => this.rows(this.report().timeseries, false));
  /** The chart only plots explicitly known token subtotals; USD remains exact text in the table. */
  readonly chart = computed(() =>
    this.report().timeseries.map(group => ({
      label: group.key ?? this.i18n.t('courseAiCredits.physical.unknownPeriod'),
      value: group.totals.usage.knownTokensTotal,
    })),
  );
  readonly cost = computed(() => courseCreditCost(this.report().totals.costs, this.i18n));
  readonly totalTokens = computed(() => {
    const usage = this.report().totals.usage;
    const value = new Intl.NumberFormat(this.i18n.locale()).format(
      usage.tokensTotal ?? usage.knownTokensTotal,
    );
    return usage.tokensTotal === null
      ? this.i18n.t('courseAiCredits.physical.incomplete', { value })
      : value;
  });
  readonly hasCaveats = computed(() => {
    const { usage, costs } = this.report().totals;
    return (
      usage.hasEstimates ||
      usage.hasLegacyUsage ||
      usage.partialAttempts > 0 ||
      usage.unknownAttempts > 0 ||
      usage.pendingAttempts > 0 ||
      costs.estimatedCostAttempts > 0 ||
      costs.unknownCostAttempts > 0 ||
      costs.costUsd === null
    );
  });
  private rows(groups: CourseCreditGroup[], domain: boolean): GenericTableRow[] {
    const format = { format: (n: number): string => this.regionalFormat.number(n) };
    const token = (value: number | null, known: number): string =>
      value === null
        ? this.i18n.t('courseAiCredits.physical.incomplete', { value: format.format(known) })
        : format.format(value);
    return groups.map((g, index) => ({
      id: String(index),
      name: domain
        ? courseCreditDomain(g.key, this.i18n)
        : (g.key ?? this.i18n.t('courseAiCredits.physical.unknownPeriod')),
      attempts: g.totals.usage.recordedAttempts,
      input: token(g.totals.usage.tokensIn, g.totals.usage.knownTokensIn),
      output: token(g.totals.usage.tokensOut, g.totals.usage.knownTokensOut),
      total: token(g.totals.usage.tokensTotal, g.totals.usage.knownTokensTotal),
      cost: courseCreditCost(g.totals.costs, this.i18n),
    }));
  }
}
