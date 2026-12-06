import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge, GenericSectionCard, GenericStat } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';
import type { CreditPhysicalUsage } from '../../../../../../shared/ai-credits/data-access/ai-credit.models';

const T = 'admin.aiConsumption.credits.tokens';

/**
 * Physical token usage of one account in the period, for the admin. A total the service could not
 * close (null) shows its known subtotal marked incomplete, never as the full figure. It is shown
 * apart from the balance: an account can have usage without being initialized.
 */
@Component({
  selector: 'app-admin-credit-token-usage',
  imports: [GenericBadge, GenericSectionCard, GenericStat, TPipe],
  templateUrl: './admin-credit-token-usage.component.html',
  styleUrl: './admin-credit-token-usage.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminCreditTokenUsageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** Usage as the service sent it. */
  readonly usage = input.required<CreditPhysicalUsage>();

  protected readonly metrics = computed(() => {
    this.i18n.lang();
    const usage = this.usage();
    const format = { format: (n: number): string => this.regionalFormat.number(n) };
    return [
      { key: 'input', value: usage.tokensIn, known: usage.knownTokensIn },
      { key: 'output', value: usage.tokensOut, known: usage.knownTokensOut },
      { key: 'total', value: usage.tokensTotal, known: usage.knownTokensTotal },
    ].map(metric => ({
      key: metric.key,
      label: this.i18n.t(`${T}.${metric.key}`),
      text: format.format(metric.value ?? metric.known),
      hint: this.i18n.t(`${T}.${metric.value === null ? 'incomplete' : 'recorded'}`),
    }));
  });
}
