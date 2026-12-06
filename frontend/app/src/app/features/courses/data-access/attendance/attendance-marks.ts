import { AttendanceRosterStudent, AttendanceStatus } from './attendance.models';
import { foldText } from '../../../../core/utils/fold-text';

/** Code of the system status that means the student was in the class. */
export const ATTENDANCE_PRESENT_CODE = 'PRESENT';

/** Code of the system status that means the student was not in the class. */
export const ATTENDANCE_ABSENT_CODE = 'ABSENT';

/** Longest note the professor can write about one attendance. */
export const MAX_ATTENDANCE_OBSERVATION_LENGTH = 200;

/**
 * What a student got in one class: present or absent (a student nobody marked is absent), the
 * complementary tags that go with it (late, left early...) and an optional note.
 */
export interface AttendanceMark {
  present: boolean;
  tagIds: string[];
  observation: string;
}

/** The mark of a student nobody has saved yet. */
export const EMPTY_ATTENDANCE_MARK: AttendanceMark = {
  present: false,
  tagIds: [],
  observation: '',
};

/** The statuses of a cohort split by the job they have now. */
export interface AttendanceStatusGroups {
  present?: AttendanceStatus;
  absent?: AttendanceStatus;
  /** Active complementary statuses, offered to complement a mark. */
  tags: AttendanceStatus[];
}

/** Splits the statuses into the present one, the absent one and the complementary ones. */
export function splitAttendanceStatuses(
  statuses: readonly AttendanceStatus[],
): AttendanceStatusGroups {
  return {
    present: statuses.find(
      status => status.systemDefined && status.code === ATTENDANCE_PRESENT_CODE,
    ),
    absent: statuses.find(status => status.systemDefined && status.code === ATTENDANCE_ABSENT_CODE),
    tags: statuses.filter(status => !status.systemDefined && status.active),
  };
}

/** The mark a class roster entry holds. */
export function markOfRosterStudent(
  student: Pick<AttendanceRosterStudent, 'statusId' | 'tagIds' | 'observation'>,
  presentId: string | undefined,
): AttendanceMark {
  return {
    present: !!presentId && student.statusId === presentId,
    tagIds: [...(student.tagIds ?? [])].sort(),
    observation: student.observation ?? '',
  };
}

/** The mark of one student in one class of the history. */
export function markOfHistoryCell(
  cell: { statusId?: string; tagIds?: string[]; observation?: string },
  presentId: string | undefined,
): AttendanceMark {
  return {
    present: !!presentId && cell.statusId === presentId,
    tagIds: [...(cell.tagIds ?? [])].sort(),
    observation: cell.observation ?? '',
  };
}

/** Whether two marks say the same, whatever the order of their tags. */
export function sameAttendanceMark(first: AttendanceMark, second: AttendanceMark): boolean {
  const firstTags = [...first.tagIds].sort();
  const secondTags = [...second.tagIds].sort();
  return (
    first.present === second.present &&
    first.observation.trim() === second.observation.trim() &&
    firstTags.length === secondTags.length &&
    firstTags.every((tag, index) => tag === secondTags[index])
  );
}

/** The mark with a tag added or removed. */
export function toggleAttendanceTag(
  mark: AttendanceMark,
  tagId: string,
  on: boolean,
): AttendanceMark {
  const others = mark.tagIds.filter(id => id !== tagId);
  return { ...mark, tagIds: on ? [...others, tagId].sort() : others };
}

/** A text without accents or capitals, to compare a name with what the professor typed. */
export function plainText(text: string): string {
  return foldText(text);
}
