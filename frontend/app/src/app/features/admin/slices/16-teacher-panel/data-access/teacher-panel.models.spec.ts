import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';

import {
  DataFreshness,
  RiskLevel,
  StudentActivitySummary,
} from '../../../data-access/reports.models';
import { UserLookup } from '../../../data-access/user-lookup.service';
import { SourceIngestionStats } from '../../06-ingestion-monitor/data-access/ingestion-event.model';

import {
  MANUAL_NOTICE_TITLE,
  NO_DATA_LABEL,
  RISK_FACTOR_LABELS,
  RISK_TREND_LABELS,
  RiskTrend,
  SOURCES_FRESHNESS_ENDPOINT,
  StudentIdentity,
  approvalRateLabel,
  countAtLevel,
  countTrends,
  filterByName,
  filterByTrend,
  describeRiskFactors,
  filterStudents,
  mergeLiveFreshness,
  riskTrendOf,
  severityOf,
  toIdentityMap,
  sortStudentsByUrgency,
  teacherPanelEndpoint,
  toFreshnessStats,
} from './teacher-panel.models';

const student = (overrides: Partial<StudentActivitySummary> = {}): StudentActivitySummary => ({
  courseId: 'CURS-1',
  studentId: 'stu-1',
  lastActivityAt: '2026-10-01T10:00:00Z',
  attempts: 10,
  passed: 5,
  failed: 5,
  livesExhausted: 0,
  riskLevel: 'GREEN',
  riskFactors: null,
  riskComputedAt: '2026-10-02T10:00:00Z',
  previousRiskLevel: null,
  ...overrides,
});

describe('toIdentityMap', () => {
  const user = (overrides: Partial<UserLookup> = {}): UserLookup => ({
    id: 'u-1',
    firstNames: 'Ana María',
    lastNames: 'Pérez',
    email: 'usuario40@example.com',
    legajo: '100001',
    ...overrides,
  });

  /** The accounts as `UserLookupService` exposes them: keyed by the id that was asked for. */
  const lookedUp = (...users: UserLookup[]): ReadonlyMap<string, UserLookup> =>
    new Map(users.map(account => [account.id, account]));

  it('toIdentityMap_users_indexesThemByAccountId', () => {
    // GIVEN
    const users = lookedUp(user(), user({ id: 'u-2', firstNames: 'Luis', lastNames: 'Gómez' }));

    // WHEN
    const map = toIdentityMap(users);

    // THEN
    expect(map.get('u-1')).toEqual({
      name: 'Ana María Pérez',
      firstNames: 'Ana María',
      lastNames: 'Pérez',
      email: 'usuario40@example.com',
      legajo: '100001',
    });
    expect(map.get('u-2')?.name).toBe('Luis Gómez');
  });

  it('toIdentityMap_userWithPhoto_keepsTheAvatarUrl', () => {
    // GIVEN
    const users = lookedUp(user({ avatarUrl: 'https://files.example/ana.png' }));

    // WHEN
    const map = toIdentityMap(users);

    // THEN
    expect(map.get('u-1')?.avatarUrl).toBe('https://files.example/ana.png');
  });

  it('toIdentityMap_userWithoutPhoto_leavesTheAvatarUrlOut', () => {
    // GIVEN
    const users = lookedUp(user());

    // WHEN
    const map = toIdentityMap(users);

    // THEN
    expect('avatarUrl' in (map.get('u-1') ?? {})).toBe(false);
  });

  it('toIdentityMap_answerWithAnotherIdThanTheOneAskedFor_keysByTheIdAskedFor', () => {
    // GIVEN: users-service answered the lookup of "stu-ab-1" with the id in another letter case
    const users = new Map([['stu-ab-1', user({ id: 'STU-AB-1' })]]);

    // WHEN
    const map = toIdentityMap(users);

    // THEN: the panel finds the student by the id it has
    expect([...map.keys()]).toEqual(['stu-ab-1']);
    expect(map.get('stu-ab-1')?.name).toBe('Ana María Pérez');
  });

  it('toIdentityMap_userWithoutLegajo_hasNullLegajo', () => {
    // GIVEN
    const users = lookedUp(user({ legajo: undefined }));

    // WHEN
    const map = toIdentityMap(users);

    // THEN
    expect(map.get('u-1')?.legajo).toBeNull();
  });

  it('toIdentityMap_profileWithPrivateEmailAndLegajo_keepsTheNameAndNullsTheRest', () => {
    // GIVEN: a profile as users-service shows it to anyone but an ADMIN
    const profile = { id: 'u-1', firstNames: 'Ana', lastNames: 'Pérez', email: null, legajo: null };

    // WHEN
    const map = toIdentityMap(lookedUp(profile));

    // THEN
    expect(map.get('u-1')).toEqual({
      name: 'Ana Pérez',
      firstNames: 'Ana',
      lastNames: 'Pérez',
      email: null,
      legajo: null,
    });
  });

  it('toIdentityMap_blankNames_givesAnEmptyNameNotASpace', () => {
    // GIVEN
    const users = lookedUp(user({ firstNames: '', lastNames: '' }));

    // WHEN
    const map = toIdentityMap(users);

    // THEN
    expect(map.get('u-1')?.name).toBe('');
  });

  it('toIdentityMap_noUsers_returnsAnEmptyMap', () => {
    // GIVEN / WHEN / THEN
    expect(toIdentityMap(new Map()).size).toBe(0);
  });
});

