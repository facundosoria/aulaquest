import {
  MAX_PERIOD_DAYS,
  defaultDashboardFilters,
  filtersFromQuery,
  filtersToQuery,
  periodProblem,
  sameDashboardFilters,
  upcomingStartOf,
} from './cohort-dashboard-filters';
import { courseAiRangeError } from './course-ai-consumption.models';

/** A Tuesday: the current ISO week started on Monday 2026-10-26. */
const TODAY = '2026-10-27';

describe('defaultDashboardFilters', () => {
  it('defaultDashboardFilters_today_isTheWholeCohortAndTheLastTwelveIsoWeeks', () => {
    // GIVEN / WHEN
    const filters = defaultDashboardFilters(TODAY);

    // THEN: from the Monday eleven weeks before the current one, up to today
    expect(filters).toEqual({ studentId: '', from: '2026-08-10', to: '2026-10-27' });
  });

  it('defaultDashboardFilters_default_isAValidPeriod', () => {
    // GIVEN
    const { from, to } = defaultDashboardFilters(TODAY);

    // WHEN / THEN
    expect(periodProblem(from, to, TODAY)).toBeNull();
  });
});

describe('defaultDashboardFilters with the dates of the cohort', () => {
  it('defaultDashboardFilters_cohortInProgress_goesFromItsStartToToday', () => {
    // GIVEN / WHEN
    const filters = defaultDashboardFilters(TODAY, {
      startDate: '2026-08-01',
      endDate: '2026-12-01',
    });

    // THEN
    expect(filters).toEqual({ studentId: '', from: '2026-08-01', to: TODAY });
  });

  it('defaultDashboardFilters_cohortFinishedMonthsAgo_coversItsWholeCourse', () => {
    // GIVEN / WHEN: it ended in July, so the last twelve weeks would hold no class and no XP
    const filters = defaultDashboardFilters(TODAY, {
      startDate: '2026-03-01',
      endDate: '2026-07-15',
    });

    // THEN
    expect(filters).toEqual({ studentId: '', from: '2026-03-01', to: '2026-07-15' });
  });

  it('defaultDashboardFilters_cohortWithoutEnd_goesUpToToday', () => {
    // GIVEN / WHEN / THEN
    expect(defaultDashboardFilters(TODAY, { startDate: '2026-08-01', endDate: '' })).toEqual({
      studentId: '',
      from: '2026-08-01',
      to: TODAY,
    });
  });

  it('defaultDashboardFilters_cohortWithoutStart_keepsTheLastTwelveIsoWeeks', () => {
    // GIVEN / WHEN / THEN
    expect(defaultDashboardFilters(TODAY, { startDate: null, endDate: '2026-12-01' })).toEqual(
      defaultDashboardFilters(TODAY),
    );
    expect(defaultDashboardFilters(TODAY, null)).toEqual(defaultDashboardFilters(TODAY));
  });

  it('defaultDashboardFilters_cohortLongerThanTheCap_keepsItsLast366Days', () => {
    // GIVEN: still running, started almost two years ago
    const running = defaultDashboardFilters(TODAY, {
      startDate: '2025-01-10',
      endDate: '2026-12-31',
    });
    // GIVEN: finished, and longer than the cap too
    const finished = defaultDashboardFilters(TODAY, {
      startDate: '2024-01-01',
      endDate: '2025-06-30',
    });

    // THEN: the longest period every block answers, ending on the last day that counts
    expect(running).toEqual({ studentId: '', from: '2025-10-27', to: TODAY });
    expect(finished).toEqual({ studentId: '', from: '2024-06-30', to: '2025-06-30' });
    expect(periodProblem(running.from, running.to, TODAY)).toBeNull();
    expect(periodProblem(finished.from, finished.to, TODAY)).toBeNull();
  });

  it('defaultDashboardFilters_longCohort_isAPeriodTheAiUsageAccepts', () => {
    // GIVEN: the case of the review, a cohort started in 2024 opened on 2026-11-03
    const today = '2026-11-03';

    // WHEN
    const { from, to } = defaultDashboardFilters(today, { startDate: '2024-01-01', endDate: null });

    // THEN: 366 days counting both ends, which LLM still answers (it refuses 366 or more between them)
    expect({ from, to }).toEqual({ from: '2025-11-03', to: today });
    expect(courseAiRangeError(from, to)).toBeNull();
  });

  it('defaultDashboardFilters_cohortNotStartedYet_isOnlyToday', () => {
    // GIVEN / WHEN: no day of the cohort can be asked yet, and the future cannot be asked
    const filters = defaultDashboardFilters(TODAY, {
      startDate: '2026-11-10',
      endDate: '2027-03-01',
    });

    // THEN
    expect(filters).toEqual({ studentId: '', from: TODAY, to: TODAY });
    expect(periodProblem(filters.from, filters.to, TODAY)).toBeNull();
  });

  it('defaultDashboardFilters_datesWithATime_useTheirDay', () => {
    // GIVEN / WHEN / THEN
    expect(
      defaultDashboardFilters(TODAY, {
        startDate: '2026-08-01T00:00:00',
        endDate: '2026-09-15T23:59:59Z',
      }),
    ).toEqual({ studentId: '', from: '2026-08-01', to: '2026-09-15' });
  });

  it('defaultDashboardFilters_unreadableStart_keepsTheLastTwelveIsoWeeks', () => {
    // GIVEN / WHEN / THEN
    expect(defaultDashboardFilters(TODAY, { startDate: 'soon', endDate: '2026-12-01' })).toEqual(
      defaultDashboardFilters(TODAY),
    );
  });
});

