import { AttendanceStatus } from './attendance.models';
import {
  ATTENDANCE_ABSENT_CODE,
  ATTENDANCE_PRESENT_CODE,
  AttendanceMark,
  EMPTY_ATTENDANCE_MARK,
  markOfHistoryCell,
  markOfRosterStudent,
  plainText,
  sameAttendanceMark,
  splitAttendanceStatuses,
  toggleAttendanceTag,
} from './attendance-marks';

function status(overrides: Partial<AttendanceStatus>): AttendanceStatus {
  return {
    id: 'status',
    code: 'CUSTOM',
    name: 'Estado',
    letter: 'E',
    color: 'GRAY',
    value: 1,
    systemDefined: false,
    active: true,
    sortOrder: 0,
    ...overrides,
  };
}

function mark(overrides: Partial<AttendanceMark> = {}): AttendanceMark {
  return { ...EMPTY_ATTENDANCE_MARK, ...overrides };
}

describe('splitAttendanceStatuses', () => {
  const present = status({ id: 'p', code: ATTENDANCE_PRESENT_CODE, systemDefined: true });
  const absent = status({ id: 'a', code: ATTENDANCE_ABSENT_CODE, systemDefined: true, value: 0 });
  const late = status({ id: 'late', code: 'LATE' });
  const retired = status({ id: 'old', code: 'OLD', active: false });

  it('finds the present and the absent system statuses', () => {
    const groups = splitAttendanceStatuses([late, absent, present]);

    expect(groups.present).toBe(present);
    expect(groups.absent).toBe(absent);
  });

  it('offers only the active custom statuses as tags', () => {
    expect(splitAttendanceStatuses([present, absent, late, retired]).tags).toEqual([late]);
  });

  it('does not take a custom status with the present code as the present one', () => {
    const fake = status({ id: 'fake', code: ATTENDANCE_PRESENT_CODE, systemDefined: false });

    expect(splitAttendanceStatuses([fake]).present).toBeUndefined();
  });

  it('leaves both system statuses unknown without statuses', () => {
    expect(splitAttendanceStatuses([])).toEqual({
      present: undefined,
      absent: undefined,
      tags: [],
    });
  });
});

describe('markOfRosterStudent', () => {
  it('reads a student marked with the present status', () => {
    expect(
      markOfRosterStudent({ statusId: 'p', tagIds: ['b', 'a'], observation: 'Llegó' }, 'p'),
    ).toEqual({ present: true, tagIds: ['a', 'b'], observation: 'Llegó' });
  });

  it('reads a student nobody marked as absent, with no tags or note', () => {
    expect(markOfRosterStudent({ statusId: null }, 'p')).toEqual(EMPTY_ATTENDANCE_MARK);
  });

  it('counts nobody as present while the present status is unknown', () => {
    expect(markOfRosterStudent({ statusId: 'p' }, undefined).present).toBe(false);
  });

  it('does not change the tags of the roster entry when sorting them', () => {
    const tagIds = ['z', 'a'];
    markOfRosterStudent({ statusId: 'p', tagIds }, 'p');

    expect(tagIds).toEqual(['z', 'a']);
  });
});

describe('markOfHistoryCell', () => {
  it('reads a history cell like a roster entry', () => {
    expect(markOfHistoryCell({ statusId: 'p', tagIds: ['t2', 't1'] }, 'p')).toEqual({
      present: true,
      tagIds: ['t1', 't2'],
      observation: '',
    });
  });

  it('reads an empty cell as an absence', () => {
    expect(markOfHistoryCell({}, 'p')).toEqual(EMPTY_ATTENDANCE_MARK);
  });
});

describe('sameAttendanceMark', () => {
  it('ignores the order of the tags', () => {
    expect(sameAttendanceMark(mark({ tagIds: ['a', 'b'] }), mark({ tagIds: ['b', 'a'] }))).toBe(
      true,
    );
  });

  it('ignores the spaces around the note', () => {
    expect(
      sameAttendanceMark(mark({ observation: ' Tarde ' }), mark({ observation: 'Tarde' })),
    ).toBe(true);
  });

  it('tells apart a different presence, note or set of tags', () => {
    expect(sameAttendanceMark(mark({ present: true }), mark())).toBe(false);
    expect(sameAttendanceMark(mark({ observation: 'a' }), mark({ observation: 'b' }))).toBe(false);
    expect(sameAttendanceMark(mark({ tagIds: ['a'] }), mark({ tagIds: ['a', 'b'] }))).toBe(false);
    expect(sameAttendanceMark(mark({ tagIds: ['a'] }), mark({ tagIds: ['b'] }))).toBe(false);
  });
});

describe('toggleAttendanceTag', () => {
  it('adds a tag keeping the tags sorted', () => {
    expect(toggleAttendanceTag(mark({ tagIds: ['c'] }), 'a', true).tagIds).toEqual(['a', 'c']);
  });

  it('does not repeat a tag that is already on', () => {
    expect(toggleAttendanceTag(mark({ tagIds: ['a'] }), 'a', true).tagIds).toEqual(['a']);
  });

  it('removes a tag', () => {
    expect(toggleAttendanceTag(mark({ tagIds: ['a', 'b'] }), 'a', false).tagIds).toEqual(['b']);
  });

  it('keeps the rest of the mark and does not change the original', () => {
    const original = mark({ present: true, observation: 'Nota', tagIds: ['a'] });
    const toggled = toggleAttendanceTag(original, 'b', true);

    expect(toggled).toEqual({ present: true, observation: 'Nota', tagIds: ['a', 'b'] });
    expect(original.tagIds).toEqual(['a']);
  });
});

describe('plainText', () => {
  it('drops accents and capitals so a typed name matches', () => {
    expect(plainText('  Pérez Núñez ')).toBe('perez nunez');
  });

  it('keeps a plain text as it is', () => {
    expect(plainText('ana')).toBe('ana');
  });
});
