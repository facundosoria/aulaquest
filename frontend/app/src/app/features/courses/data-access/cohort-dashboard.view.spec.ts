import { RegionalFormatService } from '../../../core/format';
import { CohortSummary } from './cohort-dashboard.models';
import {
  formatGeneratedAt,
  formatPercent,
  toAttendanceView,
  toEnrollmentView,
} from './cohort-dashboard.view';

const format = { dateTime: (value: string): string => `formatted:${value}` } satisfies Pick<
  RegionalFormatService,
  'dateTime'
>;

const summary = (overrides: Partial<CohortSummary> = {}): CohortSummary => ({
  cohortId: 'cohort-1',
  cohortStatus: 'ACTIVE',
  status: 'OK',
  enrollments: { total: 42, byStatus: { PENDING: 1, VALIDATED: 38, REJECTED: 3 }, withdrawn: 3 },
  invitations: {
    total: 45,
    counts: { SENT: 2, ENROLLED: 40 },
    expiredCount: 1,
    registrationAlertDays: 7,
    unfinishedAfterAlertDays: 1,
  },
  groups: 3,
  professors: 2,
  attendance: { status: 'OK', classesGiven: 12, averagePercent: 81.5, flaggedStudents: 4 },
  generatedAt: '2026-10-22T23:00:00Z',
  period: null,
  ...overrides,
});

describe('toEnrollmentView', () => {
  it('toEnrollmentView_okSummary_keepsEachCountAndTheWithdrawalsApart', () => {
    // GIVEN / WHEN
    const view = toEnrollmentView(summary());

    // THEN
    expect(view).toEqual({
      validated: 38,
      pending: 1,
      rejected: 3,
      withdrawn: 3,
      unfinishedInvitations: 1,
      registrationAlertDays: 7,
      groups: 3,
      teamMembers: 2,
      isEmpty: false,
    });
  });

  it('toEnrollmentView_zeroCounts_staysZero', () => {
    // GIVEN
    const empty = summary({
      enrollments: { total: 0, byStatus: { PENDING: 0, VALIDATED: 0, REJECTED: 0 }, withdrawn: 0 },
      groups: 0,
    });

    // WHEN
    const view = toEnrollmentView(empty);

    // THEN
    expect(view.validated).toBe(0);
    expect(view.groups).toBe(0);
  });

  it('toEnrollmentView_noDataSummary_flagsTheEmptyCohortAndKeepsTheZeros', () => {
    // GIVEN
    const noData = summary({
      status: 'NO_DATA',
      enrollments: { total: 0, byStatus: { PENDING: 0, VALIDATED: 0, REJECTED: 0 }, withdrawn: 0 },
    });

    // WHEN
    const view = toEnrollmentView(noData);

    // THEN
    expect(view.isEmpty).toBe(true);
    expect(view.validated).toBe(0);
  });

  it('toEnrollmentView_statusMissingFromTheMap_countsAsZero', () => {
    // GIVEN
    const partial = summary({
      enrollments: { total: 5, byStatus: { VALIDATED: 5 }, withdrawn: 0 },
    });

    // WHEN
    const view = toEnrollmentView(partial);

    // THEN
    expect(view.pending).toBe(0);
    expect(view.rejected).toBe(0);
  });

  it('toEnrollmentView_noAlertDaysConfigured_keepsNull', () => {
    // GIVEN
    const base = summary();
    const noAlert = summary({ invitations: { ...base.invitations, registrationAlertDays: null } });

    // WHEN / THEN
    expect(toEnrollmentView(noAlert).registrationAlertDays).toBeNull();
  });
});

