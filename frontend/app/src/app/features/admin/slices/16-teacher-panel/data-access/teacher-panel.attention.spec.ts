import { englishI18n, portugueseI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';

import { StudentActivitySummary } from '../../../data-access/reports.models';

import {
  ATTENTION_WEIGHTS,
  AttentionItem,
  AttentionReason,
  RED_INACTIVITY_DAYS,
  YELLOW_INACTIVITY_DAYS,
  attentionReasonsOf,
  attentionSentence,
  daysWithoutActivity,
  studentsNeedingAttention,
  toAttentionRows,
} from './teacher-panel.attention';
import { StudentIdentity } from './teacher-panel.models';

/** The instant every test counts the days from. */
const NOW = Date.parse('2026-11-10T12:00:00Z');

/** An instant the given number of days before `NOW`. */
const daysAgo = (days: number): string => new Date(NOW - days * 86_400_000).toISOString();

/** A student with nothing to worry about: active yesterday, low risk, no factors. */
const student = (overrides: Partial<StudentActivitySummary> = {}): StudentActivitySummary => ({
  courseId: 'CURS-1',
  studentId: 'stu-1',
  lastActivityAt: daysAgo(1),
  attempts: 10,
  passed: 8,
  failed: 2,
  livesExhausted: 0,
  riskLevel: 'GREEN',
  riskFactors: null,
  riskComputedAt: daysAgo(1),
  previousRiskLevel: null,
  ...overrides,
});

const kinds = (item: Pick<AttentionItem, 'reasons'>): string[] =>
  item.reasons.map(reason => reason.kind);

const ids = (items: readonly AttentionItem[]): string[] =>
  items.map(item => item.student.studentId);

describe('attention thresholds', () => {
  it('inactivityDays_backendClassifierDefaults_areTheOnesTheSummaryCardsName', () => {
    // GIVEN / WHEN / THEN: reporting.risk.yellow-inactivity-days and red-inactivity-days
    expect(YELLOW_INACTIVITY_DAYS).toBe(5);
    expect(RED_INACTIVITY_DAYS).toBe(10);
  });

  it('weights_signalsOfAHighRisk_alwaysOutweighTheOnesOfAMediumRisk', () => {
    // GIVEN
    const high = [
      ATTENTION_WEIGHTS.longInactivity,
      ATTENTION_WEIGHTS.severeFailureRate,
      ATTENTION_WEIGHTS.livesExhausted,
    ];
    const medium = [ATTENTION_WEIGHTS.inactivity, ATTENTION_WEIGHTS.highFailureRate];

    // WHEN / THEN
    expect(Math.min(...high)).toBeGreaterThan(Math.max(...medium));
    expect(ATTENTION_WEIGHTS.riskWorsened).toBeGreaterThan(Math.max(...high));
  });
});

describe('daysWithoutActivity', () => {
  it('daysWithoutActivity_activityTenAndAHalfDaysAgo_countsTheWholeDaysTheSentenceSays', () => {
    // GIVEN
    const last = new Date(NOW - 10.5 * 86_400_000).toISOString();

    // WHEN
    const days = daysWithoutActivity(last, NOW);

    // THEN: "10 days ago" is what a person reads; how long the inactivity weighs is told apart
    expect(days).toBe(10);
  });

  it('daysWithoutActivity_neverActiveOrUnreadableInstant_isUnknown', () => {
    // GIVEN / WHEN / THEN: an unknown date is not counted as inactivity
    expect(daysWithoutActivity(null, NOW)).toBeNull();
    expect(daysWithoutActivity('not a date', NOW)).toBeNull();
  });

  it('daysWithoutActivity_instantInTheFuture_countsAsToday', () => {
    // GIVEN: the clock of the backend is ahead of the browser
    const tomorrow = new Date(NOW + 86_400_000).toISOString();

    // WHEN / THEN
    expect(daysWithoutActivity(tomorrow, NOW)).toBe(0);
  });
});

describe('attentionReasonsOf', () => {
  it('attentionReasonsOf_studentWithNothingToWorryAbout_hasNoReasons', () => {
    // GIVEN
    const fine = student();

    // WHEN
    const reasons = attentionReasonsOf(fine, NOW);

    // THEN
    expect(reasons).toEqual([]);
  });

  it('attentionReasonsOf_inactiveExactlyTheThreshold_isInactive', () => {
    // GIVEN: the boundary itself needs attention; one day less does not
    const onTheLine = student({ lastActivityAt: daysAgo(YELLOW_INACTIVITY_DAYS) });
    const justUnder = student({ lastActivityAt: daysAgo(YELLOW_INACTIVITY_DAYS - 1) });

    // WHEN
    const reasons = attentionReasonsOf(onTheLine, NOW);

    // THEN
    expect(reasons).toEqual([
      { kind: 'inactive', weight: ATTENTION_WEIGHTS.inactivity, days: YELLOW_INACTIVITY_DAYS },
    ]);
    expect(attentionReasonsOf(justUnder, NOW)).toEqual([]);
  });

  it('attentionReasonsOf_inactiveExactlyTheHighRiskDays_stillWeighsAsAShortInactivity', () => {
    // GIVEN: the classifier reads "more than 10 days" as high risk, so 10 days is still medium
    const onTheLine = student({ lastActivityAt: daysAgo(RED_INACTIVITY_DAYS) });

    // WHEN
    const [reason] = attentionReasonsOf(onTheLine, NOW);

    // THEN
    expect(reason).toEqual({
      kind: 'inactive',
      weight: ATTENTION_WEIGHTS.inactivity,
      days: RED_INACTIVITY_DAYS,
    });
  });

  it('attentionReasonsOf_inactiveForMoreThanTheHighRiskDays_weighsMore', () => {
    // GIVEN
    const longGone = student({ lastActivityAt: daysAgo(RED_INACTIVITY_DAYS + 1) });

    // WHEN
    const [reason] = attentionReasonsOf(longGone, NOW);

    // THEN
    expect(reason).toEqual({
      kind: 'inactive',
      weight: ATTENTION_WEIGHTS.longInactivity,
      days: RED_INACTIVITY_DAYS + 1,
    });
  });

  it('attentionReasonsOf_tenDaysAndOneMinute_isAlreadyALongInactivityAsInTheClassifier', () => {
    // GIVEN: the backend compares durations, so a minute over the 10 days is a high risk there
    const tenDays = RED_INACTIVITY_DAYS * 86_400_000;
    const exactly = student({ lastActivityAt: new Date(NOW - tenDays).toISOString() });
    const aMinuteOver = student({ lastActivityAt: new Date(NOW - tenDays - 60_000).toISOString() });
    const halfADayOver = student({
      lastActivityAt: new Date(NOW - 10.5 * 86_400_000).toISOString(),
    });

    // WHEN
    const [onTheLine] = attentionReasonsOf(exactly, NOW);
    const [justOver] = attentionReasonsOf(aMinuteOver, NOW);
    const [wellOver] = attentionReasonsOf(halfADayOver, NOW);

    // THEN: the sentence still says 10 days for the three of them
    expect(onTheLine).toEqual({
      kind: 'inactive',
      weight: ATTENTION_WEIGHTS.inactivity,
      days: RED_INACTIVITY_DAYS,
    });
    expect(justOver).toEqual({
      kind: 'inactive',
      weight: ATTENTION_WEIGHTS.longInactivity,
      days: RED_INACTIVITY_DAYS,
    });
    expect(wellOver).toEqual({
      kind: 'inactive',
      weight: ATTENTION_WEIGHTS.longInactivity,
      days: RED_INACTIVITY_DAYS,
    });
  });

  it('attentionReasonsOf_neverActiveAtLowRisk_isAStudentWhoJustEnrolledAndDoesNotCount', () => {
    // GIVEN
    const justEnrolled = student({ lastActivityAt: null, riskLevel: 'GREEN' });

    // WHEN / THEN
    expect(attentionReasonsOf(justEnrolled, NOW)).toEqual([]);
  });

  it('attentionReasonsOf_neverActiveWithNoRiskComputedYet_isAStudentWhoJustEnrolledAndDoesNotCount', () => {
    // GIVEN: a null level is a first measurement, as in the trend
    const justEnrolled = student({ lastActivityAt: null, riskLevel: null, riskFactors: null });

    // WHEN / THEN
    expect(attentionReasonsOf(justEnrolled, NOW)).toEqual([]);
    expect(studentsNeedingAttention([justEnrolled], NOW)).toEqual([]);
  });

  it('attentionReasonsOf_neverActiveAtMediumOrHighRiskOrWithAnInactivityFactor_saysSo', () => {
    // GIVEN
    const expected: AttentionReason[] = [
      { kind: 'neverActive', weight: ATTENTION_WEIGHTS.neverActive },
    ];
    const medium = student({ lastActivityAt: null, riskLevel: 'YELLOW' });
    const flagged = student({
      lastActivityAt: null,
      riskLevel: 'GREEN',
      riskFactors: 'INACTIVITY_5_TO_10_DAYS',
    });
    const notComputedButFlagged = student({
      lastActivityAt: null,
      riskLevel: null,
      riskFactors: 'INACTIVITY_GT_10_DAYS',
    });

    // WHEN / THEN
    expect(attentionReasonsOf(medium, NOW)).toEqual(expected);
    expect(attentionReasonsOf(flagged, NOW)).toEqual(expected);
    expect(attentionReasonsOf(notComputedButFlagged, NOW)).toEqual(expected);
  });

  it('attentionReasonsOf_neverActiveAtHighRisk_saysNeverActiveInsteadOfPlainHighRisk', () => {
    // GIVEN
    const high = student({ lastActivityAt: null, riskLevel: 'RED' });

    // WHEN / THEN
    expect(attentionReasonsOf(high, NOW)).toEqual([
      { kind: 'neverActive', weight: ATTENTION_WEIGHTS.neverActive },
    ]);
  });

  it('attentionReasonsOf_unreadableLastActivity_isNotCountedAsInactivity', () => {
    // GIVEN
    const broken = student({ lastActivityAt: 'not a date' });

    // WHEN / THEN
    expect(attentionReasonsOf(broken, NOW)).toEqual([]);
  });

  it('attentionReasonsOf_riskGotWorse_namesBothLevels', () => {
    // GIVEN
    const worse = student({ riskLevel: 'RED', previousRiskLevel: 'YELLOW' });

    // WHEN
    const reasons = attentionReasonsOf(worse, NOW);

    // THEN
    expect(reasons).toEqual([
      { kind: 'riskWorsened', weight: ATTENTION_WEIGHTS.riskWorsened, from: 'YELLOW', to: 'RED' },
    ]);
  });

  it('attentionReasonsOf_previousRiskLevelNull_isNeverARiskThatGotWorse', () => {
    // GIVEN: a first measurement, even a high one, has nothing to compare with
    const first = student({
      riskLevel: 'RED',
      previousRiskLevel: null,
      riskFactors: 'FAILURE_RATE_GT_60',
    });

    // WHEN
    const reasons = attentionReasonsOf(first, NOW);

    // THEN
    expect(reasons.map(reason => reason.kind)).toEqual(['failureRate']);
  });

  it('attentionReasonsOf_riskLevelNullWithAPreviousLevel_isNotARiskThatGotWorse', () => {
    // GIVEN: the risk is not computed now, so there is nothing to compare the previous one with
    const notComputed = student({ riskLevel: null, previousRiskLevel: 'GREEN' });

    // WHEN / THEN
    expect(attentionReasonsOf(notComputed, NOW)).toEqual([]);
  });

  it('attentionReasonsOf_riskImprovedOrSame_isNotAReason', () => {
    // GIVEN
    const better = student({ riskLevel: 'YELLOW', previousRiskLevel: 'RED' });
    const same = student({ riskLevel: 'YELLOW', previousRiskLevel: 'YELLOW' });

    // WHEN / THEN
    expect(attentionReasonsOf(better, NOW)).toEqual([]);
    expect(attentionReasonsOf(same, NOW)).toEqual([]);
  });

  it('attentionReasonsOf_failureRateFactors_tellTheSevereFromTheHigh', () => {
    // GIVEN
    const severe = student({ riskFactors: 'FAILURE_RATE_GT_60' });
    const high = student({ riskFactors: ' FAILURE_RATE_40_TO_60 , APPROVAL_RATE_GE_70' });

    // WHEN / THEN
    expect(attentionReasonsOf(severe, NOW)).toEqual([
      { kind: 'failureRate', weight: ATTENTION_WEIGHTS.severeFailureRate, severe: true },
    ]);
    expect(attentionReasonsOf(high, NOW)).toEqual([
      { kind: 'failureRate', weight: ATTENTION_WEIGHTS.highFailureRate, severe: false },
    ]);
  });

  it('attentionReasonsOf_outOfLivesNow_isAReasonWithoutACount', () => {
    // GIVEN: the balance of the bank is 0, with the classifier factor or without it
    const expected: AttentionReason[] = [
      { kind: 'livesExhausted', weight: ATTENTION_WEIGHTS.livesExhausted },
    ];
    const byBalance = student({ currentLives: 0 });
    const byBalanceAndFactor = student({ currentLives: 0, riskFactors: 'LIVES_EXHAUSTED' });
    const overdrawn = student({ currentLives: -1 });

    // WHEN / THEN
    expect(attentionReasonsOf(byBalance, NOW)).toEqual(expected);
    expect(attentionReasonsOf(byBalanceAndFactor, NOW)).toEqual(expected);
    expect(attentionReasonsOf(overdrawn, NOW)).toEqual(expected);
  });

  it('attentionReasonsOf_factorSaysNoLivesButTheBalanceHasSome_isNotAReason', () => {
    // GIVEN: the classifier ran before the student got lives back; the balance is the present
    const recovered = student({ currentLives: 2, riskFactors: 'LIVES_EXHAUSTED' });

    // WHEN / THEN
    expect(attentionReasonsOf(recovered, NOW)).toEqual([]);
  });

  it('attentionReasonsOf_factorSaysNoLivesAndThePanelCarriesNoBalance_trustsTheFactor', () => {
    // GIVEN: a backend that predates the balance, or a student the bank sent none for
    const expected: AttentionReason[] = [
      { kind: 'livesExhausted', weight: ATTENTION_WEIGHTS.livesExhausted },
    ];
    const absent = student({ riskFactors: 'LIVES_EXHAUSTED' });
    const unknown = student({ currentLives: null, riskFactors: 'LIVES_EXHAUSTED' });

    // WHEN / THEN
    expect(attentionReasonsOf(absent, NOW)).toEqual(expected);
    expect(attentionReasonsOf(unknown, NOW)).toEqual(expected);
  });

  it('attentionReasonsOf_livesSpentCounter_isNeverAReasonWhateverItHolds', () => {
    // GIVEN: `livesExhausted` counts lives spent, not times without lives
    const spent = student({ livesExhausted: 4 });
    const spentWithLivesLeft = student({ livesExhausted: 4, currentLives: 3 });
    const negative = student({ livesExhausted: -2 });
    const broken = student({ livesExhausted: Number.NaN });

    // WHEN / THEN
    for (const candidate of [spent, spentWithLivesLeft, negative, broken]) {
      expect(attentionReasonsOf(candidate, NOW)).toEqual([]);
    }
  });

  it('attentionReasonsOf_highRiskWithAFactorThisScreenDoesNotKnow_isStillListed', () => {
    // GIVEN: a new backend factor must not make a high-risk student disappear
    const unknown = student({ riskLevel: 'RED', riskFactors: 'SOME_NEW_FACTOR' });

    // WHEN
    const reasons = attentionReasonsOf(unknown, NOW);

    // THEN
    expect(reasons).toEqual([{ kind: 'highRisk', weight: ATTENTION_WEIGHTS.highRisk }]);
  });

  it('attentionReasonsOf_severalReasons_putsTheHeaviestFirst', () => {
    // GIVEN
    const struggling = student({
      lastActivityAt: daysAgo(8),
      currentLives: 0,
      riskLevel: 'RED',
      previousRiskLevel: 'GREEN',
      riskFactors: 'FAILURE_RATE_GT_60,LIVES_EXHAUSTED',
    });

    // WHEN
    const reasons = attentionReasonsOf(struggling, NOW);

    // THEN: 40, 30, 25, 20
    expect(reasons.map(reason => reason.kind)).toEqual([
      'riskWorsened',
      'failureRate',
      'livesExhausted',
      'inactive',
    ]);
  });
});

describe('studentsNeedingAttention', () => {
  it('studentsNeedingAttention_noStudents_isEmpty', () => {
    // GIVEN / WHEN / THEN
    expect(studentsNeedingAttention([], NOW)).toEqual([]);
  });

  it('studentsNeedingAttention_everyoneIsFine_isEmpty', () => {
    // GIVEN
    const students = [student({ studentId: 'a' }), student({ studentId: 'b' })];

    // WHEN / THEN
    expect(studentsNeedingAttention(students, NOW)).toEqual([]);
  });

  it('studentsNeedingAttention_mixedStudents_listsOnlyTheOnesWithAReasonMostUrgentFirst', () => {
    // GIVEN
    const students = [
      student({ studentId: 'fine' }),
      student({ studentId: 'gone', lastActivityAt: daysAgo(9) }),
      student({ studentId: 'lives', currentLives: 0, riskFactors: 'LIVES_EXHAUSTED' }),
      student({
        studentId: 'worse-and-gone',
        riskLevel: 'RED',
        previousRiskLevel: 'YELLOW',
        lastActivityAt: daysAgo(20),
      }),
    ];

    // WHEN
    const items = studentsNeedingAttention(students, NOW);

    // THEN: 75 (40 + 35), 25, 20
    expect(ids(items)).toEqual(['worse-and-gone', 'lives', 'gone']);
    expect(items.map(item => item.score)).toEqual([
      ATTENTION_WEIGHTS.riskWorsened + ATTENTION_WEIGHTS.longInactivity,
      ATTENTION_WEIGHTS.livesExhausted,
      ATTENTION_WEIGHTS.inactivity,
    ]);
    expect(kinds(items[0])).toEqual(['riskWorsened', 'inactive']);
  });

  it('studentsNeedingAttention_sameUrgency_keepsTheOrderOfTheTable', () => {
    // GIVEN: the same score; the table lists the most severe first, then the longest inactive
    const students = [
      student({ studentId: 'green-6', riskLevel: 'GREEN', lastActivityAt: daysAgo(6) }),
      student({ studentId: 'yellow-6', riskLevel: 'YELLOW', lastActivityAt: daysAgo(6) }),
      student({ studentId: 'yellow-9', riskLevel: 'YELLOW', lastActivityAt: daysAgo(9) }),
      student({ studentId: 'no-risk-7', riskLevel: null, lastActivityAt: daysAgo(7) }),
    ];

    // WHEN
    const items = studentsNeedingAttention(students, NOW);

    // THEN
    expect(new Set(items.map(item => item.score))).toEqual(new Set([ATTENTION_WEIGHTS.inactivity]));
    expect(ids(items)).toEqual(['yellow-9', 'yellow-6', 'green-6', 'no-risk-7']);
  });

  it('studentsNeedingAttention_exactTie_keepsTheOrderGiven', () => {
    // GIVEN: nothing tells the two apart
    const students = [
      student({ studentId: 'first', currentLives: 0 }),
      student({ studentId: 'second', currentLives: 0 }),
    ];

    // WHEN / THEN
    expect(ids(studentsNeedingAttention(students, NOW))).toEqual(['first', 'second']);
  });

  it('studentsNeedingAttention_givenList_isNotMutated', () => {
    // GIVEN
    const students = [
      student({ studentId: 'b', currentLives: 0 }),
      student({ studentId: 'a', riskLevel: 'RED', previousRiskLevel: 'GREEN' }),
    ];
    const before = students.map(candidate => candidate.studentId);

    // WHEN
    studentsNeedingAttention(students, NOW);

    // THEN
    expect(students.map(candidate => candidate.studentId)).toEqual(before);
  });

  it('studentsNeedingAttention_moreStudentsThanTheBlockLists_returnsThemAll', () => {
    // GIVEN: twelve students, more than the eight the block lists; the block cuts the list, not
    // the rule, so "see all" can reach every one
    const students = Array.from({ length: 12 }, (_, index) =>
      student({ studentId: `s-${index}`, currentLives: 0 }),
    );

    // WHEN / THEN
    expect(studentsNeedingAttention(students, NOW).length).toBe(12);
  });
});

describe('attentionSentence', () => {
  const i18n = spanishI18n();

  const sentenceOf = (overrides: Partial<StudentActivitySummary>): string =>
    attentionSentence({ reasons: attentionReasonsOf(student(overrides), NOW) }, i18n);

  it('attentionSentence_eachReason_isAReadableSentenceAndNeverACode', () => {
    // GIVEN / WHEN / THEN
    expect(sentenceOf({ riskLevel: 'RED', previousRiskLevel: 'YELLOW' })).toBe(
      'Su riesgo empeoró: pasó de «Riesgo medio» a «Riesgo alto».',
    );
    expect(sentenceOf({ lastActivityAt: daysAgo(12) })).toBe(
      'Hace 12 días que no registra actividad.',
    );
    expect(sentenceOf({ lastActivityAt: null, riskLevel: 'YELLOW' })).toBe(
      'Todavía no registró actividad en el curso.',
    );
    expect(sentenceOf({ currentLives: 0 })).toBe('Se quedó sin vidas.');
    expect(sentenceOf({ riskFactors: 'LIVES_EXHAUSTED' })).toBe('Se quedó sin vidas.');
    expect(sentenceOf({ riskFactors: 'FAILURE_RATE_GT_60' })).toBe(
      'Reprobó más del 60 % de sus desafíos.',
    );
    expect(sentenceOf({ riskFactors: 'FAILURE_RATE_40_TO_60' })).toBe(
      'Reprobó entre el 40 % y el 60 % de sus desafíos.',
    );
    expect(sentenceOf({ riskLevel: 'RED', riskFactors: 'SOME_NEW_FACTOR' })).toBe(
      'Está en riesgo alto.',
    );
  });

  it('attentionSentence_outOfLives_neverSaysHowManyTimes', () => {
    // GIVEN: the counter of lives spent, whatever it holds, is not a number of times
    const sentences = [
      sentenceOf({ livesExhausted: 7, currentLives: 0 }),
      sentenceOf({ livesExhausted: Number.NaN, riskFactors: 'LIVES_EXHAUSTED' }),
    ];

    // WHEN / THEN
    for (const sentence of sentences) {
      expect(sentence).toBe('Se quedó sin vidas.');
    }
  });

  it('attentionSentence_moreThanOneReason_saysTheHeaviestAndCountsTheRest', () => {
    // GIVEN / WHEN / THEN
    expect(sentenceOf({ lastActivityAt: daysAgo(12), currentLives: 0 })).toBe(
      'Hace 12 días que no registra actividad. (y 1 motivo más)',
    );
    expect(
      sentenceOf({
        lastActivityAt: daysAgo(12),
        currentLives: 0,
        riskFactors: 'FAILURE_RATE_GT_60',
      }),
    ).toBe('Hace 12 días que no registra actividad. (y 2 motivos más)');
  });

  it('attentionSentence_noReasons_isEmpty', () => {
    // GIVEN / WHEN / THEN
    expect(attentionSentence({ reasons: [] }, i18n)).toBe('');
  });
});

describe('toAttentionRows', () => {
  const i18n = spanishI18n();
  const identities = new Map<string, StudentIdentity>([
    ['known', { name: 'Rosa Rojo', email: 'rosa@x.edu', legajo: '1' }],
  ]);

  it('toAttentionRows_knownAndUnknownAccounts_namesThemAndNeverShowsTheId', () => {
    // GIVEN
    const items = studentsNeedingAttention(
      [
        student({ studentId: 'known', riskLevel: 'RED', previousRiskLevel: 'YELLOW' }),
        student({ studentId: 'unknown-id-123', riskLevel: null, currentLives: 0 }),
      ],
      NOW,
    );

    // WHEN
    const rows = toAttentionRows(items, identities, i18n, candidate => candidate.studentId);

    // THEN
    expect(rows).toEqual([
      {
        id: 'known',
        name: 'Rosa Rojo',
        course: '',
        sentence: 'Su riesgo empeoró: pasó de «Riesgo medio» a «Riesgo alto».',
        riskWords: 'Riesgo alto',
        riskTone: 'danger',
      },
      {
        id: 'unknown-id-123',
        name: 'Alumno sin datos de cuenta',
        course: '',
        sentence: 'Se quedó sin vidas.',
        riskWords: '',
        riskTone: 'neutral',
      },
    ]);
  });

  it('toAttentionRows_platformPanel_usesTheRowIdItIsGiven', () => {
    // GIVEN: on the platform a student has a row per course
    const items = studentsNeedingAttention([student({ studentId: 'known', currentLives: 0 })], NOW);

    // WHEN
    const rows = toAttentionRows(
      items,
      identities,
      i18n,
      candidate => `${candidate.courseId}|${candidate.studentId}`,
    );

    // THEN
    expect(rows[0].id).toBe('CURS-1|known');
  });

  it('toAttentionRows_platformPanel_saysTheCourseOfEachRowOfTheSameStudent', () => {
    // GIVEN: the same student, out of lives in two courses
    const items = studentsNeedingAttention(
      [
        student({ courseId: 'CURS-1', studentId: 'known', currentLives: 0 }),
        student({ courseId: 'CURS-2', studentId: 'known', currentLives: 0 }),
      ],
      NOW,
    );
    const names = new Map([
      ['CURS-1', 'Programación IV'],
      ['CURS-2', 'Redes'],
    ]);

    // WHEN
    const rows = toAttentionRows(
      items,
      identities,
      i18n,
      candidate => `${candidate.courseId}|${candidate.studentId}`,
      candidate => names.get(candidate.courseId) ?? '',
    );

    // THEN: one name, two courses
    expect(rows.map(row => [row.name, row.course])).toEqual([
      ['Rosa Rojo', 'Programación IV'],
      ['Rosa Rojo', 'Redes'],
    ]);
  });
});

describe('attention block dictionary', () => {
  const KEYS = [
    'title',
    'note',
    'listLabel',
    'empty',
    'moreNote',
    'nameInCourse',
    'moreReasonsOne',
    'moreReasonsMany',
    'reasons.riskWorsened',
    'reasons.inactive',
    'reasons.neverActive',
    'reasons.livesExhausted',
    'reasons.failureRateSevere',
    'reasons.failureRateHigh',
    'reasons.highRisk',
  ].map(key => `admin.teacherPanel.attention.${key}`);

  it('attentionKeys_spanishEnglishAndPortuguese_haveEveryText', () => {
    // GIVEN
    const dictionaries = [spanishI18n(), englishI18n(), portugueseI18n()];

    // WHEN
    const missing = dictionaries.flatMap(dictionary =>
      KEYS.filter(key => !dictionary.has(key)).map(key => `${dictionary.lang()}: ${key}`),
    );

    // THEN
    expect(missing).toEqual([]);
  });

  it('attentionKeys_everyLanguage_haveNoSentenceThatCountsTimesWithoutLives', () => {
    // GIVEN: the panel has no count of times, only of lives spent
    const dictionaries = [spanishI18n(), englishI18n(), portugueseI18n()];
    const counted = ['livesExhaustedOne', 'livesExhaustedMany'].map(
      key => `admin.teacherPanel.attention.reasons.${key}`,
    );

    // WHEN / THEN
    for (const dictionary of dictionaries) {
      expect(counted.filter(key => dictionary.has(key))).toEqual([]);
    }
  });

  it('attentionSentence_englishAndPortuguese_areTranslated', () => {
    // GIVEN
    const inactive = attentionReasonsOf(student({ lastActivityAt: daysAgo(9) }), NOW);
    const failing = attentionReasonsOf(student({ riskFactors: 'FAILURE_RATE_GT_60' }), NOW);

    // WHEN / THEN: Portuguese writes the percentage without a space and the student as the subject
    expect(attentionSentence({ reasons: inactive }, englishI18n())).toBe('No activity for 9 days.');
    expect(attentionSentence({ reasons: inactive }, portugueseI18n())).toBe(
      'Há 9 dias sem registrar atividade.',
    );
    expect(attentionSentence({ reasons: failing }, portugueseI18n())).toBe(
      'Foi reprovado em mais de 60% dos desafios.',
    );
  });
});
