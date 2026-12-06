import { ReportDimension, ReportMetric } from '../../../data-access/reports.models';

/**
 * Rules of the metrics that are a figure of the cohort in the report builder: the survey metrics,
 * the promotion and dropout rates and the late submissions. They mirror what the backend enforces
 * (MetricRules and ReportDefinitionValidator): all of them are computed once per course, from the
 * survey the cohort closed, from the final academic statuses it had when it was archived or from the
 * attempt counts Practicals answers for it, so they can only be grouped by course, and never
 * filtered by risk level, so the figures are not crossed with subgroups of students.
 *
 * All functions here are pure, so they are unit-tested without a TestBed in
 * `cohort-metrics.spec.ts`.
 */

/** Metrics computed from the closed survey summary of each course. */
export const SURVEY_METRICS: readonly ReportMetric[] = [
  'CSAT_SATISFIED_PCT',
  'CSAT_DETRACTOR_PCT',
  'SURVEY_RESPONSES',
  'SURVEY_ABSTENTIONS',
];

/** Metrics computed from the final academic statuses of each archived cohort. */
export const OUTCOME_METRICS: readonly ReportMetric[] = ['PROMOTION_RATE', 'DROPOUT_RATE'];

/** Metrics computed from the attempt counts Practicals (T05) answers for each course. */
export const ASSIGNMENT_METRICS: readonly ReportMetric[] = ['LATE_SUBMISSIONS'];

/** The only dimension a report with cohort metrics may be grouped by. */
export const COHORT_GROUP_BY: ReportDimension = 'COURSE';

/**
 * Tells whether any of the metrics comes from the surveys.
 *
 * @param metrics metrics of a report definition or of a run
 */
export function hasSurveyMetric(metrics: readonly ReportMetric[]): boolean {
  return metrics.some(metric => SURVEY_METRICS.includes(metric));
}

/**
 * Tells whether any of the metrics is the promotion or the dropout rate.
 *
 * @param metrics metrics of a report definition or of a run
 */
export function hasOutcomeMetric(metrics: readonly ReportMetric[]): boolean {
  return metrics.some(metric => OUTCOME_METRICS.includes(metric));
}

/**
 * Tells whether any of the metrics is the late submissions count.
 *
 * @param metrics metrics of a report definition or of a run
 */
export function hasAssignmentMetric(metrics: readonly ReportMetric[]): boolean {
  return metrics.some(metric => ASSIGNMENT_METRICS.includes(metric));
}

/**
 * Tells whether any of the metrics is a figure of the cohort (survey, promotion, dropout or late
 * submissions), which is what restricts the grouping and the risk filter.
 *
 * @param metrics metrics of a report definition or of a run
 */
export function hasCohortMetric(metrics: readonly ReportMetric[]): boolean {
  return hasSurveyMetric(metrics) || hasOutcomeMetric(metrics) || hasAssignmentMetric(metrics);
}
