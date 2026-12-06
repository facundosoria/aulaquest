import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericBadge, GenericButton, GenericCard, ViewMode } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';

import { ConsumptionFilters, DomainConsumption } from '../../data-access/ai-consumption.models';
import { domainLabel } from '../../data-access/ai-domain-labels';
import { formatPercent, formatUsd } from '../../data-access/decimal-usd';

/**
 * Presentational cards view for domain consumption ranking, following the container/presentational
 * pattern and list-views skills guidelines.
 */
@Component({
  selector: 'app-domains-ranking-cards',
  standalone: true,
  imports: [GenericBadge, GenericButton, GenericCard, TPipe],
  template: `
    <ul class="cards-grid" role="list">
      @for (item of cards(); track item.domain) {
        <li class="card-item">
          <generic-card class="domain-card">
            <div class="card-content">
              <header class="card-header">
                <h3 class="domain-title">{{ item.label }}</h3>
                <generic-badge tone="primary">{{ item.costFormatted }}</generic-badge>
              </header>

              <dl class="metrics-grid">
                <div class="metric">
                  <dt>{{ 'admin.aiConsumption.domainsRanking.calls' | t }}</dt>
                  <dd>{{ item.callsFormatted }}</dd>
                </div>
                <div class="metric">
                  <dt>{{ 'admin.aiConsumption.domainsRanking.avgCost' | t }}</dt>
                  <dd>{{ item.avgCostFormatted }}</dd>
                </div>
                <div class="metric">
                  <dt>{{ 'admin.aiConsumption.domainsRanking.tokens' | t }}</dt>
                  <dd>{{ item.tokensFormatted }}</dd>
                </div>
                <div class="metric">
                  <dt>{{ 'admin.aiConsumption.domainsRanking.errors' | t }}</dt>
                  <dd [class.has-errors]="item.errors > 0">{{ item.errorsFormatted }}</dd>
                </div>
              </dl>

              <footer class="card-footer">
                <generic-button
                  variant="quiet"
                  size="sm"
                  [ariaLabel]="
                    'admin.aiConsumption.domainsRanking.viewDetailAria' | t: { domain: item.label }
                  "
                  (click)="detailRequested.emit(item.domain)"
                >
                  {{ 'admin.aiConsumption.domainsRanking.viewDetail' | t }}
                  <span aria-hidden="true">&rarr;</span>
                </generic-button>
              </footer>
            </div>
          </generic-card>
        </li>
      }
    </ul>
  `,
  styleUrl: './domains-ranking-cards.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DomainsRankingCardsComponent {
  readonly items = input.required<readonly DomainConsumption[]>();
  readonly filters = input<ConsumptionFilters>({ includeNonAi: false });
  readonly viewMode = input<ViewMode>('cards');

  /** Emitted when the user requests the detail drawer for a domain. */
  readonly detailRequested = output<string>();

  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  protected readonly cards = computed(() => {
    const locale = this.i18n.locale();
    const numberFormatter = { format: (n: number): string => this.regionalFormat.number(n) };

    return this.items().map(item => ({
      domain: item.domain,
      label: domainLabel(item.domain, this.i18n),
      callsFormatted: numberFormatter.format(item.calls),
      tokensFormatted: `${numberFormatter.format(item.tokensIn)} / ${numberFormatter.format(item.tokensOut)}`,
      costFormatted: formatUsd(item.costUsd, locale),
      avgCostFormatted: formatUsd(item.avgCostPerCallUsd, locale),
      errors: item.errors,
      errorsFormatted:
        item.errors > 0
          ? `${numberFormatter.format(item.errors)} (${formatPercent(item.errorRatePct, locale)})`
          : '0',
    }));
  });
}
