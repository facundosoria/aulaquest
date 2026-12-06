import { describe, expect, it } from 'vitest';

import { ReportMetric } from '../../../data-access/reports.models';
import {
  ASSIGNMENT_METRICS,
  COHORT_GROUP_BY,
  OUTCOME_METRICS,
  SURVEY_METRICS,
  hasAssignmentMetric,
  hasCohortMetric,
  hasOutcomeMetric,
  hasSurveyMetric,
} from './cohort-metrics';

describe('cohort metrics', () => {
  it('SURVEY_METRICS_everySurveyMetric_isListed', () => {
    // GIVEN / WHEN / THEN: the four metrics the backend computes from the closed survey
    expect([...SURVEY_METRICS]).toEqual([
      'CSAT_SATISFIED_PCT',
      'CSAT_DETRACTOR_PCT',
      'SURVEY_RESPONSES',
      'SURVEY_ABSTENTIONS',
    ]);
    expect(COHORT_GROUP_BY).toBe('COURSE');
  });

  it('OUTCOME_METRICS_promotionAndDropout_areListed', () => {
    // GIVEN / WHEN / THEN: the two rates the backend computes from the archived cohorts
    expect([...OUTCOME_METRICS]).toEqual(['PROMOTION_RATE', 'DROPOUT_RATE']);
  });

  it('ASSIGNMENT_METRICS_lateSubmissions_isListed', () => {
    // GIVEN / WHEN / THEN: the count the backend keeps from the attempt summary of Practicals
    expect([...ASSIGNMENT_METRICS]).toEqual(['LATE_SUBMISSIONS']);
  });

  it('hasAssignmentMetric_lateSubmissions_isDetectedAmongOthers', () => {
    // GIVEN / WHEN / THEN
    expect(hasAssignmentMetric(['APPROVAL_RATE', 'LATE_SUBMISSIONS'])).toBe(true);
  });

  it('hasAssignmentMetric_surveyOutcomeActivityMetricsOrNone_isFalse', () => {
    // GIVEN
    const others: ReportMetric[] = ['APPROVAL_RATE', 'CSAT_SATISFIED_PCT', 'DROPOUT_RATE'];

    // WHEN / THEN
    expect(hasAssignmentMetric(others)).toBe(false);
    expect(hasAssignmentMetric([])).toBe(false);
  });

  it('hasSurveyMetric_eachSurveyMetric_isDetectedAmongOthers', () => {
    for (const metric of SURVEY_METRICS) {
      // GIVEN / WHEN
      const found = hasSurveyMetric(['APPROVAL_RATE', metric]);

      // THEN
      expect(found).toBe(true);
    }
  });

  it('hasSurveyMetric_activityOrOutcomeMetricsOrNone_isFalse', () => {
    // GIVEN
    const others: ReportMetric[] = ['APPROVAL_RATE', 'RISK_DISTRIBUTION', 'PROMOTION_RATE'];

    // WHEN / THEN
    expect(hasSurveyMetric(others)).toBe(false);
    expect(hasSurveyMetric([])).toBe(false);
  });

  it('hasOutcomeMetric_eachOutcomeMetric_isDetectedAmongOthers', () => {
    for (const metric of OUTCOME_METRICS) {
      // GIVEN / WHEN
      const found = hasOutcomeMetric(['APPROVAL_RATE', metric]);

      // THEN
      expect(found).toBe(true);
    }
  });

  it('hasOutcomeMetric_activityOrSurveyMetricsOrNone_isFalse', () => {
    // GIVEN
    const others: ReportMetric[] = ['APPROVAL_RATE', 'AI_TUTOR_USAGE', 'CSAT_SATISFIED_PCT'];

    // WHEN / THEN
    expect(hasOutcomeMetric(others)).toBe(false);
    expect(hasOutcomeMetric([])).toBe(false);
  });

  it('hasCohortMetric_surveyOrOutcomeMetric_isTrue', () => {
    // GIVEN / WHEN / THEN
    expect(hasCohortMetric(['APPROVAL_RATE', 'SURVEY_RESPONSES'])).toBe(true);
    expect(hasCohortMetric(['APPROVAL_RATE', 'DROPOUT_RATE'])).toBe(true);
    expect(hasCohortMetric(['CSAT_DETRACTOR_PCT', 'PROMOTION_RATE'])).toBe(true);
    expect(hasCohortMetric(['APPROVAL_RATE', 'LATE_SUBMISSIONS'])).toBe(true);
  });

  it('hasCohortMetric_activityMetricsOrNone_isFalse', () => {
    // GIVEN
    const activity: ReportMetric[] = ['APPROVAL_RATE', 'RISK_DISTRIBUTION', 'AI_TUTOR_USAGE'];

    // WHEN / THEN
    expect(hasCohortMetric(activity)).toBe(false);
    expect(hasCohortMetric([])).toBe(false);
  });
});
