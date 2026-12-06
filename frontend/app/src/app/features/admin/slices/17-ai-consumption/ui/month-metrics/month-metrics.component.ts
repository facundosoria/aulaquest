import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge, GenericTitle } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { MonthConsumption } from '../../data-access/ai-consumption.models';
import { DecimalUsd, formatUsdRounded } from '../../data-access/decimal-usd';
import { formatMonth } from '../../data-access/summary-month';
import { AI_CONSUMPTION_HELP_TOPICS } from '../../help-topics';

const MONTH = 'admin.aiConsumption.summary.month';

/**
 * What backs the cost of the month: the calls, the tokens and, while the month has not ended, the
 * linear projection of its close. The cost and the ceiling are the hero of the page
 * (`app-ceiling-usage`). A closed month leaves the projection out: it would be
 * the cost itself. Amounts are written from the strings the service sends, never from numbers.
 */
@Component({
  selector: 'app-month-metrics',
  standalone: true,
  imports: [GenericBadge, GenericTitle, HelpHintComponent, TPipe],
  template: `
    <section class="metrics" aria-labelledby="month-metrics-title">
      <header>
        <div class="title-row">
          <generic-title id="month-metrics-title" [level]="2">
            {{ monthKeys + '.measured' | t: { month: monthLabel() } }}
          </generic-title>
          <app-help-hint [topic]="help.monthMetrics" />
        </div>
        <generic-badge tone="neutral">
          {{ (month().isPartial ? monthKeys + '.partial' : monthKeys + '.closed') | t }}
        </generic-badge>
      </header>
      <ul class="stats" role="list" [class.closed]="!month().isPartial">
        <li class="item">
          <span class="k">{{ monthKeys + '.calls' | t }}</span>
          <span class="v">{{ count(month().calls) }}</span>
        </li>
        <li class="item">
          <span class="k">{{ monthKeys + '.tokensIn' | t }}</span>
          <span class="v">{{ count(month().tokensIn) }}</span>
        </li>
        <li class="item">
          <span class="k">{{ monthKeys + '.tokensOut' | t }}</span>
          <span class="v">{{ count(month().tokensOut) }}</span>
        </li>
        @if (month().isPartial) {
          <li class="item">
            <span class="k">{{ monthKeys + '.projected' | t }}</span>
            <span class="line">
              <span class="v est">{{ usd(month().projectedCloseUsd) }}</span>
              <span class="tag">{{ monthKeys + '.estimatedTag' | t }}</span>
            </span>
            <span class="hint">{{ monthKeys + '.projectedHint' | t }}</span>
          </li>
        }
      </ul>
    </section>
  `,
  styleUrl: './month-metrics.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MonthMetricsComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** The month the service measured. */
  readonly month = input.required<MonthConsumption>();

  protected readonly monthKeys = MONTH;
  protected readonly help = AI_CONSUMPTION_HELP_TOPICS;

  protected readonly monthLabel = computed(() =>
    formatMonth(this.month().month, this.i18n.locale()),
  );

  /**
   * An amount in US dollars, rounded to two decimals.
   *
   * @param amount amount as the service sends it.
   * @returns the amount for the admin.
   */
  protected usd(amount: DecimalUsd): string {
    return formatUsdRounded(amount, this.i18n.locale());
  }

  /**
   * A whole number grouped by the language of the user.
   *
   * @param value calls or tokens.
   * @returns the number for the admin.
   */
  protected count(value: number): string {
    return this.regionalFormat.number(value);
  }
}
