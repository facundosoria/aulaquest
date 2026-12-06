import { describe, expect, it } from 'vitest';
import { ReportConfig } from '../../../data-access/reports.models';
import {
  REPORT_CONFIG_ERROR_KEYS,
  REPORT_CONFIG_ERROR_MESSAGES,
  validateReportConfig,
  validateReportPeriod,
} from './report-config.validation';

const validConfig = (overrides: Partial<ReportConfig> = {}): ReportConfig => ({
  courseId: 'CURS-2W2',
  metrics: ['APPROVAL_RATE'],
  groupBy: [],
  riskLevels: [],
  from: '2026-09-01',
  to: '2026-09-30',
  ...overrides,
});

describe('validateReportConfig', () => {
  it('validateReportConfig_customLimits_checksBothConfiguredBoundaries', () => {
    // GIVEN
    const limits = { minDays: 2, defaultDays: 5, maxDays: 10 };
    const config = (to: string): ReportConfig => validConfig({ from: '2026-09-01', to });

    // WHEN / THEN
    expect(validateReportConfig(config('2026-09-01'), '2026-10-01', limits)).toEqual([
      'PERIOD_TOO_SHORT',
    ]);
    expect(validateReportConfig(config('2026-09-02'), '2026-10-01', limits)).toEqual([]);
    expect(validateReportConfig(config('2026-09-10'), '2026-10-01', limits)).toEqual([]);
    expect(validateReportConfig(config('2026-09-11'), '2026-10-01', limits)).toEqual([
      'PERIOD_TOO_LONG',
    ]);
  });

  it('validateReportConfig_validConfig_returnsNoErrors', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(validConfig());

    // THEN
    expect(errors).toEqual([]);
  });

  it('validateReportConfig_withoutMetrics_returnsNoMetrics', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(validConfig({ metrics: [] }));

    // THEN
    expect(errors).toEqual(['NO_METRICS']);
  });

  it('validateReportConfig_withoutStart_returnsPeriodMissing', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(validConfig({ from: '' }));

    // THEN
    expect(errors).toEqual(['PERIOD_MISSING']);
  });

  it('validateReportConfig_withoutEnd_returnsPeriodMissing', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(validConfig({ to: '' }));

    // THEN
    expect(errors).toEqual(['PERIOD_MISSING']);
  });

  it('validateReportConfig_endBeforeStart_returnsPeriodReversed', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(validConfig({ from: '2026-09-30', to: '2026-09-29' }));

    // THEN
    expect(errors).toEqual(['PERIOD_REVERSED']);
  });

  it('validateReportConfig_singleDayPeriod_returnsPeriodTooShort', () => {
    // GIVEN a start and an end on the same day, one day below the 7-day minimum
    // WHEN
    const errors = validateReportConfig(validConfig({ from: '2026-09-30', to: '2026-09-30' }));

    // THEN
    expect(errors).toEqual(['PERIOD_TOO_SHORT']);
  });

  it('validateReportConfig_exactly7Days_isValid', () => {
    // GIVEN: 24 to 30 Sep 2026 is 7 calendar days, both ends included
    // WHEN
    const errors = validateReportConfig(validConfig({ from: '2026-09-24', to: '2026-09-30' }));

    // THEN
    expect(errors).toEqual([]);
  });

  it('validateReportConfig_6Days_returnsPeriodTooShort', () => {
    // GIVEN: one day less than the backend accepts (it answers 422 PERIOD_TOO_SHORT)
    // WHEN
    const errors = validateReportConfig(validConfig({ from: '2026-09-25', to: '2026-09-30' }));

    // THEN
    expect(errors).toEqual(['PERIOD_TOO_SHORT']);
  });

  it('validateReportConfig_7DaysAcrossAMonthEnd_isValid', () => {
    // GIVEN: a day-of-month lower than the start's must not be read as "before"
    // WHEN
    const valid = validateReportConfig(validConfig({ from: '2026-09-28', to: '2026-10-04' }));
    const tooShort = validateReportConfig(validConfig({ from: '2026-09-28', to: '2026-10-03' }));

    // THEN
    expect(valid).toEqual([]);
    expect(tooShort).toEqual(['PERIOD_TOO_SHORT']);
  });

  it('validateReportConfig_7DaysAcrossALeapDay_isValid', () => {
    // GIVEN: 29 Feb 2024 counts as a day, so the 7th day is 3 Mar
    // WHEN
    const valid = validateReportConfig(validConfig({ from: '2024-02-26', to: '2024-03-03' }));
    const tooShort = validateReportConfig(validConfig({ from: '2024-02-26', to: '2024-03-02' }));

    // THEN
    expect(valid).toEqual([]);
    expect(tooShort).toEqual(['PERIOD_TOO_SHORT']);
  });

  it('validateReportConfig_7DaysAcrossAYearEnd_isValid', () => {
    // GIVEN: days are counted on the calendar, not on the day of the month
    // WHEN
    const valid = validateReportConfig(
      validConfig({ from: '2025-12-29', to: '2026-01-04' }),
      '2027-12-31',
    );
    const tooShort = validateReportConfig(
      validConfig({ from: '2025-12-29', to: '2026-01-03' }),
      '2027-12-31',
    );

    // THEN
    expect(valid).toEqual([]);
    expect(tooShort).toEqual(['PERIOD_TOO_SHORT']);
  });

  it('validateReportConfig_severalProblems_returnsEveryError', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(validConfig({ metrics: [], from: '' }));

    // THEN
    expect(errors).toEqual(['NO_METRICS', 'PERIOD_MISSING']);
  });

  it('validateReportConfig_exactly180Days_isValid', () => {
    // GIVEN: 1 Jan to 29 Jun 2026 is 180 calendar days, both ends included
    // WHEN
    const errors = validateReportConfig(validConfig({ from: '2026-01-01', to: '2026-06-29' }));

    // THEN
    expect(errors).toEqual([]);
  });

  it('validateReportConfig_181Days_returnsPeriodTooLong', () => {
    // GIVEN: one more day than the backend allows (it answers 422)
    // WHEN
    const errors = validateReportConfig(validConfig({ from: '2026-01-01', to: '2026-06-30' }));

    // THEN
    expect(errors).toEqual(['PERIOD_TOO_LONG']);
  });

  it('validateReportConfig_180DaysAcrossALeapDay_isValid', () => {
    // GIVEN: 29 Feb 2024 counts as a day, so the 180th day is 28 Jun
    // WHEN
    const valid = validateReportConfig(validConfig({ from: '2024-01-01', to: '2024-06-28' }));
    const tooLong = validateReportConfig(validConfig({ from: '2024-01-01', to: '2024-06-29' }));

    // THEN
    expect(valid).toEqual([]);
    expect(tooLong).toEqual(['PERIOD_TOO_LONG']);
  });

  it('validateReportConfig_180DaysAcrossAYearEnd_isValid', () => {
    // GIVEN: days are counted on the calendar, not on the day of the month
    // WHEN
    const valid = validateReportConfig(
      validConfig({ from: '2026-10-01', to: '2027-03-29' }),
      '2027-12-31',
    );
    const tooLong = validateReportConfig(
      validConfig({ from: '2026-10-01', to: '2027-03-30' }),
      '2027-12-31',
    );

    // THEN
    expect(valid).toEqual([]);
    expect(tooLong).toEqual(['PERIOD_TOO_LONG']);
  });

  it('validateReportConfig_reversedPeriod_isNotAlsoTooLong', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(
      validConfig({ from: '2026-12-31', to: '2026-01-01' }),
      '2027-12-31',
    );

    // THEN
    expect(errors).toEqual(['PERIOD_REVERSED']);
  });

  it('validateReportConfig_periodInTheFuture_returnsPeriodFuture', () => {
    // GIVEN a period that starts and ends after today
    // WHEN
    const errors = validateReportConfig(
      validConfig({ from: '2026-11-01', to: '2026-11-30' }),
      '2026-10-09',
    );

    // THEN
    expect(errors).toEqual(['PERIOD_FUTURE']);
  });

  it('validateReportConfig_shortPeriodInTheFuture_returnsBothErrors', () => {
    // GIVEN a 3-day period that starts after today
    // WHEN
    const errors = validateReportConfig(
      validConfig({ from: '2026-11-01', to: '2026-11-03' }),
      '2026-10-09',
    );

    // THEN
    expect(errors).toEqual(['PERIOD_TOO_SHORT', 'PERIOD_FUTURE']);
  });

  it('validateReportConfig_endToday_isNotFuture', () => {
    // GIVEN today as the end date is the closest allowed day
    // WHEN
    const errors = validateReportConfig(
      validConfig({ from: '2026-09-01', to: '2026-10-09' }),
      '2026-10-09',
    );

    // THEN
    expect(errors).toEqual([]);
  });

  it('validateReportConfig_riskDistributionWithoutRiskLevel_returnsRiskLevelRequired', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(
      validConfig({ metrics: ['APPROVAL_RATE', 'RISK_DISTRIBUTION'], groupBy: ['WEEK'] }),
    );

    // THEN
    expect(errors).toEqual(['RISK_LEVEL_REQUIRED']);
  });

  it('validateReportConfig_riskDistributionGroupedByRiskLevel_isValid', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(
      validConfig({ metrics: ['RISK_DISTRIBUTION'], groupBy: ['WEEK', 'RISK_LEVEL'] }),
    );

    // THEN
    expect(errors).toEqual([]);
  });

  it('validateReportConfig_surveyMetricWithoutGrouping_isValid', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(validConfig({ metrics: ['CSAT_SATISFIED_PCT'] }));

    // THEN
    expect(errors).toEqual([]);
  });

  it('validateReportConfig_surveyMetricGroupedByCourse_isValid', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(
      validConfig({ metrics: ['APPROVAL_RATE', 'SURVEY_RESPONSES'], groupBy: ['COURSE'] }),
    );

    // THEN
    expect(errors).toEqual([]);
  });

  it('validateReportConfig_surveyMetricGroupedByAnotherDimension_returnsGroupingNotAllowed', () => {
    // GIVEN the other metrics of the report do not lift the rule
    for (const dimension of ['WEEK', 'CHALLENGE', 'RISK_LEVEL'] as const) {
      // WHEN
      const errors = validateReportConfig(
        validConfig({ metrics: ['APPROVAL_RATE', 'SURVEY_ABSTENTIONS'], groupBy: [dimension] }),
      );

      // THEN
      expect(errors).toEqual(['COHORT_GROUPING_NOT_ALLOWED']);
    }
  });

  it('validateReportConfig_surveyMetricGroupedByCourseAndWeek_returnsGroupingNotAllowed', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(
      validConfig({ metrics: ['CSAT_DETRACTOR_PCT'], groupBy: ['COURSE', 'WEEK'] }),
    );

    // THEN
    expect(errors).toEqual(['COHORT_GROUPING_NOT_ALLOWED']);
  });

  it('validateReportConfig_surveyMetricFilteredByRisk_returnsRiskFilterNotAllowed', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(
      validConfig({ metrics: ['CSAT_SATISFIED_PCT'], riskLevels: ['RED'] }),
    );

    // THEN
    expect(errors).toEqual(['COHORT_RISK_FILTER_NOT_ALLOWED']);
  });

  it('validateReportConfig_activityMetricFilteredByRisk_isValid', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(
      validConfig({ metrics: ['APPROVAL_RATE'], groupBy: ['WEEK'], riskLevels: ['RED'] }),
    );

    // THEN
    expect(errors).toEqual([]);
  });

  it('validateReportConfig_surveyMetricWithRiskDistribution_returnsTheConflictNotRiskLevelRequired', () => {
    // GIVEN the risk level grouping the distribution asks for is the one a survey cannot have
    const config = validConfig({ metrics: ['SURVEY_RESPONSES', 'RISK_DISTRIBUTION'] });

    // WHEN / THEN
    expect(validateReportConfig(config)).toEqual(['COHORT_RISK_DISTRIBUTION_CONFLICT']);
    expect(validateReportConfig({ ...config, groupBy: ['RISK_LEVEL'] })).toEqual([
      'COHORT_RISK_DISTRIBUTION_CONFLICT',
      'COHORT_GROUPING_NOT_ALLOWED',
    ]);
  });

  it('validateReportConfig_outcomeMetricWithoutGroupingOrGroupedByCourse_isValid', () => {
    // GIVEN / WHEN
    const ungrouped = validateReportConfig(validConfig({ metrics: ['PROMOTION_RATE'] }));
    const byCourse = validateReportConfig(
      validConfig({ metrics: ['APPROVAL_RATE', 'DROPOUT_RATE'], groupBy: ['COURSE'] }),
    );

    // THEN
    expect(ungrouped).toEqual([]);
    expect(byCourse).toEqual([]);
  });

  it('validateReportConfig_outcomeMetricGroupedByAnotherDimension_returnsGroupingNotAllowed', () => {
    // GIVEN the other metrics of the report do not lift the rule
    for (const dimension of ['WEEK', 'CHALLENGE', 'RISK_LEVEL'] as const) {
      // WHEN
      const errors = validateReportConfig(
        validConfig({ metrics: ['APPROVAL_RATE', 'PROMOTION_RATE'], groupBy: [dimension] }),
      );

      // THEN
      expect(errors).toEqual(['COHORT_GROUPING_NOT_ALLOWED']);
    }
  });

  it('validateReportConfig_outcomeMetricFilteredByRisk_returnsRiskFilterNotAllowed', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(
      validConfig({ metrics: ['DROPOUT_RATE'], riskLevels: ['YELLOW'] }),
    );

    // THEN
    expect(errors).toEqual(['COHORT_RISK_FILTER_NOT_ALLOWED']);
  });

  it('validateReportConfig_outcomeMetricWithRiskDistribution_returnsTheConflictNotRiskLevelRequired', () => {
    // GIVEN the risk level grouping the distribution asks for is the one an outcome cannot have
    const config = validConfig({ metrics: ['PROMOTION_RATE', 'RISK_DISTRIBUTION'] });

    // WHEN / THEN
    expect(validateReportConfig(config)).toEqual(['COHORT_RISK_DISTRIBUTION_CONFLICT']);
  });

  it('validateReportConfig_surveyAndOutcomeTogetherGroupedByCourse_isValid', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(
      validConfig({ metrics: ['CSAT_SATISFIED_PCT', 'DROPOUT_RATE'], groupBy: ['COURSE'] }),
    );

    // THEN
    expect(errors).toEqual([]);
  });

  it('validateReportConfig_lateSubmissionsGroupedByCourseOrNot_isValid', () => {
    // GIVEN / WHEN
    const ungrouped = validateReportConfig(validConfig({ metrics: ['LATE_SUBMISSIONS'] }));
    const byCourse = validateReportConfig(
      validConfig({ metrics: ['APPROVAL_RATE', 'LATE_SUBMISSIONS'], groupBy: ['COURSE'] }),
    );

    // THEN
    expect(ungrouped).toEqual([]);
    expect(byCourse).toEqual([]);
  });

  it('validateReportConfig_lateSubmissionsGroupedByAnotherDimension_returnsGroupingNotAllowed', () => {
    // GIVEN the week is no longer allowed: Practicals answers the count of the whole course
    for (const dimension of ['WEEK', 'CHALLENGE', 'RISK_LEVEL'] as const) {
      // WHEN
      const errors = validateReportConfig(
        validConfig({ metrics: ['LATE_SUBMISSIONS'], groupBy: [dimension] }),
      );

      // THEN
      expect(errors).toEqual(['COHORT_GROUPING_NOT_ALLOWED']);
    }
  });

  it('validateReportConfig_lateSubmissionsFilteredByRisk_returnsRiskFilterNotAllowed', () => {
    // GIVEN / WHEN
    const errors = validateReportConfig(
      validConfig({ metrics: ['LATE_SUBMISSIONS'], riskLevels: ['RED'] }),
    );

    // THEN
    expect(errors).toEqual(['COHORT_RISK_FILTER_NOT_ALLOWED']);
  });

  it('validateReportConfig_lateSubmissionsWithRiskDistribution_returnsTheConflict', () => {
    // GIVEN
    const config = validConfig({ metrics: ['LATE_SUBMISSIONS', 'RISK_DISTRIBUTION'] });

    // WHEN / THEN
    expect(validateReportConfig(config)).toEqual(['COHORT_RISK_DISTRIBUTION_CONFLICT']);
  });

  it('REPORT_CONFIG_ERROR_MESSAGES_everyError_hasAMessage', () => {
    // GIVEN / WHEN
    const messages = Object.values(REPORT_CONFIG_ERROR_MESSAGES);

    // THEN
    expect(messages.length).toBe(7);
    for (const message of messages) {
      expect(message.trim().length).toBeGreaterThan(0);
    }
  });

  it('REPORT_CONFIG_ERROR_KEYS_everyError_hasAKeyAndOnlyTheCohortOnesLackAMessage', () => {
    // GIVEN
    const cohortErrors = [
      'COHORT_RISK_DISTRIBUTION_CONFLICT',
      'COHORT_GROUPING_NOT_ALLOWED',
      'COHORT_RISK_FILTER_NOT_ALLOWED',
    ];

    // WHEN
    const withKey = Object.keys(REPORT_CONFIG_ERROR_KEYS).sort();
    const withMessage = Object.keys(REPORT_CONFIG_ERROR_MESSAGES);

    // THEN
    expect(withKey).toEqual([...withMessage, ...cohortErrors].sort());
    for (const key of Object.values(REPORT_CONFIG_ERROR_KEYS)) {
      expect(key).toMatch(/^admin\.reportBuilder\.validation\.[a-zA-Z]+$/);
    }
  });

  it('REPORT_CONFIG_ERROR_MESSAGES_periodTooShort_namesTheMinimumInDays', () => {
    // GIVEN
    // WHEN
    const messages = Object.values(REPORT_CONFIG_ERROR_MESSAGES);

    // THEN
    expect(messages).toContain(
      'El período debe cubrir al menos 7 días, contando el de inicio y el de fin.',
    );
  });
});

