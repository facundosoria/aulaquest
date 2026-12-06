import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericTitle } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { FundsBalance } from '../../data-access/ai-consumption.models';
import { DecimalUsd, formatUsdRounded, sameUsdAmount } from '../../data-access/decimal-usd';
import { AI_CONSUMPTION_HELP_TOPICS } from '../../help-topics';

const BALANCE = 'admin.aiConsumption.summary.balance';

/**
 * Total balance of the providers with usage: what was funded, what was consumed and what remains.
 * The remaining amount may be negative when a provider was overspent, and keeps its sign. With a
 * funded total of zero there is nothing to subtract from, so it says that no funds were
 * contributed instead of a negative number. Funded is the last total declared for each provider
 * (zero for one with none). Since 4.24.0 the service also counts the providers with usage that
 * never had their funds declared, so the block can tell them apart instead of reading them as a
 * declared zero.
 */
@Component({
  selector: 'app-funds-balance',
  standalone: true,
  imports: [GenericTitle, HelpHintComponent, TPipe],
  template: `
    <section class="balance" aria-labelledby="funds-balance-title">
      <div class="title-row">
        <generic-title id="funds-balance-title" [level]="2">
          {{ balanceKey + '.title' | t }}
        </generic-title>
        <app-help-hint [topic]="help.providersBalance" />
      </div>

      @if (undeclaredMessage(); as message) {
        <p class="undeclared">{{ message }}</p>
      }
      <ul class="stats" role="list">
        <li class="item">
          <span class="k">{{ balanceKey + '.remaining' | t }}</span>
          <span class="v" [class.ok]="!noFunds()">
            {{ noFunds() ? (balanceKey + '.noFunds' | t) : usd(balance().remainingUsd) }}
          </span>
        </li>
        <li class="item">
          <span class="k">{{ balanceKey + '.funded' | t }}</span>
          <span class="v">{{ usd(balance().fundedUsd) }}</span>
        </li>
        <li class="item">
          <span class="k">{{ balanceKey + '.consumed' | t }}</span>
          <span class="v">{{ usd(balance().consumedUsd) }}</span>
        </li>
      </ul>
    </section>
  `,
  styleUrl: './funds-balance.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FundsBalanceComponent {
  private readonly i18n = inject(I18nPort);

  /** Funds of the providers with usage. */
  readonly balance = input.required<FundsBalance>();

  protected readonly balanceKey = BALANCE;
  protected readonly help = AI_CONSUMPTION_HELP_TOPICS;

  /**
   * True when the funded total is zero, whatever zeros the amount is written with. It does not
   * tell a zero the admin declared from one that was never declared: the contract does not say.
   */
  protected readonly noFunds = computed(() => sameUsdAmount(this.balance().fundedUsd, '0'));

  /**
   * What to say about the providers with usage and no declared funds, or null when there are none.
   * An older service does not send the count, and that means none.
   */
  protected readonly undeclaredMessage = computed(() => {
    const count = this.balance().undeclaredProviders ?? 0;
    if (count <= 0) {
      return null;
    }
    return this.i18n.t(count === 1 ? `${BALANCE}.undeclaredOne` : `${BALANCE}.undeclaredMany`, {
      count,
    });
  });

  /**
   * An amount in US dollars, rounded to two decimals.
   *
   * @param amount amount as the service sends it.
   * @returns the amount for the admin.
   */
  protected usd(amount: DecimalUsd): string {
    return formatUsdRounded(amount, this.i18n.locale());
  }
}
