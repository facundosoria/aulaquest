import { I18nPort } from '../../../../../core/i18n';
import { unitText, valueWithUnit } from './alert-labels';
import { ALERT_INDICATOR_UNITS, Alert } from './alerts.models';

/** i18n prefix of the descriptions of an alert. */
const KEYS = 'admin.alerts.alertDescription';

const MANUAL_RESOLUTION_SPLIT = /\s*\|\s*Alert resolved manually by administrator/i;
const MANUAL_RESOLUTION_STANDALONE = /^Alert resolved manually by administrator$/i;
// i18n-exempt: a legacy backend sentence matched to show its translation, never shown as is.
const KNOWN_SPANISH_BREACH_DETAILS = new Set(['la tasa de reprobación superó el límite fijado.']);
const RESTORED_PATTERN =
  /restored to acceptable boundaries\s*\(\s*min:\s*([^,]+),\s*max:\s*([^)]+)\)/i;
const BREACH_PATTERN = /boundaries:\s*min[=:]\s*([^,]+),\s*max[=:]\s*([^)]+)/i;
const GENERIC_BREACH_PATTERN = /breached threshold/i;

/**
 * Formats a single boundary value with its unit.
 */
function formatBoundary(valStr: string, unit: string): string | null {
  const clean = valStr.trim();
  if (clean === 'null' || clean === '') {
    return null;
  }
  // The backend prints NUMERIC(10, 2) as "50.00"; the threshold table shows it as 50.
  const value = Number(clean);
  const text = Number.isFinite(value) ? String(value) : clean;
  return unit ? `${text} ${unit}` : text;
}

/**
 * Translates and formats the technical alert details from the backend into a description in the
 * user's language, presenting current values and acceptable ranges.
 *
 * @param alert The evaluated alert entity.
 * @param i18n The translation layer.
 * @returns User-facing text.
 */
export function formatAlertDescription(alert: Alert, i18n: I18nPort): string {
  if (!alert.details?.trim()) {
    return i18n.t(`${KEYS}.none`);
  }

  let text = alert.details.trim();
  let manualResolutionSuffix = '';

  // Handle manual resolution suffix if concatenated by backend
  const manualSplit = text.split(MANUAL_RESOLUTION_SPLIT);
  if (manualSplit.length > 1) {
    text = manualSplit[0].trim();
    manualResolutionSuffix = ` ${i18n.t(`${KEYS}.manualSuffix`)}`;
  } else if (MANUAL_RESOLUTION_STANDALONE.test(text)) {
    return i18n.t(`${KEYS}.manualOnly`);
  }

  const unit = unitText(i18n, ALERT_INDICATOR_UNITS[alert.indicator]);
  const value = valueWithUnit(i18n, alert.indicator, alert.currentValue);
  const say = (key: string, params: Record<string, string> = {}): string =>
    i18n.t(`${KEYS}.${key}`, { value, ...params }) + manualResolutionSuffix;

  // Check restoration to acceptable boundaries
  const restoredMatch = RESTORED_PATTERN.exec(text);
  if (restoredMatch) {
    const min = formatBoundary(restoredMatch[1], unit) ?? i18n.t(`${KEYS}.noMin`);
    const max = formatBoundary(restoredMatch[2], unit) ?? i18n.t(`${KEYS}.noMax`);
    return say('restored', { min, max });
  }

  // Check threshold breach: "boundaries: min=..., max=..." or "boundaries: min: ..., max: ..."
  const breachMatch = BREACH_PATTERN.exec(text);
  if (breachMatch) {
    const min = formatBoundary(breachMatch[1], unit);
    const max = formatBoundary(breachMatch[2], unit);

    if (max && !min) {
      return say('aboveMax', { max });
    }
    if (min && !max) {
      return say('belowMin', { min });
    }
    if (min && max) {
      return say('outOfRange', { min, max });
    }
    return say('breached');
  }

  // Generic breach message without boundary details
  if (GENERIC_BREACH_PATTERN.test(text)) {
    return say('breached');
  }

  // This legacy backend sentence is known and can be translated; arbitrary custom details cannot.
  if (KNOWN_SPANISH_BREACH_DETAILS.has(text.toLocaleLowerCase())) {
    return say('breached');
  }

  // Preserve arbitrary custom text because there is no translation contract for it.
  return text + manualResolutionSuffix;
}