describe('toAttendanceView', () => {
  it('toAttendanceView_okStatus_showsTheAverageAsReceived', () => {
    // GIVEN / WHEN
    const view = toAttendanceView(summary());

    // THEN
    expect(view.average).toEqual({ kind: 'value', percent: 81.5 });
    expect(view.classesGiven).toBe(12);
    expect(view.flaggedStudents).toBe(4);
  });

  it('toAttendanceView_zeroAverage_isAValueNotAMissingAverage', () => {
    // GIVEN
    const zero = summary({
      attendance: { status: 'OK', classesGiven: 3, averagePercent: 0, flaggedStudents: 9 },
    });

    // WHEN / THEN
    expect(toAttendanceView(zero).average).toEqual({ kind: 'value', percent: 0 });
  });

  it('toAttendanceView_insufficientSample_hidesOnlyTheAverage', () => {
    // GIVEN
    const hidden = summary({
      attendance: {
        status: 'INSUFFICIENT_SAMPLE',
        classesGiven: 12,
        averagePercent: null,
        flaggedStudents: 1,
      },
    });

    // WHEN
    const view = toAttendanceView(hidden);

    // THEN
    expect(view.average).toEqual({ kind: 'insufficientSample' });
    expect(view.classesGiven).toBe(12);
    expect(view.flaggedStudents).toBe(1);
  });

  it('toAttendanceView_noClasses_explainsThereIsNoAverage', () => {
    // GIVEN
    const none = summary({
      attendance: { status: 'NO_DATA', classesGiven: 0, averagePercent: null, flaggedStudents: 0 },
    });

    // WHEN
    const view = toAttendanceView(none);

    // THEN
    expect(view.average).toEqual({ kind: 'noData' });
    expect(view.classesGiven).toBe(0);
  });

  it('toAttendanceView_noClassesInTheAppliedPeriod_saysItOfThePeriod', () => {
    // GIVEN: Courses applied a period and counted no class in it
    const none = summary({
      period: { from: '2026-08-03', to: '2026-10-25' },
      attendance: { status: 'NO_DATA', classesGiven: 0, averagePercent: null, flaggedStudents: 0 },
    });

    // WHEN
    const view = toAttendanceView(none);

    // THEN: not "no classes yet", which would be false for a cohort with classes before
    expect(view.average).toEqual({ kind: 'noClassesInPeriod' });
  });

  it('toAttendanceView_insufficientSampleInAPeriod_keepsItsOwnReason', () => {
    // GIVEN / WHEN
    const view = toAttendanceView(
      summary({
        period: { from: '2026-08-03', to: '2026-10-25' },
        attendance: {
          status: 'INSUFFICIENT_SAMPLE',
          classesGiven: 3,
          averagePercent: null,
          flaggedStudents: 0,
        },
      }),
    );

    // THEN
    expect(view.average).toEqual({ kind: 'insufficientSample' });
  });

  it('toAttendanceView_okStatusWithoutValue_isUnavailableNeverZero', () => {
    // GIVEN: a response that contradicts itself must not be drawn as 0 %
    const broken = summary({
      attendance: { status: 'OK', classesGiven: 12, averagePercent: null, flaggedStudents: 0 },
    });

    // WHEN / THEN
    expect(toAttendanceView(broken).average).toEqual({ kind: 'unavailable' });
  });
});

describe('formatGeneratedAt', () => {
  it('uses the regional formatter for a valid instant', () => {
    expect(formatGeneratedAt('2026-10-25T18:00:00Z', format)).toBe(
      'formatted:2026-10-25T18:00:00Z',
    );
  });

  it('returns an empty string for missing or invalid instants', () => {
    expect(formatGeneratedAt(undefined, format)).toBe('');
    expect(formatGeneratedAt('not-a-date', format)).toBe('');
  });
});

describe('formatPercent', () => {
  it('formatPercent_valueFrom0To100_isNotMultipliedAgain', () => {
    // GIVEN / WHEN / THEN
    expect(formatPercent(81.5, 'en-US')).toBe('81.5%');
  });

  it('formatPercent_spanishLocale_usesTheDecimalComma', () => {
    // GIVEN / WHEN
    const text = formatPercent(81.5, 'es-AR');

    // THEN
    expect(text).toContain('81,5');
  });

  it('formatPercent_moreThanOneDecimal_roundsToOne', () => {
    // GIVEN / WHEN / THEN
    expect(formatPercent(33.333, 'en-US')).toBe('33.3%');
  });

  it('formatPercent_zero_showsZero', () => {
    // GIVEN / WHEN / THEN
    expect(formatPercent(0, 'en-US')).toBe('0%');
  });
});
