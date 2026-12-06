import { PanelPersonRow } from './chat-panel.models';

/** Course a person of the diffusion list can be reached through. */
export interface DifusionPersonCourse {
  readonly id: string;
  readonly name: string;
  readonly tag: string;
}

/** One person of the diffusion list, once, with every active course they share with the sender. */
export interface DifusionPerson {
  readonly userId: string;
  readonly name: string;
  readonly role: string;
  readonly courses: readonly DifusionPersonCourse[];
}

/** Recipient the server receives: the person and the course that lets the sender write to them. */
export interface DifusionTarget {
  readonly userId: string;
  readonly courseId: string;
}

/**
 * Folds the panel rows into one entry per person. The directory lists a person once per course, but
 * a diffusion reaches each person once, so the courses become a list on that single entry. Rows of
 * a course that is not in `activeCourses` are dropped: the server refuses the whole campaign when
 * a recipient is paired with a course that is not active.
 */
export function groupDifusionPeople(
  rows: readonly PanelPersonRow[],
  activeCourses: ReadonlyMap<string, string>,
): readonly DifusionPerson[] {
  const byUser = new Map<string, { person: DifusionPerson; courses: DifusionPersonCourse[] }>();
  for (const row of rows) {
    const courseId = row.courseId;
    if (!row.userId || !courseId) continue;
    const courseName = activeCourses.get(courseId);
    if (courseName === undefined) continue;
    let entry = byUser.get(row.userId);
    if (!entry) {
      const courses: DifusionPersonCourse[] = [];
      entry = {
        person: { userId: row.userId, name: row.name, role: row.role, courses },
        courses,
      };
      byUser.set(row.userId, entry);
    }
    if (entry.courses.some(course => course.id === courseId)) continue;
    entry.courses.push({ id: courseId, name: courseName, tag: row.courseTag ?? '' });
  }
  return [...byUser.values()].map(entry => entry.person);
}

/** Whether the person shares at least one of the courses; an empty set keeps everybody. */
export function isInCourses(person: DifusionPerson, courseIds: ReadonlySet<string>): boolean {
  return courseIds.size === 0 || person.courses.some(course => courseIds.has(course.id));
}

/**
 * The course a person is written through. The course filter wins when the person is in it, so what
 * the sender sees on screen is what is sent; otherwise their first active course. Null when the
 * person has no active course at all.
 */
export function recipientCourseId(
  person: DifusionPerson,
  filterCourseIds: ReadonlySet<string>,
): string | null {
  const inFilter = person.courses.find(course => filterCourseIds.has(course.id));
  return (inFilter ?? person.courses[0])?.id ?? null;
}

/** The people checked, once each, each with a course that is active and shared with the sender. */
export function difusionTargets(
  people: readonly DifusionPerson[],
  selectedUserIds: ReadonlySet<string>,
  filterCourseIds: ReadonlySet<string>,
): DifusionTarget[] {
  const targets: DifusionTarget[] = [];
  for (const person of people) {
    if (!selectedUserIds.has(person.userId)) continue;
    const courseId = recipientCourseId(person, filterCourseIds);
    if (courseId) targets.push({ userId: person.userId, courseId });
  }
  return targets;
}