describe('teacherPanelEndpoint', () => {
  it('teacherPanelEndpoint_plainId_buildsThePanelPath', () => {
    // GIVEN / WHEN
    const endpoint = teacherPanelEndpoint('CURS-1');

    // THEN
    expect(endpoint).toBe('/backoffice/reports/courses/CURS-1/teacher');
  });

  it('teacherPanelEndpoint_idWithSlash_encodesIt', () => {
    // GIVEN / WHEN
    const endpoint = teacherPanelEndpoint('a/b');

    // THEN
    expect(endpoint).toBe('/backoffice/reports/courses/a%2Fb/teacher');
  });

  it('MANUAL_NOTICE_TITLE_fitsTheManualAlertTitleLimit', () => {
    // GIVEN / WHEN / THEN: ManualAlertRequestDto caps the title at 120 characters
    expect(MANUAL_NOTICE_TITLE.length).toBeGreaterThan(0);
    expect(MANUAL_NOTICE_TITLE.length).toBeLessThanOrEqual(120);
  });
});

describe('describeRiskFactors', () => {
  it('describeRiskFactors_null_returnsNoFactors', () => {
    // GIVEN / WHEN / THEN
    expect(describeRiskFactors(null)).toEqual([]);
  });

  it('describeRiskFactors_undefined_returnsNoFactors', () => {
    // GIVEN: a backend that omits nulls
    // WHEN / THEN
    expect(describeRiskFactors(undefined as unknown as null)).toEqual([]);
  });

  it('describeRiskFactors_emptyString_returnsNoFactors', () => {
    // GIVEN / WHEN / THEN
    expect(describeRiskFactors('')).toEqual([]);
  });

  it('describeRiskFactors_commaSeparatedKnownCodes_returnsTheirTexts', () => {
    // GIVEN
    const raw = 'INACTIVITY_GT_10_DAYS,LIVES_EXHAUSTED';

    // WHEN
    const factors = describeRiskFactors(raw);

    // THEN
    expect(factors).toEqual(['Más de 10 días sin actividad', 'Se quedó sin vidas']);
  });

  it('describeRiskFactors_spacesAndEmptyItems_ignoresThem', () => {
    // GIVEN
    const raw = ' LIVES_EXHAUSTED , ,INSUFFICIENT_SAMPLE,';

    // WHEN
    const factors = describeRiskFactors(raw);

    // THEN
    expect(factors).toEqual(['Se quedó sin vidas', 'Menos de 3 desafíos evaluados']);
  });

  it('describeRiskFactors_unknownCode_keepsTheCodeAsItArrives', () => {
    // GIVEN: a factor the backend adds after this screen shipped
    const raw = 'LIVES_EXHAUSTED,NEW_FACTOR';

    // WHEN
    const factors = describeRiskFactors(raw);

    // THEN
    expect(factors).toEqual(['Se quedó sin vidas', 'NEW_FACTOR']);
  });

  it('riskFactorLabels_everyBackendFactor_hasAText', () => {
    // GIVEN: the eight codes of AcademicRiskClassifier
    const backendCodes = [
      'INACTIVITY_GT_10_DAYS',
      'INACTIVITY_5_TO_10_DAYS',
      'FAILURE_RATE_GT_60',
      'FAILURE_RATE_40_TO_60',
      'APPROVAL_RATE_GE_70',
      'INSUFFICIENT_SAMPLE',
      'LIVES_EXHAUSTED',
      'MODERATE_PERFORMANCE_GAP',
    ];

    // WHEN
    const withoutText = backendCodes.filter(code => !RISK_FACTOR_LABELS[code]);

    // THEN
    expect(withoutText).toEqual([]);
  });
});

