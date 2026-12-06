/** The part of a unit of the roadmap that says which Courses section it follows. */
interface FollowsCoursesSection {
  readonly id: string;
  readonly courseSectionId?: string;
}

/**
 * The description of a unit. The roadmap stores none: the teacher writes it in the section of
 * Courses that the unit follows (`courseSectionId`), so it is read from there.
 * @param unitId unit of the roadmap
 * @param units units of the roadmap, with the Courses section each follows
 * @param descriptions descriptions of the Courses sections by section id; none while they load
 * @returns its description, or an empty text when it has none
 */
export function unitDescriptionOf(
  unitId: string,
  units: readonly FollowsCoursesSection[],
  descriptions: ReadonlyMap<string, string> | undefined,
): string {
  const courseSectionId = units.find(unit => unit.id === unitId)?.courseSectionId;
  return courseSectionId ? (descriptions?.get(courseSectionId)?.trim() ?? '') : '';
}
