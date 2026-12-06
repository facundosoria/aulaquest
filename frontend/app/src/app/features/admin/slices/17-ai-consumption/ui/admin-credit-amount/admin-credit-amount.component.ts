import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericStat } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import {
  formatCreditDecimal,
  hasCreditFraction,
} from '../../../../../../shared/ai-credits/data-access/ai-credit-format';
import type {
  AdminCreditAmount,
  CreditDirection,
} from '../../../../../../shared/ai-credits/data-access/ai-credit.models';

import { creditUsdText } from '../../data-access/admin-ai-credit-format';

const T = 'admin.aiConsumption.credits.amount';

/**
 * One amount of a credit account for the admin: the integer credits the service rounded, and in the
 * hint the USD, plus the exact credits only when they carry a fraction (three zero decimals would
 * read as a thousands separator, as in the course pool). Every digit is as sent; nothing is
 * computed. A missing amount reads as "no data", never as zero. It uses the formatting of the
 * shared credit base, with the admin's own texts, so the screen does not depend on the student's
 * dictionary.
 */
@Component({
  selector: 'app-admin-credit-amount',
  imports: [GenericStat],
  template: `
    <generic-stat [label]="label()" [value]="value()" [hint]="hint()" />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminCreditAmountComponent {
  private readonly i18n = inject(I18nPort);

  /** Amount as the service sent it; null when missing. */
  readonly amount = input.required<AdminCreditAmount | null | undefined>();
  /** Name of the amount. */
  readonly label = input.required<string>();
  /** Sign of a history row, when the amount is one. */
  readonly direction = input<CreditDirection>();

  protected readonly value = computed(() => {
    this.i18n.lang();
    const amount = this.amount();
    return amount
      ? formatCreditDecimal(amount.credits, this.i18n.locale(), this.direction())
      : this.i18n.t(`${T}.unknown`);
  });

  protected readonly hint = computed(() => {
    this.i18n.lang();
    const amount = this.amount();
    if (!amount) {
      return this.i18n.t(`${T}.unknownHint`);
    }
    const locale = this.i18n.locale();
    const usd = creditUsdText(amount.usd, locale, this.i18n.t(`${T}.unknown`));
    return hasCreditFraction(amount.exactCredits)
      ? this.i18n.t(`${T}.exact`, {
          value: formatCreditDecimal(amount.exactCredits, locale, this.direction()),
          usd,
        })
      : this.i18n.t(`${T}.usd`, { usd });
  });
}