describe('upcomingStartOf', () => {
  it('upcomingStartOf_cohortStartingTomorrow_isItsFirstDay', () => {
    // GIVEN / WHEN / THEN
    expect(upcomingStartOf(TODAY, { startDate: '2026-10-28', endDate: '2027-03-01' })).toBe(
      '2026-10-28',
    );
  });

  it('upcomingStartOf_startWithATime_isItsDay', () => {
    // GIVEN / WHEN / THEN
    expect(upcomingStartOf(TODAY, { startDate: '2026-11-10T00:00:00Z' })).toBe('2026-11-10');
  });

  it('upcomingStartOf_cohortStartingToday_isNull', () => {
    // GIVEN / WHEN / THEN
    expect(upcomingStartOf(TODAY, { startDate: TODAY, endDate: '2027-03-01' })).toBeNull();
  });

  it('upcomingStartOf_cohortAlreadyStarted_isNull', () => {
    // GIVEN / WHEN / THEN
    expect(upcomingStartOf(TODAY, { startDate: '2026-03-01', endDate: '2026-07-15' })).toBeNull();
  });

  it('upcomingStartOf_withoutAReadableStart_isNull', () => {
    // GIVEN / WHEN / THEN
    expect(upcomingStartOf(TODAY)).toBeNull();
    expect(upcomingStartOf(TODAY, null)).toBeNull();
    expect(upcomingStartOf(TODAY, { startDate: null, endDate: '2027-03-01' })).toBeNull();
    expect(upcomingStartOf(TODAY, { startDate: '' })).toBeNull();
    expect(upcomingStartOf(TODAY, { startDate: 'soon' })).toBeNull();
    expect(upcomingStartOf(TODAY, { startDate: '2027-02-30' })).toBeNull();
  });

  it('upcomingStartOf_unreadableToday_isNull', () => {
    // GIVEN / WHEN / THEN
    expect(upcomingStartOf('', { startDate: '2026-11-10' })).toBeNull();
  });
});

describe('periodProblem', () => {
  it('periodProblem_sameDay_isValid', () => {
    // GIVEN / WHEN / THEN
    expect(periodProblem(TODAY, TODAY, TODAY)).toBeNull();
  });

  it('periodProblem_emptyOrIncompleteDate_isIncomplete', () => {
    // GIVEN / WHEN / THEN: the kit date field leaves the value empty until the date is complete
    expect(periodProblem('', TODAY, TODAY)).toBe('incomplete');
    expect(periodProblem('2026-10-01', '', TODAY)).toBe('incomplete');
    expect(periodProblem('2026-10', TODAY, TODAY)).toBe('incomplete');
  });

  it('periodProblem_dateThatDoesNotExist_isIncomplete', () => {
    // GIVEN / WHEN / THEN
    expect(periodProblem('2026-02-30', TODAY, TODAY)).toBe('incomplete');
  });

  it('periodProblem_fromAfterTo_isInverted', () => {
    // GIVEN / WHEN / THEN
    expect(periodProblem('2026-10-20', '2026-10-19', TODAY)).toBe('inverted');
  });

  it('periodProblem_endAfterToday_isFuture', () => {
    // GIVEN / WHEN / THEN
    expect(periodProblem('2026-10-01', '2026-10-28', TODAY)).toBe('future');
  });

  it('periodProblem_startAfterToday_isFutureEvenWhenAlsoInverted', () => {
    // GIVEN / WHEN / THEN: the future is the first thing to fix
    expect(periodProblem('2026-11-02', '2026-10-27', TODAY)).toBe('future');
  });

  it('periodProblem_exactly366Days_isValid', () => {
    // GIVEN: 366 days counting both ends, the longest the AI usage answers
    const to = '2026-10-27';
    const from = '2025-10-27';

    // WHEN / THEN
    expect(MAX_PERIOD_DAYS).toBe(366);
    expect(periodProblem(from, to, TODAY)).toBeNull();
    expect(courseAiRangeError(from, to)).toBeNull();
  });

  it('periodProblem_367Days_isTooLong', () => {
    // GIVEN: one day more, which LLM would refuse with a 400
    const from = '2025-10-26';
    const to = '2026-10-27';

    // WHEN / THEN
    expect(periodProblem(from, to, TODAY)).toBe('tooLong');
    expect(courseAiRangeError(from, to)).toBe('rangeTooLong');
  });

  it('periodProblem_acrossAYearChange_countsCalendarDays', () => {
    // GIVEN / WHEN / THEN
    expect(periodProblem('2025-12-29', '2026-01-04', TODAY)).toBeNull();
  });
});

