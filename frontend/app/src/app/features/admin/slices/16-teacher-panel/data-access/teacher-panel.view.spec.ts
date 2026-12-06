import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { GenericTableRow } from '@2026-p4-fe/ui';

import { FakeI18nPort, englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { MyCohortSummary } from '../../../../courses/data-access/course-cohort.models';
import {
  LivesConfig,
  RiskLevel,
  StudentActivitySummary,
} from '../../../data-access/reports.models';

import { StudentIdentity } from './teacher-panel.models';
import {
  NO_ACTIVITY_LABEL,
  NO_LEGAJO_LABEL,
  StudentRowView,
  RISK_NOT_COMPUTED_WORDS,
  UNKNOWN_STUDENT_NAME,
  COHORT_STATUS_LABELS,
  COURSE_NAME_UNAVAILABLE,
  cohortName,
  cohortStatusAndDates,
  toCourseHeading,
  activityText,
  buildHeartLives,
  countedText,
  describePanelFailure,
  gamificationRank,
  isAccessDenied,
  legajoSortValue,
  LivesHeartsView,
  livesHeartsView,
  livesSourceNoteKey,
  MAX_DRAWN_HEARTS,
  pageWindow,
  platformRowKey,
  riskFilterItems,
  riskWords,
  rowStudentIds,
  sameIds,
  studentIdOfRowKey,
  DETAIL_ACTION,
  REMIND_ACTION,
  STUDENT_TABLE_ACTIONS,
  buildStudentTableActions,
  STUDENT_TABLE_COLUMNS,
  toRiskFilter,
  toStudentRows,
  buildStudentActions,
  buildStudentTableColumns,
  hasGamificationData,
  toTableRows,
  toTrendFilter,
  trendFilterItems,
} from './teacher-panel.view';

const student = (overrides: Partial<StudentActivitySummary> = {}): StudentActivitySummary => ({
  courseId: 'CURS-1',
  studentId: 'stu-1',
  lastActivityAt: '2026-10-01T10:00:00-03:00',
  attempts: 10,
  passed: 4,
  failed: 6,
  livesExhausted: 2,
  riskLevel: 'RED',
  riskFactors: 'FAILURE_RATE_GT_60,LIVES_EXHAUSTED',
  riskComputedAt: '2026-10-02T10:00:00-03:00',
  previousRiskLevel: 'YELLOW',
  ...overrides,
});

const identity = (overrides: Partial<StudentIdentity> = {}): StudentIdentity => ({
  name: 'Ana Pérez',
  email: 'usuario40@example.com',
  legajo: '100001',
  ...overrides,
});

/** An account whose names users-service gave apart, as it really does. */
const namedIdentity = (
  firstNames: string,
  lastNames: string,
  overrides: Partial<StudentIdentity> = {},
): StudentIdentity =>
  identity({ name: `${firstNames} ${lastNames}`, firstNames, lastNames, ...overrides });

const identities = (entries: [string, StudentIdentity][] = []): Map<string, StudentIdentity> =>
  new Map(entries);

describe('rowStudentIds', () => {
  it('rowStudentIds_rowWithoutATextId_isLeftOut', () => {
    // GIVEN
    const rows: GenericTableRow[] = [{ id: 'stu-1' }, { legajo: '1' }, { id: 7 }, { id: 'stu-2' }];

    // WHEN / THEN: nothing like "undefined" is ever looked up
    expect(rowStudentIds(rows)).toEqual(['stu-1', 'stu-2']);
  });

  it('rowStudentIds_rowsOfThePlatform_lookUpTheStudentNotTheCourse', () => {
    // GIVEN: the same student in two courses
    const rows: GenericTableRow[] = [
      { id: platformRowKey('C-1', 'stu-1') },
      { id: platformRowKey('C-2', 'stu-1') },
    ];

    // WHEN / THEN
    expect(rowStudentIds(rows)).toEqual(['stu-1', 'stu-1']);
  });
});

describe('platformRowKey', () => {
  it('platformRowKey_sameStudentInTwoCourses_givesTwoKeys', () => {
    // GIVEN / WHEN / THEN
    expect(platformRowKey('C-1', 'stu-1')).not.toBe(platformRowKey('C-2', 'stu-1'));
  });

  it('studentIdOfRowKey_keyOrPlainId_givesTheStudent', () => {
    // GIVEN / WHEN / THEN
    expect(studentIdOfRowKey(platformRowKey('C-1', 'stu-1'))).toBe('stu-1');
    expect(studentIdOfRowKey('stu-1')).toBe('stu-1');
  });
});

describe('sameIds', () => {
  it('sameIds_sameIdsInTheSameOrder_isTrueEvenForAnotherArray', () => {
    // GIVEN / WHEN / THEN
    expect(sameIds(['stu-1', 'stu-2'], ['stu-1', 'stu-2'])).toBe(true);
    expect(sameIds([], [])).toBe(true);
  });

  it('sameIds_anotherIdLengthOrOrder_isFalse', () => {
    // GIVEN / WHEN / THEN
    expect(sameIds(['stu-1', 'stu-2'], ['stu-1', 'stu-3'])).toBe(false);
    expect(sameIds(['stu-1', 'stu-2'], ['stu-1'])).toBe(false);
    expect(sameIds(['stu-1', 'stu-2'], ['stu-2', 'stu-1'])).toBe(false);
  });
});

describe('riskWords', () => {
  it('riskWords_level_isTheWordsWithoutTheSemaphore', () => {
    // GIVEN / WHEN / THEN
    expect(riskWords('YELLOW')).toBe('Riesgo medio');
  });

  it('riskWords_null_saysTheRiskIsNotComputed', () => {
    // GIVEN / WHEN / THEN
    expect(riskWords(null)).toBe(RISK_NOT_COMPUTED_WORDS);
  });

  it('riskWords_unknownLevel_saysTheRiskIsNotComputed', () => {
    // GIVEN / WHEN / THEN
    expect(riskWords('CRITICAL' as unknown as RiskLevel)).toBe(RISK_NOT_COMPUTED_WORDS);
  });
});

describe('activityText', () => {
  it('activityText_null_saysThereIsNoActivity', () => {
    // GIVEN / WHEN / THEN
    expect(activityText(null)).toBe(NO_ACTIVITY_LABEL);
  });

  it('activityText_unreadableInstant_isShownAsItArrivedInsteadOfThrowing', () => {
    // GIVEN: formatDate throws on a value it cannot turn into a date
    // WHEN / THEN
    expect(activityText('not-a-date')).toBe('not-a-date');
  });

  it('activityText_emptyString_saysThereIsNoActivity', () => {
    // GIVEN / WHEN / THEN
    expect(activityText('')).toBe(NO_ACTIVITY_LABEL);
  });

  it('activityText_instantWithMicroseconds_isFormatted', () => {
    // GIVEN: OffsetDateTime of the backend can carry six fractional digits
    // WHEN
    const text = activityText('2026-10-01T10:05:00.123456-03:00');

    // THEN
    expect(text).toMatch(/^\d{2}\/\d{2}\/\d{4} \d{2}:\d{2}$/);
  });

  it('activityText_instant_isDayMonthYearAndTime', () => {
    // GIVEN / WHEN
    const text = activityText('2026-10-01T10:05:00-03:00');

    // THEN: the exact hour depends on the time zone of the machine running the test
    expect(text).toMatch(/^\d{2}\/\d{2}\/\d{4} \d{2}:\d{2}$/);
  });

  it('activityText_usesTheRegionalFormatterSuppliedByThePage', () => {
    const formatter = {
      date: (): string => '03/10/2026',
      dateTime: (): string => '03/10/2026 07:00',
    };

    expect(activityText('2026-10-03T10:00:00Z', undefined, formatter)).toBe('03/10/2026 07:00');
  });
});

describe('toStudentRows', () => {
  it('toStudentRows_knownAccount_takesNameEmailAndLegajoFromTheDirectory', () => {
    // GIVEN
    const directory = identities([['stu-1', identity()]]);

    // WHEN
    const [row] = toStudentRows([student()], directory);

    // THEN
    expect(row.name).toBe('Ana Pérez');
    expect(row.email).toBe('usuario40@example.com');
    expect(row.legajo).toBe('100001');
    expect(row.hasAccount).toBe(true);
  });

  it('toStudentRows_accountWithPhoto_copiesTheAvatarUrlToTheRow', () => {
    // GIVEN
    const directory = identities([['stu-1', identity({ avatarUrl: 'https://storage/ana.png' })]]);

    // WHEN
    const [row] = toStudentRows([student()], directory);

    // THEN
    expect(row.avatarUrl).toBe('https://storage/ana.png');
  });

  it('toStudentRows_accountWithoutPhoto_leavesTheAvatarUrlOutOfTheRow', () => {
    // GIVEN
    const directory = identities([['stu-1', identity()]]);

    // WHEN
    const [row] = toStudentRows([student()], directory);

    // THEN
    expect('avatarUrl' in row).toBe(false);
  });

  it('toStudentRows_accountMissingFromTheDirectory_saysSoWithoutShowingTheId', () => {
    // GIVEN
    const directory = identities();

    // WHEN
    const [row] = toStudentRows([student({ studentId: 'ghost-9' })], directory);

    // THEN: the id tells a teacher nothing, so no text of the row carries it
    expect(row.name).toBe(UNKNOWN_STUDENT_NAME);
    expect(row.email).toBe('');
    expect(row.legajo).toBe(NO_LEGAJO_LABEL);
    expect(row.hasAccount).toBe(false);
  });

  it('toStudentRows_accountWithPrivateEmail_keepsTheNameAndLeavesTheEmailEmpty', () => {
    // GIVEN: users-service names the account but does not show its email nor its legajo
    const directory = identities([['stu-1', identity({ email: null, legajo: null })]]);

    // WHEN
    const [row] = toStudentRows([student()], directory);

    // THEN
    expect(row.name).toBe('Ana Pérez');
    expect(row.email).toBe('');
    expect(row.legajo).toBe(NO_LEGAJO_LABEL);
    expect(row.hasAccount).toBe(true);
  });

  it('toStudentRows_accountWithoutLegajo_showsADash', () => {
    // GIVEN
    const directory = identities([['stu-1', identity({ legajo: null })]]);

    // WHEN
    const [row] = toStudentRows([student()], directory);

    // THEN
    expect(row.legajo).toBe(NO_LEGAJO_LABEL);
  });

  it('toStudentRows_accountWithBlankName_saysTheAccountIsUnknown', () => {
    // GIVEN
    const directory = identities([['stu-1', identity({ name: '' })]]);

    // WHEN
    const [row] = toStudentRows([student()], directory);

    // THEN
    expect(row.name).toBe(UNKNOWN_STUDENT_NAME);
  });

  it('toStudentRows_accountWithSplitNames_listsLastNamesFirstAndSortsByLastThenFirstNames', () => {
    // GIVEN
    const directory = identities([['stu-1', namedIdentity('Ana María', 'Pérez Gómez')]]);

    // WHEN
    const [row] = toStudentRows([student()], directory);

    // THEN: the name of the cards and the detail keeps its order
    expect(row.name).toBe('Ana María Pérez Gómez');
    expect(row.listName).toBe('Pérez Gómez, Ana María');
    expect(row.sortName).toBe('Pérez Gómez Ana María');
  });

  it('toStudentRows_accountWithOnlyOneKindOfName_listsItWithoutASeparator', () => {
    // GIVEN
    const directory = identities([
      ['stu-1', namedIdentity('', 'Pérez')],
      ['stu-2', namedIdentity('Ana', '')],
    ]);

    // WHEN
    const rows = toStudentRows([student(), student({ studentId: 'stu-2' })], directory);

    // THEN
    expect(rows.map(row => row.listName)).toEqual(['Pérez', 'Ana']);
    expect(rows.map(row => row.sortName)).toEqual(['Pérez', 'Ana']);
  });

  it('toStudentRows_accountWithoutSplitNames_keepsTheJoinedNameForTheListAndTheSort', () => {
    // GIVEN: an identity that only has the joined name
    const directory = identities([['stu-1', identity()]]);

    // WHEN
    const [row] = toStudentRows([student()], directory);

    // THEN
    expect(row.listName).toBe('Ana Pérez');
    expect(row.sortName).toBe('Ana Pérez');
  });

  it('toStudentRows_unknownAccount_listsAndSortsByTheNotice', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student({ studentId: 'ghost-9' })], identities());

    // THEN
    expect(row.listName).toBe(UNKNOWN_STUDENT_NAME);
    expect(row.sortName).toBe(UNKNOWN_STUDENT_NAME);
  });

  it('toStudentRows_redStudent_hasTheRedBadgeBarAndTheReasons', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student()], identities());

    // THEN
    expect(row.riskWords).toBe('Riesgo alto');
    expect(row.riskTone).toBe('danger');
    expect(row.progressTone).toBe('danger');
    expect(row.factorList).toEqual(['Más del 60 % de desafíos reprobados', 'Se quedó sin vidas']);
  });

  it('toStudentRows_yellowStudent_hasTheGoldTone', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student({ riskLevel: 'YELLOW' })], identities());

    // THEN
    expect(row.riskTone).toBe('gold');
    expect(row.progressTone).toBe('gold');
  });

  it('toStudentRows_greenStudent_hasTheGreenTone', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student({ riskLevel: 'GREEN' })], identities());

    // THEN
    expect(row.riskTone).toBe('success');
    expect(row.progressTone).toBe('success');
  });

  it('toStudentRows_studentWithoutRisk_isNeutralAndSaysNotComputed', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows(
      [student({ riskLevel: null, previousRiskLevel: null, riskFactors: null })],
      identities(),
    );

    // THEN
    expect(row.riskTone).toBe('neutral');
    expect(row.progressTone).toBe('primary');
    expect(row.riskWords).toBe(RISK_NOT_COMPUTED_WORDS);
    expect(row.factorList).toEqual([]);
    expect(row.evolution.trend).toBe('UNKNOWN');
  });

  it('toStudentRows_riskThatGotWorse_saysFromWhereToWhere', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student()], identities());

    // THEN
    expect(row.evolution).toEqual({
      trend: 'WORSENED',
      words: 'Empeoró',
      symbol: '▼',
      from: 'Riesgo medio',
      to: 'Riesgo alto',
    });
  });

  it('toStudentRows_riskThatImproved_saysItImproved', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows(
      [student({ riskLevel: 'GREEN', previousRiskLevel: 'RED' })],
      identities(),
    );

    // THEN
    expect(row.evolution.words).toBe('Mejoró');
    expect(row.evolution.symbol).toBe('▲');
    expect(row.evolution.from).toBe('Riesgo alto');
    expect(row.evolution.to).toBe('Riesgo bajo');
  });

  it('toStudentRows_riskThatDidNotMove_saysItDidNotChangeAndKeepsTheReference', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student({ previousRiskLevel: 'RED' })], identities());

    // THEN
    expect(row.evolution.words).toBe('Sin cambios');
    expect(row.evolution.from).toBe('Riesgo alto');
    expect(row.evolution.to).toBe('Riesgo alto');
  });

  it('toStudentRows_riskComputedOnce_saysItIsTheFirstMeasurementWithoutAReference', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student({ previousRiskLevel: null })], identities());

    // THEN
    expect(row.evolution.words).toBe('Primera medición');
    expect(row.evolution.from).toBeNull();
    expect(row.evolution.to).toBe('Riesgo alto');
  });

  it('toStudentRows_riskComputedAt_isFormattedForTheDetail', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student()], identities());

    // THEN
    expect(row.computedAt).toMatch(/^\d{2}\/\d{2}\/\d{4} \d{2}:\d{2}$/);
  });

  it('toStudentRows_passedAndFailed_areSpelledOutWithTheirNoun', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student({ passed: 4, failed: 6 })], identities());

    // THEN
    expect(row.passedText).toBe('4 aprobados');
    expect(row.failedText).toBe('6 fallidos');
  });

  it('toStudentRows_oneOfEach_usesTheSingular', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows(
      [student({ attempts: 2, passed: 1, failed: 1, livesExhausted: 1 })],
      identities(),
    );

    // THEN
    expect(row.passedText).toBe('1 aprobado');
    expect(row.failedText).toBe('1 fallido');
    expect(row.livesExhaustedText).toBe('1 vez');
  });

  it('toStudentRows_noneOfEach_usesThePluralWithZero', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows(
      [student({ attempts: 0, passed: 0, failed: 0, livesExhausted: 0 })],
      identities(),
    );

    // THEN
    expect(row.passedText).toBe('0 aprobados');
    expect(row.failedText).toBe('0 fallidos');
    expect(row.livesExhaustedText).toBe('0 veces');
  });

  it('toStudentRows_challenges_keepsPassedAndAttemptsForTheBar', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student({ attempts: 18, passed: 14 })], identities());

    // THEN
    expect(row.passed).toBe(14);
    expect(row.attempts).toBe(18);
    expect(row.progressMax).toBe(18);
  });

  it('toStudentRows_studentWithoutAttempts_keepsABarMaximumOfOne', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student({ attempts: 0, passed: 0, failed: 0 })], identities());

    // THEN: a zero maximum would make the bar divide by zero
    expect(row.progressMax).toBe(1);
  });

  it('toStudentRows_gamification_omittedByBackend_leavesFieldsAsNullWithoutFabricating', () => {
    // GIVEN
    const [row] = toStudentRows([student({ passed: 4, livesExhausted: 2 })], identities());

    // THEN: never fabricate XP, level, lives or coins the backend omitted
    expect(row.level).toBeNull();
    expect(row.currentXp).toBeNull();
    expect(row.levelXp).toBeNull();
    expect(row.maxLives).toBeNull();
    expect(row.lives).toBeNull();
    expect(row.coins).toBeNull();
    expect(row.livesSource).toBeNull();
  });

  it('toStudentRows_gamification_doesNotDeriveOrDefault_whenLevelOrMaxLivesOmitted', () => {
    // GIVEN: currentXp provided without level/levelXp, and lives provided without maxLives
    const [row] = toStudentRows([student({ currentXp: 1500, lives: 3 })], identities());

    // THEN: no hardcoded curve derivation or default maxLives (PAR-09 and PAR-12 are configurable)
    expect(row.level).toBeNull();
    expect(row.currentXp).toBe(1500);
    expect(row.levelXp).toBeNull();
    expect(row.lives).toBe(3);
    expect(row.maxLives).toBeNull();
  });

  it('toStudentRows_gamification_preservesExplicitGamificationStats_whenProvided', () => {
    // GIVEN
    const [row] = toStudentRows(
      [
        student({
          level: 4,
          currentXp: 150,
          levelXp: 800,
          lives: 5,
          maxLives: 6,
          coins: 250,
        }),
      ],
      identities(),
    );

    // THEN
    expect(row.level).toBe(4);
    expect(row.currentXp).toBe(150);
    expect(row.levelXp).toBe(800);
    expect(row.maxLives).toBe(6);
    expect(row.lives).toBe(5);
    expect(row.coins).toBe(250);
    // The older per-student maximum is not the cohort config: it carries no source.
    expect(row.livesSource).toBeNull();
  });

  describe('lives of HU24 (current_lives of T08, lives_config of the cohort)', () => {
    const config = (overrides: Partial<LivesConfig> = {}): LivesConfig => ({
      initialLives: 3,
      maxLives: 5,
      source: 'COHORT',
      ...overrides,
    });

    it('toStudentRows_withBalanceAndCohortConfig_takesBoth', () => {
      // WHEN
      const [row] = toStudentRows(
        [student({ currentLives: 3 })],
        identities(),
        undefined,
        config(),
      );

      // THEN
      expect(row.lives).toBe(3);
      expect(row.maxLives).toBe(5);
      expect(row.livesSource).toBe('COHORT');
    });

    it('toStudentRows_balanceAboveTheMax_isNeverCut', () => {
      // WHEN: PAR-12 was lowered to 3 and the student kept 7 lives
      const [row] = toStudentRows(
        [student({ currentLives: 7 })],
        identities(),
        undefined,
        config({ maxLives: 3 }),
      );

      // THEN
      expect(row.lives).toBe(7);
      expect(row.maxLives).toBe(3);
    });

    it('toStudentRows_zeroLives_isABalanceNotAMissingOne', () => {
      // WHEN
      const [row] = toStudentRows(
        [student({ currentLives: 0 })],
        identities(),
        undefined,
        config(),
      );

      // THEN
      expect(row.lives).toBe(0);
    });

    it('toStudentRows_nullOrAbsentBalance_leavesLivesNull', () => {
      // WHEN
      const rows = toStudentRows(
        [student({ currentLives: null }), student({ studentId: 'stu-2' })],
        identities(),
        undefined,
        config(),
      );

      // THEN: the panel keeps showing the times the lives ran out, with no hearts made up
      expect(rows.map(row => row.lives)).toEqual([null, null]);
      expect(rows.map(row => row.maxLives)).toEqual([5, 5]);
      expect(rows[0].livesExhaustedText).toBe('2 veces');
    });

    it('toStudentRows_withoutTheCohortConfig_leavesMaxNullAndNoSource', () => {
      // WHEN: an older backend, without lives_config
      const [row] = toStudentRows([student({ currentLives: 3 })], identities());

      // THEN
      expect(row.lives).toBe(3);
      expect(row.maxLives).toBeNull();
      expect(row.livesSource).toBeNull();
    });

    it('toStudentRows_keepsTheSourceOfTheCohortConfig', () => {
      // WHEN
      const sources = (['COHORT', 'GLOBAL', 'FACTORY_DEFAULT'] as const).map(
        source =>
          toStudentRows(
            [student({ currentLives: 1 })],
            identities(),
            undefined,
            config({ source }),
          )[0].livesSource,
      );

      // THEN
      expect(sources).toEqual(['COHORT', 'GLOBAL', 'FACTORY_DEFAULT']);
    });

    it('toStudentRows_valuesThePanelCannotDraw_areIgnored', () => {
      // WHEN: a negative balance and a zero maximum
      const [row] = toStudentRows(
        [student({ currentLives: -1 })],
        identities(),
        undefined,
        config({ maxLives: 0 }),
      );

      // THEN
      expect(row.lives).toBeNull();
      expect(row.maxLives).toBeNull();
      expect(row.livesSource).toBeNull();
    });

    it('toStudentRows_newFieldsWinOverTheOlderPerStudentOnes', () => {
      // WHEN
      const [row] = toStudentRows(
        [student({ currentLives: 2, lives: 4, maxLives: 6 })],
        identities(),
        undefined,
        config({ maxLives: 3 }),
      );

      // THEN
      expect(row.lives).toBe(2);
      expect(row.maxLives).toBe(3);
    });

    it('toStudentRows_nullBalanceFromT08_doesNotFallBackToTheOlderField', () => {
      // WHEN: T08 sent no balance, next to an older per-student value
      const [withoutBalance, olderBackend] = toStudentRows(
        [student({ currentLives: null, lives: 4 }), student({ studentId: 'stu-2', lives: 4 })],
        identities(),
        undefined,
        config(),
      );

      // THEN: "no balance" is not mistaken for a missing field; only the latter uses the old one
      expect(withoutBalance.lives).toBeNull();
      expect(olderBackend.lives).toBe(4);
    });
  });

  describe('livesHeartsView', () => {
    const filled = (view: LivesHeartsView): number => view.hearts.filter(h => h.filled).length;

    it('livesHeartsView_belowTheMax_fillsTheBalanceAndEmptiesTheRest', () => {
      // WHEN
      const view = livesHeartsView(3, 5);

      // THEN
      expect(view.hearts.length).toBe(5);
      expect(filled(view)).toBe(3);
      expect(view.extra).toBe(0);
      expect(view.compact).toBe(false);
    });

    it('livesHeartsView_atTheMax_fillsEveryHeart', () => {
      // WHEN
      const view = livesHeartsView(5, 5);

      // THEN
      expect(filled(view)).toBe(5);
      expect(view.extra).toBe(0);
    });

    it('livesHeartsView_noLivesLeft_drawsEveryHeartEmpty', () => {
      // WHEN
      const view = livesHeartsView(0, 5);

      // THEN
      expect(view.hearts.length).toBe(5);
      expect(filled(view)).toBe(0);
    });

    it('livesHeartsView_aboveTheMax_drawsTheMaxFullAndCountsTheRest', () => {
      // WHEN
      const view = livesHeartsView(7, 5);

      // THEN
      expect(view.hearts.length).toBe(5);
      expect(filled(view)).toBe(5);
      expect(view.current).toBe(7);
      expect(view.extra).toBe(2);
    });

    it('livesHeartsView_aMaxTooLargeToDraw_isCompact', () => {
      // WHEN
      const view = livesHeartsView(4, MAX_DRAWN_HEARTS + 1);

      // THEN
      expect(view.compact).toBe(true);
      expect(view.hearts).toEqual([]);
      expect(view.max).toBe(MAX_DRAWN_HEARTS + 1);
    });
  });

  describe('livesSourceNoteKey', () => {
    it('livesSourceNoteKey_onlyForAMaxThatIsNotTheCohortOwn', () => {
      expect(livesSourceNoteKey('GLOBAL')).toBe('admin.teacherPanel.lives.sourceGlobal');
      expect(livesSourceNoteKey('FACTORY_DEFAULT')).toBe(
        'admin.teacherPanel.lives.sourceFactoryDefault',
      );
      expect(livesSourceNoteKey('COHORT')).toBeNull();
      expect(livesSourceNoteKey(null)).toBeNull();
      expect(livesSourceNoteKey(undefined)).toBeNull();
    });
  });

  it('buildHeartLives_returnsCorrectFilledArray_clampedWithinBounds', () => {
    // GIVEN / WHEN / THEN
    expect(buildHeartLives(0, 5)).toEqual([
      { filled: false },
      { filled: false },
      { filled: false },
      { filled: false },
      { filled: false },
    ]);
    expect(buildHeartLives(3, 5)).toEqual([
      { filled: true },
      { filled: true },
      { filled: true },
      { filled: false },
      { filled: false },
    ]);
    expect(buildHeartLives(5, 5)).toEqual([
      { filled: true },
      { filled: true },
      { filled: true },
      { filled: true },
      { filled: true },
    ]);
  });

  it('toStudentRows_severalStudents_keepsTheGivenOrder', () => {
    // GIVEN
    const students = [student({ studentId: 'b' }), student({ studentId: 'a' })];

    // WHEN
    const rows = toStudentRows(students, identities());

    // THEN: the caller decides the order (most urgent first), the mapping does not reorder
    expect(rows.map(row => row.studentId)).toEqual(['b', 'a']);
  });

  it('toStudentRows_noStudents_returnsNoRows', () => {
    // GIVEN / WHEN / THEN
    expect(toStudentRows([], identities())).toEqual([]);
  });

  it('toStudentRows_levelTheScreenDoesNotKnow_isNeutralInsteadOfBreaking', () => {
    // GIVEN: a level a newer backend could add
    const unknown = student({ riskLevel: 'ORANGE' as unknown as RiskLevel });

    // WHEN
    const [row] = toStudentRows([unknown], identities());

    // THEN
    expect(row.riskWords).toBe(RISK_NOT_COMPUTED_WORDS);
    expect(row.riskTone).toBe('neutral');
    expect(row.progressTone).toBe('primary');
  });

  // Known gap (HU12, follow-up task pending): `severityOf` gives -1 to a level the screen does not know, so that
  // student sorts before the RED ones and can count as "Mejoró" or "Empeoró". Left pending
  // instead of pinning today's order and evolution.
  it.todo(
    'sortStudentsByUrgency_levelTheScreenDoesNotKnow_isNotOrderedBeforeTheRedOnes (HU12, follow-up task pending)',
  );
  it.todo(
    'toStudentRows_levelTheScreenDoesNotKnow_countsNeitherAsImprovedNorAsWorsened (HU12, follow-up task pending)',
  );

  it('toStudentRows_riskLostAfterAPreviousOne_hasNoReferenceAndSaysNotComputed', () => {
    // GIVEN: there was a level before, but there is none now
    const lost = student({ riskLevel: null, previousRiskLevel: 'RED' });

    // WHEN
    const [row] = toStudentRows([lost], identities());

    // THEN: without a current level nothing can be compared
    expect(row.evolution).toEqual({
      trend: 'UNKNOWN',
      words: 'Primera medición',
      symbol: '•',
      from: null,
      to: RISK_NOT_COMPUTED_WORDS,
    });
  });

  it('toStudentRows_eachTrend_hasItsOwnSymbol', () => {
    // GIVEN
    const students = [
      student({ riskLevel: 'RED', previousRiskLevel: 'GREEN' }),
      student({ riskLevel: 'GREEN', previousRiskLevel: 'RED' }),
      student({ riskLevel: 'YELLOW', previousRiskLevel: 'YELLOW' }),
      student({ riskLevel: 'YELLOW', previousRiskLevel: null }),
    ];

    // WHEN
    const rows = toStudentRows(students, identities());

    // THEN
    expect(rows.map(row => `${row.evolution.symbol} ${row.evolution.trend}`)).toEqual([
      '▼ WORSENED',
      '▲ IMPROVED',
      '= SAME',
      '• UNKNOWN',
    ]);
  });

  it('toStudentRows_neverActed_saysThereIsNoActivity', () => {
    // GIVEN / WHEN
    const [row] = toStudentRows([student({ lastActivityAt: null })], identities());

    // THEN
    expect(row.lastActivity).toBe(NO_ACTIVITY_LABEL);
  });

  it('toStudentRows_accountWithBlankName_stillCountsAsAKnownAccount', () => {
    // GIVEN
    const directory = identities([['stu-1', identity({ name: '' })]]);

    // WHEN
    const [row] = toStudentRows([student()], directory);

    // THEN: the email is real, so the detail must not fall back to the internal id
    expect(row.hasAccount).toBe(true);
    expect(row.email).toBe('usuario40@example.com');
  });
});

