import type { I18nPort } from '../../../core/i18n';

import { ReportDimension, ReportMetric } from './reports.models';
import { translatedOr } from './risk-labels';

/**
 * Names of the metrics and the grouping dimensions of a report. The report builder and the export
 * panel word them the same way, so they live next to the shared report contracts (like
 * `risk-labels`) instead of inside one of the two slices.
 */

/** UI label of every metric of the closed catalog. */
export const METRIC_LABELS: Record<ReportMetric, string> = {
  ACTIVE_STUDENTS: 'Alumnos activos',
  WEEKLY_ACTIVITY: 'Actividad semanal',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  RESOLUTION_PACE: 'Ritmo de resolución (desafíos por alumno por semana)',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  APPROVAL_RATE: 'Tasa de aprobación',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  FAILURE_RATE: 'Tasa de reprobación',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  AVG_RESOLUTION_TIME: 'Tiempo promedio de resolución',
  AI_TUTOR_USAGE: 'Uso del tutor IA',
  XP_EARNED: 'XP ganada',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  RISK_DISTRIBUTION: 'Distribución de riesgo',
  CSAT_SATISFIED_PCT: 'CSAT: % satisfechos',
  CSAT_DETRACTOR_PCT: 'CSAT: % detractores',
  SURVEY_RESPONSES: 'Respuestas de encuesta',
  SURVEY_ABSTENTIONS: 'Abstenciones de encuesta',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  PROMOTION_RATE: 'Tasa de promoción',
  DROPOUT_RATE: 'Tasa de abandono',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  LATE_SUBMISSIONS: 'Entregas tardías',
};

/** UI label of every dimension a report can be grouped by (there is no teacher dimension). */
export const DIMENSION_LABELS: Record<ReportDimension, string> = {
  WEEK: 'Semana',
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  CHALLENGE: 'Desafío',
  RISK_LEVEL: 'Nivel de riesgo',
  COURSE: 'Curso',
};

/**
 * Metric name in the active language, with a neutral label for an unknown code.
 *
 * @param metric metric code.
 * @param i18n translation port, when the caller has one.
 * @returns the name of the metric.
 */
export function metricLabel(metric: ReportMetric, i18n?: I18nPort): string {
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  const fallback = Object.hasOwn(METRIC_LABELS, metric) ? METRIC_LABELS[metric] : 'Otra métrica';
  const key = Object.hasOwn(METRIC_LABELS, metric) ? translationKey(metric) : 'unknown';
  return translatedOr(i18n, `admin.reportBuilder.metrics.${key}`, fallback);
}

/**
 * Name of a grouping dimension in the active language.
 *
 * @param dimension dimension code.
 * @param i18n translation port, when the caller has one.
 * @returns the name of the dimension.
 */
export function dimensionLabel(dimension: ReportDimension, i18n?: I18nPort): string {
  return translatedOr(
    i18n,
    `admin.reportBuilder.dimensions.${translationKey(dimension)}`,
    DIMENSION_LABELS[dimension],
  );
}

/** Maps the closed wire enums to the camelCase keys used by the dictionaries. */
function translationKey(value: string): string {
  return value.toLowerCase().replace(/_([a-z])/g, (_match, letter: string) => letter.toUpperCase());
}
