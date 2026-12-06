import { HttpErrorResponse } from '@angular/common/http';

import { englishI18n, portugueseI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';

import { ReportMetric, ReportRow, ReportRunResponse } from '../../../data-access/reports.models';

import {
  ChallengeDifficulty,
  HARDEST_CHALLENGES_METRICS,
  HARDEST_CHALLENGES_MIN_STUDENTS,
  REPORT_TOO_LARGE_CODE,
  WEEKLY_PARTICIPATION_METRICS,
  challengeIdsOf,
  challengesLackData,
  durationText,
  errorCodeOf,
  hardestChallengesRequest,
  insightStatus,
  insightsPeriod,
  lastFullWeeks,
  lastWeekParticipation,
  mondayOf,
  toChallengeRows,
  toHardestChallenges,
  toWeekRows,
  toWeeklyChartPoints,
  toWeeklyFigures,
  toWeeklyParticipation,
  weeklyChartCaption,
  weeklyChartName,
  weeklyChartScaleMax,
  weeklyLacksData,
  weeklyParticipationDays,
  weeklyParticipationRequest,
  weeklyStudentsText,
  type WeekRowView,
} from './course-insights';

const response = (
  rows: ReportRow[],
  unavailableMetrics: ReportMetric[] = [],
): ReportRunResponse => ({
  metrics: [],
  groupBy: [],
  rows,
  unavailableMetrics,
  page: 0,
  size: 100,
  totalElements: rows.length,
  freshness: null,
});

const challengeRow = (
  id: string,
  failure: number | null,
  approval: number | null,
  seconds: number | null = null,
  students: number | null = 10,
): ReportRow => ({
  dimensions: { CHALLENGE: id },
  values: {
    FAILURE_RATE: failure,
    APPROVAL_RATE: approval,
    AVG_RESOLUTION_TIME: seconds,
    ACTIVE_STUDENTS: students,
  },
});

const weekRow = (
  week: string,
  students: number | null,
  attempts: number | null,
  pace: number | null,
): ReportRow => ({
  dimensions: { WEEK: week },
  values: { ACTIVE_STUDENTS: students, WEEKLY_ACTIVITY: attempts, RESOLUTION_PACE: pace },
});

const httpError = (status: number, body: unknown = null): HttpErrorResponse =>
  new HttpErrorResponse({ status, error: body });

/** The day in progress in the weekly tests: Tuesday 10 November 2026. */
const TODAY = '2026-11-10';

/** A period that starts on a Monday and ends on a Sunday already over: no partial week in it. */
const WHOLE_WEEKS = { from: '2026-10-12', to: '2026-11-08' };

describe('insight requests', () => {
  it('insightsPeriod_thirtyDays_endsTodayAndCoversBothEnds', () => {
    // GIVEN: today in the platform zone
    const today = '2026-11-10';

    // WHEN
    const period = insightsPeriod(today, 30);

    // THEN
    expect(period).toEqual({ from: '2026-10-12', to: '2026-11-10' });
  });

  it('insightsPeriod_acrossAMonthAndAYear_movesOnTheCalendar', () => {
    // GIVEN / WHEN / THEN: one day is the day itself, and the start crosses into the year before
    expect(insightsPeriod('2026-01-05', 1)).toEqual({ from: '2026-01-05', to: '2026-01-05' });
    expect(insightsPeriod('2026-01-05', 30)).toEqual({ from: '2025-12-07', to: '2026-01-05' });
  });

  it('weeklyParticipationDays_dayOfTheWeek_startsElevenWholeWeeksBeforeTheCurrentOne', () => {
    // GIVEN: a Monday, a Tuesday and a Sunday, with room for the whole period
    // WHEN / THEN: the current week up to today, plus eleven whole weeks
    expect(weeklyParticipationDays('2026-11-09', 30, 180)).toBe(78);
    expect(weeklyParticipationDays('2026-11-10', 30, 180)).toBe(79);
    expect(weeklyParticipationDays('2026-11-15', 30, 180)).toBe(84);
  });

  it('weeklyParticipationDays_limits_neverShorterThanTheDefaultNorLongerThanTheMaximum', () => {
    // GIVEN / WHEN / THEN
    expect(weeklyParticipationDays('2026-11-10', 90, 180)).toBe(90);
    expect(weeklyParticipationDays('2026-11-10', 30, 60)).toBe(60);
  });

  it('hardestChallengesRequest_course_asksTheRatesTheTimeAndTheStudentsByChallenge', () => {
    // GIVEN
    const period = { from: '2026-10-12', to: '2026-11-10' };

    // WHEN
    const request = hardestChallengesRequest('CURS-1', period);

    // THEN: an inline config scoped to the course, never a template
    expect(request.templateId).toBeNull();
    expect(request.config).toEqual({
      courseId: 'CURS-1',
      metrics: ['APPROVAL_RATE', 'FAILURE_RATE', 'AVG_RESOLUTION_TIME', 'ACTIVE_STUDENTS'],
      groupBy: ['CHALLENGE'],
      riskLevels: [],
      from: '2026-10-12',
      to: '2026-11-10',
    });
  });

  it('weeklyParticipationRequest_course_asksStudentsAttemptsAndPaceByWeek', () => {
    // GIVEN
    const period = { from: '2026-10-12', to: '2026-11-10' };

    // WHEN
    const request = weeklyParticipationRequest('CURS-1', period);

    // THEN
    expect(request.config).toEqual({
      courseId: 'CURS-1',
      metrics: ['ACTIVE_STUDENTS', 'WEEKLY_ACTIVITY', 'RESOLUTION_PACE'],
      groupBy: ['WEEK'],
      riskLevels: [],
      from: '2026-10-12',
      to: '2026-11-10',
    });
  });

  it('insightMetrics_backendMatrix_neverGroupsThePaceByChallenge', () => {
    // GIVEN / WHEN / THEN: MetricRules admits RESOLUTION_PACE by week, risk level and course only
    expect(HARDEST_CHALLENGES_METRICS).not.toContain('RESOLUTION_PACE');
    expect(WEEKLY_PARTICIPATION_METRICS).toContain('RESOLUTION_PACE');
  });
});

describe('insightStatus', () => {
  it('insightStatus_runInFlight_isLoading', () => {
    // GIVEN / WHEN / THEN: also while a retry is in flight, whatever the last answer was
    expect(insightStatus({ isLoading: true, error: undefined, rowCount: null })).toBe('loading');
    expect(insightStatus({ isLoading: true, error: httpError(500), rowCount: null })).toBe(
      'loading',
    );
  });

  it('insightStatus_noAnswerYet_isLoading', () => {
    // GIVEN / WHEN / THEN
    expect(insightStatus({ isLoading: false, error: undefined, rowCount: null })).toBe('loading');
  });

  it('insightStatus_answerWithAndWithoutRows_isReadyOrEmpty', () => {
    // GIVEN / WHEN / THEN: no rows is a course without data, never an error
    expect(insightStatus({ isLoading: false, error: undefined, rowCount: 3 })).toBe('ready');
    expect(insightStatus({ isLoading: false, error: undefined, rowCount: 0 })).toBe('empty');
  });

  it('insightStatus_answerThatLacksTheMetricOfTheBlock_isUnavailableNeverEmptyNorReady', () => {
    // GIVEN / WHEN / THEN: with rows or without them, missing data is not "no data yet"
    expect(
      insightStatus({ isLoading: false, error: undefined, rowCount: 0, missingData: true }),
    ).toBe('unavailable');
    expect(
      insightStatus({ isLoading: false, error: undefined, rowCount: 4, missingData: true }),
    ).toBe('unavailable');
  });

  it('insightStatus_forbidden_isAnAccessState', () => {
    // GIVEN / WHEN / THEN
    expect(insightStatus({ isLoading: false, error: httpError(403), rowCount: null })).toBe(
      'forbidden',
    );
  });

  it('insightStatus_engineCannotAnswerTheCourseOrPeriod_isUnavailable', () => {
    // GIVEN / WHEN / THEN
    for (const status of [400, 404, 422]) {
      expect(insightStatus({ isLoading: false, error: httpError(status), rowCount: null })).toBe(
        'unavailable',
      );
    }
  });

  it('insightStatus_periodWithMoreAttemptsThanTheEngineReads_isTooLarge', () => {
    // GIVEN: BACKOFFICE_REPORT_TOO_LARGE travels as a 400 with its code
    const tooLarge = httpError(400, { status: 400, code: REPORT_TOO_LARGE_CODE });

    // WHEN / THEN: its own state, so the block does not offer a retry that answers the same
    expect(insightStatus({ isLoading: false, error: tooLarge, rowCount: null })).toBe('tooLarge');
  });

  it('insightStatus_serverOrNetworkFailure_isAnErrorToRetry', () => {
    // GIVEN / WHEN / THEN
    expect(insightStatus({ isLoading: false, error: httpError(500), rowCount: null })).toBe(
      'error',
    );
    expect(insightStatus({ isLoading: false, error: httpError(0), rowCount: null })).toBe('error');
    expect(insightStatus({ isLoading: false, error: new Error('boom'), rowCount: null })).toBe(
      'error',
    );
  });

  it('errorCodeOf_rawResponseWrappedCauseOrNoCode_readsTheContractCode', () => {
    // GIVEN
    const raw = httpError(400, { code: 'SOME_CODE' });
    const wrapped = new Error('resource failed', { cause: raw });

    // WHEN / THEN
    expect(errorCodeOf(raw)).toBe('SOME_CODE');
    expect(errorCodeOf(wrapped)).toBe('SOME_CODE');
    expect(errorCodeOf(httpError(400, 'plain text'))).toBeNull();
    expect(errorCodeOf(new Error('boom'))).toBeNull();
    expect(errorCodeOf(null)).toBeNull();
  });
});

describe('unavailable metrics', () => {
  it('challengesLackData_failureRateOrStudentsUnavailable_isTrueAndAnotherMetricIsNot', () => {
    // GIVEN / WHEN / THEN: without the rate, or the students that tell a rate worth ranking, there
    // is no ranking; without the time, a column says so
    expect(challengesLackData(response([], ['FAILURE_RATE']))).toBe(true);
    expect(challengesLackData(response([], ['ACTIVE_STUDENTS']))).toBe(true);
    expect(challengesLackData(response([], ['AVG_RESOLUTION_TIME']))).toBe(false);
    expect(challengesLackData(response([]))).toBe(false);
  });

  it('weeklyLacksData_activeStudentsUnavailableOrMissingInAWeek_isTrue', () => {
    // GIVEN / WHEN / THEN
    expect(weeklyLacksData(response([], ['ACTIVE_STUDENTS']))).toBe(true);
    expect(weeklyLacksData(response([weekRow('2026-10-12', null, 4, null)]))).toBe(true);
    expect(
      weeklyLacksData(response([weekRow('2026-10-12', 3, 4, null)], ['RESOLUTION_PACE'])),
    ).toBe(false);
  });

  it('weeklyLacksData_answerFromABackendWithoutTheField_isFalse', () => {
    // GIVEN: an older engine that does not send `unavailableMetrics`
    const old = { ...response([weekRow('2026-10-12', 3, 4, 1)]) } as Partial<ReportRunResponse>;
    delete old.unavailableMetrics;

    // WHEN / THEN
    expect(weeklyLacksData(old as ReportRunResponse)).toBe(false);
  });
});

/** A challenge as `toHardestChallenges` returns it; the rows are built from it as given. */
const challenge = (overrides: Partial<ChallengeDifficulty> = {}): ChallengeDifficulty => ({
  challengeId: 'ch-1',
  failureRate: 10,
  approvalRate: 90,
  avgResolutionSeconds: null,
  activeStudents: 10,
  ...overrides,
});

describe('toHardestChallenges', () => {
  it('toHardestChallenges_rowsInEngineOrder_goFromTheWorstToTheBest', () => {
    // GIVEN: the engine orders by challenge id, never by a metric
    const run = response([
      challengeRow('a-easy', 10, 90, 60, 12),
      challengeRow('b-hard', 80, 20, 300, 9),
      challengeRow('c-medium', 40, 60, 120, 20),
    ]);

    // WHEN
    const challenges = toHardestChallenges(run);

    // THEN
    expect(challenges.map(challenge => challenge.challengeId)).toEqual([
      'b-hard',
      'c-medium',
      'a-easy',
    ]);
    expect(challenges[0]).toEqual({
      challengeId: 'b-hard',
      failureRate: 80,
      approvalRate: 20,
      avgResolutionSeconds: 300,
      activeStudents: 9,
    });
  });

  it('toHardestChallenges_sameFailureRate_putsTheOneMoreStudentsTriedFirst', () => {
    // GIVEN: half of 6 students is a smaller problem than half of 30
    const run = response([
      challengeRow('few', 50, 50, 900, 6),
      challengeRow('many', 50, 50, 100, 30),
      challengeRow('some', 50, 50, 100, 8),
    ]);

    // WHEN
    const order = toHardestChallenges(run).map(challenge => challenge.challengeId);

    // THEN: the students decide before the time does
    expect(order).toEqual(['many', 'some', 'few']);
  });

  it('toHardestChallenges_sameRateAndStudents_breaksTheTieByApprovalThenTimeThenId', () => {
    // GIVEN
    const run = response([
      challengeRow('d', 50, 50, 100, 5),
      challengeRow('c', 50, 50, 100, 5),
      challengeRow('b', 50, 50, 200, 5),
      challengeRow('a', 50, 40, 10, 5),
    ]);

    // WHEN
    const order = toHardestChallenges(run).map(challenge => challenge.challengeId);

    // THEN: lowest approval, then longest time, then the id
    expect(order).toEqual(['a', 'b', 'c', 'd']);
  });

  it('toHardestChallenges_minimumSample_isFiveStudents', () => {
    // GIVEN / WHEN / THEN: the threshold the block and its empty state name
    expect(HARDEST_CHALLENGES_MIN_STUDENTS).toBe(5);
  });

  it('toHardestChallenges_oneFailureOutOfOneStudent_doesNotOutrankFortyOutOfEighty', () => {
    // GIVEN: 100 % over one student, and 50 % over eighty
    const run = response([
      challengeRow('one-student', 100, 0, 60, 1),
      challengeRow('just-below', 90, 10, 60, HARDEST_CHALLENGES_MIN_STUDENTS - 1),
      challengeRow('just-enough', 60, 40, 60, HARDEST_CHALLENGES_MIN_STUDENTS),
      challengeRow('eighty', 50, 50, 60, 80),
    ]);

    // WHEN
    const order = toHardestChallenges(run).map(challenge => challenge.challengeId);

    // THEN: too small a sample is not ranked at all
    expect(order).toEqual(['just-enough', 'eighty']);
  });

  it('toHardestChallenges_challengeNobodyFailed_isNotAmongTheHardest', () => {
    // GIVEN: fewer challenges than the block lists, one of them with no failure
    const run = response([
      challengeRow('easy', 0, 100, 30, 40),
      challengeRow('hard', 30, 70, 30, 40),
    ]);

    // WHEN / THEN
    expect(toHardestChallenges(run).map(challenge => challenge.challengeId)).toEqual(['hard']);
  });

  it('toHardestChallenges_unidentifiedGroupOrNoRateOrNoStudentCount_isNotRanked', () => {
    // GIVEN: the UNKNOWN group of the engine, a challenge nobody settled and one without students
    const run = response([
      challengeRow('UNKNOWN', 90, 10, 30, 50),
      challengeRow('open', null, null, 45, 50),
      challengeRow('no-count', 70, 30, 45, null),
      { dimensions: {}, values: { FAILURE_RATE: 80, APPROVAL_RATE: 20, ACTIVE_STUDENTS: 30 } },
      challengeRow('ranked', 20, 80, 45, 12),
    ]);

    // WHEN / THEN: a missing rate is never read as 0 %, nor ranked as one
    expect(toHardestChallenges(run).map(challenge => challenge.challengeId)).toEqual(['ranked']);
  });

  it('toHardestChallenges_rowsButNoneQualifies_isEmpty', () => {
    // GIVEN
    const run = response([
      challengeRow('easy', 0, 100, 30, 40),
      challengeRow('tiny', 100, 0, 30, 2),
    ]);

    // WHEN / THEN
    expect(toHardestChallenges(run)).toEqual([]);
  });

  it('toHardestChallenges_noRows_isEmpty', () => {
    // GIVEN / WHEN / THEN
    expect(toHardestChallenges(response([]))).toEqual([]);
  });

  it('challengeIdsOf_rowWithoutAChallenge_isLeftOut', () => {
    // GIVEN
    const challenges: ChallengeDifficulty[] = [
      challenge({ challengeId: 'ch-1' }),
      challenge({ challengeId: '' }),
    ];

    // WHEN / THEN
    expect(challengeIdsOf(challenges)).toEqual(['ch-1']);
  });
});

describe('toChallengeRows', () => {
  const i18n = spanishI18n();

  it('toChallengeRows_resolvedAndUnresolvedTitles_showTheTitleOrUnidentifiedNeverTheId', () => {
    // GIVEN
    const challenges = [
      challenge({
        challengeId: '3f2c9d1e-uuid',
        failureRate: 62.5,
        approvalRate: 37.5,
        avgResolutionSeconds: 754,
        activeStudents: 16,
      }),
      challenge({ challengeId: 'not-resolved-yet', failureRate: 20, approvalRate: 80 }),
    ];
    const titles = new Map([['3f2c9d1e-uuid', 'Recursividad I']]);

    // WHEN
    const rows = toChallengeRows(challenges, titles, i18n);

    // THEN
    expect(rows.map(row => row['challenge'])).toEqual([
      'Recursividad I',
      'Desafío sin identificar',
    ]);
    expect(rows[0]['failureRateText']).toBe('62,5 %');
    expect(rows[0]['approvalRateText']).toBe('37,5 %');
    expect(rows[0]['studentsText']).toBe(16);
    expect(rows[0]['avgTimeText']).toBe('12 min 34 s');
    expect(rows[1]['avgTimeText']).toBe('Sin datos');
    expect(JSON.stringify(rows.map(({ id: _id, ...shown }) => shown))).not.toContain('uuid');
  });

  it('toChallengeRows_valuesTheEngineDidNotSend_sayNoDataAndNeverZero', () => {
    // GIVEN
    const challenges = [
      challenge({
        challengeId: 'open',
        failureRate: null,
        approvalRate: null,
        avgResolutionSeconds: null,
        activeStudents: null,
      }),
    ];

    // WHEN
    const [row] = toChallengeRows(challenges, new Map(), i18n);

    // THEN
    expect(row['failureRateText']).toBe('Sin datos');
    expect(row['approvalRateText']).toBe('Sin datos');
    expect(row['studentsText']).toBe('Sin datos');
    expect(row['avgTimeText']).toBe('Sin datos');
  });

  it('toChallengeRows_everyFigure_keepsItsNumberUnderTheColumnSoTheTableSortsByNumber', () => {
    // GIVEN: one challenge with every figure, and one the engine sent none for
    const challenges = [
      challenge({
        challengeId: 'a',
        failureRate: 62.5,
        approvalRate: 37.5,
        avgResolutionSeconds: 754,
        activeStudents: 16,
      }),
      challenge({
        challengeId: 'b',
        failureRate: null,
        approvalRate: null,
        avgResolutionSeconds: null,
        activeStudents: null,
      }),
    ];

    // WHEN
    const [full, empty] = toChallengeRows(challenges, new Map(), i18n);

    // THEN: numbers where the kit sorts, words beside them; a missing figure never reads as zero
    expect([full['failureRate'], full['approvalRate'], full['students'], full['avgTime']]).toEqual([
      62.5, 37.5, 16, 754,
    ]);
    // -1: a number no real figure takes, which the block sorts after every real one
    expect([
      empty['failureRate'],
      empty['approvalRate'],
      empty['students'],
      empty['avgTime'],
    ]).toEqual([-1, -1, -1, -1]);
  });
});

describe('durationText', () => {
  const i18n = spanishI18n();

  it('durationText_everyRange_usesTheUnitThatFits', () => {
    // GIVEN / WHEN / THEN
    expect(durationText(0, i18n)).toBe('0 s');
    expect(durationText(45.4, i18n)).toBe('45 s');
    expect(durationText(60, i18n)).toBe('1 min');
    expect(durationText(754, i18n)).toBe('12 min 34 s');
    expect(durationText(3600, i18n)).toBe('1 h 0 min');
    expect(durationText(5400, i18n)).toBe('1 h 30 min');
  });

  it('durationText_negativeValue_countsAsZero', () => {
    // GIVEN / WHEN / THEN
    expect(durationText(-5, i18n)).toBe('0 s');
  });
});

describe('weekly participation', () => {
  it('mondayOf_anyDayOfTheWeek_isTheMondayTheEngineGroupsBy', () => {
    // GIVEN / WHEN / THEN: 2026-11-09 is a Monday
    expect(mondayOf('2026-11-09')).toBe('2026-11-09');
    expect(mondayOf('2026-11-10')).toBe('2026-11-09');
    expect(mondayOf('2026-11-15')).toBe('2026-11-09');
    expect(mondayOf('2026-11-16')).toBe('2026-11-16');
    expect(mondayOf('not a date')).toBe('');
  });

  it('toWeeklyParticipation_weeksTheEngineLeftOut_areListedWithNoActivity', () => {
    // GIVEN: the engine only answers the weeks that had attempts
    const run = response([weekRow('2026-10-26', 4, 18, 1.5), weekRow('2026-10-12', 6, 30, 2)]);

    // WHEN
    const weeks = toWeeklyParticipation(run, WHOLE_WEEKS, TODAY);

    // THEN: oldest first, the whole period, zeros where nothing happened
    expect(weeks).toEqual([
      { week: '2026-10-12', activeStudents: 6, attempts: 30, pace: 2, partial: false },
      { week: '2026-10-19', activeStudents: 0, attempts: 0, pace: null, partial: false },
      { week: '2026-10-26', activeStudents: 4, attempts: 18, pace: 1.5, partial: false },
      { week: '2026-11-02', activeStudents: 0, attempts: 0, pace: null, partial: false },
    ]);
  });

  it('toWeeklyParticipation_valueTheEngineDidNotSend_staysUnknownAndIsNeverZero', () => {
    // GIVEN: the attempts cannot be computed today, and a week arrived without its students
    const run = response(
      [weekRow('2026-10-12', 6, null, null), weekRow('2026-10-26', null, null, null)],
      ['WEEKLY_ACTIVITY'],
    );

    // WHEN
    const weeks = toWeeklyParticipation(run, { from: '2026-10-12', to: '2026-11-01' }, TODAY);

    // THEN: null where the engine said nothing; zero students only for the week it left out
    expect(weeks).toEqual([
      { week: '2026-10-12', activeStudents: 6, attempts: null, pace: null, partial: false },
      { week: '2026-10-19', activeStudents: 0, attempts: null, pace: null, partial: false },
      { week: '2026-10-26', activeStudents: null, attempts: null, pace: null, partial: false },
    ]);
  });

  it('toWeeklyParticipation_periodThatStartsAndEndsMidWeek_marksBothEndsAsPartial', () => {
    // GIVEN: Wednesday 2026-10-14 to Tuesday 2026-11-10, the week in progress
    const period = { from: '2026-10-14', to: '2026-11-10' };
    const run = response([weekRow('2026-10-19', 5, 10, 1)]);

    // WHEN
    const weeks = toWeeklyParticipation(run, period, TODAY);

    // THEN
    expect(weeks.map(week => [week.week, week.partial])).toEqual([
      ['2026-10-12', true],
      ['2026-10-19', false],
      ['2026-10-26', false],
      ['2026-11-02', false],
      ['2026-11-09', true],
    ]);
  });

  it('toWeeklyParticipation_periodOfWholeWeeks_marksNoWeekAsPartial', () => {
    // GIVEN: from a Monday to a Sunday
    const run = response([weekRow('2026-10-12', 5, 10, 1)]);

    // WHEN
    const weeks = toWeeklyParticipation(run, WHOLE_WEEKS, TODAY);

    // THEN
    expect(weeks.some(week => week.partial)).toBe(false);
  });

  /** Whether each week of a run of two weeks, 2 and 9 November, is partial on the given day. */
  const partialOn = (period: { from: string; to: string }, today: string): [string, boolean][] =>
    toWeeklyParticipation(
      response([weekRow('2026-11-02', 7, 30, 2), weekRow('2026-11-09', 4, 12, 1)]),
      period,
      today,
    ).map(week => [week.week, week.partial]);

  it('toWeeklyParticipation_periodEndsTodayOnASunday_marksThatWeekAsPartial', () => {
    // GIVEN: Sunday 15 November is today, so the engine still counts it until the end of the day
    const period = { from: '2026-11-02', to: '2026-11-15' };

    // WHEN / THEN: the week of 9 November is not over, the one of 2 November is
    expect(partialOn(period, '2026-11-15')).toEqual([
      ['2026-11-02', false],
      ['2026-11-09', true],
    ]);
  });

  it('toWeeklyParticipation_periodEndsTodayOnAMonday_marksOnlyTheWeekItStartsAsPartial', () => {
    // GIVEN: Monday 16 November is today; the Sunday before is over
    const period = { from: '2026-11-02', to: '2026-11-16' };

    // WHEN
    const weeks = toWeeklyParticipation(
      response([weekRow('2026-11-09', 4, 12, 1), weekRow('2026-11-16', 1, 2, null)]),
      period,
      '2026-11-16',
    ).map(week => [week.week, week.partial]);

    // THEN
    expect(weeks).toEqual([
      ['2026-11-02', false],
      ['2026-11-09', false],
      ['2026-11-16', true],
    ]);
  });

  it('toWeeklyParticipation_periodEndedOnASundayThatIsOver_marksNoWeekAsPartial', () => {
    // GIVEN: the period ended on Sunday 15 November and today is the day after
    const period = { from: '2026-11-02', to: '2026-11-15' };

    // WHEN / THEN
    expect(partialOn(period, '2026-11-16')).toEqual([
      ['2026-11-02', false],
      ['2026-11-09', false],
    ]);
  });

  it('toWeeklyParticipation_noRows_staysEmptyInsteadOfARowOfZeros', () => {
    // GIVEN / WHEN / THEN: a course without data is told as such by the block
    expect(toWeeklyParticipation(response([]), WHOLE_WEEKS, TODAY)).toEqual([]);
  });

  it('toWeeklyParticipation_weekOutsideThePeriodAsked_isKept', () => {
    // GIVEN: the day of the backend can differ from the one of the browser
    const period = { from: '2026-11-03', to: '2026-11-10' };
    const run = response([weekRow('2026-10-26', 2, 5, null)]);

    // WHEN
    const weeks = toWeeklyParticipation(run, period, TODAY).map(week => week.week);

    // THEN
    expect(weeks).toEqual(['2026-10-26', '2026-11-02', '2026-11-09']);
  });

  it('toWeekRows_weeks_areWordedForTheChartAndTheCards', () => {
    // GIVEN: a whole week, and the week in progress
    const i18n = spanishI18n();
    const weeks = toWeeklyParticipation(
      response([weekRow('2026-11-02', 5, 12, 1.256), weekRow('2026-11-09', 3, 4, null)]),
      { from: '2026-11-02', to: '2026-11-10' },
      TODAY,
    );
    const formatDay = (day: string): string => day.split('-').reverse().join('/');

    // WHEN
    const rows = toWeekRows(weeks, formatDay);

    // THEN
    expect(rows).toEqual([
      {
        week: '2026-11-02',
        label: '02/11/2026',
        shortLabel: '02/11',
        activeStudents: 5,
        attempts: 12,
        pace: 1.256,
        partial: false,
      },
      {
        week: '2026-11-09',
        label: '09/11/2026',
        shortLabel: '09/11',
        activeStudents: 3,
        attempts: 4,
        pace: null,
        partial: true,
      },
    ]);
    // Under the points: short labels, so every week has one, the partial week like the others.
    expect(toWeeklyChartPoints(rows)).toEqual([
      { label: '02/11', value: 5 },
      { label: '09/11', value: 3 },
    ]);
    // Announced and captioned with the year, and the partial week in words.
    expect(weeklyChartName(rows, 'Alumnos activos por semana', i18n)).toBe(
      'Alumnos activos por semana: 02/11/2026 5, 09/11/2026 (parcial) 3',
    );
    expect(weeklyChartCaption(rows, 'Alumnos activos por semana', i18n)).toBe(
      'Alumnos activos por semana \u00B7 02/11/2026 \u2013 09/11/2026 (parcial)',
    );
    // The cards are about the whole week, with the pace at two decimals at most.
    expect(toWeeklyFigures(rows, i18n).map(figure => figure.value)).toEqual(['5', '12', '1,26']);
  });

  it('toWeekRows_otherRegionalFormats_dropTheYearWhereverItIsWritten', () => {
    // GIVEN: one week, in the orders a region may write a day
    const weeks = toWeeklyParticipation(
      response([weekRow('2026-11-02', 5, 12, 1)]),
      {
        from: '2026-11-02',
        to: '2026-11-08',
      },
      TODAY,
    );
    const shortWith = (formatDay: (day: string) => string): string =>
      toWeekRows(weeks, formatDay)[0].shortLabel;

    // WHEN / THEN
    expect(shortWith(() => '11/02/2026')).toBe('11/02');
    expect(shortWith(day => day)).toBe('11-02');
    expect(shortWith(() => '2 nov 2026')).toBe('2 nov');
    expect(shortWith(() => '02.11.2026')).toBe('02.11');
  });

  it('toWeekRows_dayWrittenWithoutAFourDigitYear_keepsItWhole', () => {
    // GIVEN
    const weeks = toWeeklyParticipation(
      response([weekRow('2026-11-02', 5, 12, 1)]),
      {
        from: '2026-11-02',
        to: '2026-11-08',
      },
      TODAY,
    );

    // WHEN / THEN: nothing is cut out of a day the year cannot be found in
    expect(toWeekRows(weeks, () => '02/11/26')[0].shortLabel).toBe('02/11/26');
    expect(toWeekRows(weeks, () => '2026')[0].shortLabel).toBe('2026');
  });

  it('weeklyChartCaption_partialWeekAtEitherEnd_saysItInWordsAndWholeWeeksStayPlain', () => {
    // GIVEN: a period that starts and ends inside a week, and one of whole weeks
    const row = (week: string, label: string, partial: boolean): WeekRowView => ({
      week,
      label,
      shortLabel: label.slice(0, 5),
      activeStudents: 1,
      attempts: 1,
      pace: 1,
      partial,
    });
    const both = [row('2026-10-26', '26/10/2026', true), row('2026-11-09', '09/11/2026', true)];
    const whole = [row('2026-10-26', '26/10/2026', false), row('2026-11-02', '02/11/2026', false)];

    // WHEN / THEN
    expect(weeklyChartCaption(both, 'Active students per week', englishI18n())).toBe(
      'Active students per week · 26/10/2026 (partial) – 09/11/2026 (partial)',
    );
    expect(weeklyChartCaption(whole, 'Alumnos activos por semana', spanishI18n())).toBe(
      'Alumnos activos por semana · 26/10/2026 – 02/11/2026',
    );
  });

  it('weeklyChart_noWeeks_isCaptionedAndNamedByWhatItDrawsAlone', () => {
    // GIVEN / WHEN / THEN
    expect(weeklyChartCaption([], 'Alumnos activos por semana', spanishI18n())).toBe(
      'Alumnos activos por semana',
    );
    expect(weeklyChartName([], 'Alumnos activos por semana', spanishI18n())).toBe(
      'Alumnos activos por semana',
    );
  });

  it('weekWithoutAValue_chartLeavesItOutAndItsCardsSayNoData', () => {
    // GIVEN
    const i18n = spanishI18n();
    const rows: WeekRowView[] = [
      {
        week: '2026-11-02',
        label: '02/11/2026',
        shortLabel: '02/11',
        activeStudents: null,
        attempts: null,
        pace: null,
        partial: false,
      },
    ];

    // WHEN / THEN: unknown is never drawn or written as zero
    expect(toWeeklyChartPoints(rows)).toEqual([]);
    expect(weeklyChartName(rows, 'Alumnos activos por semana', i18n)).toBe(
      'Alumnos activos por semana',
    );
    // An unknown number of active students is not a week nobody took part in.
    expect(lastWeekParticipation(rows, 20)).toBeNull();
    expect(toWeeklyFigures(rows, i18n).map(figure => figure.value)).toEqual([
      'Sin datos',
      'Sin datos',
      'Sin datos',
    ]);
  });
});

describe('what the weekly chart counts', () => {
  it('weeklyChartScaleMax_roundsThePeakUpToWholeTicks', () => {
    // GIVEN / WHEN / THEN: four intervals, so the top is a multiple of four and never below it
    expect(
      weeklyChartScaleMax([
        { label: 'a', value: 20 },
        { label: 'b', value: 3 },
      ]),
    ).toBe(20);
    expect(weeklyChartScaleMax([{ label: 'a', value: 7 }])).toBe(8);
    expect(weeklyChartScaleMax([{ label: 'a', value: 0 }])).toBe(4);
    expect(weeklyChartScaleMax([])).toBe(4);
  });

  it('weeklyStudentsText_saysTheCountWithWhatItCountsInEveryLanguage', () => {
    // GIVEN / WHEN / THEN
    expect(weeklyStudentsText(20, spanishI18n())).toBe('20 alumnos');
    expect(weeklyStudentsText(1, spanishI18n())).toBe('1 alumno');
    expect(weeklyStudentsText(0, spanishI18n())).toBe('0 alumnos');
    expect(weeklyStudentsText(20, englishI18n())).toBe('20 students');
    expect(weeklyStudentsText(1, portugueseI18n())).toBe('1 aluno');
  });
});

describe('figures of the last full week', () => {
  /** A week as the block reads it. */
  const week = (
    monday: string,
    activeStudents: number | null,
    attempts: number | null,
    pace: number | null,
    partial = false,
  ): WeekRowView => ({
    week: monday,
    label: monday.split('-').reverse().join('/'),
    shortLabel: monday.split('-').reverse().slice(0, 2).join('/'),
    activeStudents,
    attempts,
    pace,
    partial,
  });

  it('lastFullWeeks_weekInProgress_isNeverTheLastNorThePreviousOne', () => {
    // GIVEN: the period starts in the middle of a week and ends in the week in progress
    const weeks = [
      week('2026-10-19', 2, 3, 1, true),
      week('2026-10-26', 6, 30, 2),
      week('2026-11-02', 9, 41, 2.5),
      week('2026-11-09', 4, 10, 1.5, true),
    ];

    // WHEN
    const { last, previous } = lastFullWeeks(weeks);

    // THEN
    expect(last?.week).toBe('2026-11-02');
    expect(previous?.week).toBe('2026-10-26');
  });

  it('lastFullWeeks_onlyPartialWeeks_hasNeither', () => {
    // GIVEN / WHEN
    const found = lastFullWeeks([week('2026-11-09', 4, 10, 1.5, true)]);

    // THEN
    expect(found).toEqual({ last: null, previous: null });
  });

  it('lastWeekParticipation_fullWeek_splitsTheCourseIntoWhoTookPartAndWhoDidNot', () => {
    // GIVEN: the week in progress has more active students, and must not be the one counted
    const weeks = [
      week('2026-10-26', 6, 30, 2),
      week('2026-11-02', 9, 22, 2.25),
      week('2026-11-09', 12, 90, 9, true),
    ];

    // WHEN
    const share = lastWeekParticipation(weeks, 14);

    // THEN
    expect(share?.week.week).toBe('2026-11-02');
    expect(share?.active).toBe(9);
    expect(share?.inactive).toBe(5);
  });

  it('lastWeekParticipation_weekOfNoActivity_countsTheWholeCourseAsInactive', () => {
    // GIVEN / WHEN
    const share = lastWeekParticipation([week('2026-11-02', 0, 0, null)], 14);

    // THEN: zero active students is a figure, so the share can be told
    expect(share?.active).toBe(0);
    expect(share?.inactive).toBe(14);
  });

  it('lastWeekParticipation_moreActiveThanListed_neverCountsANegativeNumberOfInactive', () => {
    // GIVEN: the engine counted more active students than the panel lists
    const weeks = [week('2026-11-02', 9, 22, 2)];

    // WHEN
    const share = lastWeekParticipation(weeks, 7);

    // THEN
    expect(share?.active).toBe(9);
    expect(share?.inactive).toBe(0);
  });

  it('lastWeekParticipation_everyoneActive_hasNobodyInactive', () => {
    // GIVEN / WHEN / THEN
    expect(lastWeekParticipation([week('2026-11-02', 9, 22, 2)], 9)?.inactive).toBe(0);
  });

  it('lastWeekParticipation_sizeOfTheCourseUnknownOrZero_cannotBeTold', () => {
    // GIVEN
    const weeks = [week('2026-11-02', 9, 22, 2)];

    // WHEN / THEN
    expect(lastWeekParticipation(weeks, null)).toBeNull();
    expect(lastWeekParticipation(weeks, 0)).toBeNull();
    expect(lastWeekParticipation(weeks, Number.NaN)).toBeNull();
  });

  it('lastWeekParticipation_noFullWeek_cannotBeTold', () => {
    // GIVEN / WHEN / THEN: the partial week is never used instead
    expect(lastWeekParticipation([week('2026-11-09', 4, 10, 1.5, true)], 14)).toBeNull();
    expect(lastWeekParticipation([], 14)).toBeNull();
  });

  it('toWeeklyFigures_twoFullWeeks_showTheLastOneAndHowItMovedAgainstTheOneBefore', () => {
    // GIVEN: the week in progress has the highest figures, and must not be the one shown
    const weeks = [
      week('2026-10-26', 6, 30, 2),
      week('2026-11-02', 9, 22, 2.25),
      week('2026-11-09', 40, 90, 9, true),
    ];

    // WHEN
    const figures = toWeeklyFigures(weeks, spanishI18n());

    // THEN: up, down and a decimal change, each with its own sign
    expect(figures).toEqual([
      { key: 'activeStudents', value: '9', change: '+3 vs. la anterior' },
      { key: 'attempts', value: '22', change: '\u22128 vs. la anterior' },
      { key: 'pace', value: '2,25', change: '+0,25 vs. la anterior' },
    ]);
  });

  it('toWeeklyFigures_sameFigure_saysItIsTheSameWithoutAMisleadingSign', () => {
    // GIVEN: the pace differs in the third decimal only, so it reads the same
    const weeks = [week('2026-10-26', 6, 30, 1.501), week('2026-11-02', 6, 30, 1.504)];

    // WHEN
    const figures = toWeeklyFigures(weeks, spanishI18n());

    // THEN
    expect(figures.map(figure => figure.change)).toEqual([
      'Igual que la anterior',
      'Igual que la anterior',
      'Igual que la anterior',
    ]);
    expect(figures.map(figure => figure.change).join(' ')).not.toMatch(/[+\u2212-]\s?0/);
  });

  it('toWeeklyFigures_weekOfNoActivity_showsZeroAsAFigureNotAsMissingData', () => {
    // GIVEN: a week the engine left out is listed with zeros and no pace
    const weeks = [week('2026-10-26', 6, 30, 2), week('2026-11-02', 0, 0, null)];

    // WHEN
    const figures = toWeeklyFigures(weeks, spanishI18n());

    // THEN: the drop shows, and a pace that does not exist is not compared
    expect(figures).toEqual([
      { key: 'activeStudents', value: '0', change: '\u22126 vs. la anterior' },
      { key: 'attempts', value: '0', change: '\u221230 vs. la anterior' },
      { key: 'pace', value: 'Sin datos', change: '' },
    ]);
  });

  it('toWeeklyFigures_figureMissingInTheWeekBefore_showsTheFigureWithoutAChange', () => {
    // GIVEN: the engine sent no attempts for the week before
    const weeks = [week('2026-10-26', 6, null, null), week('2026-11-02', 9, 22, 2)];

    // WHEN
    const figures = toWeeklyFigures(weeks, spanishI18n());

    // THEN
    expect(figures).toEqual([
      { key: 'activeStudents', value: '9', change: '+3 vs. la anterior' },
      { key: 'attempts', value: '22', change: '' },
      { key: 'pace', value: '2', change: '' },
    ]);
  });

  it('toWeeklyFigures_oneFullWeek_hasNothingToCompareAgainst', () => {
    // GIVEN: the week before is only partly inside the period
    const weeks = [week('2026-10-26', 2, 3, 1, true), week('2026-11-02', 9, 22, 2)];

    // WHEN
    const figures = toWeeklyFigures(weeks, spanishI18n());

    // THEN
    expect(figures.map(figure => figure.value)).toEqual(['9', '22', '2']);
    expect(figures.map(figure => figure.change)).toEqual(['', '', '']);
  });

  it('toWeeklyFigures_noFullWeek_sayNoDataInEveryFigure', () => {
    // GIVEN / WHEN
    const figures = toWeeklyFigures([week('2026-11-09', 4, 10, 1.5, true)], spanishI18n());

    // THEN: the partial week is never used instead
    expect(figures).toEqual([
      { key: 'activeStudents', value: 'Sin datos', change: '' },
      { key: 'attempts', value: 'Sin datos', change: '' },
      { key: 'pace', value: 'Sin datos', change: '' },
    ]);
    expect(toWeeklyFigures([], spanishI18n()).map(figure => figure.value)).toEqual([
      'Sin datos',
      'Sin datos',
      'Sin datos',
    ]);
  });

  it('toWeeklyFigures_englishAndPortuguese_wordTheChangeInTheirLanguage', () => {
    // GIVEN
    const weeks = [week('2026-10-26', 6, 30, 2), week('2026-11-02', 9, 30, 1.5)];

    // WHEN
    const english = toWeeklyFigures(weeks, englishI18n()).map(figure => figure.change);
    const portuguese = toWeeklyFigures(weeks, portugueseI18n()).map(figure => figure.change);

    // THEN
    expect(english).toEqual([
      '+3 vs. the previous one',
      'Same as the previous one',
      '\u22120.5 vs. the previous one',
    ]);
    expect(portuguese).toEqual([
      '+3 vs. a anterior',
      'Igual à anterior',
      '\u22120,5 vs. a anterior',
    ]);
  });
});

describe('insight blocks dictionary', () => {
  const KEYS = [
    'title',
    'loading',
    'emptyTitle',
    'emptyBody',
    'forbiddenTitle',
    'forbiddenBody',
    'unavailableTitle',
    'unavailableBody',
    'tooLargeTitle',
    'tooLargeBody',
    'errorTitle',
    'errorBody',
    'challenges.title',
    'challenges.note',
    'challenges.caption',
    'challenges.columns.challenge',
    'challenges.columns.failureRate',
    'challenges.columns.approvalRate',
    'challenges.columns.students',
    'challenges.columns.avgTime',
    'challenges.help.failureRate',
    'challenges.help.approvalRate',
    'challenges.help.students',
    'challenges.help.avgTime',
    'challenges.noneQualifyTitle',
    'challenges.noneQualifyBody',
    'weekly.title',
    'weekly.note',
    'weekly.chartCaption',
    'weekly.participation.caption',
    'weekly.participation.active',
    'weekly.participation.inactive',
    'weekly.weekOf',
    'weekly.chartPartial',
    'weekly.help.activeStudents',
    'weekly.help.attempts',
    'weekly.help.pace',
    'weekly.lastWeekTitle',
    'weekly.cards.activeStudents',
    'weekly.cards.attempts',
    'weekly.cards.pace',
    'weekly.change.up',
    'weekly.change.down',
    'weekly.change.same',
    'duration.seconds',
    'duration.minutes',
    'duration.minutesSeconds',
    'duration.hoursMinutes',
  ].map(key => `admin.teacherPanel.insights.${key}`);

  /** Texts the table and the summary cards gained with the insights. */
  const PANEL_KEYS = [
    'columns.passed',
    'columns.failed',
    'columnHelp.challenges',
    'columnHelp.passed',
    'columnHelp.failed',
    'summary.helpLabel',
    'summary.riskHelpLabel',
    'summary.help.students',
    'summary.help.studentsAggregate',
    'summary.help.RED',
    'summary.help.YELLOW',
    'summary.help.GREEN',
    'summary.help.approvalRate',
    'summary.help.worsened',
    'summary.help.improved',
  ].map(key => `admin.teacherPanel.${key}`);

  it('insightKeys_spanishEnglishAndPortuguese_haveEveryText', () => {
    // GIVEN
    const dictionaries = [spanishI18n(), englishI18n(), portugueseI18n()];

    // WHEN
    const missing = dictionaries.flatMap(dictionary =>
      [...KEYS, ...PANEL_KEYS]
        .filter(key => !dictionary.has(key))
        .map(key => `${dictionary.lang()}: ${key}`),
    );

    // THEN
    expect(missing).toEqual([]);
  });

  it('emptyState_spanish_saysThereIsNoDataYetWithoutSoundingLikeAnError', () => {
    // GIVEN / WHEN / THEN
    expect(spanishI18n().t('admin.teacherPanel.insights.emptyTitle')).toBe(
      'Todavía no hay datos de este curso',
    );
  });

  it('challengeRates_everyLanguage_areWordedAsARateOverStudentsNotAsACount', () => {
    // GIVEN / WHEN / THEN: the engine counts students who settled the challenge, not attempts
    expect(spanishI18n().t('admin.teacherPanel.insights.challenges.note')).toBe(
      'Por defecto, del más difícil al más fácil, según su tasa de reprobación.',
    );
    expect(spanishI18n().t('admin.teacherPanel.insights.challenges.help.failureRate')).toContain(
      'Porcentaje de alumnos',
    );
    expect(englishI18n().t('admin.teacherPanel.insights.challenges.columns.failureRate')).toBe(
      'Failure rate',
    );
    expect(englishI18n().t('admin.teacherPanel.insights.challenges.columns.approvalRate')).toBe(
      'Pass rate',
    );
    expect(portugueseI18n().t('admin.teacherPanel.insights.challenges.help.failureRate')).toContain(
      'Porcentagem de alunos',
    );
  });
});