describe('riskFilterItems', () => {
  const students = [
    student({ studentId: 'a', riskLevel: 'RED' }),
    student({ studentId: 'b', riskLevel: 'RED' }),
    ...Array.from({ length: 5 }, (_, index) =>
      student({ studentId: `g${index}`, riskLevel: 'GREEN' }),
    ),
    student({ studentId: 'n', riskLevel: null }),
  ];

  it('riskFilterItems_students_listsEveryoneFirstThenTheLevelsBySeverity', () => {
    // GIVEN / WHEN
    const items = riskFilterItems(students);

    // THEN
    expect(items.map(item => item.id)).toEqual(['ALL', 'RED', 'YELLOW', 'GREEN']);
  });

  it('riskFilterItems_students_countsTheGivenStudentsAtEachLevel', () => {
    // GIVEN / WHEN
    const items = riskFilterItems(students);

    // THEN: a level nobody is in counts as zero, and a student without risk is only in "all"
    expect(items.map(item => item.label)).toEqual([
      'Todos (8)',
      'Riesgo alto (2)',
      'Riesgo medio (0)',
      'Riesgo bajo (5)',
    ]);
  });

  it('riskFilterItems_onlyTheStudentsAnotherFilterLetsThrough_countsOnlyThose', () => {
    // GIVEN: the evolution filter already left two students
    const left = students.slice(0, 2);

    // WHEN
    const items = riskFilterItems(left);

    // THEN: the menu matches what the table would show if the item were picked
    expect(items.map(item => item.label)).toEqual([
      'Todos (2)',
      'Riesgo alto (2)',
      'Riesgo medio (0)',
      'Riesgo bajo (0)',
    ]);
  });

  it('riskFilterItems_noStudents_countsEverythingAsZero', () => {
    // GIVEN / WHEN
    const items = riskFilterItems([]);

    // THEN
    expect(items.map(item => item.label)[0]).toBe('Todos (0)');
  });

  it('riskFilterItems_studentWithoutRisk_countsUnderEveryoneAndUnderNoLevel', () => {
    // GIVEN
    const withoutRisk = [student({ riskLevel: 'RED' }), student({ riskLevel: null })];

    // WHEN
    const labels = riskFilterItems(withoutRisk).map(item => item.label);

    // THEN
    expect(labels).toEqual(['Todos (2)', 'Riesgo alto (1)', 'Riesgo medio (0)', 'Riesgo bajo (0)']);
  });

  it('riskAndTrendFilterItems_everyId_isReadBackAsTheSameFilter', () => {
    // GIVEN: the page turns the id of the chosen item back into a filter
    const riskIds = riskFilterItems([]).map(item => item.id);
    const trendIds = trendFilterItems([]).map(item => item.id);

    // WHEN
    const riskFilters = riskIds.map(id => toRiskFilter(id));
    const trendFilters = trendIds.map(id => toTrendFilter(id));

    // THEN
    expect(riskFilters).toEqual(['ALL', 'RED', 'YELLOW', 'GREEN']);
    expect(trendFilters).toEqual(['ALL', 'WORSENED', 'IMPROVED', 'SAME', 'UNKNOWN']);
  });
});