describe('filterStudents', () => {
  const students = [
    student({ studentId: 'r', riskLevel: 'RED' }),
    student({ studentId: 'y', riskLevel: 'YELLOW' }),
    student({ studentId: 'g', riskLevel: 'GREEN' }),
    student({ studentId: 'n', riskLevel: null }),
  ];

  it('filterStudents_all_returnsEveryoneIncludingWithoutRisk', () => {
    // GIVEN / WHEN
    const result = filterStudents(students, 'ALL');

    // THEN
    expect(result.map(s => s.studentId)).toEqual(['r', 'y', 'g', 'n']);
  });

  it('filterStudents_all_returnsACopy', () => {
    // GIVEN / WHEN
    const result = filterStudents(students, 'ALL');

    // THEN: sorting the result must not reorder the source
    expect(result).not.toBe(students);
  });

  const levelCases: readonly (readonly [RiskLevel, string])[] = [
    ['RED', 'r'],
    ['YELLOW', 'y'],
    ['GREEN', 'g'],
  ];

  for (const [level, expectedId] of levelCases) {
    it(`filterStudents_${level}_returnsOnlyThatLevel`, () => {
      // GIVEN / WHEN
      const result = filterStudents(students, level);

      // THEN
      expect(result.map(s => s.studentId)).toEqual([expectedId]);
    });
  }

  it('filterStudents_levelNobodyHas_returnsEmpty', () => {
    // GIVEN
    const onlyGreen = [student({ riskLevel: 'GREEN' })];

    // WHEN
    const result = filterStudents(onlyGreen, 'RED');

    // THEN
    expect(result).toEqual([]);
  });
});

describe('filterByName', () => {
  const identity = (name: string): StudentIdentity => ({ name, email: null, legajo: null });
  const students = [
    student({ studentId: 'a' }),
    student({ studentId: 'b' }),
    student({ studentId: 'c' }),
    student({ studentId: 'd' }),
  ];
  /** The student `d` has no name: users-service has not answered for it, or could not. */
  const identities = new Map<string, StudentIdentity>([
    ['a', identity('Ana María Pérez')],
    ['b', identity('Rosa Rojo')],
    ['c', identity('Gabriela Pérez')],
  ]);
  const ids = (list: readonly StudentActivitySummary[]): string[] => list.map(s => s.studentId);

  it('filterByName_noSearch_returnsEveryoneEvenWithoutAName', () => {
    // GIVEN / WHEN: nothing typed, and only spaces typed
    const nothing = filterByName(students, identities, '');
    const spaces = filterByName(students, identities, '   ');

    // THEN
    expect(ids(nothing)).toEqual(['a', 'b', 'c', 'd']);
    expect(ids(spaces)).toEqual(['a', 'b', 'c', 'd']);
  });

  it('filterByName_noSearch_returnsACopy', () => {
    // GIVEN / WHEN
    const result = filterByName(students, identities, '');

    // THEN: sorting the result must not reorder the source
    expect(result).not.toBe(students);
  });

  it('filterByName_aWordOfTheName_returnsWhoseNameHasIt', () => {
    // GIVEN / WHEN: the last name of two students
    const result = filterByName(students, identities, 'Pérez');

    // THEN
    expect(ids(result)).toEqual(['a', 'c']);
  });

  it('filterByName_partOfAWord_matches', () => {
    // GIVEN / WHEN
    const result = filterByName(students, identities, 'ros');

    // THEN
    expect(ids(result)).toEqual(['b']);
  });

  it('filterByName_caseAndAccents_doNotMatter', () => {
    // GIVEN / WHEN: capitals, and no accent where the name has one
    const capitals = filterByName(students, identities, 'ROSA');
    const noAccent = filterByName(students, identities, 'maria perez');
    const withAccent = filterByName(students, identities, 'gabriela pérez');

    // THEN
    expect(ids(capitals)).toEqual(['b']);
    expect(ids(noAccent)).toEqual(['a']);
    expect(ids(withAccent)).toEqual(['c']);
  });

  it('filterByName_severalWords_needAllOfThemInAnyOrder', () => {
    // GIVEN / WHEN: the words of a name in the other order, and words of two different names
    const reversed = filterByName(students, identities, 'rojo rosa');
    const mixed = filterByName(students, identities, 'rosa pérez');

    // THEN
    expect(ids(reversed)).toEqual(['b']);
    expect(ids(mixed)).toEqual([]);
  });

  it('filterByName_extraSpaces_areIgnored', () => {
    // GIVEN / WHEN
    const result = filterByName(students, identities, '  rosa    rojo  ');

    // THEN
    expect(ids(result)).toEqual(['b']);
  });

  it('filterByName_legajoTyped_matchesTheStudentWithThatLegajo', () => {
    // GIVEN: the student `b` has a legajo; the others have none
    const withLegajo = new Map<string, StudentIdentity>([
      ['a', { name: 'Ana María Pérez', email: null, legajo: null }],
      ['b', { name: 'Rosa Rojo', email: null, legajo: '1234' }],
      ['c', { name: 'Gabriela Pérez', email: null, legajo: null }],
    ]);

    // WHEN
    const result = filterByName(students, withLegajo, '1234');

    // THEN
    expect(ids(result)).toEqual(['b']);
  });

  it('filterByName_emailTyped_matchesTheStudentWithThatEmail', () => {
    // GIVEN: the student `c` has an email; nobody else does
    const withEmail = new Map<string, StudentIdentity>([
      ['a', { name: 'Ana María Pérez', email: null, legajo: null }],
      ['b', { name: 'Rosa Rojo', email: null, legajo: null }],
      ['c', { name: 'Gabriela Pérez', email: 'usuario41@example.com', legajo: null }],
    ]);

    // WHEN
    const result = filterByName(students, withEmail, 'gabriela.perez@utn');

    // THEN
    expect(ids(result)).toEqual(['c']);
  });

  it('filterByName_surnameInItsOwnField_isFound', () => {
    // GIVEN: the account keeps the surname apart from the first names
    const split = new Map<string, StudentIdentity>([
      [
        'a',
        {
          name: 'Ana María Pérez',
          firstNames: 'Ana María',
          lastNames: 'Pérez',
          email: null,
          legajo: null,
        },
      ],
    ]);

    // WHEN
    const result = filterByName(students, split, 'perez ana');

    // THEN
    expect(ids(result)).toEqual(['a']);
  });

  it('filterByName_legajoWithoutName_isFoundByLegajo', () => {
    // GIVEN: the student `d` has a legajo but its name is not known yet
    const legajoOnly = new Map<string, StudentIdentity>([
      ['d', { name: '', email: null, legajo: '99001' }],
    ]);

    // WHEN
    const result = filterByName(students, legajoOnly, '9900');

    // THEN
    expect(ids(result)).toEqual(['d']);
  });

  it('filterByName_studentWithoutAName_isLeftOutOfAnySearch', () => {
    // GIVEN / WHEN: a search that is part of every name that exists
    const result = filterByName(students, identities, 'a');

    // THEN: the student without a name cannot match, so it is not listed
    expect(ids(result)).toEqual(['a', 'b', 'c']);
  });

  it('filterByName_theNameArrives_theStudentMatchesFromThenOn', () => {
    // GIVEN: the same search before and after the name of `d` is known
    const before = filterByName(students, identities, 'zacarías');
    const withD = new Map(identities).set('d', identity('Zacarías Último'));
    const after = filterByName(students, withD, 'zacarías');

    // THEN
    expect(ids(before)).toEqual([]);
    expect(ids(after)).toEqual(['d']);
  });

  it('filterByName_matches_keepTheOrderOfTheStudents', () => {
    // GIVEN: the students in another order
    const reordered = [students[2], students[0]];

    // WHEN
    const result = filterByName(reordered, identities, 'pérez');

    // THEN
    expect(ids(result)).toEqual(['c', 'a']);
  });

  it('filterByName_nobodyMatches_returnsEmpty', () => {
    // GIVEN / WHEN
    const result = filterByName(students, identities, 'zzz');

    // THEN
    expect(result).toEqual([]);
  });
});