describe('validateReportPeriod', () => {
  it('validateReportPeriod_validPeriod_returnsNoErrors', () => {
    // GIVEN / WHEN
    const errors = validateReportPeriod('2026-09-01', '2026-09-30', '2026-11-04');

    // THEN
    expect(errors).toEqual([]);
  });

  it('validateReportPeriod_missingEnd_returnsOnlyPeriodMissing', () => {
    // GIVEN / WHEN
    const errors = validateReportPeriod('2026-09-01', '', '2026-11-04');

    // THEN
    expect(errors).toEqual(['PERIOD_MISSING']);
  });

  it('validateReportPeriod_endBeforeStart_returnsPeriodReversed', () => {
    // GIVEN / WHEN
    const errors = validateReportPeriod('2026-09-30', '2026-09-01', '2026-11-04');

    // THEN
    expect(errors).toEqual(['PERIOD_REVERSED']);
  });

  it('validateReportPeriod_futureEnd_returnsPeriodFuture', () => {
    // GIVEN / WHEN
    const errors = validateReportPeriod('2026-10-01', '2026-11-30', '2026-11-04');

    // THEN
    expect(errors).toEqual(['PERIOD_FUTURE']);
  });

  it('validateReportPeriod_singleDay_returnsPeriodTooShort', () => {
    // GIVEN / WHEN
    const errors = validateReportPeriod('2026-09-01', '2026-09-01', '2026-11-04');

    // THEN
    expect(errors).toEqual(['PERIOD_TOO_SHORT']);
  });

  it('validateReportPeriod_samePeriodAsTheConfig_givesTheErrorsOfTheConfigInTheSameOrder', () => {
    // GIVEN a future, too long period: the config adds the period errors after its own
    const config = validConfig({ metrics: [], from: '2026-01-01', to: '2026-12-31' });

    // WHEN
    const ofConfig = validateReportConfig(config, '2026-11-04');
    const ofPeriod = validateReportPeriod(config.from, config.to, '2026-11-04');

    // THEN
    expect(ofConfig).toEqual(['NO_METRICS', ...ofPeriod]);
    expect(ofPeriod).toEqual(['PERIOD_TOO_LONG', 'PERIOD_FUTURE']);
  });
});