describe('the text that reaches cells and menus', () => {
  const SEMAPHORE_EMOJI = /[🔴🟡🟢⚪]/u;

  it('semaphoreText_tableStatusMenuAndEvolution_isWordsOnlySoAScreenReaderDoesNotSayCircle', () => {
    // GIVEN: GenericTable and GenericDropdown only take text, where an emoji cannot be hidden
    const [row] = toStudentRows([student()], identities());
    const [tableRow] = toTableRows([row]);
    const menu = riskFilterItems([student()]).map(item => item.label);

    // WHEN
    const texts = [
      String(tableRow['statusText']),
      row.evolution.from ?? '',
      row.evolution.to,
      ...menu,
    ];

    // THEN
    for (const text of texts) {
      expect(SEMAPHORE_EMOJI.test(text)).toBe(false);
    }
  });
});

describe('toTableRows', () => {
  const rowOf = (overrides: Partial<StudentActivitySummary> = {}): StudentRowView[] =>
    toStudentRows([student(overrides)], identities([['stu-1', identity()]]));

  it('toTableRows_student_hasOneTextCellPerColumnPlusTheId', () => {
    // GIVEN / WHEN
    const [row] = toTableRows(rowOf());

    // THEN
    expect(Object.keys(row)).toEqual([
      'id',
      'legajo',
      'legajoText',
      'student',
      'studentText',
      'email',
      'challenges',
      'challengesText',
      'passed',
      'failed',
      'status',
      'statusText',
      'gamification',
      'gamificationText',
    ]);
    expect(row['id']).toBe('stu-1');
  });

  it('toTableRows_withCourseNames_keysTheRowByCourseAndSaysItsCourse', () => {
    // GIVEN / WHEN
    const [row] = toTableRows(rowOf({ courseId: 'C-2' }), courseId => `Curso ${courseId}`);

    // THEN
    expect(row['id']).toBe(platformRowKey('C-2', 'stu-1'));
    expect(row['course']).toBe('Curso C-2');
  });

  it('toTableRows_withoutCourseNames_hasNoCourseCell', () => {
    // GIVEN / WHEN
    const [row] = toTableRows(rowOf());

    // THEN
    expect(row['course']).toBeUndefined();
  });

  it('toTableRows_student_keepsEmailForSortingAlongsideTheStudentCell', () => {
    // GIVEN
    const rows = toStudentRows([student()], identities([['stu-1', namedIdentity('Ana', 'Pérez')]]));

    // WHEN
    const [row] = toTableRows(rows);

    // THEN: the words go in `<key>Text`, the cell of the column holds what it sorts by
    expect(row['studentText']).toBe('Pérez, Ana');
    expect(row['student']).toBe('Pérez Ana');
    expect(row['email']).toBe('usuario40@example.com');
    expect(row['legajoText']).toBe('100001');
    expect(row['legajo']).toBe(100001);
  });

  it('toTableRows_student_saysHowManyChallengesWerePassedAndFailed', () => {
    // GIVEN / WHEN
    const [row] = toTableRows(rowOf({ attempts: 10, passed: 4, failed: 6 }));

    // THEN
    expect(row['challengesText']).toBe('4/10 · 4 aprobados · 6 fallidos');
    expect(row['challenges']).toBe(10);
  });

  it('toTableRows_student_leavesEvolutionAndLastActivityToTheDetail', () => {
    // GIVEN / WHEN
    const [row] = toTableRows(rowOf());

    // THEN
    expect(row['evolution']).toBeUndefined();
    expect(row['lastActivity']).toBeUndefined();
  });

  it('toTableRows_student_includesGamificationSummaryInRow', () => {
    // GIVEN / WHEN
    const [row] = toTableRows(
      rowOf({
        level: 1,
        currentXp: 400,
        levelXp: 500,
        lives: 3,
        maxLives: 5,
        coins: 100,
      }),
    );

    // THEN
    expect(row['gamificationText']).toBe('Nivel 1 · 400/500 XP · 3/5 vidas · 100 monedas');
  });

  it('toTableRows_student_whenGamificationNull_showsEmDash', () => {
    // GIVEN / WHEN
    const [row] = toTableRows(
      rowOf({
        level: null,
        currentXp: null,
        levelXp: null,
        lives: null,
        maxLives: null,
        coins: null,
      }),
    );

    // THEN
    expect(row['gamificationText']).toBe('—');
    expect(row['gamification']).toBe(-1);
  });

  it('toTableRows_student_whenGamificationPartiallyProvided_omitsNullSegments', () => {
    // GIVEN: only level is present, XP/lives/coins are omitted
    const [levelOnly] = toTableRows(
      rowOf({
        level: 2,
        currentXp: null,
        levelXp: null,
        lives: null,
        maxLives: null,
        coins: null,
      }),
    );
    // GIVEN: lives is present without maxLives, coins is present
    const [partialLivesAndCoins] = toTableRows(
      rowOf({
        level: null,
        currentXp: 150,
        levelXp: null,
        lives: 3,
        maxLives: null,
        coins: 40,
      }),
    );

    // THEN: never prints literal "null"
    expect(levelOnly['gamificationText']).toBe('Nivel 2');
    expect(partialLivesAndCoins['gamificationText']).toBe('40 monedas');
  });

  it('toStudentRows_andBuildStudentTableColumns_withEnglishI18n_localizesTextsAndHeaders', () => {
    // GIVEN: 1 challenge passed in 3 attempts (1 passed attempt, 2 failed attempts)
    const fakeEn = new FakeI18nPort({
      'admin.teacherPanel.passedSingle': '1 passed',
      'admin.teacherPanel.passedPlural': '{{ count }} passed',
      'admin.teacherPanel.failedSingle': '1 failed',
      'admin.teacherPanel.failedPlural': '{{ count }} failed',
      'admin.teacherPanel.livesExhaustedSingle': '1 time',
      'admin.teacherPanel.livesExhaustedPlural': '{{ count }} times',
      'admin.teacherPanel.columns.legajo': 'File ID',
      'admin.teacherPanel.columns.student': 'Student',
      'admin.teacherPanel.columns.email': 'Email',
      'admin.teacherPanel.columns.challenges': 'Attempts',
      'admin.teacherPanel.columns.passed': 'Passed',
      'admin.teacherPanel.columns.failed': 'Failed',
      'admin.teacherPanel.columns.status': 'Academic status',
      'admin.teacherPanel.columns.gamification': 'Gamification',
    });

    // WHEN
    const [row] = toStudentRows(
      [student({ attempts: 3, passed: 1, failed: 2, challenges_passed: 1, livesExhausted: 2 })],
      identities([['stu-1', identity()]]),
      fakeEn,
    );
    const columns = buildStudentTableColumns(fakeEn);
    const [tableRow] = toTableRows([row]);

    // THEN
    expect(row.passedText).toBe('1 passed');
    expect(row.failedText).toBe('2 failed');
    expect(row.livesExhaustedText).toBe('2 times');
    expect(tableRow['challengesText']).toBe('1/3 · 1 passed · 2 failed');
    expect(columns.map(col => col.header)).toEqual([
      'File ID',
      'Student',
      'Attempts',
      'Passed',
      'Failed',
      'Academic status',
      'Gamification',
    ]);
  });

  it('buildStudentTableColumns_withoutAccountData_leavesOutTheFileIdColumn', () => {
    // GIVEN: the users directory keeps the file id and the email from a PROFESSOR
    const fakeEn = new FakeI18nPort({
      'admin.teacherPanel.columns.legajo': 'File ID',
      'admin.teacherPanel.columns.student': 'Student',
      'admin.teacherPanel.columns.email': 'Email',
      'admin.teacherPanel.columns.challenges': 'Attempts',
      'admin.teacherPanel.columns.passed': 'Passed',
      'admin.teacherPanel.columns.failed': 'Failed',
      'admin.teacherPanel.columns.status': 'Academic status',
      'admin.teacherPanel.columns.gamification': 'Gamification',
    });

    // WHEN
    const columns = buildStudentTableColumns(fakeEn, false, false);

    // THEN
    expect(columns.map(column => column.header)).toEqual([
      'Student',
      'Attempts',
      'Passed',
      'Failed',
      'Academic status',
      'Gamification',
    ]);
  });

  it('buildStudentTableColumns_withoutAccountDataAndWithCourse_keepsTheCourseAfterTheStudent', () => {
    // GIVEN / WHEN
    const columns = buildStudentTableColumns(undefined, true, false);

    // THEN
    expect(columns.map(column => column.key)).toEqual([
      'student',
      'course',
      'challenges',
      'passed',
      'failed',
      'status',
      'gamification',
    ]);
  });

  it('buildStudentTableColumns_dictionaryWithoutOptionalKeys_keepsAvailableHeaders', () => {
    // GIVEN: a dictionary that has the other headers but not the email one
    const partial = new FakeI18nPort({
      'admin.teacherPanel.columns.legajo': 'File ID',
      'admin.teacherPanel.columns.student': 'Student',
      'admin.teacherPanel.columns.challenges': 'Attempts',
      'admin.teacherPanel.columns.passed': 'Passed',
      'admin.teacherPanel.columns.failed': 'Failed',
      'admin.teacherPanel.columns.status': 'Academic status',
      'admin.teacherPanel.columns.gamification': 'Gamification',
    });

    // WHEN
    const columns = buildStudentTableColumns(partial);

    // THEN
    expect(columns.map(column => column.header)).toEqual([
      'File ID',
      'Student',
      'Attempts',
      'Passed',
      'Failed',
      'Academic status',
      'Gamification',
    ]);
  });

  it('buildStudentTableColumns_withLegajo_keepsTheFileIdColumnFirst', () => {
    // GIVEN / WHEN
    const columns = buildStudentTableColumns(undefined, false, true);

    // THEN
    expect(columns.map(column => column.key)).toEqual([
      'legajo',
      'student',
      'challenges',
      'passed',
      'failed',
      'status',
      'gamification',
    ]);
  });

  it('toTableRows_studentWithReasons_showsOnlyTheRiskInTheStatus', () => {
    // GIVEN / WHEN
    const [row] = toTableRows(rowOf());

    // THEN
    expect(row['statusText']).toBe('Riesgo alto');
  });

  it('toTableRows_noRows_returnsNoRows', () => {
    // GIVEN / WHEN / THEN
    expect(toTableRows([])).toEqual([]);
  });

  it('studentTableActions_oneDetailAction_withTheIdThePageListensFor', () => {
    // GIVEN / WHEN / THEN
    expect(STUDENT_TABLE_ACTIONS).toEqual([{ id: DETAIL_ACTION, label: 'Detalle' }]);
  });

  it('buildStudentTableActions_withoutPermissionToNotify_offersOnlyTheDetail', () => {
    // GIVEN / WHEN / THEN
    expect(buildStudentTableActions().map(action => action.id)).toEqual([DETAIL_ACTION]);
  });

  it('buildStudentTableActions_withPermissionToNotify_addsTheReminderAfterTheDetail', () => {
    // GIVEN / WHEN
    const actions = buildStudentTableActions(undefined, true);

    // THEN
    expect(actions.map(action => action.id)).toEqual([DETAIL_ACTION, REMIND_ACTION]);
    expect(actions[1].label).toBe('Enviar recordatorio');
  });

  it('buildStudentTableColumns_attempts_areThreeColumnsEachWithItsHelp', () => {
    // GIVEN: the dictionary names the three counts and explains each one
    const i18n = spanishI18n();

    // WHEN
    const columns = buildStudentTableColumns(i18n);
    const attempts = columns.filter(column =>
      ['challenges', 'passed', 'failed'].includes(column.key),
    );

    // THEN: all the attempts, the passed ones and the failed ones are never one mixed column
    expect(attempts.map(column => column.header)).toEqual(['Intentos', 'Aprobados', 'Reprobados']);
    expect(attempts.map(column => column.help)).toEqual([
      'Veces que el alumno intentó resolver un desafío, haya aprobado o no.',
      'Intentos que el alumno aprobó, sobre el total de sus intentos.',
      'Intentos que el alumno no aprobó. Cuenta intentos, no desafíos.',
    ]);
  });

  it('buildStudentTableColumns_withoutGamificationData_leavesOutTheGamificationColumn', () => {
    // GIVEN / WHEN
    const without = buildStudentTableColumns(undefined, false, true, false);
    const withIt = buildStudentTableColumns(undefined, false, true, true);

    // THEN
    expect(without.map(column => column.key)).not.toContain('gamification');
    expect(withIt.map(column => column.key)).toContain('gamification');
  });

  it('toTableRows_attempts_carryWhatEachCellShowsToSortBy', () => {
    // GIVEN / WHEN
    const [row] = toTableRows(
      toStudentRows([student({ attempts: 10, passed: 4, failed: 6 })], identities([])),
    );

    // THEN: the attempts and the failed ones are counts; the passed cell is a share (40 %)
    expect(row['challenges']).toBe(10);
    expect(row['passed']).toBe(40);
    expect(row['failed']).toBe(6);
  });

  it('toTableRows_passedShares_sortAsTheirPercentagesAndNotAsTheirCounts', () => {
    // GIVEN: 10 of 30 (33 %), 2 of 2 (100 %) and a student without attempts (0 %)
    const rows = toTableRows(
      toStudentRows(
        [
          student({ studentId: 'many', attempts: 30, passed: 10, failed: 20 }),
          student({ studentId: 'all', attempts: 2, passed: 2, failed: 0 }),
          student({ studentId: 'none', attempts: 0, passed: 0, failed: 0 }),
        ],
        identities([]),
      ),
    );

    // WHEN: as the kit table orders a numeric column, from high to low
    const order = [...rows]
      .sort((a, b) => Number(b['passed']) - Number(a['passed']))
      .map(row => row['id']);

    // THEN
    expect(order).toEqual(['all', 'many', 'none']);
    expect(Number(rows[0]['passed'])).toBeCloseTo(33.33, 2);
    expect(rows.slice(1).map(row => row['passed'])).toEqual([100, 0]);
  });

  it('hasGamificationData_backendSendsNoGamification_isFalse', () => {
    // GIVEN: the DTO of today: no level, no XP, no coins and no lives
    const students = [student({ studentId: 'a' }), student({ studentId: 'b' })];

    // WHEN / THEN: nothing is invented, so the column has nothing to show
    expect(hasGamificationData(students)).toBe(false);
    expect(hasGamificationData([])).toBe(false);
  });

  it('hasGamificationData_anyStudentWithLevelCoinsOrDrawableLives_isTrue', () => {
    // GIVEN / WHEN / THEN: one student with data is enough to keep the column
    expect(hasGamificationData([student(), student({ studentId: 'b', level: 3 })])).toBe(true);
    expect(hasGamificationData([student({ coins: 0 })])).toBe(true);
    expect(
      hasGamificationData([student({ currentLives: 2 })], {
        initialLives: 3,
        maxLives: 5,
        source: 'COHORT',
      }),
    ).toBe(true);
  });

  it('hasGamificationData_xpWithoutALevel_doesNotKeepTheColumn', () => {
    // GIVEN: XP is only drawn next to a level, so on its own the cell would still be a dash
    const students = [student({ currentXp: 120, levelXp: 300 })];

    // WHEN / THEN
    expect(hasGamificationData(students)).toBe(false);
    expect(hasGamificationData([student({ currentXp: 120, levelXp: 300, level: 2 })])).toBe(true);
  });

  it('hasGamificationData_livesWithoutAMaximumToDrawThemAgainst_isFalse', () => {
    // GIVEN: a balance of lives but no PAR-12 maximum: the cell could not draw the hearts
    const students = [student({ currentLives: 2 })];

    // WHEN / THEN
    expect(hasGamificationData(students)).toBe(false);
    expect(hasGamificationData(students, null)).toBe(false);
  });

  it('studentTableColumns_everyDataColumn_isSortable', () => {
    // GIVEN / WHEN
    const localized = buildStudentTableColumns(
      new FakeI18nPort({ 'admin.teacherPanel.columns.challenges': 'Attempts' }),
      true,
    );
    const plain = buildStudentTableColumns(undefined, true);

    // THEN
    expect(STUDENT_TABLE_COLUMNS.every(column => column.sortable === true)).toBe(true);
    expect(
      buildStudentTableColumns(undefined, false, true).map(column => column.key),
    ).not.toContain('email');
    expect(plain.map(column => column.key)).toContain('course');
    expect(plain.every(column => column.sortable === true)).toBe(true);
    expect(localized.every(column => column.sortable === true)).toBe(true);
  });

  describe('what each column sorts by', () => {
    /** The value a column sorts by, row after row, in the order the rows were given. */
    const sortValues = (rows: Record<string, unknown>[], key: string): unknown[] =>
      rows.map(row => row[key]);

    const rowsOf = (...students: Partial<StudentActivitySummary>[]): Record<string, unknown>[] =>
      toTableRows(
        toStudentRows(
          students.map(overrides => student(overrides)),
          identities(),
        ),
      );

    it('status_byRisk_holdsTheSeverityPositionAndPutsNotComputedLast', () => {
      // GIVEN
      const rows = rowsOf(
        { studentId: 'green', riskLevel: 'GREEN' },
        { studentId: 'none', riskLevel: null },
        { studentId: 'red', riskLevel: 'RED' },
        { studentId: 'yellow', riskLevel: 'YELLOW' },
      );

      // WHEN / THEN: the kit orders these numbers, red first and not computed last
      expect(sortValues(rows, 'status')).toEqual([2, 3, 0, 1]);
      expect(sortValues(rows, 'statusText')).toEqual([
        'Riesgo bajo',
        'Sin calcular',
        'Riesgo alto',
        'Riesgo medio',
      ]);
    });

    it('status_sameRisk_holdsTheSameValueSoTheKitKeepsTheUrgencyOrderOfTheRows', () => {
      // GIVEN
      const rows = rowsOf(
        { studentId: 'first', riskLevel: 'RED' },
        { studentId: 'second', riskLevel: 'RED' },
      );

      // WHEN / THEN: equal values, and the kit sort is stable, in both directions
      expect(sortValues(rows, 'status')).toEqual([0, 0]);
      expect(rows.map(row => row['id'])).toEqual(['first', 'second']);
    });

    it('challenges_byAttempts_holdsTheNumberNotTheText', () => {
      // GIVEN: as text "9" would come after "10"
      const rows = rowsOf(
        { studentId: 'ten', attempts: 10 },
        { studentId: 'nine', attempts: 9 },
        { studentId: 'zero', attempts: 0 },
      );

      // WHEN / THEN
      expect(sortValues(rows, 'challenges')).toEqual([10, 9, 0]);
    });

    it('gamification_byLevelAndThenByProgressInTheLevel_holdsLevelPlusProgress', () => {
      // GIVEN
      const rows = rowsOf(
        { studentId: 'l2', level: 2, currentXp: 10, levelXp: 100 },
        { studentId: 'l1-late', level: 1, currentXp: 90, levelXp: 100 },
        { studentId: 'l1-early', level: 1, currentXp: 10, levelXp: 100 },
        { studentId: 'none', level: null },
      );

      // WHEN
      const values: number[] = sortValues(rows, 'gamification').map(value =>
        Number(Number(value).toFixed(3)),
      );

      // THEN: level 2 above any progress of level 1, and no level below everyone
      expect(values).toEqual([2.1, 1.9, 1.1, -1]);
    });

    it('gamificationRank_edgeValues_neverReachTheNextLevelAndNeverFail', () => {
      // GIVEN / WHEN / THEN
      expect(gamificationRank({ level: null, currentXp: 5, levelXp: 10 })).toBe(-1);
      expect(gamificationRank({ level: 3, currentXp: null, levelXp: null })).toBe(3);
      expect(gamificationRank({ level: 3, currentXp: 5, levelXp: 0 })).toBe(3);
      expect(gamificationRank({ level: 3, currentXp: 50, levelXp: 10 })).toBeLessThan(4);
      expect(gamificationRank({ level: 3, currentXp: -5, levelXp: 10 })).toBe(3);
    });

    it('gamificationRank_nonFiniteNumbers_neverReturnNaN', () => {
      // GIVEN / WHEN / THEN: a backend that sends something that is not a number
      expect(gamificationRank({ level: Number.NaN, currentXp: 5, levelXp: 10 })).toBe(-1);
      expect(gamificationRank({ level: Number.POSITIVE_INFINITY, currentXp: 5, levelXp: 10 })).toBe(
        -1,
      );
      expect(gamificationRank({ level: 3, currentXp: Number.NaN, levelXp: 10 })).toBe(3);
      expect(gamificationRank({ level: 3, currentXp: 5, levelXp: Number.NaN })).toBe(3);
      expect(gamificationRank({ level: 3, currentXp: 5, levelXp: Number.POSITIVE_INFINITY })).toBe(
        3,
      );
    });

    it('student_byLastNamesAndThenFirstNames_holdsThemInThatOrder', () => {
      // GIVEN: two Pérez whose first names decide, and a Díaz who is named first alphabetically
      const rows = toTableRows(
        toStudentRows(
          [
            student({ studentId: 'ana-perez' }),
            student({ studentId: 'zoe-diaz' }),
            student({ studentId: 'beto-perez' }),
          ],
          identities([
            ['ana-perez', namedIdentity('Ana', 'Pérez')],
            ['zoe-diaz', namedIdentity('Zoe', 'Díaz')],
            ['beto-perez', namedIdentity('Beto', 'Pérez')],
          ]),
        ),
      );

      // WHEN / THEN: the kit orders these texts, not the "Name Surname" the cards show
      expect(sortValues(rows, 'student')).toEqual(['Pérez Ana', 'Díaz Zoe', 'Pérez Beto']);
      expect(sortValues(rows, 'studentText')).toEqual(['Pérez, Ana', 'Díaz, Zoe', 'Pérez, Beto']);
    });

    it('email_byEmail_holdsTheEmailAndAnEmptyTextWhenItIsPrivate', () => {
      // GIVEN
      const rows = toTableRows(
        toStudentRows(
          [student({ studentId: 'stu-1' }), student({ studentId: 'stu-2' })],
          identities([
            ['stu-1', identity({ email: 'usuario42@example.com' })],
            ['stu-2', identity({ email: null })],
          ]),
        ),
      );

      // WHEN / THEN: the kit shows an empty cell as a muted dash by itself
      expect(sortValues(rows, 'email')).toEqual(['usuario42@example.com', '']);
    });

    it('legajo_onlyDigits_holdsANumberSoTheKitSortsItNumerically', () => {
      // GIVEN: as text "99999" would come after "100000"
      const rows = toTableRows(
        toStudentRows(
          [
            student({ studentId: 'long' }),
            student({ studentId: 'short' }),
            student({ studentId: 'text' }),
            student({ studentId: 'none' }),
          ],
          identities([
            ['long', identity({ legajo: '100000' })],
            ['short', identity({ legajo: '99999' })],
            ['text', identity({ legajo: 'L-1234' })],
            ['none', identity({ legajo: null })],
          ]),
        ),
      );

      // WHEN / THEN: numbers for digits only, text otherwise, empty without a legajo
      expect(sortValues(rows, 'legajo')).toEqual([100000, 99999, 'L-1234', '']);
      expect(sortValues(rows, 'legajoText')).toEqual([
        '100000',
        '99999',
        'L-1234',
        NO_LEGAJO_LABEL,
      ]);
    });

    it('legajoSortValue_edgeValues_keepsWhatDoesNotFitANumberAsText', () => {
      // GIVEN / WHEN / THEN: leading zeros are only kept in the words
      expect(legajoSortValue('007')).toBe(7);
      expect(legajoSortValue('0')).toBe(0);
      // more digits than a number holds exactly: sorted as text instead of losing digits
      expect(legajoSortValue('123456789012345')).toBe(123456789012345);
      expect(legajoSortValue('1234567890123456')).toBe('1234567890123456');
      // anything with a character that is not a digit
      expect(legajoSortValue('12 34')).toBe('12 34');
      expect(legajoSortValue('-5')).toBe('-5');
      expect(legajoSortValue('1.5')).toBe('1.5');
      expect(legajoSortValue('')).toBe('');
    });

    it('toTableRows_withCourseNames_theCourseCellHoldsTheNameItSortsBy', () => {
      // GIVEN
      const rows = toTableRows(
        toStudentRows(
          [
            student({ studentId: 'a', courseId: 'C-2' }),
            student({ studentId: 'b', courseId: 'C-1' }),
          ],
          identities(),
        ),
        courseId => `Curso ${courseId}`,
      );

      // WHEN / THEN
      expect(rows.map(row => row['course'])).toEqual(['Curso C-2', 'Curso C-1']);
    });

    it('toTableRows_default_keepsTheOrderOfTheRowsGiven', () => {
      // GIVEN: already in urgency order by the page
      const rows = rowsOf(
        { studentId: 'z', riskLevel: 'RED' },
        { studentId: 'a', riskLevel: 'GREEN' },
      );

      // WHEN / THEN: with no header clicked the kit table shows them as they come
      expect(rows.map(row => String(row['id']))).toEqual(['z', 'a']);
    });
  });

  it('toTableRows_unknownAccount_showsTheNoticeAndADashForTheLegajo_neverTheId', () => {
    // GIVEN
    const rows = toStudentRows([student({ studentId: 'stu-9' })], identities());

    // WHEN
    const [row] = toTableRows(rows);

    // THEN: the id is an internal code that tells a teacher nothing
    expect(row['studentText']).toBe(UNKNOWN_STUDENT_NAME);
    expect(row['legajoText']).toBe(NO_LEGAJO_LABEL);
    expect(row['email']).toBe('');
    expect(JSON.stringify({ ...row, id: undefined })).not.toContain('stu-9');
  });

  it('toTableRows_accountWithPrivateEmail_showsTheNameAlone', () => {
    // GIVEN: users-service names the account but does not show its email
    const rows = toStudentRows([student()], identities([['stu-1', identity({ email: null })]]));

    // WHEN
    const [row] = toTableRows(rows);

    // THEN
    expect(row['studentText']).toBe('Ana Pérez');
    expect(row['email']).toBe('');
  });

  it('toTableRows_studentWithoutAttempts_showsZeroOverZero', () => {
    // GIVEN
    const rows = toStudentRows([student({ attempts: 0, passed: 0, failed: 0 })], identities());

    // WHEN
    const [row] = toTableRows(rows);

    // THEN: the bar maximum of one is for the bar only, the text keeps the real attempts
    expect(row['challengesText']).toBe('0/0 · 0 aprobados · 0 fallidos');
    expect(row['challenges']).toBe(0);
  });
});