describe('mergeLiveFreshness', () => {
  const stats = (team: string, minutes: number | null, stale = false): SourceIngestionStats => ({
    sourceTeam: team,
    lastEventAt: minutes === null ? null : '2026-10-04T10:00:00Z',
    eventsProcessed: 10,
    duplicatesDiscarded: 0,
    deadLettered: 0,
    stale,
    minutesSinceLastEvent: minutes,
    thresholdMinutes: 15,
  });

  /** What the panel came with: T03 is late, and T05 never published. */
  const own = [stats('T03', 20, true), stats('T05', null, true)];

  it('mergeLiveFreshness_theSourceIsRead_takesItsLiveStats', () => {
    // GIVEN the live read says T03 caught up
    const live = [stats('T03', 1)];

    // WHEN
    const result = mergeLiveFreshness(own, live);

    // THEN
    expect(result[0]).toEqual(stats('T03', 1));
  });

  it('mergeLiveFreshness_aSourceThePanelDoesNotRead_isLeftOut', () => {
    // GIVEN the live read lists every source of the platform
    const live = [stats('T03', 1), stats('T02', 90, true), stats('T09', 4)];

    // WHEN
    const result = mergeLiveFreshness(own, live);

    // THEN only what the panel reads from is judged
    expect(result.map(source => source.sourceTeam)).toEqual(['T03', 'T05']);
  });

  it('mergeLiveFreshness_aSourceWithoutALiveEntry_keepsTheOneOfThePanel', () => {
    // GIVEN T05 never published, so the live read has no row for it
    const live = [stats('T03', 1)];

    // WHEN
    const result = mergeLiveFreshness(own, live);

    // THEN it stays, and keeps counting as late
    expect(result[1]).toEqual(stats('T05', null, true));
  });

  it('mergeLiveFreshness_anyLiveRead_keepsTheOrderOfThePanel', () => {
    // GIVEN the live read in another order
    const live = [stats('T05', 3), stats('T03', 1)];

    // WHEN
    const result = mergeLiveFreshness(own, live);

    // THEN
    expect(result.map(source => source.sourceTeam)).toEqual(['T03', 'T05']);
  });

  it('mergeLiveFreshness_noLiveRead_returnsTheOnesOfThePanelAsACopy', () => {
    // GIVEN / WHEN
    const result = mergeLiveFreshness(own, []);

    // THEN
    expect(result).toEqual(own);
    expect(result).not.toBe(own);
  });
});

