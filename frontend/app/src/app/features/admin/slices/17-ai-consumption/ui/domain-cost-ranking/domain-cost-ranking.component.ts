import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle, GenericTitle } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';

import { ConsumptionPeriod, DomainConsumption } from '../../data-access/ai-consumption.models';
import { domainLabel } from '../../data-access/ai-domain-labels';
import { formatPercent, formatUsd } from '../../data-access/decimal-usd';

/** Functions that get a slice of their own; the rest are added into one more, "Others". */
const TOP_SHARES = 3;

/** Colors of the slices, in order; the last one is "Others". */
const SLICE_COLORS = [
  'var(--accent-primary-fill)',
  'var(--accent-secondary-fill)',
  'var(--accent-gold-fill)',
  'var(--accent-success-fill)',
] as const;

/**
 * Presentational ranking of the cost of the month by function, biggest first: a donut of the
 * shares and, beside it, a legend of at most four rows with the full name (it wraps, never cut) and
 * the share: the biggest three and the rest as "Others". Short on purpose, so the page fits without
 * scrolling. Domains that resolve to the same name (unknown ones read as unattributed) are added
 * together. Under the chart it says where the figures come from and links to the full table, on
 * the same period when the page gives it.
 *
 * Every function, with its cost, is also listed for screen readers. The donut is drawn here and not with the kit's `GenericChart`: its legend is SVG text of a fixed
 * width, so a long name cuts the value and cannot wrap.
 */
@Component({
  selector: 'app-domain-cost-ranking',
  standalone: true,
  imports: [GenericButtonStyle, GenericTitle, RouterLink, TPipe],
  template: `
    <section class="ranking" aria-labelledby="cost-ranking-title">
      <generic-title id="cost-ranking-title" [level]="2">
        {{ 'admin.aiConsumption.domainsRanking.shareChart' | t }}
      </generic-title>

      @if (rows().length > 0) {
        <div class="chart">
          <div class="donut" aria-hidden="true" [style.background]="donut()"></div>
          <ul class="legend" role="list">
            @for (row of rows(); track row.name) {
              <li>
                <span class="swatch" aria-hidden="true" [style.background]="row.color"></span>
                <span class="name">{{ row.name }}</span>
                <span class="share">{{ row.share }}</span>
                <span class="bar" aria-hidden="true">
                  <span
                    class="fill"
                    [style.inline-size.%]="row.percent"
                    [style.background]="row.color"
                  ></span>
                </span>
              </li>
            }
          </ul>
        </div>
        <ul class="tpi-sr-only" role="list">
          @for (text of allRows(); track text) {
            <li>{{ text }}</li>
          }
        </ul>
        <p class="source">
          {{ 'admin.aiConsumption.domainsRanking.shareSource' | t }}
          <a
            genericButton
            variant="link"
            size="sm"
            routerLink="/admin/ai-consumption/domains"
            [queryParams]="detailQuery()"
          >
            {{ 'admin.aiConsumption.domainsRanking.shareSourceLink' | t }}
          </a>
        </p>
      } @else {
        <p class="empty-notice">
          {{ 'admin.aiConsumption.domainsRanking.emptyCostDescription' | t }}
        </p>
      }
    </section>
  `,
  styleUrl: './domain-cost-ranking.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DomainCostRankingComponent {
  readonly items = input.required<readonly DomainConsumption[]>();

  /** Period the figures were measured on; the link to the full table opens on the same one. */
  readonly period = input<ConsumptionPeriod>();

  private readonly i18n = inject(I18nPort);

  /** `from` and `to` of the full table; without a period it keeps its own default. */
  protected readonly detailQuery = computed(() => {
    const period = this.period();
    return period ? { from: period.from, to: period.to } : null;
  });

  /** Cost per name, biggest first: domains that read the same are added together. */
  private readonly ranked = computed<(readonly [string, number])[]>(() => {
    const costByName = new Map<string, number>();
    for (const item of this.items()) {
      const cost = Number(item.costUsd) || 0;
      if (cost > 0) {
        const name = domainLabel(item.domain, this.i18n);
        costByName.set(name, (costByName.get(name) ?? 0) + cost);
      }
    }
    return [...costByName].sort((a, b) => b[1] - a[1]);
  });

  private readonly total = computed(() => this.ranked().reduce((sum, [, cost]) => sum + cost, 0));

  /** The biggest three and the rest as "Others", unless only one is left over. */
  private readonly slices = computed<(readonly [string, number])[]>(() => {
    const ranked = this.ranked();
    const rest = ranked.slice(TOP_SHARES);
    if (rest.length <= 1) {
      return ranked;
    }
    const others = this.i18n.t('admin.aiConsumption.domainsRanking.otherDomains');
    return [
      ...ranked.slice(0, TOP_SHARES),
      [others, rest.reduce((sum, [, cost]) => sum + cost, 0)],
    ];
  });

  /** One legend row per slice; the unrounded share draws it, the written one names it. */
  protected readonly rows = computed(() => {
    const locale = this.i18n.locale();
    const total = this.total();
    return this.slices().map(([name, cost], index) => ({
      name,
      percent: (cost / total) * 100,
      share: formatPercent((cost / total) * 100, locale),
      color: SLICE_COLORS[index],
    }));
  });

  /** Every function, not only the slices, with its exact cost and share, for a screen reader. */
  protected readonly allRows = computed(() => {
    const locale = this.i18n.locale();
    const total = this.total();
    return this.ranked().map(
      ([name, cost]) =>
        `${name}: ${formatUsd(cost.toFixed(4), locale)} (${formatPercent((cost / total) * 100, locale)})`,
    );
  });

  /** The donut as a `conic-gradient`, one stop per slice. */
  protected readonly donut = computed(() => {
    let from = 0;
    const stops = this.rows().map(
      ({ percent, color }) => `${color} ${from}% ${(from += percent)}%`,
    );
    return `conic-gradient(${stops.join(', ')})`;
  });
}