describe('countedText', () => {
  it('countedText_one_isSingular', () => {
    // GIVEN / WHEN / THEN
    expect(countedText(1, 'vez', 'veces')).toBe('1 vez');
  });

  it('countedText_otherNumbers_arePlural', () => {
    // GIVEN / WHEN / THEN
    expect(countedText(0, 'vez', 'veces')).toBe('0 veces');
    expect(countedText(3, 'vez', 'veces')).toBe('3 veces');
  });
});

describe('trendFilterItems', () => {
  const students = [
    student({ studentId: 'a', riskLevel: 'RED', previousRiskLevel: 'GREEN' }),
    student({ studentId: 'b', riskLevel: 'RED', previousRiskLevel: 'YELLOW' }),
    student({ studentId: 'c', riskLevel: 'GREEN', previousRiskLevel: 'RED' }),
    student({ studentId: 'd', riskLevel: 'GREEN', previousRiskLevel: 'GREEN' }),
    student({ studentId: 'e', riskLevel: 'GREEN', previousRiskLevel: null }),
  ];

  it('trendFilterItems_students_listsEveryoneFirstThenEachWayARiskCanMove', () => {
    // GIVEN / WHEN
    const items = trendFilterItems(students);

    // THEN
    expect(items.map(item => item.id)).toEqual(['ALL', 'WORSENED', 'IMPROVED', 'SAME', 'UNKNOWN']);
  });

  it('trendFilterItems_students_showsHowManyStudentsMovedEachWay', () => {
    // GIVEN / WHEN
    const items = trendFilterItems(students);

    // THEN
    expect(items.map(item => item.label)).toEqual([
      'Todos (5)',
      'Empeoraron (2)',
      'Mejoraron (1)',
      'Sin cambios (1)',
      'Primera medición (1)',
    ]);
  });

  it('trendFilterItems_noStudents_countsEverythingAsZero', () => {
    // GIVEN / WHEN
    const items = trendFilterItems([]);

    // THEN
    expect(items.map(item => item.label)).toEqual([
      'Todos (0)',
      'Empeoraron (0)',
      'Mejoraron (0)',
      'Sin cambios (0)',
      'Primera medición (0)',
    ]);
  });

  it('trendFilterItems_studentWithoutRisk_countsAsFirstMeasurement', () => {
    // GIVEN
    const withoutRisk = [
      student({ riskLevel: 'RED', previousRiskLevel: 'YELLOW' }),
      student({ riskLevel: null, previousRiskLevel: null }),
    ];

    // WHEN
    const labels = trendFilterItems(withoutRisk).map(item => item.label);

    // THEN
    expect(labels).toEqual([
      'Todos (2)',
      'Empeoraron (1)',
      'Mejoraron (0)',
      'Sin cambios (0)',
      'Primera medición (1)',
    ]);
  });
});

