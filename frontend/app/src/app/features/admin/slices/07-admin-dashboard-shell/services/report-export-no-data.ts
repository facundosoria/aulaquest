import { I18nPort } from '../../../../../core/i18n';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { METRIC_LABELS, metricLabel } from '../../../data-access/report-labels';
import { ReportConfig, ReportMetric } from '../../../data-access/reports.models';
import { backofficeErrorText } from '../../08-resilience-error-api/data-access/backoffice-error-text';
import {
  ASSIGNMENT_METRICS,
  OUTCOME_METRICS,
  SURVEY_METRICS,
  hasAssignmentMetric,
  hasOutcomeMetric,
  hasSurveyMetric,
} from '../../15-report-builder/data-access/cohort-metrics';

const KEYS = 'admin.reportExport.noData';

// The backend sends them as `unavailable_metrics` and `minimum_sample`: the case converter
// interceptor turns the keys of an error body into camelCase before the screens see them.

/** Param of the backend: the requested metrics it cannot compute today (a list of metric codes). */
const UNAVAILABLE_PARAM = 'unavailableMetrics';

/** Param of the backend: the minimum number of people (PAR-18) the aggregated metrics need. */
const MINIMUM_PARAM = 'minimumSample';

/**
 * What the person reads when a report to run has no rows to export (`BACKOFFICE_EXPORT_NO_DATA`):
 * why the file was not generated and what to change. The backend says which of the requested
 * metrics it cannot compute today and the minimum sample the rest need; the reasons of each kind
 * of metric (closed survey, archived cohort, refresh of Practicals, activity in the period) come
 * from the report that was asked for. A backend that sends neither param keeps the generic text.
 *
 * @param error the refusal of the export request
 * @param config the report that was being exported, when there was one
 * @param i18n the translation layer
 * @returns the message in the active language
 */
export function exportNoDataMessage(
  error: ApiError,
  config: ReportConfig | undefined,
  i18n: I18nPort,
): string {
  const generic = backofficeErrorText(error, i18n).message;
  const unavailable = unavailableMetrics(error.params[UNAVAILABLE_PARAM]);
  const minimum = minimumSample(error.params[MINIMUM_PARAM]);
  if (!config || (unavailable.length === 0 && minimum === null)) {
    return generic;
  }
  const computable = config.metrics.filter(metric => !unavailable.includes(metric));
  const reasons: string[] = [];
  if (unavailable.length > 0) {
    const metrics = unavailable.map(metric => metricLabel(metric, i18n)).join(', ');
    reasons.push(i18n.t(`${KEYS}.unavailable`, { metrics }));
  }
  if (minimum !== null && hasSurveyMetric(computable)) {
    reasons.push(i18n.t(`${KEYS}.survey`, { minimum }));
  }
  if (minimum !== null && hasOutcomeMetric(computable)) {
    reasons.push(i18n.t(`${KEYS}.outcome`, { minimum }));
  }
  if (hasAssignmentMetric(computable)) {
    reasons.push(i18n.t(`${KEYS}.assignments`));
  }
  if (computable.some(isActivityMetric)) {
    reasons.push(i18n.t(`${KEYS}.activity`));
  }
  if (reasons.length === 0) {
    // Nothing specific to say (a report without metrics): the generic text says as much.
    return generic;
  }
  const advice = computable.length === 0 ? 'adviceUnavailable' : 'advice';
  return [i18n.t(`${KEYS}.intro`), ...reasons, i18n.t(`${KEYS}.${advice}`)].join(' ');
}

/**
 * What the person reads when an export is refused because none of the metrics of the report can be
 * computed today (`BACKOFFICE_REPORT_METRIC_REQUIRED`): which metrics they are and what to do, and
 * not "choose a metric", which is what the code says when no metric was chosen at all. Without the
 * list (no metric at all, or an older backend) the generic text of the code stays.
 *
 * @param error the refusal of the export request
 * @param i18n the translation layer
 * @returns the message in the active language
 */
export function exportNoComputableMetricsMessage(error: ApiError, i18n: I18nPort): string {
  const unavailable = unavailableMetrics(error.params[UNAVAILABLE_PARAM]);
  if (unavailable.length === 0) {
    return backofficeErrorText(error, i18n).message;
  }
  const metrics = unavailable.map(metric => metricLabel(metric, i18n)).join(', ');
  return [i18n.t(`${KEYS}.noneComputable`, { metrics }), i18n.t(`${KEYS}.adviceUnavailable`)].join(
    ' ',
  );
}

/** A metric that counts what the students did in the period, not a figure of the cohort. */
function isActivityMetric(metric: ReportMetric): boolean {
  return (
    !SURVEY_METRICS.includes(metric) &&
    !OUTCOME_METRICS.includes(metric) &&
    !ASSIGNMENT_METRICS.includes(metric)
  );
}

/**
 * The metric codes of the param, each once and in the order the backend sent them. Anything that
 * is not a code of the closed catalog is ignored, so the list can be typed as `ReportMetric`.
 */
function unavailableMetrics(value: unknown): ReportMetric[] {
  if (!Array.isArray(value)) {
    return [];
  }
  const known = value.filter(
    (item): item is ReportMetric => typeof item === 'string' && Object.hasOwn(METRIC_LABELS, item),
  );
  return [...new Set(known)];
}

/** The minimum sample of the param: a positive whole number, or null when it did not come. */
function minimumSample(value: unknown): number | null {
  return typeof value === 'number' && Number.isInteger(value) && value > 0 ? value : null;
}
