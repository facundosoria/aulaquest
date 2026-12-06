import type { StudentCourse } from '../../courses/data-access/student-courses.models';

/**
 * Marks the courses whose account could not be read, so their card can say the balance is not
 * available instead of hiding its lives and coins without a word. A course that already has its
 * stats is left as it is.
 * @param courses courses of the student, as the card lists them
 * @param failed ids of the courses whose account could not be read
 * @returns the same courses, with the failed ones marked
 */
export function markBalanceUnavailable(
  courses: readonly StudentCourse[],
  failed: ReadonlySet<string>,
): StudentCourse[] {
  return courses.map(course =>
    failed.has(course.id) && !course.stats ? { ...course, balanceUnavailable: true } : course,
  );
}