describe('toTrendFilter', () => {
  it('toTrendFilter_knownTrend_returnsIt', () => {
    // GIVEN / WHEN / THEN
    expect(toTrendFilter('WORSENED')).toBe('WORSENED');
  });

  it('toTrendFilter_unknownOrMissing_returnsAll', () => {
    // GIVEN / WHEN / THEN
    expect(toTrendFilter('PURPLE')).toBe('ALL');
    expect(toTrendFilter(undefined)).toBe('ALL');
    expect(toTrendFilter('ALL')).toBe('ALL');
  });
});

describe('toRiskFilter', () => {
  it('toRiskFilter_knownLevel_returnsThatLevel', () => {
    // GIVEN / WHEN / THEN
    expect(toRiskFilter('YELLOW')).toBe('YELLOW');
  });

  it('toRiskFilter_all_returnsAll', () => {
    // GIVEN / WHEN / THEN
    expect(toRiskFilter('ALL')).toBe('ALL');
  });

  it('toRiskFilter_undefined_returnsAll', () => {
    // GIVEN / WHEN / THEN
    expect(toRiskFilter(undefined)).toBe('ALL');
  });

  it('toRiskFilter_unknownValue_returnsAll', () => {
    // GIVEN / WHEN / THEN
    expect(toRiskFilter('PURPLE')).toBe('ALL');
  });

  it('toRiskFilter_idOfTheOtherMenu_isNotMistakenForAFilter', () => {
    // GIVEN / WHEN / THEN: the two menus share the page, their ids must not cross
    expect(toRiskFilter('WORSENED')).toBe('ALL');
    expect(toTrendFilter('RED')).toBe('ALL');
  });
});

