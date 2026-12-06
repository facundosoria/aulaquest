import type { AdminCreditAmount } from '../../../../../shared/ai-credits/data-access/ai-credit.models';
import { hasCreditValue } from '../../../../../shared/ai-credits/data-access/ai-credit-format';

import {
  AdminCreditBalance,
  CourseCreditCosts,
  CourseCreditFinance,
} from './admin-ai-credit.models';
import { formatUsd } from './decimal-usd';

/**
 * Fields of the balance, in the order the screen shows them. `commitmentShortfall` is left out:
 * it is the debt counting the reservations too, so for the admin it only repeats debt and reserved.
 */
export const ADMIN_CREDIT_BALANCE_KEYS: readonly (keyof AdminCreditBalance)[] = [
  'available',
  'allocated',
  'consumed',
  'reserved',
  'debt',
];

/**
 * Balance amounts the contract requires but the answer brought as null. The screen shows them
 * as missing and warns about it: a null amount is a contract discrepancy, never a zero. The
 * recorded totals are not checked: the screen does not show them.
 *
 * @param finance money side of the course as the service answered it.
 * @returns the names of the missing fields, as `balance.x`.
 */
export function creditFinanceDiscrepancies(finance: CourseCreditFinance): string[] {
  return ADMIN_CREDIT_BALANCE_KEYS.filter(key => !finance.balance?.[key]).map(
    key => `balance.${key}`,
  );
}

/**
 * USD of an amount as the AI consumption screens write it: every decimal the service sent.
 *
 * @param amount amount, or null when unknown.
 * @param locale active locale.
 * @param unknown text for an unknown amount.
 * @returns the text to show.
 */
export function creditUsdText(
  amount: Pick<AdminCreditAmount, 'usd'> | string | null | undefined,
  locale: string,
  unknown: string,
): string {
  const usd = typeof amount === 'string' ? amount : amount?.usd;
  return usd ? formatUsd(usd, locale) : unknown;
}

/**
 * Whether every amount of the balance is exactly zero, in credits and in USD. Only then can the
 * screen fold them; any nonzero digit keeps them in sight.
 *
 * @param balance balance as the service sent it.
 * @returns true when nothing differs from zero.
 */
export function creditBalanceIsZero(balance: AdminCreditBalance): boolean {
  return ADMIN_CREDIT_BALANCE_KEYS.every(key => {
    const amount = balance[key];
    return !!amount && !hasCreditValue(amount.exactCredits) && !hasCreditValue(amount.usd);
  });
}

/**
 * Whether a physical cost has no priced part at all: the service could not price some attempt
 * (`costUsd` null) and what it did price adds up to nothing. Then the known part is not a cost of
 * zero, so the screen names it as unpriced instead of writing `US$ 0,00`.
 *
 * @param costs costs of a group of attempts as the service sent them.
 * @returns true when there is no amount to show.
 */
export function costIsUnpriced(costs: CourseCreditCosts): boolean {
  return costs.costUsd === null && !hasCreditValue(costs.knownCostUsd);
}
