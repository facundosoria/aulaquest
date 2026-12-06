import { DEFAULT_SYSTEM_SETTINGS, ReportLimits } from '../../../../../core/config/system-settings';

import { ReportConfig } from '../../../data-access/reports.models';
import {
  MAX_PERIOD_DAYS,
  MIN_PERIOD_DAYS,
  PERIOD_TOO_LONG_KEY,
  PERIOD_TOO_SHORT_KEY,
  todayIsoDate,
  validatePeriodBounds,
} from '../../../utils/date-range.util';
import { COHORT_GROUP_BY, hasCohortMetric } from './cohort-metrics';

/**
 * Errors of the cohort rules (survey metrics and promotion and dropout rates); their wording
 * lives only in the dictionaries.
 */
export type CohortConfigError =
  | 'COHORT_RISK_DISTRIBUTION_CONFLICT'
  | 'COHORT_GROUPING_NOT_ALLOWED'
  | 'COHORT_RISK_FILTER_NOT_ALLOWED';

/** Errors of the period of a report, which does not depend on its metrics. */
export type PeriodConfigError =
  'PERIOD_MISSING' | 'PERIOD_REVERSED' | 'PERIOD_FUTURE' | 'PERIOD_TOO_SHORT' | 'PERIOD_TOO_LONG';

/** Reasons a report definition cannot be run, checked before calling the backend. */
export type ReportConfigError =
  'NO_METRICS' | 'RISK_LEVEL_REQUIRED' | CohortConfigError | PeriodConfigError;

/**
 * Message shown to the user for each validation error that existed before the cohort rules.
 * The cohort errors have no entry: read their text through REPORT_CONFIG_ERROR_KEYS.
 */
export const REPORT_CONFIG_ERROR_MESSAGES: Record<
  Exclude<ReportConfigError, CohortConfigError>,
  string
> = {
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  NO_METRICS: 'Elegí al menos una métrica.',
  RISK_LEVEL_REQUIRED:
    // i18n-exempt: Spanish fallback; the dictionaries hold the translation
    'La métrica «Distribución de riesgo» necesita agrupar por «Nivel de riesgo».',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  PERIOD_MISSING: 'Completá la fecha de inicio y la de fin del período.',
  PERIOD_REVERSED: 'La fecha de fin no puede ser anterior a la de inicio.',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  PERIOD_FUTURE: 'El período no puede incluir fechas futuras.',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  PERIOD_TOO_SHORT: `El período debe cubrir al menos ${MIN_PERIOD_DAYS} días, contando el de inicio y el de fin.`,
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  PERIOD_TOO_LONG: `El período no puede superar los ${MAX_PERIOD_DAYS} días, contando el de inicio y el de fin.`,
};

/** i18n keys for each validation error. */
export const REPORT_CONFIG_ERROR_KEYS: Record<ReportConfigError, string> = {
  NO_METRICS: 'admin.reportBuilder.validation.noMetrics',
  RISK_LEVEL_REQUIRED: 'admin.reportBuilder.validation.riskLevelRequired',
  COHORT_RISK_DISTRIBUTION_CONFLICT:
    'admin.reportBuilder.validation.cohortRiskDistributionConflict',
  COHORT_GROUPING_NOT_ALLOWED: 'admin.reportBuilder.validation.cohortGroupingNotAllowed',
  COHORT_RISK_FILTER_NOT_ALLOWED: 'admin.reportBuilder.validation.cohortRiskFilterNotAllowed',
  PERIOD_MISSING: 'admin.reportBuilder.validation.periodMissing',
  PERIOD_REVERSED: 'admin.reportBuilder.validation.periodReversed',
  PERIOD_FUTURE: 'admin.reportBuilder.validation.periodFuture',
  PERIOD_TOO_SHORT: PERIOD_TOO_SHORT_KEY,
  PERIOD_TOO_LONG: PERIOD_TOO_LONG_KEY,
};

/**
 * Validates a report definition with the rules the backend enforces: at least
 * one metric, a period that does not end before it starts, and the inclusive
 * minimum and maximum lengths configured through SYS-05. The engine answers
 * 422 when the configured period bounds are exceeded.
 * RISK_DISTRIBUTION only makes sense split by risk level, so it requires that
 * dimension. The cohort metrics (survey, promotion, dropout and late submissions) can only be grouped by course
 * and never filtered by risk level, which also rules out combining them with
 * RISK_DISTRIBUTION; the rest of the metric x dimension matrix is not checked here.
 *
 * @param config report definition built in the form
 * @param today current date, `yyyy-MM-dd`; defaults to the browser's local today
 * @param limits active SYS-05 limits, or the seed while settings are unavailable
 * @returns every rule the config breaks; empty when it can be run
 */
export function validateReportConfig(
  config: ReportConfig,
  today: string = todayIsoDate(),
  limits: ReportLimits = DEFAULT_SYSTEM_SETTINGS.reportLimits,
): ReportConfigError[] {
  const errors: ReportConfigError[] = [];
  if (config.metrics.length === 0) {
    errors.push('NO_METRICS');
  }
  const cohortMetrics = hasCohortMetric(config.metrics);
  if (config.metrics.includes('RISK_DISTRIBUTION')) {
    // With a cohort metric the risk level grouping cannot be fixed, so the pair is the error.
    if (cohortMetrics) {
      errors.push('COHORT_RISK_DISTRIBUTION_CONFLICT');
    } else if (!config.groupBy.includes('RISK_LEVEL')) {
      errors.push('RISK_LEVEL_REQUIRED');
    }
  }
  if (cohortMetrics && config.groupBy.some(dimension => dimension !== COHORT_GROUP_BY)) {
    errors.push('COHORT_GROUPING_NOT_ALLOWED');
  }
  if (cohortMetrics && config.riskLevels.length > 0) {
    errors.push('COHORT_RISK_FILTER_NOT_ALLOWED');
  }
  errors.push(...validateReportPeriod(config.from, config.to, today, limits));
  return errors;
}

/**
 * Validates only the period of a report: both ends present, not reversed, inside the SYS-05
 * limits and not in the future. It is the period part of `validateReportConfig`, for the screens
 * that have a fixed set of metrics and only let the user choose the dates.
 *
 * @param from first day, `yyyy-MM-dd`; empty when missing
 * @param to last day, `yyyy-MM-dd`; empty when missing
 * @param today current date, `yyyy-MM-dd`; defaults to the browser's local today
 * @param limits active SYS-05 limits, or the seed while settings are unavailable
 * @returns every rule the period breaks; empty when it is valid
 */
export function validateReportPeriod(
  from: string,
  to: string,
  today: string = todayIsoDate(),
  limits: ReportLimits = DEFAULT_SYSTEM_SETTINGS.reportLimits,
): PeriodConfigError[] {
  if (!from || !to) {
    return ['PERIOD_MISSING'];
  }
  const errors: PeriodConfigError[] = [];
  if (to < from) {
    // ISO dates (YYYY-MM-DD) order lexicographically like the calendar.
    errors.push('PERIOD_REVERSED');
  } else {
    const boundsViolation = validatePeriodBounds(from, to, limits);
    if (boundsViolation) {
      errors.push(boundsViolation);
    }
  }
  if (from > today || to > today) {
    errors.push('PERIOD_FUTURE');
  }
  return errors;
}
