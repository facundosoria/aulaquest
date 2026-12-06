import type { I18nParams, I18nPort } from '../../../core/i18n';

import { RiskLevel } from './reports.models';

/**
 * UI label of every risk level. The teacher panel and the report builder word them the same way,
 * so they live next to the shared report contracts instead of inside one of the two slices.
 */
export const RISK_LEVEL_LABELS: Record<RiskLevel, string> = {
  GREEN: 'Riesgo bajo',
  YELLOW: 'Riesgo medio',
  RED: 'Riesgo alto',
};

/**
 * Words of a risk level in the active language; without the port, the Spanish ones above.
 *
 * @param level risk level.
 * @param i18n translation port, when the caller has one.
 * @returns the words of the level.
 */
export function riskLevelLabel(level: RiskLevel, i18n?: I18nPort): string {
  return translatedOr(i18n, `admin.riskLevels.${level}`, RISK_LEVEL_LABELS[level]);
}

/**
 * A text in the active language when the dictionary has its key; the given Spanish text otherwise,
 * so a partial dictionary never shows a raw key.
 *
 * @param i18n translation port, when the caller has one.
 * @param key dictionary key.
 * @param fallback Spanish text.
 * @param params interpolation values.
 * @returns the text to show.
 */
export function translatedOr(
  i18n: I18nPort | undefined,
  key: string,
  fallback: string,
  params?: I18nParams,
): string {
  return i18n?.has(key) ? i18n.t(key, params) : fallback;
}
