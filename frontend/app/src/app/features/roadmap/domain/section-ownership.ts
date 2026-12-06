import type { Section } from '../data-access/roadmap/roadmap.models';

/** Courses owns the name and removal of any section linked to a Courses section. */
export function isSectionManagedInCourses(
  section: Pick<Section, 'courseSectionId'> | null | undefined,
): boolean {
  return Boolean(section?.courseSectionId);
}
