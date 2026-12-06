import { I18nPort } from '../../../../../core/i18n';
import { ALERT_INDICATOR_UNITS, AlertUnit } from './alerts.models';

/** Name of an indicator in the user's language; an indicator with no text keeps its code. */
export function indicatorName(i18n: I18nPort, indicator: string): string {
  const key = `admin.backoffice.home.indicators.${indicator}`;
  const text = i18n.t(key);
  return text === key ? indicator : text;
}

/** A unit as the user reads it: `%`, or the days in their language. */
export function unitText(i18n: I18nPort, unit: AlertUnit | null | undefined): string {
  if (unit === 'percent') {
    return '%';
  }
  return unit === 'days' ? i18n.t('admin.alerts.units.days') : '';
}

/** A value of an indicator with its unit, e.g. "35 %" or "12 días"; no unit, the bare value. */
export function valueWithUnit(i18n: I18nPort, indicator: string, value: number | string): string {
  const unit = unitText(
    i18n,
    ALERT_INDICATOR_UNITS[indicator as keyof typeof ALERT_INDICATOR_UNITS],
  );
  return unit ? `${value} ${unit}` : `${value}`;
}