describe('pageWindow', () => {
  it('pageWindow_firstPage_showsTheFirstRows', () => {
    // GIVEN / WHEN
    const window = pageWindow(1, 10, 42);

    // THEN
    expect(window).toEqual({ page: 1, from: 1, to: 10, pageCount: 5 });
  });

  it('pageWindow_lastPartialPage_endsAtTheTotal', () => {
    // GIVEN / WHEN
    const window = pageWindow(5, 10, 42);

    // THEN
    expect(window).toEqual({ page: 5, from: 41, to: 42, pageCount: 5 });
  });

  it('pageWindow_exactMultiple_hasNoEmptyLastPage', () => {
    // GIVEN / WHEN
    const window = pageWindow(2, 10, 20);

    // THEN
    expect(window.pageCount).toBe(2);
    expect(window.to).toBe(20);
  });

  it('pageWindow_pageBeyondTheEnd_comesBackToTheLastPage', () => {
    // GIVEN: the list shrank while the user was on a later page
    // WHEN
    const window = pageWindow(9, 10, 12);

    // THEN
    expect(window).toEqual({ page: 2, from: 11, to: 12, pageCount: 2 });
  });

  it('pageWindow_pageBeforeTheStart_comesBackToTheFirstPage', () => {
    // GIVEN / WHEN
    const window = pageWindow(0, 10, 12);

    // THEN
    expect(window.page).toBe(1);
  });

  it('pageWindow_emptyList_hasOneEmptyPage', () => {
    // GIVEN / WHEN
    const window = pageWindow(1, 10, 0);

    // THEN
    expect(window).toEqual({ page: 1, from: 0, to: 0, pageCount: 1 });
  });
});

