import { formatPlatformNumber } from '../../../core/format';
import { I18nPort } from '../../../core/i18n';

/**
 * A coin amount grouped by thousands in the active language: "123.456.789" in Spanish
 * (`es-AR`) and "123,456,789" in English.
 */
export function formatCoinAmount(i18n: I18nPort, amount: number): string {
  return formatPlatformNumber(amount, undefined, i18n.locale());
}