describe('SOURCES_FRESHNESS_ENDPOINT', () => {
  it('SOURCES_FRESHNESS_ENDPOINT_isTheLightReadOfTheIngestionStats', () => {
    // GIVEN / WHEN / THEN: the same read the Monitor de datos uses, without the panel
    expect(SOURCES_FRESHNESS_ENDPOINT).toBe('/backoffice/reports/health/freshness');
  });
});

describe('severityOf', () => {
  it('severityOf_levels_followTheSeverityOrder', () => {
    // GIVEN / WHEN / THEN
    expect(severityOf('RED')).toBe(0);
    expect(severityOf('YELLOW')).toBe(1);
    expect(severityOf('GREEN')).toBe(2);
  });

  it('severityOf_noLevelOrAnUnknownOne_goesAfterEveryKnownLevel', () => {
    // GIVEN: a level this screen does not know must not be taken for the most severe
    const unknownLevel = 'UNKNOWN' as unknown as RiskLevel;

    // WHEN / THEN
    expect(severityOf(null)).toBe(3);
    expect(severityOf(unknownLevel)).toBe(3);
  });

  it('sortStudentsByUrgency_studentWithAnUnknownLevel_goesLastLikeOneNotComputed', () => {
    // GIVEN
    const students = [
      student({ studentId: 'unknown', riskLevel: 'UNKNOWN' as unknown as RiskLevel }),
      student({ studentId: 'green', riskLevel: 'GREEN' }),
      student({ studentId: 'red', riskLevel: 'RED' }),
    ];

    // WHEN
    const ids = sortStudentsByUrgency(students).map(entry => entry.studentId);

    // THEN
    expect(ids).toEqual(['red', 'green', 'unknown']);
  });
});

