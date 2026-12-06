import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericStat } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { CreditAmount, CreditDirection } from '../../data-access/ai-credit.models';
import { formatCreditDecimal, hasCreditFraction } from '../../data-access/ai-credit-format';

/** Credit-only presentation: deliberately ignores USD even on an administrative amount. */
@Component({
  selector: 'app-credit-amount',
  imports: [GenericStat],
  templateUrl: './credit-amount.component.html',
  styleUrl: './credit-amount.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CreditAmountComponent {
  readonly amount = input.required<CreditAmount | null>();
  readonly label = input.required<string>();
  readonly direction = input<CreditDirection>();
  /** Hides the exact detail when it adds nothing: the backend value has no nonzero fraction. */
  readonly exactOnlyWhenFractional = input(false);
  private readonly i18n = inject(I18nPort);
  readonly value = computed(() => {
    const amount = this.amount();
    return amount
      ? formatCreditDecimal(amount.credits, this.i18n.locale(), this.direction())
      : this.i18n.t('aiCredits.unknown');
  });
  readonly hint = computed(() => {
    const amount = this.amount();
    if (amount && this.exactOnlyWhenFractional() && !hasCreditFraction(amount.exactCredits))
      return '';
    return amount
      ? this.i18n.t('aiCredits.exactAmount', {
          value: formatCreditDecimal(amount.exactCredits, this.i18n.locale(), this.direction()),
        })
      : this.i18n.t('aiCredits.unknownHint');
  });
}