describe('filtersFromQuery', () => {
  it('filtersFromQuery_noParams_givesTheDefaults', () => {
    // GIVEN / WHEN / THEN
    expect(filtersFromQuery({}, TODAY)).toEqual(defaultDashboardFilters(TODAY));
  });

  it('filtersFromQuery_validParams_keepsThem', () => {
    // GIVEN / WHEN
    const filters = filtersFromQuery(
      { student: ' student-1 ', from: '2026-09-01', to: '2026-09-30' },
      TODAY,
    );

    // THEN
    expect(filters).toEqual({ studentId: 'student-1', from: '2026-09-01', to: '2026-09-30' });
  });

  it('filtersFromQuery_invalidPeriod_fallsBackToTheDefaultPeriodAndKeepsTheStudent', () => {
    // GIVEN / WHEN: a hand-written link with an inverted period
    const filters = filtersFromQuery(
      { student: 'student-1', from: '2026-09-30', to: '2026-09-01' },
      TODAY,
    );

    // THEN
    expect(filters).toEqual({ ...defaultDashboardFilters(TODAY), studentId: 'student-1' });
  });

  it('filtersFromQuery_onlyOneEnd_fallsBackToTheDefaultPeriod', () => {
    // GIVEN / WHEN / THEN
    expect(filtersFromQuery({ from: '2026-09-01' }, TODAY)).toEqual(defaultDashboardFilters(TODAY));
  });
});

describe('filters and the dates of the cohort', () => {
  const COHORT = { startDate: '2026-03-01', endDate: '2026-07-15' };

  it('filtersFromQuery_noParams_givesTheDefaultOfTheCohort', () => {
    // GIVEN / WHEN / THEN
    expect(filtersFromQuery({}, TODAY, COHORT)).toEqual({
      studentId: '',
      from: '2026-03-01',
      to: '2026-07-15',
    });
  });

  it('filtersFromQuery_invalidPeriod_fallsBackToTheDefaultOfTheCohort', () => {
    // GIVEN / WHEN / THEN
    expect(filtersFromQuery({ from: '2026-09-30', to: '2026-09-01' }, TODAY, COHORT)).toEqual({
      studentId: '',
      from: '2026-03-01',
      to: '2026-07-15',
    });
  });

  it('filtersToQuery_defaultOfTheCohort_isRemovedFromTheUrl', () => {
    // GIVEN / WHEN / THEN
    expect(
      filtersToQuery({ studentId: '', from: '2026-03-01', to: '2026-07-15' }, TODAY, COHORT),
    ).toEqual({ student: null, from: null, to: null });
  });

  it('filtersToQuery_twelveWeeksOnACohortWithDates_isAPeriodOfItsOwn', () => {
    // GIVEN: the old default is no longer the default of this cohort
    const twelveWeeks = defaultDashboardFilters(TODAY);

    // WHEN / THEN
    expect(filtersToQuery(twelveWeeks, TODAY, COHORT)).toEqual({
      student: null,
      from: twelveWeeks.from,
      to: twelveWeeks.to,
    });
  });
});

describe('filtersToQuery', () => {
  it('filtersToQuery_defaults_removeEveryParam', () => {
    // GIVEN / WHEN / THEN
    expect(filtersToQuery(defaultDashboardFilters(TODAY), TODAY)).toEqual({
      student: null,
      from: null,
      to: null,
    });
  });

  it('filtersToQuery_studentWithTheDefaultPeriod_keepsOnlyTheStudent', () => {
    // GIVEN / WHEN / THEN
    expect(
      filtersToQuery({ ...defaultDashboardFilters(TODAY), studentId: 'student-1' }, TODAY),
    ).toEqual({ student: 'student-1', from: null, to: null });
  });

  it('filtersToQuery_customPeriod_writesBothEnds', () => {
    // GIVEN / WHEN / THEN
    expect(filtersToQuery({ studentId: '', from: '2026-09-01', to: '2026-09-30' }, TODAY)).toEqual({
      student: null,
      from: '2026-09-01',
      to: '2026-09-30',
    });
  });
});

describe('sameDashboardFilters', () => {
  it('sameDashboardFilters_sameValues_isTrue', () => {
    // GIVEN / WHEN / THEN
    expect(
      sameDashboardFilters(defaultDashboardFilters(TODAY), defaultDashboardFilters(TODAY)),
    ).toBe(true);
  });

  it('sameDashboardFilters_studentChosen_isFalse', () => {
    // GIVEN / WHEN / THEN
    expect(
      sameDashboardFilters(
        { ...defaultDashboardFilters(TODAY), studentId: 's' },
        defaultDashboardFilters(TODAY),
      ),
    ).toBe(false);
  });
});