describe('sortStudentsByUrgency', () => {
  it('sortStudentsByUrgency_mixedLevels_putsRedFirstAndNoRiskLast', () => {
    // GIVEN
    const students = [
      student({ studentId: 'n', riskLevel: null }),
      student({ studentId: 'g', riskLevel: 'GREEN' }),
      student({ studentId: 'r', riskLevel: 'RED' }),
      student({ studentId: 'y', riskLevel: 'YELLOW' }),
    ];

    // WHEN
    const sorted = sortStudentsByUrgency(students);

    // THEN
    expect(sorted.map(s => s.studentId)).toEqual(['r', 'y', 'g', 'n']);
  });

  it('sortStudentsByUrgency_sameLevel_putsTheLongestInactiveFirst', () => {
    // GIVEN
    const students = [
      student({ studentId: 'recent', riskLevel: 'RED', lastActivityAt: '2026-10-03T00:00:00Z' }),
      student({ studentId: 'old', riskLevel: 'RED', lastActivityAt: '2026-09-01T00:00:00Z' }),
    ];

    // WHEN
    const sorted = sortStudentsByUrgency(students);

    // THEN
    expect(sorted.map(s => s.studentId)).toEqual(['old', 'recent']);
  });

  it('sortStudentsByUrgency_sameLevelWithoutActivity_putsTheOneWhoNeverActedFirst', () => {
    // GIVEN
    const students = [
      student({ studentId: 'acted', riskLevel: 'YELLOW', lastActivityAt: '2026-09-01T00:00:00Z' }),
      student({ studentId: 'never', riskLevel: 'YELLOW', lastActivityAt: null }),
    ];

    // WHEN
    const sorted = sortStudentsByUrgency(students);

    // THEN
    expect(sorted.map(s => s.studentId)).toEqual(['never', 'acted']);
  });

  it('sortStudentsByUrgency_unreadableActivity_countsAsTheOldestAndKeepsAConsistentOrder', () => {
    // GIVEN: an instant that cannot be parsed must not make the comparison NaN
    const students = [
      student({ studentId: 'ok', riskLevel: 'RED', lastActivityAt: '2026-09-01T00:00:00Z' }),
      student({ studentId: 'broken', riskLevel: 'RED', lastActivityAt: 'not-a-date' }),
      student({ studentId: 'never', riskLevel: 'RED', lastActivityAt: null }),
    ];

    // WHEN
    const sorted = sortStudentsByUrgency(students);

    // THEN: the two without a usable instant come first, in their given order
    expect(sorted.map(s => s.studentId)).toEqual(['broken', 'never', 'ok']);
  });

  it('sortStudentsByUrgency_fieldsMissingFromTheJson_doNotBreakTheOrder', () => {
    // GIVEN: a backend that omits nulls sends undefined instead
    const missing = student({ studentId: 'missing' }) as Partial<StudentActivitySummary>;
    delete missing.riskLevel;
    delete missing.lastActivityAt;
    const students = [
      student({ studentId: 'g', riskLevel: 'GREEN' }),
      missing as StudentActivitySummary,
    ];

    // WHEN
    const sorted = sortStudentsByUrgency(students);

    // THEN: no risk goes after every level
    expect(sorted.map(s => s.studentId)).toEqual(['g', 'missing']);
  });

  it('sortStudentsByUrgency_anyList_doesNotMutateTheSource', () => {
    // GIVEN
    const students = [
      student({ studentId: 'g', riskLevel: 'GREEN' }),
      student({ studentId: 'r', riskLevel: 'RED' }),
    ];

    // WHEN
    sortStudentsByUrgency(students);

    // THEN
    expect(students.map(s => s.studentId)).toEqual(['g', 'r']);
  });

  it('sortStudentsByUrgency_emptyList_returnsEmpty', () => {
    // GIVEN / WHEN / THEN
    expect(sortStudentsByUrgency([])).toEqual([]);
  });

  it('sortStudentsByUrgency_severityAgainstInactivity_severityWins', () => {
    // GIVEN: a red student active today and a green one who never acted
    const students = [
      student({ studentId: 'green-never', riskLevel: 'GREEN', lastActivityAt: null }),
      student({
        studentId: 'yellow-old',
        riskLevel: 'YELLOW',
        lastActivityAt: '2026-01-01T00:00:00Z',
      }),
      student({ studentId: 'red-today', riskLevel: 'RED', lastActivityAt: '2026-10-06T00:00:00Z' }),
    ];

    // WHEN
    const sorted = sortStudentsByUrgency(students);

    // THEN: inactivity only orders the students inside one level
    expect(sorted.map(s => s.studentId)).toEqual(['red-today', 'yellow-old', 'green-never']);
  });

  it('sortStudentsByUrgency_severalWithoutRisk_ordersThemByInactivityAfterEveryLevel', () => {
    // GIVEN
    const students = [
      student({
        studentId: 'none-recent',
        riskLevel: null,
        lastActivityAt: '2026-10-03T00:00:00Z',
      }),
      student({ studentId: 'green', riskLevel: 'GREEN', lastActivityAt: '2026-10-05T00:00:00Z' }),
      student({ studentId: 'none-old', riskLevel: null, lastActivityAt: '2026-09-01T00:00:00Z' }),
    ];

    // WHEN
    const sorted = sortStudentsByUrgency(students);

    // THEN
    expect(sorted.map(s => s.studentId)).toEqual(['green', 'none-old', 'none-recent']);
  });

  it('sortStudentsByUrgency_instantsWithDifferentOffsets_comparesTheRealMoment', () => {
    // GIVEN: 09:00 at -03:00 is 12:00 UTC, later than 11:00 UTC although its text sorts first
    const students = [
      student({
        studentId: 'later',
        riskLevel: 'RED',
        lastActivityAt: '2026-10-01T09:00:00-03:00',
      }),
      student({ studentId: 'earlier', riskLevel: 'RED', lastActivityAt: '2026-10-01T11:00:00Z' }),
    ];

    // WHEN
    const sorted = sortStudentsByUrgency(students);

    // THEN
    expect(sorted.map(s => s.studentId)).toEqual(['earlier', 'later']);
  });
});

describe('countAtLevel', () => {
  it('countAtLevel_levelPresent_returnsItsCount', () => {
    // GIVEN / WHEN / THEN
    expect(countAtLevel({ riskDistribution: { RED: 3, GREEN: 1 } }, 'RED')).toBe(3);
  });

  it('countAtLevel_levelAbsent_returnsZero', () => {
    // GIVEN / WHEN / THEN
    expect(countAtLevel({ riskDistribution: { RED: 3 } }, 'YELLOW')).toBe(0);
  });
});

