import { AttendanceHistory, AttendanceStatus } from './attendance/attendance.models';
import {
  StudentPeriodAttendance,
  studentAttendanceInPeriod,
  studentXpAsSeries,
} from './cohort-student-period';

const status = (
  id: string,
  code: string,
  value: number,
  systemDefined = true,
): AttendanceStatus => ({
  id,
  code,
  name: code,
  letter: code[0],
  color: 'GREEN',
  value,
  systemDefined,
  active: true,
  sortOrder: 0,
});

const STATUSES: AttendanceStatus[] = [
  status('present', 'PRESENT', 1),
  status('absent', 'ABSENT', 0),
  status('late', 'LATE', 1, false),
];

/** The numbers of an attendance, without its period. */
const counts = (
  attendance: StudentPeriodAttendance | null,
): Pick<StudentPeriodAttendance, 'present' | 'total' | 'percent'> | null =>
  attendance
    ? { present: attendance.present, total: attendance.total, percent: attendance.percent }
    : null;

const HISTORY: AttendanceHistory = {
  classes: [
    { id: 'c1', courseCohortId: 'k', classDate: '2026-09-01', method: 'MANUAL', status: 'CLOSED' },
    { id: 'c2', courseCohortId: 'k', classDate: '2026-09-08', method: 'MANUAL', status: 'CLOSED' },
    { id: 'c3', courseCohortId: 'k', classDate: '2026-09-15', method: 'QR', status: 'CLOSED' },
    { id: 'c4', courseCohortId: 'k', classDate: '2026-09-22', method: 'QR', status: 'OPEN' },
    { id: 'c5', courseCohortId: 'k', classDate: '2026-10-06', method: 'MANUAL', status: 'OPEN' },
  ],
  students: [
    {
      studentId: 'student-1',
      statusByClass: { c1: 'present', c2: 'absent', c3: 'present', c4: 'present', c5: 'present' },
      tagsByClass: { c1: ['late'] },
      absences: 1,
      flagged: false,
    },
  ],
  summary: { classesGiven: 5, flaggedCount: 0 },
};

describe('studentAttendanceInPeriod', () => {
  it('studentAttendanceInPeriod_classesInTheRange_countsTheirPresentsAndRoundsThePercent', () => {
    // GIVEN / WHEN: c1, c2, c3 are in the range; c4 is a QR class still taking attendance
    const attendance = studentAttendanceInPeriod(HISTORY, STATUSES, 'student-1', {
      from: '2026-09-01',
      to: '2026-09-30',
    });

    // THEN: tags never add, and the percent has two decimals as Courses rounds it
    expect(attendance).toEqual({
      from: '2026-09-01',
      to: '2026-09-30',
      present: 2,
      total: 3,
      percent: 66.67,
    });
  });

  it('studentAttendanceInPeriod_bothEndsOfTheRange_areIncluded', () => {
    // GIVEN / WHEN
    const attendance = studentAttendanceInPeriod(HISTORY, STATUSES, 'student-1', {
      from: '2026-09-08',
      to: '2026-09-15',
    });

    // THEN
    expect(attendance?.total).toBe(2);
    expect(attendance?.present).toBe(1);
  });

  it('studentAttendanceInPeriod_openManualClass_counts', () => {
    // GIVEN / WHEN: only an open QR class waits; a manual class counts as soon as it exists
    const attendance = studentAttendanceInPeriod(HISTORY, STATUSES, 'student-1', {
      from: '2026-10-01',
      to: '2026-10-27',
    });

    // THEN
    expect(counts(attendance)).toEqual({ present: 1, total: 1, percent: 100 });
  });

  it('studentAttendanceInPeriod_openExitQrClass_waitsLikeAnOpenQrClass', () => {
    // GIVEN: an exit QR class still open, where the student has no mark yet
    const history: AttendanceHistory = {
      ...HISTORY,
      classes: [
        ...HISTORY.classes,
        {
          id: 'c6',
          courseCohortId: 'k',
          classDate: '2026-10-13',
          method: 'QR_EXIT',
          status: 'OPEN',
        },
      ],
    };

    // WHEN
    const attendance = studentAttendanceInPeriod(history, STATUSES, 'student-1', {
      from: '2026-10-01',
      to: '2026-10-27',
    });

    // THEN: it is not an absence yet; only the open manual class counts
    expect(counts(attendance)).toEqual({ present: 1, total: 1, percent: 100 });
  });

  it('studentAttendanceInPeriod_noClassesInTheRange_hasNoPercentNeverZero', () => {
    // GIVEN / WHEN
    const attendance = studentAttendanceInPeriod(HISTORY, STATUSES, 'student-1', {
      from: '2026-08-01',
      to: '2026-08-31',
    });

    // THEN
    expect(counts(attendance)).toEqual({ present: 0, total: 0, percent: null });
  });

  it('studentAttendanceInPeriod_classWithoutMark_countsAsAbsent', () => {
    // GIVEN
    const history: AttendanceHistory = {
      ...HISTORY,
      students: [{ ...HISTORY.students[0], statusByClass: {} }],
    };

    // WHEN
    const attendance = studentAttendanceInPeriod(history, STATUSES, 'student-1', {
      from: '2026-09-01',
      to: '2026-09-30',
    });

    // THEN
    expect(counts(attendance)).toEqual({ present: 0, total: 3, percent: 0 });
  });

  it('studentAttendanceInPeriod_studentNotInTheHistory_isNull', () => {
    // GIVEN / WHEN / THEN
    expect(
      studentAttendanceInPeriod(HISTORY, STATUSES, 'someone-else', {
        from: '2026-09-01',
        to: '2026-09-30',
      }),
    ).toBeNull();
  });
});

describe('studentXpAsSeries', () => {
  it('studentXpAsSeries_personalSeries_isDrawnLikeTheCohortOneWithoutActiveStudents', () => {
    // GIVEN / WHEN
    const series = studentXpAsSeries(
      {
        generatedAt: '2026-10-25T18:00:00Z',
        granularity: 'week',
        from: '2026-09-01',
        to: '2026-09-30',
        status: 'AVAILABLE',
        points: [{ period: '2026-W36', xp: -20 }],
      },
      'cohort-1',
    );

    // THEN: a correction keeps its sign; nobody else is counted
    expect(series).toEqual({
      courseId: 'cohort-1',
      generatedAt: '2026-10-25T18:00:00Z',
      granularity: 'week',
      from: '2026-09-01',
      to: '2026-09-30',
      status: 'AVAILABLE',
      points: [{ period: '2026-W36', xpTotal: -20, activeStudents: null }],
    });
  });
});
