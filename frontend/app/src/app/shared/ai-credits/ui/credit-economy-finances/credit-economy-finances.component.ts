import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import type { CreditAmount } from '../../data-access/ai-credit.models';
import type { CourseCreditFinances } from '../../data-access/credit-economy-v2.models';
import { CreditAmountComponent } from '../credit-amount/credit-amount.component';
import { TPipe } from '../../../../core/i18n';

/** Cohort finances in the order they are shown; each is an exact credit string. */
const FINANCE_KEYS: readonly (keyof CourseCreditFinances)[] = [
  'total',
  'institutional',
  'teacher',
  'assigned',
  'market',
  'frozen',
  'distributable',
];

/** The cohort position of the credit economy V2, as the service sent it: nothing is summed. */
@Component({
  selector: 'app-credit-economy-finances',
  imports: [TPipe, CreditAmountComponent],
  templateUrl: './credit-economy-finances.component.html',
  styleUrl: './credit-economy-finances.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CreditEconomyFinancesComponent {
  readonly finances = input.required<CourseCreditFinances>();
  readonly keys = FINANCE_KEYS;

  amount(key: keyof CourseCreditFinances): CreditAmount {
    const value = this.finances()[key];
    return { credits: value, exactCredits: value };
  }
}