describe('riskTrendOf', () => {
  const trendCases: readonly (readonly [RiskLevel | null, RiskLevel | null, RiskTrend])[] = [
    ['RED', 'YELLOW', 'WORSENED'],
    ['RED', 'GREEN', 'WORSENED'],
    ['YELLOW', 'GREEN', 'WORSENED'],
    ['GREEN', 'RED', 'IMPROVED'],
    ['YELLOW', 'RED', 'IMPROVED'],
    ['GREEN', 'YELLOW', 'IMPROVED'],
    ['RED', 'RED', 'SAME'],
    ['GREEN', 'GREEN', 'SAME'],
    ['RED', null, 'UNKNOWN'],
    [null, 'RED', 'UNKNOWN'],
    [null, null, 'UNKNOWN'],
  ];

  for (const [now, before, expected] of trendCases) {
    it(`riskTrendOf_now${now}_before${before}_is${expected}`, () => {
      // GIVEN
      const summary = student({ riskLevel: now, previousRiskLevel: before });

      // WHEN
      const trend = riskTrendOf(summary);

      // THEN
      expect(trend).toBe(expected);
    });
  }

  it('riskTrendOf_levelsMissingFromTheJson_isUnknown', () => {
    // GIVEN
    const missing = { ...student({}), riskLevel: undefined, previousRiskLevel: undefined };

    // WHEN
    const trend = riskTrendOf(missing as unknown as StudentActivitySummary);

    // THEN
    expect(trend).toBe('UNKNOWN');
  });

  it('riskTrendLabels_everyTrend_isSpelledOutInWords', () => {
    // GIVEN: the trend never relies on an arrow or a color alone
    const trends: RiskTrend[] = ['WORSENED', 'IMPROVED', 'SAME', 'UNKNOWN'];

    // WHEN
    const withoutWords = trends.filter(trend => !/\p{L}{3,}/u.test(RISK_TREND_LABELS[trend]));

    // THEN
    expect(withoutWords).toEqual([]);
  });
});

describe('approvalRateLabel', () => {
  it('approvalRateLabel_null_returnsNoData', () => {
    // GIVEN / WHEN / THEN
    expect(approvalRateLabel(null)).toBe(NO_DATA_LABEL);
  });

  it('approvalRateLabel_zero_isARealRateNotNoData', () => {
    // GIVEN / WHEN / THEN: 0 % is a measured rate, only null means "not computable"
    expect(approvalRateLabel(0)).toBe('0 %');
  });

  it('approvalRateLabel_decimals_usesTheArgentineFormatWithTwoDecimals', () => {
    // GIVEN / WHEN / THEN
    expect(approvalRateLabel(46.67)).toBe('46,67 %');
  });

  it('approvalRateLabel_moreThanTwoDecimals_roundsToTwo', () => {
    // GIVEN / WHEN / THEN
    expect(approvalRateLabel(46.666)).toBe('46,67 %');
  });

  it('approvalRateLabel_hundred_hasNoDecimals', () => {
    // GIVEN / WHEN / THEN
    expect(approvalRateLabel(100)).toBe('100 %');
  });

  it('approvalRateLabel_fractionalRate_usesTheActiveLanguageLocale', () => {
    // GIVEN / WHEN / THEN
    expect(approvalRateLabel(72.5, spanishI18n())).toBe('72,5 %');
    expect(approvalRateLabel(72.5, englishI18n())).toBe('72.5 %');
    expect(approvalRateLabel(46.666, englishI18n())).toBe('46.67 %');
  });
});

describe('toFreshnessStats', () => {
  const freshness = (overrides: Partial<DataFreshness> = {}): DataFreshness => ({
    asOf: '2026-10-04T10:00:00Z',
    stale: false,
    thresholdMinutes: 15,
    sources: [
      {
        sourceTeam: 'T03',
        status: 'FRESH',
        lastEventAt: '2026-10-04T10:00:00Z',
        minutesSinceLastEvent: 3,
      },
    ],
    ...overrides,
  });

  it('toFreshnessStats_nullFreshness_returnsNoStats', () => {
    // GIVEN: the backend does not fill the freshness of the panel yet
    // WHEN / THEN
    expect(toFreshnessStats(null)).toEqual([]);
  });

  it('toFreshnessStats_undefinedFreshness_returnsNoStats', () => {
    // GIVEN: a backend that omits nulls
    // WHEN / THEN
    expect(toFreshnessStats(undefined as unknown as null)).toEqual([]);
  });

  it('toFreshnessStats_freshSource_isNotStale', () => {
    // GIVEN / WHEN
    const [stats] = toFreshnessStats(freshness());

    // THEN
    expect(stats).toEqual({
      sourceTeam: 'T03',
      lastEventAt: '2026-10-04T10:00:00Z',
      eventsProcessed: 0,
      duplicatesDiscarded: 0,
      deadLettered: 0,
      stale: false,
      minutesSinceLastEvent: 3,
      thresholdMinutes: 15,
    });
  });

  it('toFreshnessStats_staleSource_isStale', () => {
    // GIVEN
    const data = freshness({
      sources: [
        { sourceTeam: 'T05', status: 'STALE', lastEventAt: null, minutesSinceLastEvent: 40 },
      ],
    });

    // WHEN
    const [stats] = toFreshnessStats(data);

    // THEN
    expect(stats.stale).toBe(true);
    expect(stats.minutesSinceLastEvent).toBe(40);
  });

  it('toFreshnessStats_sourceThatNeverPublished_isStaleWithoutMinutes', () => {
    // GIVEN
    const data = freshness({
      sources: [
        { sourceTeam: 'T08', status: 'NO_EVENTS', lastEventAt: null, minutesSinceLastEvent: null },
      ],
    });

    // WHEN
    const [stats] = toFreshnessStats(data);

    // THEN
    expect(stats.stale).toBe(true);
    expect(stats.lastEventAt).toBeNull();
    expect(stats.minutesSinceLastEvent).toBeNull();
  });

  it('toFreshnessStats_severalSources_keepsTheDeclaredOrderAndTheThreshold', () => {
    // GIVEN
    const data = freshness({
      thresholdMinutes: 20,
      sources: [
        { sourceTeam: 'T03', status: 'FRESH', lastEventAt: null, minutesSinceLastEvent: 1 },
        { sourceTeam: 'T08', status: 'STALE', lastEventAt: null, minutesSinceLastEvent: 30 },
      ],
    });

    // WHEN
    const stats = toFreshnessStats(data);

    // THEN
    expect(stats.map(s => s.sourceTeam)).toEqual(['T03', 'T08']);
    expect(stats.every(s => s.thresholdMinutes === 20)).toBe(true);
  });

  it('toFreshnessStats_noSources_returnsNoStats', () => {
    // GIVEN / WHEN / THEN
    expect(toFreshnessStats(freshness({ sources: [] }))).toEqual([]);
  });
});

