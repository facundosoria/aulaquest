import {
  COURSE_UUID,
  MOCK_PROFESSOR,
  MOCK_STUDENT,
  PROFESSOR_UUID,
} from './ai-consumption-users.fixture';
import { UserConsumption } from './ai-consumption.models';
import { professorDetailOf } from './professor-detail';

const OTHER_COURSE = 'c0ffee00-0000-4000-8000-000000000002';

const SECOND_COURSE_ROW: UserConsumption = {
  ...MOCK_PROFESSOR,
  courseCohortId: OTHER_COURSE,
  consumedUsd: '2.0000',
  calls: 1,
  tokens: 250,
};

describe('professorDetailOf', () => {
  it('professorDetailOf_twoCoursesAndAnotherUser_addsTotalsExactlyAndTellsEachShare', () => {
    // GIVEN: two courses of the professor and a row of somebody else
    const rows = [MOCK_PROFESSOR, MOCK_STUDENT, SECOND_COURSE_ROW];

    // WHEN
    const detail = professorDetailOf(rows, PROFESSOR_UUID);

    // THEN
    expect(detail).toEqual({
      userId: PROFESSOR_UUID,
      consumedUsd: '10.0000',
      calls: 5,
      tokens: 1_250,
      courses: [
        {
          courseCohortId: COURSE_UUID,
          consumedUsd: '8.0000',
          calls: 4,
          tokens: 1_000,
          sharePct: 80,
        },
        {
          courseCohortId: OTHER_COURSE,
          consumedUsd: '2.0000',
          calls: 1,
          tokens: 250,
          sharePct: 20,
        },
      ],
    });
  });

  it('professorDetailOf_noRowBelongsToProfessor_returnsNull', () => {
    // GIVEN
    const rows = [MOCK_STUDENT];

    // WHEN
    const detail = professorDetailOf(rows, PROFESSOR_UUID);

    // THEN
    expect(detail).toBeNull();
  });

  it('professorDetailOf_rowsOrUserMissing_returnsNullWithoutThrowing', () => {
    // GIVEN: an answer that has not arrived, an empty one, and no professor picked
    const noRows = undefined;
    const emptyRows: UserConsumption[] = [];
    const rows = [MOCK_PROFESSOR];

    // WHEN
    const results = [
      professorDetailOf(noRows, PROFESSOR_UUID),
      professorDetailOf(null, PROFESSOR_UUID),
      professorDetailOf(emptyRows, PROFESSOR_UUID),
      professorDetailOf(rows, undefined),
      professorDetailOf(rows, null),
      professorDetailOf(rows, ''),
    ];

    // THEN
    expect(results.every(result => result === null)).toBe(true);
  });

  it('professorDetailOf_nullRowsAmongTheAnswer_skipsThem', () => {
    // GIVEN: a payload with holes
    const rows = [null, MOCK_PROFESSOR, undefined];

    // WHEN
    const detail = professorDetailOf(rows, PROFESSOR_UUID);

    // THEN
    expect(detail?.consumedUsd).toBe('8.0000');
    expect(detail?.courses.length).toBe(1);
  });

  it('professorDetailOf_professorSpentNothing_leavesShareUnknown', () => {
    // GIVEN
    const idle = { ...MOCK_PROFESSOR, consumedUsd: '0.0000' };

    // WHEN
    const detail = professorDetailOf([idle], PROFESSOR_UUID);

    // THEN
    expect(detail?.consumedUsd).toBe('0.0000');
    expect(detail?.courses[0].sharePct).toBeNull();
  });

  it('professorDetailOf_unreadableAmount_reportsNoTotal', () => {
    // GIVEN: an amount the service sent broken
    const broken = { ...SECOND_COURSE_ROW, consumedUsd: 'n/a' };

    // WHEN
    const detail = professorDetailOf([MOCK_PROFESSOR, broken], PROFESSOR_UUID);

    // THEN
    expect(detail?.consumedUsd).toBeNull();
    expect(detail?.courses.every(course => course.sharePct === null)).toBe(true);
  });
});