describe('describePanelFailure', () => {
  const failure = (status: number): unknown => new HttpErrorResponse({ status });

  it('describePanelFailure_forbidden_saysThereIsNoAccessAndDoesNotOfferRetry', () => {
    // GIVEN / WHEN
    const result = describePanelFailure(failure(403));

    // THEN
    expect(result.title).toBe('Sin acceso a este curso');
    expect(result.retryable).toBe(false);
  });

  it('describePanelFailure_notFoundForUserWithoutMembership_doesNotPromiseFutureData', () => {
    // GIVEN: the 404 of a course the user does not teach looks the same as an unknown course
    const result = describePanelFailure(failure(404));

    // THEN: it names no single cause and does not tell the user to wait for data
    expect(result.message).toContain('no tengas acceso');
    expect(result.message).not.toContain('Cuando la reciba');
    expect(result.title).not.toContain('todavía');
  });

  it('describePanelFailure_notFound_isNeutralAboutTheCause', () => {
    // GIVEN / WHEN
    const result = describePanelFailure(failure(404));

    // THEN
    expect(result.title).toBe('No encontramos este curso en el panel');
    expect(result.retryable).toBe(false);
  });

  it('describePanelFailure_badRequest_saysTheIdIsInvalid', () => {
    // GIVEN / WHEN
    const result = describePanelFailure(failure(400));

    // THEN
    expect(result.title).toBe('Identificador de curso inválido');
    expect(result.retryable).toBe(false);
  });

  it('describePanelFailure_serverError_offersRetry', () => {
    // GIVEN / WHEN
    const result = describePanelFailure(failure(500));

    // THEN
    expect(result.title).toBe('No se pudo cargar el panel');
    expect(result.retryable).toBe(true);
  });

  it('describePanelFailure_networkFailure_offersRetry', () => {
    // GIVEN: status 0 is a request that never got an answer
    // WHEN
    const result = describePanelFailure(failure(0));

    // THEN
    expect(result.retryable).toBe(true);
  });

  it('describePanelFailure_notAnHttpError_offersRetry', () => {
    // GIVEN / WHEN
    const result = describePanelFailure(new Error('boom'));

    // THEN
    expect(result.retryable).toBe(true);
  });

  it('describePanelFailure_forbiddenWithBackendText_doesNotRepeatIt', () => {
    // GIVEN: the backend text of a 403 can name the rule that denied access
    const error = new HttpErrorResponse({
      status: 403,
      error: { message: 'teacher not assigned' },
    });

    // WHEN
    const result = describePanelFailure(error);

    // THEN
    expect(result.message).not.toContain('teacher not assigned');
  });

  it('describePanelFailure_problemDetailsFromTheInterceptor_readsItsStatus', () => {
    // GIVEN: the interceptor turns every problem+json answer into an ApiError
    const apiError = (status: number): ApiError =>
      new ApiError(
        {
          type: 'about:blank',
          title: 'x',
          status,
          detail: 'denied by rule X',
          instance: '/x',
          requestId: 'r1',
        },
        null,
      );

    // WHEN / THEN
    expect(describePanelFailure(apiError(403)).title).toBe('Sin acceso a este curso');
    expect(describePanelFailure(apiError(403)).retryable).toBe(false);
    expect(describePanelFailure(apiError(404)).title).toBe('No encontramos este curso en el panel');
    expect(describePanelFailure(apiError(400)).retryable).toBe(false);
    expect(isAccessDenied(apiError(403))).toBe(true);
    expect(isAccessDenied(apiError(500))).toBe(false);
  });

  for (const status of [401, 503]) {
    it(`describePanelFailure_status${status}_isAGenericFailureThatCanBeRetried`, () => {
      // GIVEN / WHEN
      const result = describePanelFailure(failure(status));

      // THEN
      expect(result.title).toBe('No se pudo cargar el panel');
      expect(result.retryable).toBe(true);
    });
  }

  it('describePanelFailure_everyStatus_neverShowsTheErrorApiTextOfTheBackend', () => {
    // GIVEN: ErrorApi{timestamp,status,error,message} as the backend sends it
    const errorApi = (status: number): HttpErrorResponse =>
      new HttpErrorResponse({
        status,
        error: {
          timestamp: '2026-10-06T10:00:00Z',
          status,
          error: 'Backend error name',
          message: 'internal detail of the backend',
        },
      });

    // WHEN
    const results = [400, 403, 404, 500].map(status => describePanelFailure(errorApi(status)));

    // THEN
    for (const result of results) {
      expect(`${result.title} ${result.message}`).not.toContain('internal detail');
      expect(`${result.title} ${result.message}`).not.toContain('Backend error name');
    }
  });

  it('describePanelFailure_theFourKindsOfFailure_haveTheirOwnTitleAndMessage', () => {
    // GIVEN / WHEN
    const texts = [400, 403, 404, 500].map(status => {
      const result = describePanelFailure(failure(status));
      return [status, result.title, result.message];
    });

    // THEN: the teacher can tell "not yours" from "no data yet" from "badly typed"
    expect(texts).toEqual([
      [
        400,
        'Identificador de curso inválido',
        'El identificador del curso no es válido. Revisalo e intentá de nuevo.',
      ],
      [403, 'Sin acceso a este curso', 'No tenés permiso para ver el panel de este curso.'],
      [
        404,
        'No encontramos este curso en el panel',
        'El curso no está disponible en el panel: puede que no exista, que todavía no tenga datos o que no tengas acceso. Revisá el curso elegido.',
      ],
      [
        500,
        'No se pudo cargar el panel',
        'Hubo un problema al leer el panel del curso. Podés intentar de nuevo.',
      ],
    ]);
  });
});

describe('course naming', () => {
  // The app keeps Angular's default LOCALE_ID; the page passes whatever it is.
  const LOCALE = 'en-US';

  const cohort = (overrides: Partial<MyCohortSummary> = {}): MyCohortSummary => ({
    id: 'C-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-08-03',
    endDate: '2026-11-27',
    ...overrides,
  });

  it('cohortStatusAndDates_unreadableDate_isShownAsItArrived', () => {
    // GIVEN / WHEN
    const text = cohortStatusAndDates(cohort({ startDate: 'pronto' }), LOCALE);

    // THEN: formatDate would throw and take the whole picker down
    expect(text).toContain('pronto – 27/11/2026');
  });

  it('cohortStatusAndDates_unknownStatus_isShownAsItArrived', () => {
    // GIVEN: a status T02 could add later
    const source = cohort({ status: 'SUSPENDED' as MyCohortSummary['status'] });

    // WHEN
    const text = cohortStatusAndDates(source, LOCALE);

    // THEN
    expect(text).toContain('SUSPENDED');
  });

  it('COHORT_STATUS_LABELS_everyStatus_hasWordsForTheUser', () => {
    // GIVEN / WHEN / THEN
    expect(COHORT_STATUS_LABELS).toEqual({
      ACTIVE: 'En curso',
      DRAFT: 'Sin empezar',
      ARCHIVED: 'Finalizado',
    });
  });
});