describe('filterByTrend', () => {
  const moved = (
    id: string,
    now: RiskLevel | null,
    before: RiskLevel | null,
  ): StudentActivitySummary =>
    student({ studentId: id, riskLevel: now, previousRiskLevel: before });

  const students = [
    moved('worse', 'RED', 'GREEN'),
    moved('better', 'GREEN', 'RED'),
    moved('same', 'YELLOW', 'YELLOW'),
    moved('first', 'RED', null),
  ];

  it('filterByTrend_all_returnsEveryoneInACopy', () => {
    // GIVEN / WHEN
    const result = filterByTrend(students, 'ALL');

    // THEN
    expect(result.map(s => s.studentId)).toEqual(['worse', 'better', 'same', 'first']);
    expect(result).not.toBe(students);
  });

  it('filterByTrend_worsened_returnsOnlyThoseWhoGotWorse', () => {
    // GIVEN / WHEN / THEN
    expect(filterByTrend(students, 'WORSENED').map(s => s.studentId)).toEqual(['worse']);
  });

  it('filterByTrend_improved_returnsOnlyThoseWhoGotBetter', () => {
    // GIVEN / WHEN / THEN
    expect(filterByTrend(students, 'IMPROVED').map(s => s.studentId)).toEqual(['better']);
  });

  it('filterByTrend_same_returnsOnlyThoseWhoDidNotMove', () => {
    // GIVEN / WHEN / THEN
    expect(filterByTrend(students, 'SAME').map(s => s.studentId)).toEqual(['same']);
  });

  it('filterByTrend_unknown_returnsOnlyThoseWithoutAReference', () => {
    // GIVEN / WHEN / THEN
    expect(filterByTrend(students, 'UNKNOWN').map(s => s.studentId)).toEqual(['first']);
  });
});

describe('countTrends', () => {
  it('countTrends_students_countsEachWay', () => {
    // GIVEN
    const students = [
      student({ riskLevel: 'RED', previousRiskLevel: 'GREEN' }),
      student({ riskLevel: 'RED', previousRiskLevel: 'YELLOW' }),
      student({ riskLevel: 'GREEN', previousRiskLevel: 'RED' }),
      student({ riskLevel: 'GREEN', previousRiskLevel: null }),
    ];

    // WHEN
    const counts = countTrends(students);

    // THEN
    expect(counts).toEqual({ WORSENED: 2, IMPROVED: 1, SAME: 0, UNKNOWN: 1 });
  });

  it('countTrends_noStudents_isAllZeros', () => {
    // GIVEN / WHEN / THEN
    expect(countTrends([])).toEqual({ WORSENED: 0, IMPROVED: 0, SAME: 0, UNKNOWN: 0 });
  });

  it('countTrends_studentsWithoutRisk_addsUpToTheWholeCourse', () => {
    // GIVEN: one student who got worse and two whose risk is not computed
    const students = [
      student({ studentId: 'r', riskLevel: 'RED', previousRiskLevel: 'GREEN' }),
      student({ studentId: 'n1', riskLevel: null, previousRiskLevel: 'RED' }),
      student({ studentId: 'n2', riskLevel: null, previousRiskLevel: null }),
    ];

    // WHEN
    const counts = countTrends(students);

    // THEN: every student falls in exactly one group, so the evolution menu never loses anyone
    expect(counts).toEqual({ WORSENED: 1, IMPROVED: 0, SAME: 0, UNKNOWN: 2 });
    expect(Object.values(counts).reduce((sum, count) => sum + count, 0)).toBe(students.length);
  });
});
