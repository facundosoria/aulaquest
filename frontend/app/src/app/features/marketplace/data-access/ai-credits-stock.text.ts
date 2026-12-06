import { I18nPort } from '../../../core/i18n';

/** Localized availability and quota state for an AI credits offer. */
export interface AiCreditsStock {
  readonly text: string;
  readonly urgent: boolean;
  readonly quotaUnknown: boolean;
}

/**
 * Availability line for an AI credits offer, based on the quota held by LLM.
 * @param i18n translation port, read in the active language
 * @param packages packages left; `undefined` or `null` when LLM could not be asked
 * @returns the quota availability text and whether it should be emphasized as urgent
 */
export function aiCreditsStock(
  i18n: I18nPort,
  packages: number | null | undefined,
): AiCreditsStock {
  if (packages == null) {
    return {
      text: i18n.t('marketplace.shop.stockQuotaUnknown'),
      urgent: false,
      quotaUnknown: true,
    };
  }
  if (packages <= 0) {
    return { text: i18n.t('marketplace.shop.aiCreditsSoldOut'), urgent: true, quotaUnknown: false };
  }
  return {
    text: i18n.t(
      packages === 1
        ? 'marketplace.shop.aiCreditsPackageLeftOne'
        : 'marketplace.shop.aiCreditsPackagesLeft',
      { n: new Intl.NumberFormat(i18n.locale()).format(packages) },
    ),
    urgent: false,
    quotaUnknown: false,
  };
}