describe('course on screen', () => {
  // The app keeps Angular's default LOCALE_ID; the page passes whatever it is.
  const LOCALE = 'en-US';

  const cohort = (overrides: Partial<MyCohortSummary> = {}): MyCohortSummary => ({
    id: 'C-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-08-03',
    endDate: '2026-11-27',
    ...overrides,
  });

  it('cohortName_withCourseBaseName_isThatName', () => {
    // GIVEN
    const source = cohort({ courseBaseName: '  Programación IV ' });

    // WHEN
    const name = cohortName(source);

    // THEN
    expect(name).toBe('Programación IV');
  });

  it('cohortName_withoutCourseBaseName_fallsBackToTheDisplayNameOfTheSettings', () => {
    // GIVEN: T02 sometimes leaves the course base name empty, as CoursesService already handles
    const source = { ...cohort({ courseBaseName: '' }), settings: { displayName: 'Prog IV 2W2' } };

    // WHEN
    const name = cohortName(source);

    // THEN
    expect(name).toBe('Prog IV 2W2');
  });

  it('cohortName_withNoNameAtAll_isEmpty', () => {
    // GIVEN: no course base name and a display name that is not text
    const source = { ...cohort({ courseBaseName: '' }), settings: { displayName: 42 } };

    // WHEN
    const name = cohortName(source);

    // THEN
    expect(name).toBe('');
  });

  it('cohortStatusAndDates_aCohort_isItsStatusInWordsAndItsDates', () => {
    // GIVEN
    const source = cohort({ status: 'ARCHIVED' });

    // WHEN
    const text = cohortStatusAndDates(source, LOCALE);

    // THEN
    expect(text).toBe('Finalizado · 03/08/2026 – 27/11/2026');
  });

  it('cohortStatusAndDates_usesTheRegionalFormatterForCalendarDays', () => {
    const formatter = {
      date: (value: string): string => (value === '2026-08-03' ? '03/08/2026' : '27/11/2026'),
      dateTime: (): string => '03/10/2026 07:00',
    };

    expect(cohortStatusAndDates(cohort(), LOCALE, undefined, formatter)).toBe(
      'En curso · 03/08/2026 – 27/11/2026',
    );
  });

  it('toCourseHeading_aNamedCohort_showsTheNameAndItsStatusAndDates', () => {
    // GIVEN
    const source = cohort();

    // WHEN
    const heading = toCourseHeading(source, LOCALE);

    // THEN
    expect(heading).toEqual({
      name: 'Programación IV',
      detail: 'En curso · 03/08/2026 – 27/11/2026',
    });
  });

  it('toCourseHeading_cohortNotRead_saysTheCourseHasNoNameAndWhy_neverShowsTheId', () => {
    // GIVEN: T02 did not answer, or answered with an error
    const source = undefined;

    // WHEN
    const heading = toCourseHeading(source, LOCALE);

    // THEN
    expect(heading).toEqual({
      name: 'Curso sin nombre',
      detail: COURSE_NAME_UNAVAILABLE,
    });
  });

  it('toCourseHeading_cohortWithoutName_saysTheCourseHasNoName', () => {
    // GIVEN
    const source = cohort({ courseBaseName: '' });

    // WHEN
    const heading = toCourseHeading(source, LOCALE);

    // THEN
    expect(heading.name).toBe('Curso sin nombre');
  });
});

describe('isAccessDenied', () => {
  it('isAccessDenied_forbidden_isTrue', () => {
    // GIVEN / WHEN / THEN
    expect(isAccessDenied(new HttpErrorResponse({ status: 403 }))).toBe(true);
  });

  for (const status of [0, 400, 401, 404, 500, 503]) {
    it(`isAccessDenied_status${status}_isFalse`, () => {
      // GIVEN / WHEN / THEN: only a 403 says the access is gone, the rest may pass
      expect(isAccessDenied(new HttpErrorResponse({ status }))).toBe(false);
    });
  }

  it('isAccessDenied_notAnHttpErrorOrNoError_isFalse', () => {
    // GIVEN / WHEN / THEN
    expect(isAccessDenied(new Error('boom'))).toBe(false);
    expect(isAccessDenied(undefined)).toBe(false);
  });
});

describe('buildStudentActions', () => {
  it('buildStudentActions_whenChallengesPassedDiffersFromPassedAttempts_usesChallengesPassed', () => {
    // GIVEN: 8 passed attempts, but only 3 challenges passed
    const summary = student({
      attempts: 12,
      passed: 8,
      failed: 4,
      challenges_passed: 3,
    });

    // WHEN
    const actions = buildStudentActions(summary, 'Test Student');

    // THEN
    const passAction = actions.find(a => a.id === 'act-pass-stu-1');
    expect(passAction?.action).toBe('Aprobó 3 desafíos');
    expect(passAction?.detail).toBe('Suma XP y recompensas en el curso.');
  });

  it('buildStudentActions_whenChallengesPassedOmitted_doesNotInferChallengesFromAttempts', () => {
    // GIVEN: only the number of approved attempts is available
    const summary = student({
      attempts: 5,
      passed: 2,
      failed: 3,
      challenges_passed: undefined,
    });

    // WHEN
    const actions = buildStudentActions(summary, 'Test Student');

    // THEN
    expect(actions.find(action => action.id === 'act-pass-stu-1')).toBeUndefined();
  });

  it('buildStudentActions_withI18nInEnglish_localizesAllStrings', () => {
    // GIVEN
    const summary = student({
      studentId: 'stu-en',
      attempts: 10,
      passed: 7,
      challenges_passed: 4,
      failed: 3,
      livesExhausted: 2,
      lastActivityAt: '2026-10-01T10:00:00-03:00',
    });

    const fakeEnI18n = new FakeI18nPort({
      'admin.teacherPanel.actions.passedSingle': 'Passed 1 challenge',
      'admin.teacherPanel.actions.passedPlural': 'Passed {{ count }} challenges',
      'admin.teacherPanel.actions.passedDetail': 'Earns XP and rewards in the course.',
      'admin.teacherPanel.actions.failedSingle': 'Logged 1 failed attempt',
      'admin.teacherPanel.actions.failedPlural': 'Logged {{ count }} failed attempts',
      'admin.teacherPanel.actions.failedDetail': 'Attempts pending completion.',
      'admin.teacherPanel.actions.livesExhausted': 'Exhausted lives on the platform',
      'admin.teacherPanel.actions.livesExhaustedDetailSingle': 'Ran out of lives 1 time.',
      'admin.teacherPanel.actions.livesExhaustedDetailPlural':
        'Ran out of lives {{ count }} times.',
      'admin.teacherPanel.actions.lastActivity': 'Last activity in the course',
      'admin.teacherPanel.actions.lastActivityDetail': 'Record for student {{ name }}.',
    });

    // WHEN
    const actions = buildStudentActions(summary, 'John Doe', fakeEnI18n);

    // THEN
    expect(actions).toHaveLength(4);

    const passAction = actions.find(a => a.id === 'act-pass-stu-en');
    expect(passAction?.action).toBe('Passed 4 challenges');
    expect(passAction?.detail).toBe('Earns XP and rewards in the course.');

    const failAction = actions.find(a => a.id === 'act-fail-stu-en');
    expect(failAction?.action).toBe('Logged 3 failed attempts');
    expect(failAction?.detail).toBe('Attempts pending completion.');

    const livesAction = actions.find(a => a.id === 'act-lives-stu-en');
    expect(livesAction?.action).toBe('Exhausted lives on the platform');
    expect(livesAction?.detail).toBe('Ran out of lives 2 times.');

    const sessionAction = actions.find(a => a.id === 'act-session-stu-en');
    expect(sessionAction?.action).toBe('Last activity in the course');
    expect(sessionAction?.detail).toBe('Record for student John Doe.');
  });
});

describe('teacher panel in English', () => {
  it('riskWords_english_namesEveryLevelAndTheMissingOne', () => {
    // GIVEN
    const i18n = englishI18n();

    // WHEN
    const words = [riskWords('RED', i18n), riskWords('YELLOW', i18n), riskWords(null, i18n)];

    // THEN
    expect(words).toEqual(['High risk', 'Medium risk', 'Not computed']);
  });

  it('filterItems_english_translatesTheMenusOfBothFilters', () => {
    // GIVEN
    const i18n = englishI18n();

    // WHEN
    const risk = riskFilterItems([], i18n).map(item => item.label);
    const trend = trendFilterItems([], i18n).map(item => item.label);

    // THEN
    expect(risk).toEqual(['All (0)', 'High risk (0)', 'Medium risk (0)', 'Low risk (0)']);
    expect(trend).toEqual([
      'All (0)',
      'Got worse (0)',
      'Got better (0)',
      'No change (0)',
      'First measurement (0)',
    ]);
  });

  it('describePanelFailure_englishForbidden_saysSoInEnglishAndCannotBeRetried', () => {
    // GIVEN
    const i18n = englishI18n();
    const error = new HttpErrorResponse({ status: 403 });

    // WHEN
    const failure = describePanelFailure(error, i18n);

    // THEN
    expect(failure).toEqual({
      title: 'No access to this course',
      message: 'You are not allowed to see the panel of this course.',
      retryable: false,
    });
  });

  it('describePanelFailure_englishNotFound_isNeutralAndComesFromTheDictionary', () => {
    // GIVEN
    const i18n = englishI18n();
    const error = new HttpErrorResponse({ status: 404 });

    // WHEN
    const failure = describePanelFailure(error, i18n);

    // THEN: the English dictionary answers, not the Spanish fallback, and it promises no data
    expect(failure.title).toBe('We could not find this course in the panel');
    expect(failure.message).toContain('may not have data yet, or you may not have access');
    expect(failure.message).not.toContain('Once it does');
    expect(failure.retryable).toBe(false);
  });

  it('toCourseHeading_englishWithoutCohort_namesTheCourseAsUnnamed', () => {
    // GIVEN
    const i18n = englishI18n();

    // WHEN
    const heading = toCourseHeading(undefined, 'en-US', i18n);

    // THEN
    expect(heading).toEqual({
      name: 'Unnamed course',
      detail: 'The course name could not be read.',
    });
  });
});
